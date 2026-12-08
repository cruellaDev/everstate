# Local quickstart

Development only. Requires Java 21 (set `JAVA_HOME` to a Java 21 JDK: with a newer default JDK the Gradle 8.14.8 wrapper fails with only the Java version as its message), Docker Compose, Python 3, OpenSSL and curl. The bundled Gradle wrapper is used; no system Gradle is needed.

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

These commands were executed end to end from a fresh clone on 2026-12-08 (agent rehearsal, macOS ARM64): `docs/reviews/2026-12-08-adoption-rehearsal.md`. The demo uses a modelled old snapshot; the SDK walkthrough performs a real customer-database restore.
