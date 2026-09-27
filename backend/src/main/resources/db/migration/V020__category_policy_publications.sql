CREATE TABLE IF NOT EXISTS member_category_policy_publications (
    id VARCHAR(80) PRIMARY KEY,
    category_id VARCHAR(80) NOT NULL REFERENCES member_categories(id),
    policy_version_id VARCHAR(80) NOT NULL REFERENCES member_category_policy_versions(id),
    previous_policy_version_id VARCHAR(80) REFERENCES member_category_policy_versions(id),
    actor_id VARCHAR(80) NOT NULL,
    idempotency_key VARCHAR(160) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    published_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (category_id, policy_version_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS ix_category_policy_publications_latest
    ON member_category_policy_publications(category_id, published_at DESC, id DESC);
