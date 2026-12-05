# Alpha retention and restore policy

Alpha is local-only and uses indefinite journal and revoked-key retention. There is no TTL, purge API, or automatic deletion. Do not ingest secrets, credentials or personal data requiring erasure. This is a development policy, not a compliance guarantee. Production retention, erasure and capacity policy require an explicit design before real customer data is accepted.

Keep journal backups and trusted checkpoints outside the customer database failure domain. Monitor disk usage; stop ingestion and investigate capacity exhaustion rather than silently deleting history. Backups must include journal, heads, projects and key metadata consistently.

## Journal database restore

1. Stop all API instances and writers before restoring. Keep the restored service isolated.
2. Restore into an isolated database using migration/admin credentials. Apply supported migrations and verify runtime privileges.
3. Compare each independently retained checkpoint and inventory. Missing, rollback, mismatch or unverified results block resuming service until investigated. A matching checkpoint does not prove that later records were retained.
4. Restoring key metadata can resurrect previously revoked keys or lose recently issued keys. Before reopening access, revoke every restored active key using the trusted administrator, issue fresh keys, distribute securely and verify old keys are rejected. If a project or revocation history is missing, reconcile against independent administrative records; do not assume restored metadata is current.
5. Review lost journal suffixes and external effects with independent evidence. Never automatically replay external operations.
6. Resume only after explicit operator approval and record the restore outcome externally.

Checkpoint comparisons during recovery are operator actions; the service does not automatically enforce an external checkpoint or detect every restore. Never restore over the only surviving journal copy. No external exposure until TLS, rate limits, request timeouts and deployment security checks are implemented and tested.
