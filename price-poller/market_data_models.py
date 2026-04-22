"""
market_data_models.py
Pydantic models for all Kafka message payloads
"""
from __future__ import annotations
from datetime import datetime, timezone
from decimal import Decimal
from enum import Enum
from typing import Optional, Any
from pydantic import BaseModel, Field


class Exchange(str, Enum):
    NSE = "NSE"
    BSE = "BSE"


class EventType(str, Enum):
    CIRCUIT_UPPER = "CIRCUIT_UPPER"
    CIRCUIT_LOWER = "CIRCUIT_LOWER"
    BULK_DEAL = "BULK_DEAL"
    BLOCK_DEAL = "BLOCK_DEAL"
    INDEX_MOVE = "INDEX_MOVE"
    HIGH_52W = "HIGH_52W"
    LOW_52W = "LOW_52W"


class ExpiryAlertType(str, Enum):
    EXPIRY_24H = "EXPIRY_24H"    # 24 hours before
    EXPIRY_2H = "EXPIRY_2H"      # 2 hours before
    EXPIRY_30MIN = "EXPIRY_30MIN" # 30 minutes before


# ── Kafka: price-tick topic ──────────────────────────────────────────────────

class PriceTick(BaseModel):
    """Sent to 'price-tick' Kafka topic every polling cycle"""
    symbol: str = Field(..., description="NSE symbol e.g. RELIANCE.NS")
    exchange: Exchange = Exchange.NSE
    timestamp: datetime = Field(default_factory=lambda: datetime.now(timezone.utc))

    # Core price data
    current_price: float
    open_price: float
    high_price: float
    low_price: float
    prev_close: float
    volume: int

    # Derived
    change: float       # current_price - prev_close
    change_pct: float   # (change / prev_close) * 100

    # 52-week data (from yfinance)
    week_52_high: Optional[float] = None
    week_52_low: Optional[float] = None

    # Circuit filter levels (from NSE)
    upper_circuit: Optional[float] = None
    lower_circuit: Optional[float] = None

    # Market session info
    is_market_open: bool = True
    session: str = "REGULAR"  # PRE_OPEN, REGULAR, POST_MARKET


# ── Kafka: market-event topic ────────────────────────────────────────────────

class MarketEvent(BaseModel):
    """Sent to 'market-event' Kafka topic for significant events"""
    event_id: str
    event_type: EventType
    symbol: str
    exchange: Exchange = Exchange.NSE
    timestamp: datetime = Field(default_factory=lambda: datetime.now(timezone.utc))
    description: str
    data: dict[str, Any] = Field(default_factory=dict)


class CircuitEvent(BaseModel):
    """Circuit breaker hit event"""
    symbol: str
    exchange: Exchange = Exchange.NSE
    timestamp: datetime = Field(default_factory=lambda: datetime.now(timezone.utc))
    circuit_type: str   # UPPER or LOWER
    circuit_price: float
    current_price: float
    circuit_percentage: float   # 5, 10, or 20


class BulkDealEvent(BaseModel):
    """NSE bulk/block deal event"""
    symbol: str
    exchange: Exchange = Exchange.NSE
    timestamp: datetime = Field(default_factory=lambda: datetime.now(timezone.utc))
    deal_type: str      # BULK or BLOCK
    client_name: str
    quantity: int
    trade_price: float
    buy_sell: str       # BUY or SELL


class IndexMoveEvent(BaseModel):
    """Nifty50 / BankNifty significant move"""
    index_name: str     # NIFTY50, BANKNIFTY, NIFTYMIDCAP100
    timestamp: datetime = Field(default_factory=lambda: datetime.now(timezone.utc))
    current_value: float
    prev_close: float
    change_pct: float
    move_direction: str  # UP or DOWN
    move_threshold: float  # threshold that was crossed (e.g. 1.0, 2.0)


# ── Kafka: expiry-alert topic ────────────────────────────────────────────────

class ExpiryAlertMessage(BaseModel):
    """Sent to 'expiry-alert' Kafka topic"""
    alert_type: ExpiryAlertType
    expiry_date: str        # YYYY-MM-DD
    expiry_kind: str        # WEEKLY or MONTHLY
    series: Optional[str] = None
    hours_until: float
    message: str
    timestamp: datetime = Field(default_factory=lambda: datetime.now(timezone.utc))
