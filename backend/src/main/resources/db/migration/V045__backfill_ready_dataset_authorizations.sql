-- Newly managed datasets need the same default public backtest access as the
-- ready datasets covered by V012. Existing explicit authorizations win.
INSERT INTO dataset_authorizations (
    id, dataset_id, dataset_version, subject_type, subject_id, scope,
    starts_at, reason, created_by
)
SELECT 'dsa_public_' || md5(dv.id || ':' || dv.version),
       dv.id, dv.version, 'PUBLIC', '*', 'BACKTEST',
       CURRENT_TIMESTAMP,
       'V045 backfill: ready dataset has no BACKTEST authorization',
       'system'
FROM dataset_versions dv
WHERE dv.lifecycle_status = 'ready'
  AND NOT EXISTS (
      SELECT 1
      FROM dataset_authorizations da
      WHERE da.dataset_id = dv.id
        AND da.dataset_version = dv.version
        AND da.scope = 'BACKTEST'
  )
ON CONFLICT (id) DO NOTHING;
