# Alpha security boundaries

Local-only, not production ready. Default host ports bind loopback; container-network peers and host administrators remain trusted. API keys are random 256-bit tokens stored as SHA-256 hashes. Local administrator scripts issue and revoke keys; in-flight authenticated requests may finish after revocation.

HTTP security headers, bounded actual request buffering, parser limits, authentication before body parsing and a provisional per-instance concurrency cap are implemented. Chunked API POSTs are rejected. The concurrency cap is not a rate limit or slow-client defense. External exposure remains blocked until TLS, rate limits, request timeouts and deployment checks are implemented and tested.

Packaged migration and runtime roles are separated; runtime journal mutation is denied. Privileged owners can bypass database guards. Hash chains and independently retained resource checkpoints provide tamper evidence within documented trust limits; see checkpoints.md.

No encrypted payload storage or automated retention. See retention-and-restore.md for the local-only retention policy and restore/key revocation procedure. Never ingest secrets or sensitive customer data in alpha. Dependency and image provenance review remains required.
