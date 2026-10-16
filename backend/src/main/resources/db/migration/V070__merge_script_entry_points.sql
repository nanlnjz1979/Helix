-- 脚本入口合并：单口径 qwesdk_script_v1 与双口径 qwesdk_script_v2 合并为唯一的
-- qwesdk_script。执行口径不再由入口承载，改由策略源码是否调用成对读取面板
-- （load_signal_and_raw_execution_panels）推导，所以两个旧值只剩历史含义。
--
-- 只回填可改写的表；backtest_runs.request_json 是不可变快照，不能改写——历史 RunSpec
-- 里冻结的旧入口值由解析层的别名继续兼容（BacktestRunService.normalizeStrategyEntryPoint
-- 与 m.worker.protocol.normalize_entry_point），否则历史回测将无法重试。
UPDATE strategy_versions
   SET parameter_schema = jsonb_set(parameter_schema, '{strategyEntryPoint}', '"qwesdk_script"')
 WHERE parameter_schema->>'strategyEntryPoint' IN ('qwesdk_script_v1', 'qwesdk_script_v2');

-- 模拟盘会话：入口只是存档信息（模拟盘只驱动回调式），一并归一以保持词汇一致。
UPDATE simulator_sessions
   SET entry_point = 'qwesdk_script'
 WHERE entry_point IN ('qwesdk_script_v1', 'qwesdk_script_v2');
