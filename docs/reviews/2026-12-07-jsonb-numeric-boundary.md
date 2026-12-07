# Persisted JSONB numeric parsing boundary

## Reproduced finding

PR62's full Code Review at `188ba61702b6f7faaeb0febe8c989340409c9f4b` found P2 comment4826396156: the short ingress token1e300 passes the256-character number limit and domain validation. PostgreSQL JSONB normalizes it into a301-digit integer. The existing standalone Journal/Integrity parser accepts that representation with its1000-digit default, while history/reconciliation reused the256-character HTTP mapper and failed after a successful commit.

A real PostgreSQL/MockMvc regression reproduced append200 followed by history500/StreamConstraintsException. This is a pre-existing mismatch between ingress syntax and normalized storage syntax, not corruption of the digest algorithm. It must not be solved by rewriting history, changing digest version, rounding numbers or globally relaxing untrusted input.

## Focused correction

One internal immutable `StoredPayload` reader now handles all persisted JSONB parsing: pre-insert normalization for canonical hashing, integrity verification, history and reconciliation. It explicitly retains the writer/integrity parser's existing1000-digit number bound and exact BigDecimal behavior; other standalone defaults are retained. This does not expand the writer's accepted normalized-number range to PostgreSQL's entire numeric range. Normalization still must parse before insert and transaction commit.

The HTTP factory remains separate and unchanged: depth100, number256, string65536, duplicate-key rejection and numeric-enum rejection. Incoming DTOs still use the auto-configured HTTP mapper; the storage reader is not another ObjectMapper bean and cannot replace that auto-configuration. Removed constructor dependencies were only used to decode database text. No API/schema/canonical/digest version, SQL migration, library/lock/checksum, security policy or automatic recovery change is introduced.

Existing accepted rows require no update or re-hash. The same normalized numeric value produces the same canonical encoding; all existing golden and corruption tests remain. Input resource/concurrency/verification limits and fail-closed recovery remain in force. A normalized number beyond the existing1000-digit write boundary is not newly supported by this fix.

## Actual validation and limitations

- Old implementation: targeted real database test failed, history expected200/actual500 after accepted1e300 append.
- Patched implementation: targeted test passed for1e300,1e-300,1e999. Each verifies original entry ID/version, exact history BigDecimal, VALID integrity, independent checkpoint export/compareMATCH, compact-snapshot reconciliation/report with no differences, and identical-key original-entry retry.
- A unit regression accepts the existing1000-digit storage boundary and rejects1001 digits, rather than silently replacing the HTTP limit with an unbounded parser.
- Full pinned Temurin21 ARM64/PostgreSQL suite passed **94 tests/25 suites, zero failures/errors/skips**. Previous92 tests are retained; the new API and storage-bound regressions account for the increase. Same-session bounded source review found no actionable regression and confirmed that HTTP configuration/constructor wiring/canonical logic remain unchanged; it is not independent SecurityReview.

The extended packaged old-server/new-server fixture passed on the same PostgreSQL17 database using old Boot3 JAR `6124585c2176bc7f1e09cedcf0c0a05fb505a3e30b03cef99188375fcdea5991` and patched JAR `56b51b17b43bca6d260e9b153872005369f95caebf2d91ceec00f3f25f92f925`, with host Zulu21.0.5. Boot3 created an additional compact1e300 record and independent checkpoint before upgrading. That legacy-specific seed deliberately avoids the known-broken old history/reconciliation endpoints. The candidate read the exact old number/ID, verified its existing digest/checkpoint, returned the original entry on compact retry and produced zero-difference reconciliation/report. All database row/schema/ownership/grant/Flyway snapshots remained unchanged through these checks. The original fixture then extended its chain and matched its old checkpoint as before. This is a corrected old error path, not an assertion that old500 and new200 are identical; original wire comparisons remain unchanged. The later final committed-HEAD run is a separate required receipt, not inferred from this precommit execution.

Final same-HEAD full CI, latest all-scope/platform evidence, packaged legacy upgrade and independent SDK consumer checks remain required after this source/JAR change. Previous188ba61/25a5ff88 receipts are historical. Distinct SecurityReview, external-image HIGH/CRITICAL findings and TD07/09/10 release blocks remain separate and unresolved; debt counts are not changed by this correction.
