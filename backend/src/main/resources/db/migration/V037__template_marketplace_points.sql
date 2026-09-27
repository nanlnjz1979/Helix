CREATE TABLE IF NOT EXISTS template_types (
    id VARCHAR(80) PRIMARY KEY,
    code VARCHAR(80) NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    description VARCHAR(500),
    status VARCHAR(32) NOT NULL CHECK (status IN ('active', 'disabled')),
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS template_policy_versions (
    id VARCHAR(80) PRIMARY KEY,
    version_no INTEGER NOT NULL CHECK (version_no > 0),
    publish_fee_points NUMERIC(20, 4) NOT NULL CHECK (publish_fee_points >= 0),
    clone_price_min NUMERIC(20, 4) NOT NULL CHECK (clone_price_min >= 0),
    clone_price_max NUMERIC(20, 4) NOT NULL CHECK (clone_price_max >= clone_price_min),
    max_tag_count INTEGER NOT NULL CHECK (max_tag_count > 0),
    max_tag_length INTEGER NOT NULL CHECK (max_tag_length > 0),
    status VARCHAR(32) NOT NULL CHECK (status IN ('draft', 'published')),
    effective_at TIMESTAMPTZ,
    published_by VARCHAR(80) REFERENCES users(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (version_no)
);

INSERT INTO template_policy_versions
    (id, version_no, publish_fee_points, clone_price_min, clone_price_max, max_tag_count, max_tag_length, status, effective_at)
VALUES
    ('tpl_policy_default', 1, 10, 0, 1000, 8, 32, 'published', CURRENT_TIMESTAMP)
ON CONFLICT (version_no) DO NOTHING;

INSERT INTO template_types (id, code, name, description, status, sort_order)
VALUES
    ('tpl_type_trend', 'trend', '趋势跟踪', '趋势跟踪与突破类策略', 'active', 10),
    ('tpl_type_mean_reversion', 'mean_reversion', '均值回归', '均值回归类策略', 'active', 20),
    ('tpl_type_momentum', 'momentum', '动量', '动量与强弱类策略', 'active', 30),
    ('tpl_type_factor', 'factor', '多因子', '多因子选股类策略', 'active', 40),
    ('tpl_type_education', 'education', '示例教学', '示例和教学类策略', 'active', 90)
ON CONFLICT (code) DO NOTHING;

INSERT INTO permissions (code, name) VALUES
    ('TEMPLATE_WRITE', '投稿和维护本人模板'),
    ('ADMIN_TEMPLATE_REVIEW', '审核模板版本'),
    ('ADMIN_TEMPLATE_POLICY_MANAGE', '管理模板积分政策'),
    ('ADMIN_TEMPLATE_TYPE_MANAGE', '管理模板类型')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code)
VALUES
    ('STRATEGY_USER', 'TEMPLATE_WRITE'),
    ('ADMIN', 'ADMIN_TEMPLATE_REVIEW'),
    ('ADMIN', 'ADMIN_TEMPLATE_POLICY_MANAGE'),
    ('ADMIN', 'ADMIN_TEMPLATE_TYPE_MANAGE')
ON CONFLICT DO NOTHING;

UPDATE member_category_policy_versions policy
SET role_set = role_set || '["ADMIN_TEMPLATE_REVIEW", "ADMIN_TEMPLATE_POLICY_MANAGE", "ADMIN_TEMPLATE_TYPE_MANAGE"]'::jsonb
FROM member_categories category
WHERE policy.category_id = category.id
  AND category.code = 'ADMIN'
  AND NOT (policy.role_set @> '["ADMIN_TEMPLATE_REVIEW"]'::jsonb);

UPDATE member_category_policy_versions policy
SET role_set = role_set || '["TEMPLATE_WRITE"]'::jsonb
FROM member_categories category
WHERE policy.category_id = category.id
  AND category.code = 'STRATEGY_USER'
  AND NOT (policy.role_set @> '["TEMPLATE_WRITE"]'::jsonb);

ALTER TABLE template_versions
    ADD COLUMN IF NOT EXISTS type_id VARCHAR(80),
    ADD COLUMN IF NOT EXISTS tags JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN IF NOT EXISTS description TEXT,
    ADD COLUMN IF NOT EXISTS risk_notice TEXT,
    ADD COLUMN IF NOT EXISTS applicable_markets JSONB NOT NULL DEFAULT '[]'::jsonb,
    ADD COLUMN IF NOT EXISTS applicable_frequency VARCHAR(64),
    ADD COLUMN IF NOT EXISTS data_requirements TEXT,
    ADD COLUMN IF NOT EXISTS clone_price_points NUMERIC(20, 4) NOT NULL DEFAULT 0 CHECK (clone_price_points >= 0),
    ADD COLUMN IF NOT EXISTS publish_fee_points NUMERIC(20, 4) NOT NULL DEFAULT 0 CHECK (publish_fee_points >= 0),
    ADD COLUMN IF NOT EXISTS policy_version_id VARCHAR(80),
    ADD COLUMN IF NOT EXISTS qwesdk_check_status VARCHAR(32),
    ADD COLUMN IF NOT EXISTS qwesdk_report_summary JSONB NOT NULL DEFAULT '{}'::jsonb,
    ADD COLUMN IF NOT EXISTS review_status VARCHAR(32) NOT NULL DEFAULT 'draft'
        CHECK (review_status IN ('draft', 'reviewing', 'published', 'rejected', 'offline')),
    ADD COLUMN IF NOT EXISTS reviewed_by VARCHAR(80),
    ADD COLUMN IF NOT EXISTS reviewed_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS rejection_reason VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS published_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS offlined_at TIMESTAMPTZ;

ALTER TABLE template_versions
    ADD CONSTRAINT fk_template_versions_type
        FOREIGN KEY (type_id) REFERENCES template_types(id);

ALTER TABLE template_versions
    ADD CONSTRAINT fk_template_versions_policy
        FOREIGN KEY (policy_version_id) REFERENCES template_policy_versions(id);

CREATE TABLE IF NOT EXISTS template_review_submissions (
    id VARCHAR(80) PRIMARY KEY,
    template_version_id VARCHAR(80) NOT NULL REFERENCES template_versions(id),
    submitter_id VARCHAR(80) NOT NULL REFERENCES users(id),
    reviewer_id VARCHAR(80) REFERENCES users(id),
    status VARCHAR(32) NOT NULL CHECK (status IN ('reviewing', 'published', 'rejected')),
    qwesdk_report_summary JSONB NOT NULL DEFAULT '{}'::jsonb,
    decision_reason VARCHAR(1000),
    publish_fee_ledger_key VARCHAR(180),
    submitted_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    decided_at TIMESTAMPTZ,
    UNIQUE (template_version_id)
);

CREATE TABLE IF NOT EXISTS template_clone_transactions (
    id VARCHAR(80) PRIMARY KEY,
    template_version_id VARCHAR(80) NOT NULL REFERENCES template_versions(id),
    clone_user_id VARCHAR(80) NOT NULL REFERENCES users(id),
    author_user_id VARCHAR(80) NOT NULL REFERENCES users(id),
    price_points NUMERIC(20, 4) NOT NULL CHECK (price_points >= 0),
    self_clone BOOLEAN NOT NULL DEFAULT FALSE,
    derived_strategy_id VARCHAR(80) REFERENCES strategies(id),
    idempotency_key VARCHAR(180) NOT NULL,
    transfer_transaction_id VARCHAR(80),
    status VARCHAR(32) NOT NULL CHECK (status IN ('pending', 'completed', 'failed')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (idempotency_key)
);

CREATE TABLE IF NOT EXISTS points_transfer_transactions (
    id VARCHAR(80) PRIMARY KEY,
    from_account_id VARCHAR(80) NOT NULL REFERENCES points_accounts(id),
    to_account_id VARCHAR(80) NOT NULL REFERENCES points_accounts(id),
    template_version_id VARCHAR(80) NOT NULL REFERENCES template_versions(id),
    derived_strategy_id VARCHAR(80) REFERENCES strategies(id),
    amount NUMERIC(20, 4) NOT NULL CHECK (amount >= 0),
    idempotency_key VARCHAR(180) NOT NULL,
    status VARCHAR(32) NOT NULL CHECK (status IN ('pending', 'completed', 'failed')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (idempotency_key)
);

ALTER TABLE template_clone_transactions
    ADD CONSTRAINT fk_template_clone_transfer
        FOREIGN KEY (transfer_transaction_id) REFERENCES points_transfer_transactions(id);

ALTER TABLE points_ledger_entries
    DROP CONSTRAINT IF EXISTS points_ledger_entries_entry_type_check;

ALTER TABLE points_ledger_entries
    ADD CONSTRAINT points_ledger_entries_entry_type_check
        CHECK (entry_type IN (
            'GRANT', 'ADMIN_ADJUSTMENT', 'HOLD', 'SETTLE', 'RELEASE', 'REFUND',
            'EXPIRE', 'TRANSFER_OUT', 'TRANSFER_IN'
        ));

CREATE INDEX IF NOT EXISTS ix_template_types_status_order
    ON template_types(status, sort_order, code);

CREATE INDEX IF NOT EXISTS ix_template_policy_versions_status_effective
    ON template_policy_versions(status, effective_at DESC);

CREATE INDEX IF NOT EXISTS ix_template_review_submissions_status_submitted
    ON template_review_submissions(status, submitted_at DESC);

CREATE INDEX IF NOT EXISTS ix_template_clone_transactions_version_created
    ON template_clone_transactions(template_version_id, created_at DESC);

CREATE INDEX IF NOT EXISTS ix_points_transfer_transactions_version_created
    ON points_transfer_transactions(template_version_id, created_at DESC);
