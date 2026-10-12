-- 模拟盘资金账户：每个用户一个虚拟资金池（初始 1000 万），
-- 新建模拟会话时从池中划拨启动资金，会话停止时按当前市值结算归还。
--
-- 记账口径：
--   cash_balance = 未划拨余额（划拨时减、结算时加当前市值）
--   realized_pnl = 已结算会话的累计盈亏（结算值 − 划拨额）
--   总资产 = cash_balance + Σ(未停止会话的最新总市值)
--   总收益 = 总资产 − initial_capital
--
-- 划拨/结算都记流水（simulator_capital_ledger），便于对账与审计。

CREATE TABLE IF NOT EXISTS simulator_capital_accounts (
    user_id VARCHAR(80) PRIMARY KEY,
    initial_capital NUMERIC(20, 4) NOT NULL,
    cash_balance NUMERIC(20, 4) NOT NULL,
    realized_pnl NUMERIC(20, 4) NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS simulator_capital_ledger (
    id VARCHAR(80) PRIMARY KEY,
    user_id VARCHAR(80) NOT NULL,
    session_id VARCHAR(80),
    entry_type VARCHAR(24) NOT NULL CHECK (entry_type IN ('ALLOCATE', 'SETTLE')),
    amount NUMERIC(20, 4) NOT NULL,
    cash_balance_after NUMERIC(20, 4) NOT NULL,
    note TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_simulator_capital_ledger_user
    ON simulator_capital_ledger (user_id, created_at DESC);
