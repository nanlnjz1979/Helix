ALTER TABLE simulator_sessions
    ADD COLUMN IF NOT EXISTS parameters_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    ADD COLUMN IF NOT EXISTS data_extraction_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    ADD COLUMN IF NOT EXISTS benchmark VARCHAR(80),
    ADD COLUMN IF NOT EXISTS execution_adjustment_mode VARCHAR(20);
