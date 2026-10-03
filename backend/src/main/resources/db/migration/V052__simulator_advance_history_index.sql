CREATE INDEX IF NOT EXISTS idx_simulator_advances_session_history
    ON simulator_day_advances (session_id, trade_date DESC, created_at DESC, id DESC);
