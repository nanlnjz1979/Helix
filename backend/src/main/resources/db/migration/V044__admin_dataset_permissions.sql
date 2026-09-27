-- V043 registered the permissions in the generic role table.  Effective
-- entitlements are read from the ADMIN member-category policy, so backfill
-- the existing policy as a separate migration for databases where V043 ran.
UPDATE member_category_policy_versions policy
SET role_set = COALESCE(policy.role_set, '[]'::jsonb) || '["ADMIN_DATA_READ"]'::jsonb
FROM member_categories category
WHERE policy.category_id = category.id
  AND category.code = 'ADMIN'
  AND NOT (COALESCE(policy.role_set, '[]'::jsonb) @> '["ADMIN_DATA_READ"]'::jsonb);

UPDATE member_category_policy_versions policy
SET role_set = COALESCE(policy.role_set, '[]'::jsonb) || '["ADMIN_DATA_MANAGE"]'::jsonb
FROM member_categories category
WHERE policy.category_id = category.id
  AND category.code = 'ADMIN'
  AND NOT (COALESCE(policy.role_set, '[]'::jsonb) @> '["ADMIN_DATA_MANAGE"]'::jsonb);
