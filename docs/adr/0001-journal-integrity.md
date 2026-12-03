# ADR 0001: Journal integrity without mandatory blockchain

Status: proposed for alpha implementation.

Use per-resource SHA-256 hash chains with a versioned deterministic encoding. Include project, resource type/id, version, entry ID, operation, idempotency key, payload and previous digest. Define exact encoding and test vectors before enabling persisted hashes. PostgreSQL JSONB normalization must be handled explicitly; do not hash arbitrary client JSON bytes and later compare database serialization.

Verification must check contiguous versions, previous digest, entry digest and head consistency in one consistent database snapshot. An internal chain cannot detect a privileged rewrite of the entire chain or truncation without an independently trusted checkpoint. It does not prove external events occurred. Checkpoint export is an alpha candidate; independent anchoring and key custody are later extensions. Never claim blockchain-equivalent security.

Migration of existing rows must distinguish historical backfill from contemporaneous evidence. No automatic repair of corrupted chains. Consider storage and verification cost before adding Merkle trees or consensus.
