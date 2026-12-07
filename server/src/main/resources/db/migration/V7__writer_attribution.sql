-- ADR 0004 option B: record which API key (credential) wrote each new entry, outside digest v1.
-- Audit metadata only: not covered by the journal digest, and not proof of a person's or organisation's identity.
ALTER TABLE api_keys ADD COLUMN id uuid NOT NULL DEFAULT gen_random_uuid();
ALTER TABLE api_keys ADD CONSTRAINT api_keys_id_key UNIQUE (id);
ALTER TABLE api_keys ADD CONSTRAINT api_keys_id_project_key UNIQUE (id, project_id);
-- Existing entries stay NULL (writer unknown). The composite key keeps a writer inside the entry's project, and
-- revoked keys are never deleted while referenced. The append-only trigger (V3) already rejects any later UPDATE.
ALTER TABLE journal_entries ADD COLUMN writer_key_id uuid;
ALTER TABLE journal_entries ADD CONSTRAINT journal_entries_writer_key FOREIGN KEY (writer_key_id, project_id)
    REFERENCES api_keys(id, project_id);
