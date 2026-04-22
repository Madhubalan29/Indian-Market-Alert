"""
nse_scraper.py
Scrapes NSE India for circuit breaker lists, bulk deals, block deals,
and F&O expiry dates. Falls back gracefully if NSE is unavailable.
"""
import logging
import time
from datetime import date, datetime, timedelta
from typing import Optional

import requests
from bs4 import BeautifulSoup

from market_data_models import CircuitEvent, BulkDealEvent, ExpiryAlertMessage, ExpiryAlertType

logger = logging.getLogger(__name__)

# NSE headers — required to avoid bot detection
NSE_HEADERS = {
    "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36",
    "Accept": "application/json, text/plain, */*",
    "Accept-Language": "en-US,en;q=0.9",
    "Accept-Encoding": "gzip, deflate, br",
    "Referer": "https://www.nseindia.com/",
    "Connection": "keep-alive",
}


class NSEScraper:
    """Scraper for NSE India data endpoints"""

    BASE_URL = "https://www.nseindia.com"
    API_BASE = "https://www.nseindia.com/api"

    def __init__(self):
        self.session = requests.Session()
        self.session.headers.update(NSE_HEADERS)
        self._init_session()

    def _init_session(self):
        """NSE requires a session cookie obtained by visiting homepage first"""
        try:
            self.session.get(self.BASE_URL, timeout=10)
            time.sleep(0.5)
        except Exception as e:
            logger.warning(f"Could not init NSE session: {e}")

    def get_circuit_filter_stocks(self) -> list[dict]:
        """
        Returns stocks currently in circuit breaker (upper or lower).
        NSE API: /api/live-analysis-variations
        """
        try:
            url = f"{self.API_BASE}/live-analysis-variations?index=circulars"
            resp = self.session.get(url, timeout=15)
            resp.raise_for_status()
            data = resp.json()

            circuits = []

            # Upper circuits
            for item in data.get("data", []):
                if item.get("pChange", 0) >= 4.9:  # ~5% upper circuit threshold
                    circuits.append({
                        "symbol": item.get("symbol", ""),
                        "circuit_type": "UPPER",
                        "current_price": float(item.get("lastPrice", 0)),
                        "circuit_price": float(item.get("upperCP", 0)),
                        "circuit_percentage": self._circuit_pct(
                            float(item.get("lastPrice", 0)),
                            float(item.get("prevClose", 1))
                        ),
                        "prev_close": float(item.get("prevClose", 0)),
                    })
                elif item.get("pChange", 0) <= -4.9:  # ~5% lower circuit
                    circuits.append({
                        "symbol": item.get("symbol", ""),
                        "circuit_type": "LOWER",
                        "current_price": float(item.get("lastPrice", 0)),
                        "circuit_price": float(item.get("lowerCP", 0)),
                        "circuit_percentage": abs(self._circuit_pct(
                            float(item.get("lastPrice", 0)),
                            float(item.get("prevClose", 1))
                        )),
                        "prev_close": float(item.get("prevClose", 0)),
                    })
            return circuits

        except Exception as e:
            logger.error(f"Error fetching circuit filter: {e}")
            return []

    def get_bulk_deals_today(self) -> list[dict]:
        """
        Fetch today's bulk deals from NSE.
        NSE API: /api/bulk-deal-archives
        """
        try:
            today = date.today().strftime("%d-%m-%Y")
            url = f"{self.API_BASE}/bulk-deal-archives?from={today}&to={today}&type=bulk_deals"
            resp = self.session.get(url, timeout=15)
            resp.raise_for_status()
            data = resp.json()

            deals = []
            for item in data.get("data", []):
                deals.append({
                    "symbol": item.get("symbol", "").upper(),
                    "deal_type": "BULK",
                    "client_name": item.get("clientN", "Unknown"),
                    "quantity": int(item.get("qty", 0).replace(",", "") if isinstance(item.get("qty"), str) else item.get("qty", 0)),
                    "trade_price": float(item.get("trade_price", 0)),
                    "buy_sell": "BUY" if item.get("buySell", "").upper().startswith("B") else "SELL",
                })
            return deals

        except Exception as e:
            logger.error(f"Error fetching bulk deals: {e}")
            return []

    def get_block_deals_today(self) -> list[dict]:
        """Fetch today's block deals from NSE."""
        try:
            today = date.today().strftime("%d-%m-%Y")
            url = f"{self.API_BASE}/block-deal-archives?from={today}&to={today}&type=block_deals"
            resp = self.session.get(url, timeout=15)
            resp.raise_for_status()
            data = resp.json()

            deals = []
            for item in data.get("data", []):
                deals.append({
                    "symbol": item.get("symbol", "").upper(),
                    "deal_type": "BLOCK",
                    "client_name": item.get("clientN", "Unknown"),
                    "quantity": int(str(item.get("qty", 0)).replace(",", "")),
                    "trade_price": float(item.get("trade_price", 0)),
                    "buy_sell": "BUY" if item.get("buySell", "").upper().startswith("B") else "SELL",
                })
            return deals

        except Exception as e:
            logger.error(f"Error fetching block deals: {e}")
            return []

    def get_fo_expiry_dates(self) -> list[date]:
        """
        Get upcoming F&O expiry dates.
        These are always Thursdays (weekly) or last Thursday of month (monthly).
        We compute them locally as a fallback.
        """
        try:
            url = f"{self.API_BASE}/option-chain-indices?symbol=NIFTY"
            resp = self.session.get(url, timeout=15)
            resp.raise_for_status()
            data = resp.json()

            expiry_strings = data.get("records", {}).get("expiryDates", [])
            dates = []
            for d_str in expiry_strings:
                try:
                    dates.append(datetime.strptime(d_str, "%d-%b-%Y").date())
                except ValueError:
                    pass
            return sorted(dates)

        except Exception as e:
            logger.warning(f"Could not fetch F&O expiry from NSE, computing locally: {e}")
            return self._compute_expiry_dates()

    @staticmethod
    def _compute_expiry_dates(weeks_ahead: int = 8) -> list[date]:
        """
        Compute upcoming Thursday expiry dates locally.
        NSE weekly options expire every Thursday.
        """
        today = date.today()
        expiry_dates = []
        current = today

        while len(expiry_dates) < weeks_ahead:
            # Find next Thursday (weekday 3)
            days_until_thursday = (3 - current.weekday()) % 7
            if days_until_thursday == 0:
                days_until_thursday = 7
            next_thursday = current + timedelta(days=days_until_thursday)
            expiry_dates.append(next_thursday)
            current = next_thursday + timedelta(days=1)

        return sorted(expiry_dates)

    def build_expiry_alerts(self) -> list[ExpiryAlertMessage]:
        """
        Check upcoming expiry dates and return alert messages for
        24hr, 2hr, 30min windows.
        """
        alerts = []
        now = datetime.now()
        expiry_dates = self.get_fo_expiry_dates()

        for expiry_date in expiry_dates:
            # Expiry is at 3:30 PM IST
            expiry_dt = datetime(expiry_date.year, expiry_date.month, expiry_date.day, 15, 30, 0)
            hours_until = (expiry_dt - now).total_seconds() / 3600

            if hours_until < 0:
                continue  # Already expired

            # Determine if monthly (last Thursday of month)
            is_monthly = self._is_monthly_expiry(expiry_date)
            kind = "MONTHLY" if is_monthly else "WEEKLY"
            series = expiry_date.strftime("%b").upper() if is_monthly else None

            # Check alert windows
            alert_type = None
            if 23.5 <= hours_until <= 24.5:
                alert_type = ExpiryAlertType.EXPIRY_24H
            elif 1.75 <= hours_until <= 2.25:
                alert_type = ExpiryAlertType.EXPIRY_2H
            elif 0.4 <= hours_until <= 0.6:
                alert_type = ExpiryAlertType.EXPIRY_30MIN

            if alert_type:
                msg = (
                    f"{'Monthly' if is_monthly else 'Weekly'} F&O expiry "
                    f"({expiry_date.strftime('%d %b %Y')}) "
                    f"in ~{int(hours_until)}{'h' if hours_until >= 1 else 'min'}. "
                    f"Square off or roll your positions!"
                )
                alerts.append(ExpiryAlertMessage(
                    alert_type=alert_type,
                    expiry_date=expiry_date.isoformat(),
                    expiry_kind=kind,
                    series=series,
                    hours_until=hours_until,
                    message=msg,
                ))

        return alerts

    @staticmethod
    def _is_monthly_expiry(d: date) -> bool:
        """Check if a date is the last Thursday of its month."""
        next_week = d + timedelta(weeks=1)
        return next_week.month != d.month

    @staticmethod
    def _circuit_pct(current: float, prev_close: float) -> float:
        if prev_close == 0:
            return 0.0
        return ((current - prev_close) / prev_close) * 100
