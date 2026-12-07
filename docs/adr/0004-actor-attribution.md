# ADR 0004: Actor attribution for journal entries (proposed)

Status: **PROPOSED — design and comparison only.** Date: 2026-12-08. Debt: TD-26 (architecture review P2-6). Owner decision 2026-12-08: no immediate schema or digest change.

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
