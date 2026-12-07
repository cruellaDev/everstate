# ADR 0004: Actor attribution for journal entries (proposed)

Status: **ACCEPTED — option B (owner 2026-12-08); implemented by V7.** Date: 2026-12-08. Debt: TD-26 (architecture review P2-6). Owner decision 2026-12-08: no immediate schema or digest change.

## Context

`journal_entries` records project, resource, version, operation, idempotency key, payload and time, but not which credential wrote the entry. Digest v1 (`JournalDigest`) binds none either. `api_keys` is keyed by `key_hash` (SHA-256 of the secret) with `project_id`, `created_at` and `revoked_at`; there is no separate non-secret key identifier. Because history is append-only, entries written before attribution exists can never be attributed retroactively. A future Authoritative State Registry (registrants, revocation authority) needs to know at least which credential caused a state transition.

## What attribution can and cannot mean

- An API key identifier says **which credential was presented**. It does not prove which person, installation or organisation acted (Identity Authenticity). Shared, leaked or rotated keys break that inference. Attestation, mTLS or proof-of-possession are separate, out-of-scope capabilities.
- Audit metadata stored beside an entry is protected only by database controls. Information bound into the digest is additionally tamper-evident (to the same unkeyed-chain extent as the rest of the record, anchored by external checkpoints).

## Options

| Option | Change | Protection | Compatibility |
|---|---|---|---|
| A. Status quo, documented | State that pre-registry history is unattributed | n/a | None |
| B. Audit column, outside digest | Add a non-secret `key_id` (new UUID column on `api_keys`) and nullable `writer_key_id` on `journal_entries` | Database controls only; can be altered by an administrator without breaking the chain | Additive migration; digest v1 unchanged; existing rows NULL ("unattributed") |
| C. Bound into digest v2 | Include `writer_key_id` in a new digest format version | Tamper-evident with the chain | Needs `digest_version` 2 support in V5 CHECK and `Integrity`, dual-format verification; existing rows stay v1 |
| D. Separate signed audit log | Per-entry attribution records signed or exported elsewhere | Depends on external retention/KMS (v0.4) | New infrastructure |

Never use `key_hash` itself as the identifier: it is a stable fingerprint of the secret and is used for authentication lookup.

## Recommendation (for owner decision)

Choose B first when a release needs attribution: smallest additive change, no digest or stored-row rewrite, honest semantics ("credential used", nullable for history). Move to C only together with the Authoritative State Registry design, when attribution becomes an authority input and must be tamper-evident; plan it as digest v2 with dual verification, not a re-hash. Until then document A explicitly in `state-trust-boundaries.md`.

Exit for TD-26: owner decision between A/B/C and, if B or C, a separately approved migration with tests for NULL legacy rows, revocation after write and tenant isolation of the identifier.

## Implementation (2026-12-08, option B)

- **V7.** `api_keys.id` is a non-secret UUID generated for existing and new keys. `journal_entries.writer_key_id` is nullable, with a composite foreign key `(writer_key_id, project_id)` → `api_keys(id, project_id)`, so a writer can only be a key of the entry's own project. A referenced key row cannot be deleted. Revocation (`revoked_at`) keeps the reference.
- **Writer source.** The writer is taken only from the authenticated request context (`HttpHardening` → `JournalApi`). Payload fields and headers are never read for it.
- **Legacy and replay.** Existing entries stay `NULL` (unknown); nothing is backfilled. An idempotent replay returns the original entry and leaves its writer unchanged, even when replayed through another key.
- **Append-only.** The V3 trigger rejects any `UPDATE` of the column. Runtime grants are unchanged (table-level `SELECT, INSERT`).
- **Digest unchanged.** Digest v1, canonical encoding and stored rows are unchanged. The writer is **not** covered by the digest or by checkpoints: a database administrator can alter it without breaking the chain.
- **Not exposed.** The writer is not returned by any API response yet (add it when the Registry needs it).
- **Meaning.** `writer_key_id` records which credential was presented. It is not proof of a person's or organisation's identity, and not proof of resource authority.
- **Verification.**
  - `JournalApiTest.writerAttributionComesFromAuthenticatedKeyOnly` and `DigestMigrationTest.writerAttributionMigrationLeavesHistoryUnknown`.
  - The boot-upgrade harness now accepts added migrations only if earlier Flyway history is an unchanged prefix, existing columns of existing rows are unchanged, legacy writers stay `NULL`, and the upgraded schema equals a fresh install of the new JAR.
