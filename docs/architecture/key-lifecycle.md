# Local API key lifecycle

Trusted self-hosted database administrators can issue a replacement key for an existing project using `bash scripts/manage-local-key.sh issue PROJECT_UUID`. Capture the token once in a secret store; retain its SHA-256 fingerprint for revocation. Do not paste tokens into tickets, logs or shell arguments.

Rotation is deliberately staged: issue replacement, update clients, verify authenticated access, then revoke the old fingerprint with `bash scripts/manage-local-key.sh revoke PROJECT_UUID KEY_SHA256`. Both keys remain valid during the overlap. Revocation is project scoped and fails if no active matching key exists. Revoked rows are retained. A request already authenticated may finish after revocation; subsequent authentication queries reject revoked keys.

The script assumes the existing local Compose database and trusted owner access. No runtime database privileges are expanded. No public administrative endpoint, automatic expiry, distributed rate limiter or remote secret management is introduced. TLS, retention and external exposure policies remain release gates.
