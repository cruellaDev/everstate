# Alpha release gates

Before public release, review the cumulative branch rather than treating stacked PRs as independent deployments. Require server, quickstart and browser CI on the same candidate commit. Verify restricted database credentials in the packaged environment, tenant isolation, actual restore behavior, integrity verification, and concurrent appends. Document limitations and supported database versions. No public deployment or merge without owner approval.

Integrity format must be frozen only after deterministic cross-language vectors, explicit timestamp semantics and stable payload encoding. Existing history backfill is not contemporaneous evidence. Prefer deferring a feature to shipping an unverifiable security claim.
