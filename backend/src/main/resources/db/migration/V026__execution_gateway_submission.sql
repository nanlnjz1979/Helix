ALTER TABLE backtest_runs
    ADD COLUMN IF NOT EXISTS gateway_request_id VARCHAR(200),
    ADD COLUMN IF NOT EXISTS celery_task_id VARCHAR(200),
    ADD COLUMN IF NOT EXISTS queue_name VARCHAR(120),
    ADD COLUMN IF NOT EXISTS queued_at TIMESTAMPTZ;

CREATE UNIQUE INDEX IF NOT EXISTS uq_backtest_runs_celery_task_id
    ON backtest_runs (celery_task_id)
    WHERE celery_task_id IS NOT NULL;
