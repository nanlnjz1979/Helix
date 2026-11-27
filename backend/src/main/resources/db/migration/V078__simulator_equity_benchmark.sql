-- 模拟会话的基准（沪深300）日收益。
--
-- 为什么需要：模拟会话原先只落策略净值，页面比较「回测 vs 实盘」时只能用绝对收益。
-- 但绝对收益会把「行情不利」误读成「策略失效」——2026Q1 实盘累计 -0.17%，
-- 同期沪深300 -5.67%，策略实际跑赢 5.51%。没有基准就无法回答「策略跑赢了吗」。
--
-- 与回测侧同口径：同一张 index_daily 表、同一辅助组件 marketIndexDaily、
-- 同一 benchmark 代码映射（000300.SH -> 000300），保证两侧超额收益可比。
--
-- 允许为空：基准是诊断信息，不是推进成功的必要条件。取不到基准的推进照常成功。
ALTER TABLE simulator_equity_curve
    ADD COLUMN IF NOT EXISTS benchmark_daily_return NUMERIC(20, 10);
