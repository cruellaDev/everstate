# Journal integrity boundaries

V3 rejects ordinary UPDATE, DELETE and TRUNCATE on journal_entries using a statement trigger.
An owner or superuser can disable or drop this guard. This is not cryptographic tamper evidence.
The optional runtime-grants.sql is a starting point for separate migration/runtime roles; it is not yet wired into Compose or tested.
The current project row lock requires UPDATE(id) privilege, which also permits actual updates to that column. Replace with a narrower locking mechanism before production.
Runtime inserts and head updates remain trusted; these grants do not prevent fabricated records or head corruption.
Next: role integration tests, transaction-scoped locking without project update privileges, canonical digest and externally anchored checkpoints.
