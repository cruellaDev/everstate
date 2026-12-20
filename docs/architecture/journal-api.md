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

## Resource identifiers in paths (TD-23, 2026-12-20)

`resourceType` and `resourceId` are opaque strings defined by your application: 1–256 UTF-16 code units, valid Unicode, no NUL, not blank. They are stored and compared exactly. There is no trimming, no case folding and no Unicode normalisation, so NFC and NFD forms are different resources. Every identifier that append accepts can be addressed by every per-resource endpoint (`/{type}/{id}`, `/integrity`, `/checkpoint`, `/checkpoint/compare|verify|advance|segment`). Reconcile and the report carry identifiers in the JSON body.

**Encoding:** percent-encode each of the two path segments as UTF-8. Encode at least `/`, `\`, `;`, `?`, `#`, `%`, space, controls and non-ASCII; encoding `.` is recommended. The server decodes each segment exactly once, so `%252F` is the three characters `%2F`.

**Behaviour, since 2026-12-20:**
- `%2F` and `%5C` are part of the identifier. Before this change they were a Tomcat HTML 400.
- A raw `;` anywhere under `/v1` is `400 INVALID_REQUEST`. Before this change it was stripped as a path parameter, so `a;b` silently addressed resource `a`. Send it as `%3B`.
- An encoded separator in the `v1` or `journal` segment (`/v1%2Fjournal/...`) is `404 NOT_FOUND`, answered before authentication. In a later fixed segment (`.../integrity%2Fx`, `/v1/journal/reconcile%2Freport`) it matches no route: `401` without valid credentials, `404 NOT_FOUND` with them.
- Malformed or non-UTF-8 percent encoding is 400.
- Raw `\` is 400. A raw `/` inside an identifier is a path separator, so it addresses a different route.

**Proxies:** verified with direct Tomcat access and with the repository's NGINX configuration (`deploy/nginx.conf`; `proxy_pass` without a URI forwards the request path unchanged). Other proxies, load balancers or CDNs may decode, normalise or reject encoded separators or dot segments. They are not verified; check them before relying on such identifiers.
