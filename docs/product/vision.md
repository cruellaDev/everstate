# Everstate — product vision

Your state survives.

Restore your database. Recover your business.

Everstate helps developers detect and reconcile critical application-state inconsistencies after database restoration. External systems and installed software may retain newer state than a restored database.

## Initial audience
Independent developers and small software teams operating PostgreSQL-backed applications.

## Use cases
1. Installation: detect missing registrations, stale mappings and revoked identities.
2. Execution: detect missing completion records and potential duplicate side effects.
3. License: recover activation and entitlement mappings (future).
4. Payment: reconcile payment/refund/subscription records with authoritative providers (future).
5. Custom: customer-defined policies and adapters (future).

## MVP
Independent journal, idempotent versioned records, state comparison, recovery-plan export, and a runnable rollback demo. Start with installation and execution examples. No automatic repair or replay by default.

## Validation
Problem existence and adjacent products are supported by preliminary research; direct willingness to pay is unverified. Measure actual quickstart runs, integrations and customer feedback. No production guarantees at this stage.
