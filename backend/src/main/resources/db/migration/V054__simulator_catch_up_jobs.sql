CREATE TABLE simulator_catch_up_jobs (
    id VARCHAR(80) PRIMARY KEY,
    owner_id VARCHAR(80) NOT NULL,
    session_id VARCHAR(80) NOT NULL REFERENCES simulator_sessions(id),
    status VARCHAR(16) NOT NULL CHECK (status IN ('QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED')),
    planned_dates_json JSONB NOT NULL,
    requested_days INTEGER NOT NULL CHECK (requested_days >= 0),
    completed_days INTEGER NOT NULL DEFAULT 0 CHECK (completed_days >= 0 AND completed_days <= requested_days),
    current_trade_date DATE,
    current_advance_id VARCHAR(80) REFERENCES simulator_day_advances(id),
    stop_reason VARCHAR(120),
    claim_token VARCHAR(80),
    claim_until TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX uq_simulator_catch_up_active_session
    ON simulator_catch_up_jobs (session_id)
    WHERE status IN ('QUEUED', 'RUNNING');

CREATE INDEX idx_simulator_catch_up_claims
    ON simulator_catch_up_jobs (status, claim_until, updated_at)
    WHERE status IN ('QUEUED', 'RUNNING');

CREATE UNIQUE INDEX uq_simulator_day_advances_in_flight_session
    ON simulator_day_advances (session_id)
    WHERE status IN ('QUEUED', 'RUNNING');
