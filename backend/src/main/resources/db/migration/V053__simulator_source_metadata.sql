ALTER TABLE simulator_sessions
    ADD COLUMN source_strategy_name TEXT,
    ADD COLUMN source_date_range_start DATE,
    ADD COLUMN source_date_range_end DATE;

UPDATE simulator_sessions sim
SET source_strategy_name = NULLIF(bt.request_json ->> 'strategyName', ''),
    source_date_range_start = NULLIF(bt.request_json #>> '{dateRange,start}', '')::date,
    source_date_range_end = NULLIF(bt.request_json #>> '{dateRange,end}', '')::date
FROM backtest_runs bt
WHERE bt.run_id = sim.source_backtest_run_id;
