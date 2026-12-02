# Installation recovery demo

This walkthrough models an old database snapshot; it does not perform a physical restore.
Start the server with PostgreSQL, create a project and a random 32-byte hex API key,
and store only SHA-256 of the ASCII token in api_keys. Set TOKEN to the original token.
Run demo.sh against a fresh project. The journal contains one installation registered
after backup and one revoked after backup. The old snapshot contains only the revoked
installation. Expect MISSING_FROM_SNAPSHOT and REVOKED_OR_DELETED_PRESENT.
All actions are REVIEW; no repair or external side effect is performed.
Requires curl and a running server on loopback.
