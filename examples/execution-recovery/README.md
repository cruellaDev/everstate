# Execution recovery

A customer database may lose a completion record after restore while an external side effect remains. Everstate records claims about execution, not proof of external effects.

Suggested full-state operations:
- STARTED: execution began; outcome unknown.
- COMPLETED: caller has authoritative evidence of completion.
- OUTCOME_UNKNOWN: external result could not be established.

Compare a complete restored snapshot with the journal. Missing or stale records require review. For COMPLETED, verify the evidence and repair local bookkeeping if appropriate; do not repeat the side effect. For STARTED or OUTCOME_UNKNOWN, query the external provider using its original idempotency key before deciding whether to retry. Never infer failure from a missing local row.

Run demo.sh with a fresh local project and TOKEN. The preview is read-only and does not execute or retry anything.
