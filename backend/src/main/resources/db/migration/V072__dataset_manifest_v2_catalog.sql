-- V056 enforced one shape for every ClickHouse dataset: a daily component with
-- none/qfq/hfq tables. V2 keeps that shape for executable daily datasets while
-- allowing versioned catalog-only datasets for dimensions, industry, index and
-- financial data. Every V2 manifest carries a complete structureCatalog whose
-- per-object and aggregate hashes are verified by AdminDatasetService.
ALTER TABLE dataset_versions
    DROP CONSTRAINT IF EXISTS dataset_versions_clickhouse_manifest_check;

ALTER TABLE dataset_versions
    ADD CONSTRAINT dataset_versions_clickhouse_manifest_check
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
            AND (
                COALESCE(manifest_json->>'schemaVersion', 'v1') = 'v1'
                AND COALESCE(manifest_json #>> '{components,daily,database}', 'default') = 'default'
                AND jsonb_typeof(manifest_json #> '{components,daily,tables}') = 'object'
                AND COALESCE(manifest_json #>> '{components,daily,tables,none}', '') ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
                AND COALESCE(manifest_json #>> '{components,daily,tables,qfq}', '') ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
                AND COALESCE(manifest_json #>> '{components,daily,tables,hfq}', '') ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
                OR (
                    manifest_json->>'schemaVersion' = 'v2'
                    AND jsonb_typeof(manifest_json #> '{structureCatalog}') = 'object'
                    AND COALESCE(manifest_json #>> '{structureCatalog,database}', '') = 'default'
                    AND jsonb_typeof(manifest_json #> '{structureCatalog,objects}') = 'array'
                    AND jsonb_array_length(manifest_json #> '{structureCatalog,objects}') > 0
                    AND COALESCE(manifest_json #>> '{structureCatalog,catalogHash}', '') ~ '^sha256:[0-9a-f]{64}$'
                    AND jsonb_typeof(manifest_json #> '{capabilities,backtestDailyExecution}') = 'boolean'
                    AND jsonb_typeof(manifest_json #> '{capabilities,catalogOnly}') = 'boolean'
                    AND (
                        (
                            manifest_json #>> '{capabilities,backtestDailyExecution}' = 'true'
                            AND manifest_json #>> '{capabilities,catalogOnly}' = 'false'
                            AND COALESCE(manifest_json #>> '{components,daily,database}', 'default') = 'default'
                            AND jsonb_typeof(manifest_json #> '{components,daily,tables}') = 'object'
                            AND COALESCE(manifest_json #>> '{components,daily,tables,none}', '') ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
                            AND COALESCE(manifest_json #>> '{components,daily,tables,qfq}', '') ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
                            AND COALESCE(manifest_json #>> '{components,daily,tables,hfq}', '') ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
                            AND COALESCE(manifest_json #>> '{componentsDdlHash}', '') ~ '^sha256:[0-9a-f]{64}$'
                        )
                        OR (
                            manifest_json #>> '{capabilities,backtestDailyExecution}' = 'false'
                            AND manifest_json #>> '{capabilities,catalogOnly}' = 'true'
                            AND manifest_json #> '{components,daily}' IS NULL
                            AND (
                                manifest_json #> '{components,dimensions}' IS NOT NULL
                                OR manifest_json #> '{components,industry}' IS NOT NULL
                                OR manifest_json #> '{components,timeseries}' IS NOT NULL
                                OR manifest_json #> '{components,financial}' IS NOT NULL
                            )
                        )
                    )
                )
            )
        )
    );
