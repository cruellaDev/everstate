CREATE TABLE projects (id uuid PRIMARY KEY);
CREATE TABLE resource_heads (
    project_id uuid NOT NULL REFERENCES projects(id),
    resource_type text NOT NULL,
    resource_id text NOT NULL,
    version bigint NOT NULL DEFAULT 0 CHECK (version >= 0),
    PRIMARY KEY (project_id, resource_type, resource_id)
);
CREATE TABLE journal_entries (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL,
    resource_type text NOT NULL,
    resource_id text NOT NULL,
    version bigint NOT NULL CHECK (version > 0),
    idempotency_key text NOT NULL,
    operation text NOT NULL,
    payload jsonb NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    FOREIGN KEY (project_id, resource_type, resource_id)
        REFERENCES resource_heads(project_id, resource_type, resource_id),
    UNIQUE (project_id, idempotency_key),
    UNIQUE (project_id, resource_type, resource_id, version)
);
