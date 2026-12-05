# Journal API (prototype)

POST /v1/journal: AppendRequest JSON; returns entry id and version.
GET /v1/journal/{type}/{id}?afterVersion=0&limit=100: ascending version history.
Authorization: Bearer <64 lowercase hex characters representing 32 random bytes>.
Project scope is derived from the key, never from caller-supplied project identifiers.
Keys are SHA-256 hashed at rest; revocation blocks subsequent authentication checks.
Provision projects and keys out of band for now. No public provisioning endpoint.
Use TLS outside loopback. No production exposure until request-body limits, rate limits,
secret handling, key lifecycle and runtime DB privileges are hardened.
Payload limit is checked after parsing; this is not a transport-level limit.
HTTP errors use application/problem+json with stable machine-readable codes; see api-errors.md for statuses, conflict distinctions, retry safety and proxy/container boundaries. HTTP 409 includes version/idempotency conflicts and journal integrity/verification gates; 401 remains indistinguishable for missing/invalid/revoked keys.
An append records a claim, not proof of external execution.
