# Reconciliation prototype

Compare a complete customer snapshot for one resource type with the latest journal entries.
The first contract assumes each entry contains a full resource state, not a patch.
Report missing, stale, ahead, untracked, payload mismatch and revoked/deleted-present records.
All differences require human review. Never automatically replay external actions.
The journal is not necessarily authoritative: absent writes and unknown outcomes remain possible.
The snapshot must be consistent and complete; coordinate quiescence or a watermark before real recovery.
Prototype limit: 1000 resources per side. No silent truncation.
Current comparison uses structural JSON equality; numeric equivalence needs alignment with journal JSONB equality.
This test uses a synthetic older snapshot, not a physical database restore.
