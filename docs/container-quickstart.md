# Container quickstart

Local development only. Requires Docker Compose, Python 3, OpenSSL and curl.
From the repository root:

    export DATABASE_PASSWORD="$(openssl rand -hex 24)"
    export RUNTIME_PASSWORD="$(openssl rand -hex 24)"
    docker compose up -d --wait
    bash scripts/init-runtime.sh
    docker compose -f compose.yaml -f compose.app.yaml up -d --build

Wait for the server to start and Flyway migrations to finish, then run:

    bash scripts/provision-local.sh

Open http://127.0.0.1:8080 and enter the generated key. Run the installation example
with TOKEN set before comparing its sample snapshot.
Stop with docker compose -f compose.yaml -f compose.app.yaml down.
Do not add -v unless you intend to delete the journal.
This configuration binds host ports to loopback; not production-ready.
The one-shot migrate service receives owner credentials and exits before server startup. The server receives only everstate_runtime credentials and disables Flyway. Docker administrators remain trusted; this is local deployment, not a production secret-management solution. For existing volumes where V4 already ran before role creation, apply scripts/runtime-grants.sql as owner. Preserve passwords for existing volumes. Migration isolation and deployed privilege checks are pending CI.

Runtime initialization rejects existing roles with elevated attributes, membership or owned objects rather than silently changing privileges. Run as trusted local administrator. Session logging settings reduce ordinary statement logging during password rotation, but audit extensions, error logs, Docker administrators and process environments remain trusted; this is not production secret management. Existing-volume grant reconciliation remains a separate step.

For dedicated existing local databases, stop writers, run init-runtime.sh, apply supported migrations, then apply scripts/runtime-grants.sql as owner before restarting. This script removes PUBLIC and runtime grants on the listed application tables and migration history, including column grants, and removes PUBLIC schema CREATE. Do not use on a shared database without reviewing impact. It is not a general-purpose PostgreSQL privilege audit.
