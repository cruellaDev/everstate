# Container quickstart

Local development only. Requires Docker Compose, Python 3, OpenSSL and curl.
From the repository root:

    export DATABASE_PASSWORD="$(openssl rand -hex 24)"
    docker compose -f compose.yaml -f compose.app.yaml up -d --build

Wait for the server to start and Flyway migrations to finish, then run:

    bash scripts/provision-local.sh

Open http://127.0.0.1:8080 and enter the generated key. Run the installation example
with TOKEN set before comparing its sample snapshot.
Stop with docker compose -f compose.yaml -f compose.app.yaml down.
Do not add -v unless you intend to delete the journal.
This configuration binds host ports to loopback; not production-ready.
Image build and container smoke verification pending.
