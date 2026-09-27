ALTER TABLE dataset_versions
    ADD COLUMN IF NOT EXISTS storage_mode VARCHAR(32);

UPDATE dataset_versions
SET storage_mode = COALESCE(NULLIF(storage_mode, ''), 'immutable_table')
WHERE storage_mode IS NULL OR storage_mode = '';

ALTER TABLE dataset_versions
    ALTER COLUMN storage_mode SET DEFAULT 'immutable_table',
    ALTER COLUMN storage_mode SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'dataset_versions_storage_mode_check'
    ) THEN
        ALTER TABLE dataset_versions ADD CONSTRAINT dataset_versions_storage_mode_check
            CHECK (storage_mode IN ('immutable_table', 'current_view'));
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS ix_dataset_versions_storage_mode
    ON dataset_versions(storage_mode, lifecycle_status, updated_at DESC);
