CREATE TABLE IF NOT EXISTS backtest_trades (
    run_id VARCHAR(80) NOT NULL REFERENCES backtest_runs(run_id),
    trade_id VARCHAR(120) NOT NULL,
    order_id VARCHAR(120),
    executed_at TIMESTAMPTZ NOT NULL,
    symbol VARCHAR(64) NOT NULL,
    name VARCHAR(200),
    side VARCHAR(8) NOT NULL CHECK (side IN ('buy', 'sell')),
    position_effect VARCHAR(16),
    quantity NUMERIC(30, 10),
    price NUMERIC(30, 10),
    gross_amount NUMERIC(30, 10),
    commission NUMERIC(30, 10),
    tax NUMERIC(30, 10),
    slippage NUMERIC(30, 10),
    net_cash_flow NUMERIC(30, 10),
    realized_pnl NUMERIC(30, 10),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (run_id, trade_id)
);

CREATE INDEX IF NOT EXISTS ix_backtest_trades_run_cursor
    ON backtest_trades (run_id, executed_at DESC, trade_id DESC);

CREATE TABLE IF NOT EXISTS backtest_position_snapshots (
    run_id VARCHAR(80) NOT NULL REFERENCES backtest_runs(run_id),
    trade_date DATE NOT NULL,
    symbol VARCHAR(64) NOT NULL,
    name VARCHAR(200),
    quantity NUMERIC(30, 10),
    market_value NUMERIC(30, 10),
    cost_basis NUMERIC(30, 10),
    unrealized_pnl NUMERIC(30, 10),
    weight NUMERIC(30, 10),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (run_id, trade_date, symbol)
);

CREATE INDEX IF NOT EXISTS ix_backtest_positions_run_date
    ON backtest_position_snapshots (run_id, trade_date DESC, symbol);
