CREATE TABLE IF NOT EXISTS helix_schema_metadata (
    key VARCHAR(100) PRIMARY KEY,
    value VARCHAR(500) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO helix_schema_metadata (key, value)
VALUES ('baseline', 'r0')
ON CONFLICT (key) DO NOTHING;
