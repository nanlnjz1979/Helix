ALTER TABLE backtest_results
    DROP CONSTRAINT IF EXISTS backtest_results_status_check;

ALTER TABLE backtest_results
    ADD CONSTRAINT backtest_results_status_check
    CHECK (status IN ('succeeded', 'failed', 'timed_out'));
