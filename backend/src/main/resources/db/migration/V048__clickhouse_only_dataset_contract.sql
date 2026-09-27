-- Existing incomplete catalog rows remain readable, but cannot be used for new runs.
UPDATE dataset_versions
SET lifecycle_status = 'blocked',
    updated_at = CURRENT_TIMESTAMP
WHERE lifecycle_status IN ('registered', 'ready')
  AND (
      manifest_json IS NULL
      OR COALESCE(manifest_json->>'sourceType', '') <> 'clickhouse'
      OR jsonb_typeof(manifest_json #> '{coverage}') <> 'object'
      OR COALESCE(manifest_json #>> '{coverage,start}', '') = ''
      OR COALESCE(manifest_json #>> '{coverage,end}', '') = ''
      OR coverage_start IS NULL
      OR coverage_end IS NULL
      OR COALESCE(manifest_json #>> '{coverage,start}', '') <> coverage_start::text
      OR COALESCE(manifest_json #>> '{coverage,end}', '') <> coverage_end::text
      OR COALESCE(manifest_json #>> '{components,daily,database}', 'default') <> 'default'
      OR jsonb_typeof(manifest_json #> '{components,daily,tables}') <> 'object'
      OR COALESCE(manifest_json #>> '{components,daily,tables,none}', '') !~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
      OR COALESCE(manifest_json #>> '{components,daily,tables,qfq}', '') !~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
      OR COALESCE(manifest_json #>> '{components,daily,tables,hfq}', '') !~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
  );

-- Keep the database as a last-line readiness guard; historical blocked rows are intentionally exempt.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'dataset_versions_clickhouse_manifest_check'
    ) THEN
        ALTER TABLE dataset_versions ADD CONSTRAINT dataset_versions_clickhouse_manifest_check
            CHECK (
                lifecycle_status NOT IN ('registered', 'ready')
                OR (
                    manifest_json IS NOT NULL
                    AND COALESCE(manifest_json->>'sourceType', '') = 'clickhouse'
                    AND jsonb_typeof(manifest_json #> '{coverage}') = 'object'
                    AND COALESCE(manifest_json #>> '{coverage,start}', '') <> ''
                    AND COALESCE(manifest_json #>> '{coverage,end}', '') <> ''
                    AND coverage_start IS NOT NULL
                    AND coverage_end IS NOT NULL
                    AND COALESCE(manifest_json #>> '{coverage,start}', '') = coverage_start::text
                    AND COALESCE(manifest_json #>> '{coverage,end}', '') = coverage_end::text
                    AND COALESCE(manifest_json #>> '{components,daily,database}', 'default') = 'default'
                    AND jsonb_typeof(manifest_json #> '{components,daily,tables}') = 'object'
                    AND COALESCE(manifest_json #>> '{components,daily,tables,none}', '') ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
                    AND COALESCE(manifest_json #>> '{components,daily,tables,qfq}', '') ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
                    AND COALESCE(manifest_json #>> '{components,daily,tables,hfq}', '') ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
                )
            );
    END IF;
END $$;

CREATE INDEX IF NOT EXISTS ix_dataset_versions_clickhouse_ready
    ON dataset_versions(lifecycle_status, quality_status, updated_at DESC)
    WHERE lifecycle_status = 'ready' AND manifest_json->>'sourceType' = 'clickhouse';
