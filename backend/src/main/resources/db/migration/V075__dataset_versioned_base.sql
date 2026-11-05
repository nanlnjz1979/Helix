-- V074 admitted cutoff-frozen release views but not the newer versioned-base
-- storage mode. Versioned-base manifests read physical tables at frozen
-- _version cutoffs, so their execution mappings must never point at qv_*
-- release views and every mapped table must have a top-level cutoff.

ALTER TABLE dataset_versions
    DROP CONSTRAINT IF EXISTS dataset_versions_storage_mode_check;

ALTER TABLE dataset_versions
    ADD CONSTRAINT dataset_versions_storage_mode_check
    CHECK (storage_mode IN (
        'immutable_table', 'current_view', 'versioned_view', 'versioned_base'
    ));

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
    SELECT COALESCE(
        jsonb_typeof(value) = 'object'
        AND (SELECT count(*) FROM jsonb_object_keys(value)) > 0
        AND NOT EXISTS (
            SELECT 1
            FROM jsonb_each(value) AS item
            WHERE NOT helix_is_safe_clickhouse_identifier(item.key)
               OR jsonb_typeof(item.value) <> 'string'
               OR (item.value #>> '{}') !~ '^[0-9]+$'
        ),
        false
    );
$$;

CREATE OR REPLACE FUNCTION helix_is_valid_execution_mappings(value jsonb, executable_daily boolean)
RETURNS boolean
LANGUAGE sql
IMMUTABLE
PARALLEL SAFE
AS $$
    SELECT COALESCE(
        jsonb_typeof(value) = 'object'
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
            FROM jsonb_each(
                CASE WHEN jsonb_typeof(value->'daily') = 'object'
                     THEN value->'daily' ELSE '{}'::jsonb END
            ) AS item
            WHERE NOT helix_is_safe_clickhouse_identifier(item.key)
               OR jsonb_typeof(item.value) <> 'string'
               OR NOT helix_is_safe_clickhouse_identifier(item.value #>> '{}')
        )
        AND NOT EXISTS (
            SELECT 1
            FROM jsonb_each(
                CASE WHEN jsonb_typeof(value->'auxiliary') = 'object'
                     THEN value->'auxiliary' ELSE '{}'::jsonb END
            ) AS item
            WHERE item.key NOT IN (
                'industryClassification', 'industryConstituents', 'industryIndex',
                'marketIndexDaily', 'indexConstituents', 'financialMetrics'
            )
               OR jsonb_typeof(item.value) <> 'string'
               OR NOT helix_is_safe_clickhouse_identifier(item.value #>> '{}')
        ),
        false
    );
$$;

-- Validate every execution table in a versioned-base Manifest. This is
-- intentionally narrower than the view-mode validator: base mode cannot use a
-- generated release view and must freeze every physical source by cutoff.
-- versioned_base executionMappings 不得引用 qv_ 视图。
CREATE OR REPLACE FUNCTION helix_mappings_are_frozen(value jsonb, source_cutoffs jsonb)
RETURNS boolean
LANGUAGE sql
IMMUTABLE
PARALLEL SAFE
AS $$
    SELECT COALESCE(
        jsonb_typeof(value) = 'object'
        AND jsonb_typeof(value->'daily') = 'object'
        AND jsonb_typeof(value->'auxiliary') = 'object'
        AND NOT EXISTS (
            SELECT 1
            FROM (
                SELECT key, value
                FROM jsonb_each(
                    CASE WHEN jsonb_typeof(value->'daily') = 'object'
                         THEN value->'daily' ELSE '{}'::jsonb END
                )
                UNION ALL
                SELECT key, value
                FROM jsonb_each(
                    CASE WHEN jsonb_typeof(value->'auxiliary') = 'object'
                         THEN value->'auxiliary' ELSE '{}'::jsonb END
                )
            ) AS item
            WHERE jsonb_typeof(item.value) <> 'string'
               OR NOT helix_is_safe_clickhouse_identifier(item.value #>> '{}')
               OR left(item.value #>> '{}', 3) = 'qv_'
               OR NOT COALESCE(source_cutoffs, '{}'::jsonb) ? (item.value #>> '{}')
        ),
        false
    );
$$;

-- Daily adjusted execution must use the price source declared for that mode,
-- and adjusted modes must freeze both price and factor tables.
CREATE OR REPLACE FUNCTION helix_is_valid_adjustment_sources(
    value jsonb,
    source_cutoffs jsonb,
    execution_mappings jsonb
)
RETURNS boolean
LANGUAGE sql
IMMUTABLE
PARALLEL SAFE
AS $$
    SELECT COALESCE(
        jsonb_typeof(value) = 'object'
        AND (SELECT count(*) FROM jsonb_object_keys(value)) = 3
        AND value ?& ARRAY['none', 'qfq', 'hfq']
        AND jsonb_typeof(value->'none') = 'object'
        AND jsonb_typeof(value->'qfq') = 'object'
        AND jsonb_typeof(value->'hfq') = 'object'
        AND (SELECT count(*) FROM jsonb_object_keys(value->'none')) = 1
        AND (value->'none') ? 'price'
        AND (SELECT count(*) FROM jsonb_object_keys(value->'qfq')) = 2
        AND (value->'qfq') ?& ARRAY['price', 'factor']
        AND (SELECT count(*) FROM jsonb_object_keys(value->'hfq')) = 2
        AND (value->'hfq') ?& ARRAY['price', 'factor']
        AND NOT EXISTS (
            SELECT 1
            FROM (
                SELECT 'none'::text AS mode, key AS role, value
                FROM jsonb_each(
                    CASE WHEN jsonb_typeof(value->'none') = 'object'
                         THEN value->'none' ELSE '{}'::jsonb END
                )
                UNION ALL
                SELECT 'qfq'::text AS mode, key AS role, value
                FROM jsonb_each(
                    CASE WHEN jsonb_typeof(value->'qfq') = 'object'
                         THEN value->'qfq' ELSE '{}'::jsonb END
                )
                UNION ALL
                SELECT 'hfq'::text AS mode, key AS role, value
                FROM jsonb_each(
                    CASE WHEN jsonb_typeof(value->'hfq') = 'object'
                         THEN value->'hfq' ELSE '{}'::jsonb END
                )
            ) AS source
            WHERE source.role NOT IN ('price', 'factor')
               OR jsonb_typeof(source.value) <> 'string'
               OR NOT helix_is_safe_clickhouse_identifier(source.value #>> '{}')
               OR left(source.value #>> '{}', 3) = 'qv_'
               OR NOT COALESCE(source_cutoffs, '{}'::jsonb) ? (source.value #>> '{}')
               OR (
                   source.role = 'price'
                   AND COALESCE(execution_mappings->'daily'->source.mode, 'null'::jsonb)
                       IS DISTINCT FROM source.value
               )
        ),
        false
    );
$$;

-- A component may carry its own frozen projection. If it does, both fields are
-- required, the component must be versioned_base, its cutoffs must agree with
-- the top-level cutoff map, and all of its tables must be covered.
CREATE OR REPLACE FUNCTION helix_components_are_frozen(value jsonb, top_level_cutoffs jsonb)
RETURNS boolean
LANGUAGE sql
IMMUTABLE
PARALLEL SAFE
AS $$
    SELECT COALESCE(
        jsonb_typeof(value) = 'object'
        AND NOT EXISTS (
            SELECT 1
            FROM jsonb_each(
                CASE WHEN jsonb_typeof(value) = 'object'
                     THEN value ELSE '{}'::jsonb END
            ) AS component
            WHERE jsonb_typeof(component.value) <> 'object'
               OR (
                   (component.value ? 'storageMode' OR component.value ? 'sourceCutoffs')
                   AND (
                       NOT (component.value ? 'storageMode' AND component.value ? 'sourceCutoffs')
                       OR component.value->>'storageMode' <> 'versioned_base'
                       OR NOT COALESCE(
                           helix_is_valid_source_cutoffs(component.value->'sourceCutoffs'),
                           false
                       )
                       OR EXISTS (
                           SELECT 1
                           FROM jsonb_each(component.value->'sourceCutoffs') AS cutoff
                           WHERE top_level_cutoffs->>cutoff.key
                               IS DISTINCT FROM (cutoff.value #>> '{}')
                       )
                       OR jsonb_typeof(component.value->'tables') <> 'array'
                       OR COALESCE(
                           jsonb_array_length(
                               CASE WHEN jsonb_typeof(component.value->'tables') = 'array'
                                    THEN component.value->'tables' ELSE '[]'::jsonb END
                           ),
                           0
                       ) = 0
                       OR EXISTS (
                           SELECT 1
                           FROM jsonb_array_elements_text(
                               CASE WHEN jsonb_typeof(component.value->'tables') = 'array'
                                    THEN component.value->'tables' ELSE '[]'::jsonb END
                           ) AS table_name
                           WHERE NOT helix_is_safe_clickhouse_identifier(table_name)
                              OR NOT COALESCE(
                                  component.value->'sourceCutoffs', '{}'::jsonb
                              ) ? table_name
                              OR NOT COALESCE(top_level_cutoffs, '{}'::jsonb) ? table_name
                       )
                   )
               )
        ),
        false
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
    );
