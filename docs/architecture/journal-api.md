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
HTTP 409 means version or idempotency conflict; 401 means missing/invalid/revoked key.
An append records a claim, not proof of external execution.
