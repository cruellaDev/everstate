# State continuity and authority boundaries

Application State Continuity describes Everstate's product philosophy, not a standardized product category or a completed security guarantee. Preserve. Verify. Recover. applies both during normal operation and across incidents. Application State Recovery is the initial use case; Post-Restore Reconciliation is the initial capability. A future Authoritative State Registry needs additional trust decisions.

## Five separate questions

| Concept | Question | Current Alpha boundary |
| --- | --- | --- |
| Record Integrity | Has recorded state/history been changed or damaged? | Digest-chain checks and checkpoint comparison detect supported inconsistencies under the documented writer/anchor assumptions; they are not proof against every privileged rewrite |
| State Authority | Which record/source may be trusted as canonical for this resource and fact? | Project-scoped journal evidence and caller policies do not constitute a general authority/transition system; authority assignment is future work |
| Identity Authenticity | Is this the genuine agent, program or device? | An API key authorizes project access; it does not authenticate a physical installation, prove key possession by a specific agent, or attest its software |
| State Completeness | Were all required state changes recorded? | Snapshot context is caller-declared, watermarks are opaque references and delivery can have gaps; current checks do not prove complete capture or historical alignment |
| State Continuity | Does important state retain its trust across failures/restores? | Independent submitted evidence supports recovery decisions; continuity depends on authority, identity, completeness, retention, failure isolation and operational controls, not just a hash chain |

Passing one check does not answer the other four. A valid chain containing a false claim remains a valid chain containing a false claim. A suffix not captured by Everstate cannot be reconstructed merely from hashes. A privileged rewrite of a whole chain may need a previously trusted, independently retained checkpoint to detect; exporting a checkpoint is not proof it was independently stored or trusted beforehand.

An append and its head update are atomic inside Everstate, not across the customer's database, an outbox, a provider and Everstate. A customer restore can erase undelivered outbox records as well. Record presence does not prove payment/execution success; absence does not authorize replay. See [integration patterns](../architecture/integration-patterns.md) and [system design invariants](../architecture/system-design.md).

## Future Authoritative State Registry

Potential design areas, **not implemented features**, include:

- Trusted registration principals and policies specifying who may register or revoke a resource.
- Resource registration/revocation status and allowed state transitions, including disputed/unknown states.
- Public-key and certificate fingerprint associations, rotation, replacement and revocation history.
- Canonical state lookup and comparison of observed state against an explicitly selected authority.
- External identity-system integration and attestation where its threat model justifies it.

The existing API-key lifecycle/fingerprints control project API access; they are not an agent public-key/certificate registry. Current journal resource IDs are not independently verified agent identities. Current history/projection queries are not a general authoritative-state service. Journal and Integrity provide building blocks, not an implicit authority promotion.

Before such an extension is designed, specify who establishes authority, how identity is bootstrapped, how keys and certificates are bound to resources, how revocation/conflicts/compromise are handled, and how evidence survives rollback or loss. External sources may remain authoritative for particular facts, such as a payment provider's outcome. Neither every journal entry nor the future registry must be authoritative for all external facts.

mTLS, Proof of Possession, attestation and trusted registration policies require separate threat models. Transport authentication, possession of a key, software/device evidence and permission to declare canonical state are not interchangeable. No such mechanism is implemented or mandated by this document.

## Scope and approval boundary

This is product-direction documentation only. It sets no version or delivery date for registry capabilities, changes no Journal API/schema, and introduces no authentication server, blockchain, Kafka, CDC, KMS or other infrastructure. The modular monolith, v0.1 scope, SDK/health development, Two-Track strategy, supply-chain policy and release gates remain unchanged. Existing later-version roadmap items are neither accelerated nor newly required. Main merge, public release/license decisions, security risk acceptance and core architecture changes retain their approval requirements.
