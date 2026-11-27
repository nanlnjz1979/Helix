-- V079 was intended to open dataset-bundle registration for the newly added
-- cn-sw-congestion member, but the helix_is_valid_dataset_bundle re-creation in
-- that migration kept the old cardinality (exactly 6 members) and the old 6-id
-- whitelist (which does not include cn-sw-congestion). Java's
-- DatasetBundleContract.REQUIRED_MEMBERS already lists 7 members, so a 7-member
-- bundle (e.g. cn-all-in-one 2026-11-19-b1 / -b2) was rejected by the
-- dataset_versions_clickhouse_manifest_check CHECK constraint. The resulting
-- DataIntegrityViolationException was then globally masked by the simulator
-- exception handler into a misleading HTTP 409 "ADVANCE_ALREADY_EXISTS".
--
-- This migration re-creates helix_is_valid_dataset_bundle with 7 members and
-- cn-sw-congestion added to the whitelist, bringing the DB guard back in sync
-- with the Java contract. dataset_versions_clickhouse_manifest_check references
-- this function by OID, so CREATE OR REPLACE updates its behaviour in place;
-- the constraint itself needs no rebuild. Only append migrations, never edit
-- already-applied ones.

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
        AND jsonb_array_length(value->'members') = 7
        AND jsonb_typeof(value->'marketSelection') = 'object'
        AND COALESCE(value #>> '{marketSelection,CN_A_SHARE}', '') = 'cn-stock-daily'
        AND COALESCE(value #>> '{marketSelection,CN_A_ETF}', '') = 'cn-etf-daily'
        AND COALESCE(value->>'bundleHash', '') ~ '^sha256:[0-9a-f]{64}$'
        AND (SELECT count(DISTINCT member->>'datasetId')
             FROM jsonb_array_elements(value->'members') AS member) = 7
        AND (SELECT count(*)
             FROM jsonb_array_elements(value->'members') AS member
             WHERE member->>'datasetId' = ANY(ARRAY[
                 'cn-stock-daily', 'cn-etf-daily', 'cn-stock-dimensions',
                 'cn-sw-industry', 'cn-index-daily', 'cn-stock-financials',
                 'cn-sw-congestion'
             ])) = 7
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
