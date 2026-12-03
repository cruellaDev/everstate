# Prototype security boundaries

Local-only, not production ready. API keys are random 256-bit tokens stored as SHA-256 hashes.
HTTP security headers and a 2 MiB declared body limit are applied; chunked API POSTs are rejected.
A trusted reverse proxy must enforce actual body size, TLS, rate limits and request timeouts before external exposure.
Database schema ownership currently allows mutation of journal history. Separate migration and runtime roles and test privileges before claiming append-only enforcement.
No cryptographic tamper evidence, encrypted payload storage, automated retention, or key rotation API yet.
Never store credentials or sensitive payloads in examples. Review dependencies and image provenance before release.
