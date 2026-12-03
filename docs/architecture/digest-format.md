# Journal digest v1 candidate

SHA-256 over length-prefixed UTF-8 domain everstate-journal-v1, project UUID, resource type, resource ID, eight-byte positive version, entry UUID, operation, idempotency key, eight-byte signed epoch seconds, four-byte microsecond fraction, four-byte canonical payload length and canonical payload bytes, then 32-byte previous digest. All integers big-endian. Genesis previous digest is zero. Timestamp must be the exact persisted microsecond value. See canonical-payload.md.

This supersedes the unpersisted text-based prototype. No persisted digest exists yet. PostgreSQL 17 round-trip test added; cross-version and independent digest vectors remain pending. Exact decimal parsing required at API ingress and verification. Privileged full rewrite or truncation requires an independent trusted checkpoint to detect.
