CREATE TABLE api_keys (
    key_hash bytea PRIMARY KEY CHECK (octet_length(key_hash) = 32),
    project_id uuid NOT NULL REFERENCES projects(id),
    revoked_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now()
);
