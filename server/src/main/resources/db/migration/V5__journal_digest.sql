ALTER TABLE journal_entries ADD COLUMN digest_version smallint;
ALTER TABLE journal_entries ADD COLUMN previous_digest bytea;
ALTER TABLE journal_entries ADD COLUMN digest bytea;
ALTER TABLE journal_entries ADD CONSTRAINT journal_digest_shape CHECK (
    (digest_version IS NULL AND previous_digest IS NULL AND digest IS NULL)
    OR (digest_version IS NOT NULL AND digest_version = 1
        AND previous_digest IS NOT NULL AND octet_length(previous_digest) = 32
        AND digest IS NOT NULL AND octet_length(digest) = 32)
);
