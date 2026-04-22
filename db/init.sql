-- ============================================================
-- India Stock Alert Engine — Database Schema
-- ============================================================

-- Enable UUID generation
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

-- ============================================================
-- USERS TABLE
-- ============================================================
CREATE TABLE users (
    id              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    email           VARCHAR(255) UNIQUE NOT NULL,
    name            VARCHAR(255) NOT NULL,
    telegram_chat_id VARCHAR(100),
    whatsapp_number VARCHAR(20),
    push_endpoint   TEXT,
    push_auth       TEXT,
    push_p256dh     TEXT,
    preferred_channels TEXT[] DEFAULT ARRAY['EMAIL'],  -- EMAIL, TELEGRAM, WHATSAPP, PUSH
    is_active       BOOLEAN DEFAULT TRUE,
    max_alerts_per_hour INTEGER DEFAULT 10,
    created_at      TIMESTAMPTZ DEFAULT NOW(),
    updated_at      TIMESTAMPTZ DEFAULT NOW()
);

-- ============================================================
-- WATCHLIST TABLE (stocks a user wants to monitor)
-- ============================================================
CREATE TABLE user_watchlist (
    id          UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    symbol      VARCHAR(20) NOT NULL,  -- e.g. RELIANCE.NS, TCS.NS
    exchange    VARCHAR(10) NOT NULL DEFAULT 'NSE',
    company_name VARCHAR(255),
    added_at    TIMESTAMPTZ DEFAULT NOW(),
    UNIQUE(user_id, symbol)
);

-- ============================================================
-- ALERT RULES TABLE
-- rule_type options:
--   PRICE_ABOVE, PRICE_BELOW, PERCENT_CHANGE_UP, PERCENT_CHANGE_DOWN,
--   CIRCUIT_HIT_UPPER, CIRCUIT_HIT_LOWER,
--   BULK_DEAL, EXPIRY_REMINDER,
--   HIGH_52W, LOW_52W,
--   INDEX_MOVE_UP, INDEX_MOVE_DOWN
-- ============================================================
CREATE TABLE alert_rules (
    id              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    user_id         UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    symbol          VARCHAR(20) NOT NULL,
    rule_type       VARCHAR(50) NOT NULL,
    threshold_value DECIMAL(18,4),       -- price or % value
    comparison_operator VARCHAR(10),     -- GT, LT, GTE, LTE (for price rules)
    is_active       BOOLEAN DEFAULT TRUE,
    is_recurring    BOOLEAN DEFAULT TRUE, -- if false, deactivates after first trigger
    dedup_window_minutes INTEGER DEFAULT 60,  -- min minutes between repeat alerts for same rule
    notes           TEXT,
    created_at      TIMESTAMPTZ DEFAULT NOW(),
    updated_at      TIMESTAMPTZ DEFAULT NOW(),
    last_triggered_at TIMESTAMPTZ
);

CREATE INDEX idx_alert_rules_user_id ON alert_rules(user_id);
CREATE INDEX idx_alert_rules_symbol ON alert_rules(symbol);
CREATE INDEX idx_alert_rules_rule_type ON alert_rules(rule_type);
CREATE INDEX idx_alert_rules_is_active ON alert_rules(is_active);

-- ============================================================
-- ALERT HISTORY TABLE
-- ============================================================
CREATE TABLE alert_history (
    id              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    rule_id         UUID REFERENCES alert_rules(id) ON DELETE SET NULL,
    user_id         UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    symbol          VARCHAR(20) NOT NULL,
    rule_type       VARCHAR(50) NOT NULL,
    triggered_value DECIMAL(18,4),   -- value that triggered the alert
    threshold_value DECIMAL(18,4),   -- what the threshold was
    message         TEXT NOT NULL,
    triggered_at    TIMESTAMPTZ DEFAULT NOW()
);

CREATE INDEX idx_alert_history_user_id ON alert_history(user_id);
CREATE INDEX idx_alert_history_symbol ON alert_history(symbol);
CREATE INDEX idx_alert_history_triggered_at ON alert_history(triggered_at DESC);

-- ============================================================
-- DELIVERY LOG TABLE
-- ============================================================
CREATE TABLE delivery_log (
    id              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    alert_history_id UUID NOT NULL REFERENCES alert_history(id) ON DELETE CASCADE,
    user_id         UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    channel         VARCHAR(20) NOT NULL,  -- EMAIL, TELEGRAM, WHATSAPP, PUSH
    status          VARCHAR(20) NOT NULL DEFAULT 'PENDING',  -- PENDING, SENT, FAILED, RETRYING
    attempt_count   INTEGER DEFAULT 0,
    last_attempt_at TIMESTAMPTZ,
    delivered_at    TIMESTAMPTZ,
    error_message   TEXT,
    provider_message_id VARCHAR(255),
    created_at      TIMESTAMPTZ DEFAULT NOW()
);

CREATE INDEX idx_delivery_log_alert_id ON delivery_log(alert_history_id);
CREATE INDEX idx_delivery_log_status ON delivery_log(status);
CREATE INDEX idx_delivery_log_user_id ON delivery_log(user_id);

-- ============================================================
-- MARKET EVENTS TABLE (circuit hits, bulk deals archived)
-- ============================================================
CREATE TABLE market_events (
    id              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    event_type      VARCHAR(50) NOT NULL,  -- CIRCUIT_UPPER, CIRCUIT_LOWER, BULK_DEAL, BLOCK_DEAL
    symbol          VARCHAR(20) NOT NULL,
    exchange        VARCHAR(10) NOT NULL DEFAULT 'NSE',
    event_data      JSONB NOT NULL,        -- flexible payload
    event_time      TIMESTAMPTZ NOT NULL,
    created_at      TIMESTAMPTZ DEFAULT NOW()
);

CREATE INDEX idx_market_events_symbol ON market_events(symbol);
CREATE INDEX idx_market_events_event_type ON market_events(event_type);
CREATE INDEX idx_market_events_event_time ON market_events(event_time DESC);

-- ============================================================
-- FO EXPIRY CALENDAR TABLE
-- ============================================================
CREATE TABLE fo_expiry_calendar (
    id              UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    expiry_date     DATE NOT NULL UNIQUE,
    expiry_type     VARCHAR(20) NOT NULL DEFAULT 'WEEKLY',  -- WEEKLY, MONTHLY
    series          VARCHAR(10),   -- e.g. "JAN", "FEB"
    description     TEXT
);

-- Insert some upcoming expiry dates (populate via scraper in production)
INSERT INTO fo_expiry_calendar (expiry_date, expiry_type, series) VALUES
('2025-01-02', 'WEEKLY', NULL),
('2025-01-09', 'WEEKLY', NULL),
('2025-01-16', 'WEEKLY', NULL),
('2025-01-23', 'MONTHLY', 'JAN'),
('2025-01-30', 'WEEKLY', NULL),
('2025-02-06', 'WEEKLY', NULL),
('2025-02-13', 'WEEKLY', NULL),
('2025-02-20', 'WEEKLY', NULL),
('2025-02-27', 'MONTHLY', 'FEB');

-- ============================================================
-- SEED DATA — sample user for testing
-- ============================================================
INSERT INTO users (id, email, name, telegram_chat_id, preferred_channels) VALUES
('00000000-0000-0000-0000-000000000001', 'test@example.com', 'Test User', '123456789', ARRAY['EMAIL', 'TELEGRAM']);

INSERT INTO alert_rules (user_id, symbol, rule_type, threshold_value) VALUES
('00000000-0000-0000-0000-000000000001', 'RELIANCE.NS', 'PRICE_ABOVE', 2800.00),
('00000000-0000-0000-0000-000000000001', 'TCS.NS', 'PERCENT_CHANGE_UP', 2.0),
('00000000-0000-0000-0000-000000000001', 'NIFTY50', 'CIRCUIT_HIT_UPPER', NULL),
('00000000-0000-0000-0000-000000000001', 'RELIANCE.NS', 'HIGH_52W', NULL);

-- ============================================================
-- UPDATED_AT TRIGGER
-- ============================================================
CREATE OR REPLACE FUNCTION update_updated_at_column()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = NOW();
    RETURN NEW;
END;
$$ language 'plpgsql';

CREATE TRIGGER update_users_updated_at BEFORE UPDATE ON users
    FOR EACH ROW EXECUTE FUNCTION update_updated_at_column();

CREATE TRIGGER update_alert_rules_updated_at BEFORE UPDATE ON alert_rules
    FOR EACH ROW EXECUTE FUNCTION update_updated_at_column();

-- ============================================================
-- VIEWS for convenience
-- ============================================================
CREATE OR REPLACE VIEW active_rules_with_users AS
SELECT
    ar.id as rule_id,
    ar.symbol,
    ar.rule_type,
    ar.threshold_value,
    ar.dedup_window_minutes,
    ar.is_recurring,
    u.id as user_id,
    u.email,
    u.telegram_chat_id,
    u.whatsapp_number,
    u.preferred_channels,
    u.max_alerts_per_hour
FROM alert_rules ar
JOIN users u ON ar.user_id = u.id
WHERE ar.is_active = TRUE AND u.is_active = TRUE;

CREATE OR REPLACE VIEW delivery_stats AS
SELECT
    channel,
    status,
    COUNT(*) as count,
    DATE_TRUNC('day', created_at) as day
FROM delivery_log
GROUP BY channel, status, DATE_TRUNC('day', created_at);