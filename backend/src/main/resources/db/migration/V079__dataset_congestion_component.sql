-- V076 was the last migration to rewrite dataset_versions_clickhouse_manifest_check.
-- Its catalogOnly branch only accepted the dimensions/industry/timeseries/financial
-- auxiliary components, so registering the industry-congestion dataset
-- (cn-sw-congestion) was rejected by the CHECK constraint. The failure surfaced
-- as HTTP 409 "ADVANCE_ALREADY_EXISTS" because the global simulator
-- DataIntegrityViolationException handler masks every unique-constraint violation.
--
-- This migration re-creates the constraint with `congestion` added to the allowed
-- catalogOnly components. The body is otherwise identical to V076 so the two stay
-- in sync; only append new migrations, never edit already-applied ones.
-- V076 admits the dataset bundle artifact type.
--
-- A bundle freezes references to several leaf dataset versions
-- (datasetId + version + manifestHash) instead of describing ClickHouse
-- tables itself. It therefore has no components, no execution mappings and no
-- structure catalog: execution capability still comes from the leaf Manifests
-- that the bundle points at. The guard below only checks the bundle's own
-- self-consistency (identity, member set, common coverage, hash).

-- PostgreSQL 不允许在 CHECK 约束里直接写子查询，成员校验放进不可变函数。
-- 函数只读 manifest_json，与约束使用同一份定义，不会出现两套口径。
CREATE OR REPLACE FUNCTION helix_is_valid_dataset_bundle(value jsonb)
RETURNS boolean
LANGUAGE sql
IMMUTABLE
PARALLEL SAFE
AS $$
    SELECT COALESCE(
        jsonb_typeof(value) = 'object'
        AND value->>'sourceType' = 'dataset_bundle'
        AND value->>'schemaVersion' = 'dataset-bundle-v1'
        AND value->>'storageMode' = 'bundle'
        AND jsonb_typeof(value #> '{coverage}') = 'object'
        AND COALESCE(value #>> '{coverage,start}', '') <> ''
        AND COALESCE(value #>> '{coverage,end}', '') <> ''
        AND jsonb_typeof(value->'members') = 'array'
        AND jsonb_array_length(value->'members') = 6
        AND jsonb_typeof(value->'marketSelection') = 'object'
        AND COALESCE(value #>> '{marketSelection,CN_A_SHARE}', '') = 'cn-stock-daily'
        AND COALESCE(value #>> '{marketSelection,CN_A_ETF}', '') = 'cn-etf-daily'
        AND COALESCE(value->>'bundleHash', '') ~ '^sha256:[0-9a-f]{64}$'
        AND (SELECT count(DISTINCT member->>'datasetId')
             FROM jsonb_array_elements(value->'members') AS member) = 6
        AND (SELECT count(*)
             FROM jsonb_array_elements(value->'members') AS member
             WHERE member->>'datasetId' = ANY(ARRAY[
                 'cn-stock-daily', 'cn-etf-daily', 'cn-stock-dimensions',
                 'cn-sw-industry', 'cn-index-daily', 'cn-stock-financials'
             ])) = 6
        AND NOT EXISTS (
            SELECT 1
            FROM jsonb_array_elements(value->'members') AS member
            WHERE jsonb_typeof(member) <> 'object'
               OR COALESCE(member->>'datasetId', '') = ''
               OR COALESCE(member->>'version', '') = ''
               OR COALESCE(member->>'manifestHash', '') !~ '^sha256:[0-9a-f]{64}$'
               OR COALESCE(member->>'role', '') = ''
               OR jsonb_typeof(member->'coverage') <> 'object'
               OR COALESCE(member #>> '{coverage,start}', '') = ''
               OR COALESCE(member #>> '{coverage,end}', '') = ''
        ),
        false
    );
$$;

ALTER TABLE dataset_versions
    DROP CONSTRAINT IF EXISTS dataset_versions_storage_mode_check;

ALTER TABLE dataset_versions
    ADD CONSTRAINT dataset_versions_storage_mode_check
    CHECK (storage_mode IN (
        'immutable_table', 'current_view', 'versioned_view', 'versioned_base',
        'bundle'
    ));

ALTER TABLE dataset_versions
    DROP CONSTRAINT IF EXISTS dataset_versions_clickhouse_manifest_check;

ALTER TABLE dataset_versions
    ADD CONSTRAINT dataset_versions_clickhouse_manifest_check
    CHECK (
        lifecycle_status NOT IN ('registered', 'ready')
        OR (
            manifest_json IS NOT NULL
            AND (
                (
                    storage_mode = 'bundle'
                    AND COALESCE(manifest_json->>'datasetId', '') = id
                    AND COALESCE(manifest_json->>'releaseVersion', '') = version
                    AND COALESCE(manifest_json #>> '{coverage,start}', '') = coverage_start::text
                    AND COALESCE(manifest_json #>> '{coverage,end}', '') = coverage_end::text
                    AND helix_is_valid_dataset_bundle(manifest_json)
                )
                OR (
                    COALESCE(manifest_json->>'sourceType', '') = 'clickhouse'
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
                                    AND COALESCE(manifest_json->>'componentsDdlHash', '')
                                        ~ '^sha256:[0-9a-f]{64}$'
                                    AND (
                                        storage_mode NOT IN ('versioned_view', 'versioned_base')
                                        OR (
                                            COALESCE(
                                                helix_is_valid_source_cutoffs(manifest_json->'sourceCutoffs'),
                                                false
                                            )
                                            AND COALESCE(
                                                helix_is_valid_execution_mappings(
                                                    manifest_json->'executionMappings', true),
                                                false
                                            )
                                            AND (
                                                storage_mode <> 'versioned_base'
                                                OR (
                                                    COALESCE(
                                                        helix_mappings_are_frozen(
                                                            manifest_json->'executionMappings',
                                                            manifest_json->'sourceCutoffs'
                                                        ),
                                                        false
                                                    )
                                                    AND COALESCE(
                                                        helix_is_valid_adjustment_sources(
                                                            manifest_json->'adjustmentSources',
                                                            manifest_json->'sourceCutoffs',
                                                            manifest_json->'executionMappings'
                                                        ),
                                                        false
                                                    )
                                                    AND COALESCE(
                                                        helix_components_are_frozen(
                                                            manifest_json->'components',
                                                            manifest_json->'sourceCutoffs'
                                                        ),
                                                        false
                                                    )
                                                )
                                            )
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
                                        OR manifest_json #> '{components,congestion}' IS NOT NULL
                                    )
                                    AND (
                                        storage_mode NOT IN ('versioned_view', 'versioned_base')
                                        OR (
                                            COALESCE(
                                                helix_is_valid_source_cutoffs(manifest_json->'sourceCutoffs'),
                                                false
                                            )
                                            AND COALESCE(
                                                helix_is_valid_execution_mappings(
                                                    manifest_json->'executionMappings', false),
                                                false
                                            )
                                            AND (
                                                storage_mode <> 'versioned_base'
                                                OR (
                                                    COALESCE(
                                                        helix_mappings_are_frozen(
                                                            manifest_json->'executionMappings',
                                                            manifest_json->'sourceCutoffs'
                                                        ),
                                                        false
                                                    )
                                                    AND COALESCE(
                                                        helix_components_are_frozen(
                                                            manifest_json->'components',
                                                            manifest_json->'sourceCutoffs'
                                                        ),
                                                        false
                                                    )
                                                )
                                            )
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            )
        )
    );
