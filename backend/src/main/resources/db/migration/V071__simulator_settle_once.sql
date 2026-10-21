-- 一个会话只能结算一次。
--
-- stop() 原本用的是无状态谓词的 UPDATE ... WHERE id = ? AND owner_id = ?，
-- 两个并发停止请求都能拿到更新成功，于是各自调用一次 settle，资金账户被加回两次：
-- 现金 0、净值 1200 万的会话，第二次结算会把 1200 万再加一遍。
--
-- 代码侧已改为带 fromStatus 的条件状态跃迁（只有第一个请求能成功）。
-- 这条唯一索引是最后一道防线：即便将来又出现绕过状态机的结算入口，
-- 同一会话的第二笔 SETTLE 流水也会被数据库拒绝，而不是静默把余额加错。
--
-- 用部分索引是因为 ALLOCATE 流水允许同一会话只有一笔、且 session_id 可能为空。
CREATE UNIQUE INDEX IF NOT EXISTS ux_simulator_capital_ledger_settle
    ON simulator_capital_ledger (session_id)
    WHERE entry_type = 'SETTLE' AND session_id IS NOT NULL;
