"""
poller.py
Main price polling service.
- Runs during NSE market hours only (9:15am–3:30pm IST, Mon–Fri)
- Pre-open session polling (9:00–9:15am)
- Publishes to 3 Kafka topics via StockAlertProducer
- Detects 52W highs/lows, significant index moves
"""
import logging
import os
import signal
import sys
import uuid
from datetime import datetime, time
from typing import Optional

import pytz
import requests
import yfinance as yf

# Set custom cache location to avoid permissions issue
yf.set_tz_cache_location("/tmp/yf_cache")
from apscheduler.schedulers.blocking import BlockingScheduler
from apscheduler.triggers.cron import CronTrigger
from apscheduler.triggers.interval import IntervalTrigger

from kafka_producer import StockAlertProducer
from market_data_models import (
    PriceTick, Exchange, IndexMoveEvent,
    CircuitEvent, BulkDealEvent
)
from nse_scraper import NSEScraper

LOG_FORMAT = "%(asctime)s [%(levelname)s] %(name)s: %(message)s"
LOG_DATE_FORMAT = "%Y-%m-%d %H:%M:%S"
LOG_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "logs")
LOG_FILE = os.path.join(LOG_DIR, "price-poller.log")

os.makedirs(LOG_DIR, exist_ok=True)

# Root logger — console + rotating file
logging.basicConfig(
    level=logging.INFO,
    format=LOG_FORMAT,
    datefmt=LOG_DATE_FORMAT,
)

from logging.handlers import RotatingFileHandler

_file_handler = RotatingFileHandler(
    LOG_FILE,
    maxBytes=10 * 1024 * 1024,  # 10 MB per file
    backupCount=5,               # keep 5 rotated files
    encoding="utf-8",
)
_file_handler.setLevel(logging.DEBUG)
_file_handler.setFormatter(logging.Formatter(LOG_FORMAT, datefmt=LOG_DATE_FORMAT))
logging.getLogger().addHandler(_file_handler)

logger = logging.getLogger("StockPoller")

IST = pytz.timezone("Asia/Kolkata")

# ── NSE 500 stock universe (top liquid stocks for demonstration) ─────────────
NSE_SYMBOLS = [
    # Nifty 50
    "RELIANCE.NS", "TCS.NS", "INFY.NS", "HDFCBANK.NS", "ICICIBANK.NS",
    "HINDUNILVR.NS", "ITC.NS", "SBIN.NS", "BHARTIARTL.NS", "KOTAKBANK.NS",
    "LT.NS", "AXISBANK.NS", "ASIANPAINT.NS", "BAJFINANCE.NS", "MARUTI.NS",
    "HCLTECH.NS", "TITAN.NS", "SUNPHARMA.NS", "WIPRO.NS", "ULTRACEMCO.NS",
    "ONGC.NS", "NTPC.NS", "POWERGRID.NS", "COALINDIA.NS", "JSWSTEEL.NS",
    "TATASTEEL.NS", "TATAMOTORS.NS", "M&M.NS", "BAJAJFINSV.NS", "ADANIENT.NS",
    "ADANIPORTS.NS", "GRASIM.NS", "HDFCLIFE.NS", "TECHM.NS", "INDUSINDBK.NS",
    "NESTLEIND.NS", "CIPLA.NS", "DRREDDY.NS", "DIVISLAB.NS", "APOLLOHOSP.NS",
    "BPCL.NS", "EICHERMOT.NS", "BRITANNIA.NS", "HEROMOTOCO.NS", "HINDALCO.NS",
    "SBILIFE.NS", "TATACONSUM.NS", "UPL.NS", "LTIM.NS", "BAJAJ-AUTO.NS",

    # Popular mid-caps
    "ZOMATO.NS", "PAYTM.NS", "NYKAA.NS", "POLICYBZR.NS", "DELHIVERY.NS",
    "IRCTC.NS", "HAL.NS", "BEL.NS", "BHEL.NS", "PFC.NS",
    "RECLTD.NS", "RVNL.NS", "IRFC.NS", "MOTHERSON.NS", "TATAPOWER.NS",
]

# Index symbols for monitoring
INDEX_SYMBOLS = {
    "^NSEI": "NIFTY50",
    "^NSEBANK": "BANKNIFTY",
    "^CNXMID": "NIFTYMIDCAP100",
}

# Index move thresholds (%) to trigger alerts
INDEX_ALERT_THRESHOLDS = [1.0, 2.0, 3.0]


class StockPoller:
    def __init__(self):
        self.producer = StockAlertProducer(
            bootstrap_servers=os.getenv("KAFKA_BOOTSTRAP_SERVERS", "localhost:9092")
        )
        self.nse_scraper = NSEScraper()
        self.scheduler = BlockingScheduler(timezone=IST)

        # Track 52W highs/lows to detect new ones
        self._52w_data: dict[str, dict] = {}

        # Track which circuit alerts we've sent today (reset at midnight)
        self._circuit_sent_today: set[str] = set()
        self._bulk_deals_sent_today: set[str] = set()

        # Track index levels for threshold crossing detection
        self._index_prev_close: dict[str, float] = {}
        self._index_alert_sent: dict[str, set] = {k: set() for k in INDEX_SYMBOLS.values()}

        logger.info(f"StockPoller initialized — monitoring {len(NSE_SYMBOLS)} symbols")

    def is_market_hours(self) -> bool:
        """Returns True during NSE regular market hours (9:15am–3:30pm IST, Mon–Fri)"""
        now = datetime.now(IST)
        if now.weekday() >= 5:  # Saturday=5, Sunday=6
            return False
        market_open = time(9, 15)
        market_close = time(15, 30)
        return market_open <= now.time() <= market_close

    def is_pre_open_session(self) -> bool:
        """Returns True during pre-open session (9:00–9:15am IST, Mon–Fri)"""
        now = datetime.now(IST)
        if now.weekday() >= 5:
            return False
        return time(9, 0) <= now.time() < time(9, 15)

    def poll_prices(self) -> None:
        """Main price polling job — runs every 60 seconds during market hours"""
        if not (self.is_market_hours() or self.is_pre_open_session()):
            logger.debug("Outside market hours — skipping poll")
            return

        session = "PRE_OPEN" if self.is_pre_open_session() else "REGULAR"
        logger.info(f"Polling {len(NSE_SYMBOLS)} symbols — session={session}")

        try:
            # Batch download — much faster than individual requests
            tickers = yf.download(
                NSE_SYMBOLS,
                period="2d",
                interval="1m",
                group_by="ticker",
                auto_adjust=True,
                progress=False,
                threads=True,
            )

            published = 0
            for symbol in NSE_SYMBOLS:
                try:
                    tick = self._extract_price_tick(symbol, tickers, session)
                    if tick:
                        self.producer.send_price_tick(tick)
                        self._check_52w_extremes(tick)
                        published += 1
                except Exception as e:
                    logger.error(f"Error processing {symbol}: {e}")

            logger.info(f"Published {published}/{len(NSE_SYMBOLS)} price ticks")
            self.producer.flush()

        except Exception as e:
            logger.error(f"Batch price poll failed: {e}")

    def _extract_price_tick(self, symbol: str, tickers_data, session: str) -> Optional[PriceTick]:
        """Extract price tick from yfinance batch download result"""
        try:
            if symbol not in tickers_data.columns.get_level_values(0):
                return None

            sym_data = tickers_data[symbol]
            if sym_data.empty:
                return None

            latest = sym_data.iloc[-1]
            prev_day = sym_data.iloc[-2] if len(sym_data) > 1 else sym_data.iloc[-1]

            # Get 52W data from yfinance info (cached)
            week_52_high = self._52w_data.get(symbol, {}).get("high")
            week_52_low = self._52w_data.get(symbol, {}).get("low")

            current_price = float(latest["Close"])
            prev_close = float(prev_day["Close"])
            change = current_price - prev_close
            change_pct = (change / prev_close * 100) if prev_close else 0

            return PriceTick(
                symbol=symbol,
                exchange=Exchange.NSE,
                current_price=current_price,
                open_price=float(latest.get("Open", current_price)),
                high_price=float(latest.get("High", current_price)),
                low_price=float(latest.get("Low", current_price)),
                prev_close=prev_close,
                volume=int(latest.get("Volume", 0)),
                change=round(change, 2),
                change_pct=round(change_pct, 4),
                week_52_high=week_52_high,
                week_52_low=week_52_low,
                is_market_open=self.is_market_hours(),
                session=session,
            )
        except Exception as e:
            logger.debug(f"Could not extract tick for {symbol}: {e}")
            return None

    def _check_52w_extremes(self, tick: PriceTick) -> None:
        """Detect when a stock crosses its 52-week high or low"""
        if not tick.week_52_high or not tick.week_52_low:
            return

        symbol = tick.symbol
        prev = self._52w_data.get(symbol, {})

        # New 52W high
        if tick.current_price >= tick.week_52_high:
            if prev.get("high_alerted") != tick.week_52_high:
                from market_data_models import MarketEvent, EventType
                import uuid
                event = MarketEvent(
                    event_id=str(uuid.uuid4()),
                    event_type=EventType.HIGH_52W,
                    symbol=symbol,
                    description=f"{symbol} hit 52-week high of ₹{tick.current_price:.2f}!",
                    data={"current": tick.current_price, "week_52_high": tick.week_52_high}
                )
                self.producer._send_market_event(event)
                self._52w_data.setdefault(symbol, {})["high_alerted"] = tick.week_52_high
                logger.info(f"🚀 {symbol} hit 52W high: ₹{tick.current_price:.2f}")

        # New 52W low
        if tick.current_price <= tick.week_52_low:
            if prev.get("low_alerted") != tick.week_52_low:
                from market_data_models import MarketEvent, EventType
                event = MarketEvent(
                    event_id=str(uuid.uuid4()),
                    event_type=EventType.LOW_52W,
                    symbol=symbol,
                    description=f"{symbol} hit 52-week low of ₹{tick.current_price:.2f}",
                    data={"current": tick.current_price, "week_52_low": tick.week_52_low}
                )
                self.producer._send_market_event(event)
                self._52w_data.setdefault(symbol, {})["low_alerted"] = tick.week_52_low
                logger.info(f"📉 {symbol} hit 52W low: ₹{tick.current_price:.2f}")

    def poll_52w_data(self) -> None:
        """Refresh 52W high/low data every 30 minutes (avoid rate limits)"""
        logger.info("Refreshing 52W high/low data...")
        try:
            tickers = yf.Tickers(" ".join(NSE_SYMBOLS[:50]))  # batch of 50
            for symbol, ticker in tickers.tickers.items():
                try:
                    info = ticker.fast_info
                    self._52w_data[symbol] = {
                        "high": float(info.fifty_two_week_high) if info.fifty_two_week_high else None,
                        "low": float(info.fifty_two_week_low) if info.fifty_two_week_low else None,
                    }
                except Exception:
                    pass
        except Exception as e:
            logger.error(f"Failed to refresh 52W data: {e}")

    def poll_circuits(self) -> None:
        """Check NSE circuit breaker list every 5 minutes"""
        if not self.is_market_hours():
            return

        try:
            circuits = self.nse_scraper.get_circuit_filter_stocks()
            for c in circuits:
                dedup_key = f"{c['symbol']}_{c['circuit_type']}"
                if dedup_key in self._circuit_sent_today:
                    continue

                event = CircuitEvent(
                    symbol=c["symbol"],
                    circuit_type=c["circuit_type"],
                    circuit_price=c["circuit_price"],
                    current_price=c["current_price"],
                    circuit_percentage=c["circuit_percentage"],
                )
                self.producer.send_circuit_event(event)
                self._circuit_sent_today.add(dedup_key)
                logger.info(f"⚡ Circuit: {c['symbol']} {c['circuit_type']} at ₹{c['current_price']:.2f}")

        except Exception as e:
            logger.error(f"Circuit poll error: {e}")

    def poll_bulk_deals(self) -> None:
        """Fetch bulk deals from NSE — run every 30 minutes during market hours"""
        if not self.is_market_hours():
            return

        try:
            deals = self.nse_scraper.get_bulk_deals_today()
            deals += self.nse_scraper.get_block_deals_today()

            for d in deals:
                dedup_key = f"{d['symbol']}_{d['client_name']}_{d['trade_price']}"
                if dedup_key in self._bulk_deals_sent_today:
                    continue

                event = BulkDealEvent(
                    symbol=d["symbol"],
                    deal_type=d["deal_type"],
                    client_name=d["client_name"],
                    quantity=d["quantity"],
                    trade_price=d["trade_price"],
                    buy_sell=d["buy_sell"],
                )
                self.producer.send_bulk_deal(event)
                self._bulk_deals_sent_today.add(dedup_key)
                logger.info(f"💼 {d['deal_type']} deal: {d['symbol']} by {d['client_name']}")

        except Exception as e:
            logger.error(f"Bulk deal poll error: {e}")

    def poll_index_moves(self) -> None:
        """Monitor Nifty50 and BankNifty for significant percentage moves"""
        if not self.is_market_hours():
            return

        try:
            for yf_symbol, name in INDEX_SYMBOLS.items():
                ticker = yf.Ticker(yf_symbol)
                hist = ticker.history(period="2d", interval="1m")
                if hist.empty:
                    continue

                current = float(hist["Close"].iloc[-1])
                prev_close = float(hist["Close"].iloc[0])
                change_pct = ((current - prev_close) / prev_close) * 100

                # Store prev close on first run
                if name not in self._index_prev_close:
                    self._index_prev_close[name] = prev_close

                # Check each threshold
                for threshold in INDEX_ALERT_THRESHOLDS:
                    direction = "UP" if change_pct > 0 else "DOWN"
                    threshold_key = f"{threshold}_{direction}"

                    if abs(change_pct) >= threshold and threshold_key not in self._index_alert_sent[name]:
                        event = IndexMoveEvent(
                            index_name=name,
                            current_value=current,
                            prev_close=prev_close,
                            change_pct=round(change_pct, 4),
                            move_direction=direction,
                            move_threshold=threshold,
                        )
                        self.producer.send_index_move(event)
                        self._index_alert_sent[name].add(threshold_key)
                        logger.info(f"📊 {name} moved {change_pct:+.2f}% (threshold: {threshold}%)")

        except Exception as e:
            logger.error(f"Index move poll error: {e}")

    def check_expiry_alerts(self) -> None:
        """Check F&O expiry windows and publish alerts"""
        try:
            alerts = self.nse_scraper.build_expiry_alerts()
            for alert in alerts:
                self.producer.send_expiry_alert(alert)
                logger.info(f"📅 Expiry alert: {alert.alert_type} for {alert.expiry_date}")
        except Exception as e:
            logger.error(f"Expiry alert error: {e}")

    def reset_daily_tracking(self) -> None:
        """Reset daily dedup sets at midnight"""
        self._circuit_sent_today.clear()
        self._bulk_deals_sent_today.clear()
        for name in self._index_alert_sent:
            self._index_alert_sent[name].clear()
        logger.info("Daily tracking sets reset")

    def setup_jobs(self) -> None:
        """Register all scheduler jobs"""
        ist = IST

        # Price polling — every 60 seconds during market hours (run always, func checks hours internally)
        self.scheduler.add_job(
            self.poll_prices,
            trigger=IntervalTrigger(seconds=60, timezone=ist),
            id="price_poll",
            max_instances=1,
            coalesce=True,
            name="Price Tick Poller",
        )

        # Circuit breakers — every 5 minutes, market hours
        self.scheduler.add_job(
            self.poll_circuits,
            trigger=IntervalTrigger(minutes=5, timezone=ist),
            id="circuit_poll",
            max_instances=1,
            coalesce=True,
            name="Circuit Breaker Checker",
        )

        # Bulk deals — every 30 minutes, market hours
        self.scheduler.add_job(
            self.poll_bulk_deals,
            trigger=IntervalTrigger(minutes=30, timezone=ist),
            id="bulk_deal_poll",
            max_instances=1,
            coalesce=True,
            name="Bulk Deal Monitor",
        )

        # Index moves — every 5 minutes, market hours
        self.scheduler.add_job(
            self.poll_index_moves,
            trigger=IntervalTrigger(minutes=5, timezone=ist),
            id="index_poll",
            max_instances=1,
            coalesce=True,
            name="Index Move Monitor",
        )

        # 52W data refresh — every 30 minutes
        self.scheduler.add_job(
            self.poll_52w_data,
            trigger=IntervalTrigger(minutes=30, timezone=ist),
            id="52w_refresh",
            max_instances=1,
            name="52W Data Refresher",
        )

        # F&O expiry check — every hour
        self.scheduler.add_job(
            self.check_expiry_alerts,
            trigger=IntervalTrigger(hours=1, timezone=ist),
            id="expiry_check",
            max_instances=1,
            name="F&O Expiry Checker",
        )

        # Reset daily tracking at midnight IST
        self.scheduler.add_job(
            self.reset_daily_tracking,
            trigger=CronTrigger(hour=0, minute=0, timezone=ist),
            id="daily_reset",
            name="Daily Reset",
        )

        logger.info("All scheduler jobs registered")

    def start(self) -> None:
        """Start the poller service"""
        # Initial data loads
        logger.info("Loading initial 52W data...")
        self.poll_52w_data()

        logger.info("Starting APScheduler...")
        self.setup_jobs()

        # Graceful shutdown
        def shutdown_handler(signum, frame):
            logger.info("Shutdown signal received — stopping scheduler...")
            self.scheduler.shutdown(wait=False)
            self.producer.close()
            sys.exit(0)

        signal.signal(signal.SIGINT, shutdown_handler)
        signal.signal(signal.SIGTERM, shutdown_handler)

        logger.info("🚀 India Stock Alert Poller started — waiting for market hours...")
        self.scheduler.start()


if __name__ == "__main__":
    poller = StockPoller()
    poller.start()
