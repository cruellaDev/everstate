# Local quickstart

Development only.

| Requirement | Supported | Notes |
|---|---|---|
| JDK running Gradle and the server | **Java 21** | The Gradle 8.14.8 wrapper cannot run on newer JDKs. On Java 25 the build stops with only `What went wrong: 25.0.2`, before any project code runs, so the build cannot pre-check this itself. Run `java -version` first, and set `JAVA_HOME` to a Java 21 JDK if it is not 21 |
| Gradle | the bundled wrapper (8.14.8) | No system Gradle is needed |
| Docker | Docker with Compose 2.24.4 or newer | |
| Tools | Python 3, OpenSSL, curl | |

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

For a tutorial that backs up and **really restores** a separate customer database, then reviews the result with Everstate, see `docs/tutorials/real-restore.md`.

These commands were executed end to end from a fresh clone on 2026-12-08 (agent rehearsal, macOS ARM64): `docs/reviews/2026-12-08-adoption-rehearsal.md`. The demo uses a modelled old snapshot; the SDK walkthrough performs a real customer-database restore.
