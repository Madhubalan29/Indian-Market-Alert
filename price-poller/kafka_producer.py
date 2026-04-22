"""
kafka_producer.py
Thread-safe Kafka producer with JSON serialization
"""
import json
import logging
import uuid
from datetime import datetime
from typing import Optional

from kafka import KafkaProducer
from kafka.errors import KafkaError

from market_data_models import (
    PriceTick, MarketEvent, ExpiryAlertMessage,
    CircuitEvent, BulkDealEvent, IndexMoveEvent, EventType
)

logger = logging.getLogger(__name__)


class StockAlertProducer:
    """Wraps KafkaProducer with topic-specific methods"""

    TOPIC_PRICE_TICK = "price-tick"
    TOPIC_MARKET_EVENT = "market-event"
    TOPIC_EXPIRY_ALERT = "expiry-alert"

    def __init__(self, bootstrap_servers: str):
        self.producer = KafkaProducer(
            bootstrap_servers=bootstrap_servers,
            value_serializer=lambda v: json.dumps(v, default=self._json_default).encode("utf-8"),
            key_serializer=lambda k: k.encode("utf-8") if k else None,
            retries=3,
            acks="all",
            compression_type="gzip",
            batch_size=16384,
            linger_ms=100,  # batch for 100ms for efficiency
        )
        logger.info(f"Kafka producer connected to {bootstrap_servers}")

    @staticmethod
    def _json_default(obj):
        """Handle non-serializable types"""
        if isinstance(obj, datetime):
            return obj.isoformat()
        raise TypeError(f"Object of type {type(obj)} is not JSON serializable")

    def send_price_tick(self, tick: PriceTick) -> None:
        """Send price tick to price-tick topic. Key = symbol for partition affinity."""
        try:
            future = self.producer.send(
                self.TOPIC_PRICE_TICK,
                key=tick.symbol,
                value=tick.model_dump()
            )
            # Don't block — fire and forget with callback
            future.add_callback(self._on_send_success, topic=self.TOPIC_PRICE_TICK)
            future.add_errback(self._on_send_error, topic=self.TOPIC_PRICE_TICK, symbol=tick.symbol)
        except Exception as e:
            logger.error(f"Failed to queue price tick for {tick.symbol}: {e}")

    def send_circuit_event(self, event: CircuitEvent) -> None:
        """Send circuit breaker hit to market-event topic."""
        market_event = MarketEvent(
            event_id=str(uuid.uuid4()),
            event_type=EventType.CIRCUIT_UPPER if event.circuit_type == "UPPER" else EventType.CIRCUIT_LOWER,
            symbol=event.symbol,
            exchange=event.exchange,
            timestamp=event.timestamp,
            description=f"{event.symbol} hit {event.circuit_type.lower()} circuit at ₹{event.circuit_price:.2f}",
            data={
                "circuit_type": event.circuit_type,
                "circuit_price": event.circuit_price,
                "current_price": event.current_price,
                "circuit_percentage": event.circuit_percentage,
            }
        )
        self._send_market_event(market_event)

    def send_bulk_deal(self, event: BulkDealEvent) -> None:
        """Send bulk/block deal to market-event topic."""
        market_event = MarketEvent(
            event_id=str(uuid.uuid4()),
            event_type=EventType.BULK_DEAL,
            symbol=event.symbol,
            exchange=event.exchange,
            timestamp=event.timestamp,
            description=f"{event.deal_type} deal in {event.symbol} by {event.client_name} — "
                        f"{event.buy_sell} {event.quantity:,} shares @ ₹{event.trade_price:.2f}",
            data=event.model_dump()
        )
        self._send_market_event(market_event)

    def send_index_move(self, event: IndexMoveEvent) -> None:
        """Send significant index move to market-event topic."""
        market_event = MarketEvent(
            event_id=str(uuid.uuid4()),
            event_type=EventType.INDEX_MOVE,
            symbol=event.index_name,
            exchange="NSE",
            timestamp=event.timestamp,
            description=f"{event.index_name} moved {event.change_pct:+.2f}% "
                        f"({'up' if event.move_direction == 'UP' else 'down'} "
                        f"more than {event.move_threshold}%)",
            data=event.model_dump()
        )
        self._send_market_event(market_event)

    def send_expiry_alert(self, alert: ExpiryAlertMessage) -> None:
        """Send F&O expiry alert to expiry-alert topic."""
        try:
            self.producer.send(
                self.TOPIC_EXPIRY_ALERT,
                key="expiry",
                value=alert.model_dump()
            )
            logger.info(f"Sent expiry alert: {alert.alert_type} for {alert.expiry_date}")
        except Exception as e:
            logger.error(f"Failed to send expiry alert: {e}")

    def _send_market_event(self, event: MarketEvent) -> None:
        try:
            future = self.producer.send(
                self.TOPIC_MARKET_EVENT,
                key=event.symbol,
                value=event.model_dump()
            )
            future.add_callback(self._on_send_success, topic=self.TOPIC_MARKET_EVENT)
            future.add_errback(self._on_send_error, topic=self.TOPIC_MARKET_EVENT, symbol=event.symbol)
        except Exception as e:
            logger.error(f"Failed to queue market event for {event.symbol}: {e}")

    def flush(self) -> None:
        self.producer.flush(timeout=10)

    def close(self) -> None:
        self.producer.flush(timeout=10)
        self.producer.close()

    @staticmethod
    def _on_send_success(record_metadata, topic: str):
        logger.debug(f"Sent to {topic} partition={record_metadata.partition} offset={record_metadata.offset}")

    @staticmethod
    def _on_send_error(exc, topic: str, symbol: str = ""):
        logger.error(f"Failed to send to {topic} (symbol={symbol}): {exc}")
