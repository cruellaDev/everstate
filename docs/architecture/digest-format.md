# Journal digest v1 prototype

SHA-256 over the following binary fields in order: domain string everstate-journal-v1, project UUID string, resource type, resource ID, signed positive 64-bit version, entry UUID string, operation, idempotency key, payload text, 32-byte previous digest. Strings are UTF-8 prefixed with their unsigned byte length encoded as a four-byte big-endian integer. Version is eight-byte big-endian. Genesis previous digest is 32 zero bytes.

Payload input is PostgreSQL JSONB text, not client JSON. Its representation is not promised stable across PostgreSQL upgrades; persisted format and cross-version compatibility need explicit testing before rollout. Recorded timestamp is not covered by this prototype. No persisted digest or verification endpoint yet. A privileged rewrite can recompute the chain; external trusted checkpoints are necessary for that threat model.
