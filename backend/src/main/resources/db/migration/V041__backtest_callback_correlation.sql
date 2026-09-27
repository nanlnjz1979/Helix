ALTER TABLE backtest_events
    ADD COLUMN IF NOT EXISTS celery_task_id VARCHAR(200);

ALTER TABLE backtest_results
    ADD COLUMN IF NOT EXISTS celery_task_id VARCHAR(200);

CREATE INDEX IF NOT EXISTS ix_backtest_events_run_task
    ON backtest_events (run_id, celery_task_id);
