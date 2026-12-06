# Local quickstart

Development only. Requires Java 21, Gradle 8.14.3, Docker Compose, Python 3, OpenSSL and curl.

From repository root:

    export DATABASE_PASSWORD="$(openssl rand -hex 24)"
    docker compose up -d --wait
    (cd server && ./gradlew bootRun)

In another terminal, from repository root, export the same DATABASE_PASSWORD and run:

    bash scripts/provision-local.sh

Copy the printed key into TOKEN in your local shell without committing it. Then run:

    bash examples/installation-recovery/demo.sh

Expected differences: new registration missing, revoked registration present. No changes are applied.
The example assumes a fresh project. Keep the database bound to loopback. Do not expose this prototype publicly.
The compose volume is for local development; independent production failure domains are not established by this setup.
For the actual logical restore integration test run:

    cd server
    ./gradlew test --tests everstate.DatabaseRestoreTest

Quickstart commands have not yet been executed end-to-end.
