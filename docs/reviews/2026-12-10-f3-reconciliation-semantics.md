# F3: revoked rows retained in snapshots (analysis, 2026-12-10)

**Source:** adoption rehearsal finding F3 (`2026-12-08-adoption-rehearsal.md`). A snapshot that keeps revoked rows with a status column always reports `REVOKED_OR_DELETED_PRESENT`, even when it matches the journal.

## Cause
`Reconciliation.kt` classifies each resource in this order:
1. Untracked.
2. If the journal head `operation ∈ {REVOKED, DELETED}`: present ⇒ `REVOKED_OR_DELETED_PRESENT`, absent ⇒ no difference.
3. Missing.
4. Stale.
5. Ahead.
6. Payload mismatch.

Step 2 runs before any version or payload comparison. So the outcome depends only on whether the row is **present**, not on whether it matches.

## Classification
| Question | Answer |
|---|---|
| Does it violate the existing contract? | **No.** `reconciliation.md` says "Report … revoked/deleted-present records". Tests (`ReconciliationTest`, `DatabaseRestoreTest`), the SDK example, the smoke test and the boot-upgrade harness all rely on this behaviour. |
| Is the documentation unclear? | **Yes.** Two things were not stated: that a snapshot entry means "present", and that `REVOKED`/`DELETED` are reserved, case-sensitive names. This is fixed in `reconciliation.md` (2026-12-10). |
| Is it a design limit of the contract? | **Yes.** A snapshot cannot express "present but inactive" (tombstone or soft delete). Neither the API nor the snapshot distinguishes physical deletion, logical deletion, revocation, tombstones, history retention or active state. |

Result: documentation plus a characterization test. No code change. The difference count is not forced to zero, and the kind is not suppressed.

## Concepts
| Concept | How Everstate sees it today |
|---|---|
| Physical record existence | The resource appears in `resources` |
| Logical deletion / soft delete | Not visible. It is a present row, and its payload status is opaque |
| Revocation | Journal head operation `REVOKED` |
| Tombstone | No snapshot representation |
| Historical retention | Journal history only. Retained customer rows count as present |
| Active resource state | Implied: present means active |

## Use cases
| Domain | Retained revoked row means | Is reporting it as present right? |
|---|---|---|
| Installed security agents | Often an identity or credential row that an access check may still accept | **Yes:** stale access is the main risk |
| License / entitlement | A row may still grant use if a check ignores status | Usually yes; it depends on the check |
| Finance / payment | Reversed or cancelled records are retained for audit by law | Noisy: retention is normal. Filtering active rows, or a tombstone signal, is needed |
| B2B SaaS (tenants, seats) | Soft delete is common | Noisy. Usually filter active rows |

## Alternatives (not implemented; owner decision; a later version)
| # | Option | Compatibility | Notes |
|---|---|---|---|
| A | **Keep the current behaviour. Callers send only active rows (documented)** | Compatible | Available now. The application decides what "active" means |
| B | An optional per-resource snapshot field, e.g. `presence: ACTIVE \| RETAINED_INACTIVE`; matching retained rows produce no difference, or a separate informational kind | Additive request field, plus possibly a new kind | A new API capability, so the freeze blocks it. Clients that only know the old kinds must handle a new kind |
| C | Treat a matching version and payload as resolved | **Semantic change** | Rejected: it hides retained rows that may still grant access (security-agent case) |
| D | A per-type caller-declared "inactive" payload rule | New capability | Moves application semantics into the server. Not recommended |

Recommendation: A for Core Alpha (documentation is done). Consider B after the freeze if retained-row domains, such as finance, become target users.
