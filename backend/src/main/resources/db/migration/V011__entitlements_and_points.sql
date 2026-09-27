CREATE TABLE IF NOT EXISTS roles (
    code VARCHAR(80) PRIMARY KEY,
    name VARCHAR(120) NOT NULL
);

CREATE TABLE IF NOT EXISTS permissions (
    code VARCHAR(100) PRIMARY KEY,
    name VARCHAR(160) NOT NULL
);

CREATE TABLE IF NOT EXISTS role_permissions (
    role_code VARCHAR(80) NOT NULL REFERENCES roles(code),
    permission_code VARCHAR(100) NOT NULL REFERENCES permissions(code),
    PRIMARY KEY (role_code, permission_code)
);

CREATE TABLE IF NOT EXISTS member_categories (
    id VARCHAR(80) PRIMARY KEY,
    code VARCHAR(80) NOT NULL UNIQUE,
    name VARCHAR(120) NOT NULL,
    status VARCHAR(32) NOT NULL CHECK (status IN ('draft', 'active', 'disabled')),
    policy_version_id VARCHAR(80),
    is_system BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS member_category_policy_versions (
    id VARCHAR(80) PRIMARY KEY,
    category_id VARCHAR(80) NOT NULL REFERENCES member_categories(id),
    version_no INTEGER NOT NULL CHECK (version_no > 0),
    role_set JSONB NOT NULL DEFAULT '[]'::jsonb,
    entitlement_definition JSONB NOT NULL DEFAULT '{}'::jsonb,
    pricing_definition JSONB NOT NULL DEFAULT '{}'::jsonb,
    effective_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (category_id, version_no)
);

ALTER TABLE member_categories
    ADD CONSTRAINT fk_member_categories_policy_version
    FOREIGN KEY (policy_version_id) REFERENCES member_category_policy_versions(id);

CREATE TABLE IF NOT EXISTS user_member_categories (
    user_id VARCHAR(80) PRIMARY KEY REFERENCES users(id),
    category_id VARCHAR(80) NOT NULL REFERENCES member_categories(id),
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    assigned_by VARCHAR(80),
    effective_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS user_entitlement_overrides (
    id VARCHAR(80) PRIMARY KEY,
    user_id VARCHAR(80) NOT NULL REFERENCES users(id),
    scope VARCHAR(100) NOT NULL,
    override_definition JSONB NOT NULL,
    reason VARCHAR(500) NOT NULL,
    starts_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ,
    created_by VARCHAR(80) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS points_accounts (
    id VARCHAR(80) PRIMARY KEY,
    user_id VARCHAR(80) NOT NULL UNIQUE REFERENCES users(id),
    currency_code VARCHAR(20) NOT NULL DEFAULT 'POINT',
    available_balance NUMERIC(20, 4) NOT NULL DEFAULT 0 CHECK (available_balance >= 0),
    held_balance NUMERIC(20, 4) NOT NULL DEFAULT 0 CHECK (held_balance >= 0),
    expired_balance NUMERIC(20, 4) NOT NULL DEFAULT 0 CHECK (expired_balance >= 0),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS points_ledger_entries (
    id VARCHAR(80) PRIMARY KEY,
    account_id VARCHAR(80) NOT NULL REFERENCES points_accounts(id),
    entry_type VARCHAR(32) NOT NULL CHECK (entry_type IN ('GRANT', 'ADMIN_ADJUSTMENT', 'HOLD', 'SETTLE', 'RELEASE', 'REFUND', 'EXPIRE')),
    amount NUMERIC(20, 4) NOT NULL,
    balance_after NUMERIC(20, 4),
    source_type VARCHAR(80) NOT NULL,
    source_id VARCHAR(120),
    idempotency_key VARCHAR(160) NOT NULL,
    expires_at TIMESTAMPTZ,
    created_by VARCHAR(80),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (account_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS ix_user_member_categories_active
    ON user_member_categories(user_id, effective_at, expires_at);
CREATE INDEX IF NOT EXISTS ix_points_ledger_account_created
    ON points_ledger_entries(account_id, created_at DESC);
