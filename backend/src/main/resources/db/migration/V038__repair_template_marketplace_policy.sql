-- V037 was already applied in some local databases before its default policy seed was added.
INSERT INTO template_policy_versions
    (id, version_no, publish_fee_points, clone_price_min, clone_price_max, max_tag_count, max_tag_length, status, effective_at)
VALUES
    ('tpl_policy_default', 1, 10, 0, 1000, 8, 32, 'published', CURRENT_TIMESTAMP)
ON CONFLICT (version_no) DO NOTHING;
