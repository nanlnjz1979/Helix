-- V072 introduced the v2 catalog contract but still inherited the v1 storage
-- mode and required every catalog-only Manifest to omit components.daily.
-- Stockdata now publishes deterministic ClickHouse views frozen by
-- sourceCutoffs. Rebuild the database guards so they match the Java admission
-- contract without invalidating historical v1 manifests.

ALTER TABLE dataset_versions
    DROP CONSTRAINT IF EXISTS dataset_versions_storage_mode_check;

ALTER TABLE dataset_versions
    ADD CONSTRAINT dataset_versions_storage_mode_check
    CHECK (storage_mode IN ('immutable_table', 'current_view', 'versioned_view'));

CREATE OR REPLACE FUNCTION helix_is_safe_clickhouse_identifier(value text)
RETURNS boolean
LANGUAGE sql
IMMUTABLE
PARALLEL SAFE
AS $$
    SELECT value ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$';
$$;

CREATE OR REPLACE FUNCTION helix_is_valid_source_cutoffs(value jsonb)
RETURNS boolean
LANGUAGE sql
IMMUTABLE
PARALLEL SAFE
AS $$
    SELECT jsonb_typeof(value) = 'object'
       AND (SELECT count(*) FROM jsonb_object_keys(value)) > 0
       AND NOT EXISTS (
           SELECT 1
           FROM jsonb_each(value) AS item
           WHERE NOT helix_is_safe_clickhouse_identifier(item.key)
              OR jsonb_typeof(item.value) <> 'string'
              OR (item.value #>> '{}') !~ '^[0-9]+$'
       );
$$;

CREATE OR REPLACE FUNCTION helix_is_valid_execution_mappings(value jsonb, executable_daily boolean)
RETURNS boolean
LANGUAGE sql
IMMUTABLE
PARALLEL SAFE
AS $$
    SELECT jsonb_typeof(value) = 'object'
       AND (SELECT count(*) FROM jsonb_object_keys(value)) = 2
       AND value ?& ARRAY['daily', 'auxiliary']
       AND jsonb_typeof(value->'daily') = 'object'
       AND jsonb_typeof(value->'auxiliary') = 'object'
       AND (
           (
               executable_daily
               AND (SELECT count(*) FROM jsonb_object_keys(value->'daily')) = 3
               AND (value->'daily') ?& ARRAY['none', 'qfq', 'hfq']
           )
           OR (NOT executable_daily AND value->'daily' = '{}'::jsonb)
       )
       AND NOT EXISTS (
           SELECT 1
           FROM jsonb_each(value->'daily') AS item
           WHERE NOT helix_is_safe_clickhouse_identifier(item.key)
              OR jsonb_typeof(item.value) <> 'string'
              OR NOT helix_is_safe_clickhouse_identifier(item.value #>> '{}')
       )
       AND NOT EXISTS (
           SELECT 1
           FROM jsonb_each(value->'auxiliary') AS item
           WHERE item.key NOT IN (
               'industryClassification', 'industryConstituents', 'industryIndex',
               'marketIndexDaily', 'indexConstituents'
           )
              OR jsonb_typeof(item.value) <> 'string'
              OR NOT helix_is_safe_clickhouse_identifier(item.value #>> '{}')
       );
$$;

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
                (
                    COALESCE(manifest_json->>'schemaVersion', 'v1') = 'v1'
                    AND COALESCE(manifest_json #>> '{components,daily,database}', 'default') = 'default'
                    AND jsonb_typeof(manifest_json #> '{components,daily,tables}') = 'object'
                    AND COALESCE(manifest_json #>> '{components,daily,tables,none}', '')
                        ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
                    AND COALESCE(manifest_json #>> '{components,daily,tables,qfq}', '')
                        ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
                    AND COALESCE(manifest_json #>> '{components,daily,tables,hfq}', '')
                        ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
                )
                OR (
                    manifest_json->>'schemaVersion' = 'v2'
                    AND COALESCE(manifest_json->>'storageMode', '') = storage_mode
                    AND jsonb_typeof(manifest_json #> '{structureCatalog}') = 'object'
                    AND COALESCE(manifest_json #>> '{structureCatalog,database}', '') = 'default'
                    AND jsonb_typeof(manifest_json #> '{structureCatalog,objects}') = 'array'
                    AND jsonb_array_length(manifest_json #> '{structureCatalog,objects}') > 0
                    AND COALESCE(manifest_json #>> '{structureCatalog,catalogHash}', '')
                        ~ '^sha256:[0-9a-f]{64}$'
                    AND jsonb_typeof(manifest_json #> '{capabilities,backtestDailyExecution}') = 'boolean'
                    AND jsonb_typeof(manifest_json #> '{capabilities,catalogOnly}') = 'boolean'
                    AND (
                        (
                            manifest_json #>> '{capabilities,backtestDailyExecution}' = 'true'
                            AND manifest_json #>> '{capabilities,catalogOnly}' = 'false'
                            AND COALESCE(manifest_json #>> '{components,daily,database}', 'default') = 'default'
                            AND jsonb_typeof(manifest_json #> '{components,daily,tables}') = 'object'
                            AND COALESCE(manifest_json #>> '{components,daily,tables,none}', '')
                                ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
                            AND COALESCE(manifest_json #>> '{components,daily,tables,qfq}', '')
                                ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
                            AND COALESCE(manifest_json #>> '{components,daily,tables,hfq}', '')
                                ~ '^[A-Za-z_][A-Za-z0-9_]{0,127}$'
                            AND COALESCE(manifest_json #>> '{componentsDdlHash}', '')
                                ~ '^sha256:[0-9a-f]{64}$'
                            AND (
                                storage_mode <> 'versioned_view'
                                OR (
                                    helix_is_valid_source_cutoffs(manifest_json->'sourceCutoffs')
                                    AND helix_is_valid_execution_mappings(
                                        manifest_json->'executionMappings', true)
                                )
                            )
                        )
                        OR (
                            manifest_json #>> '{capabilities,backtestDailyExecution}' = 'false'
                            AND manifest_json #>> '{capabilities,catalogOnly}' = 'true'
                            AND (
                                manifest_json #> '{components,daily}' IS NULL
                                OR manifest_json #> '{components,daily}' = '{}'::jsonb
                            )
                            AND (
                                manifest_json #> '{components,dimensions}' IS NOT NULL
                                OR manifest_json #> '{components,industry}' IS NOT NULL
                                OR manifest_json #> '{components,timeseries}' IS NOT NULL
                                OR manifest_json #> '{components,financial}' IS NOT NULL
                            )
                            AND (
                                storage_mode <> 'versioned_view'
                                OR (
                                    helix_is_valid_source_cutoffs(manifest_json->'sourceCutoffs')
                                    AND helix_is_valid_execution_mappings(
                                        manifest_json->'executionMappings', false)
                                )
                            )
                        )
                    )
                )
            )
        )
    );
