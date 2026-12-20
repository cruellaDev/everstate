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

If port 5432 or 8080 is already in use, see [Ports already in use](#ports-already-in-use) below.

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

## Ports already in use

`compose.yaml` publishes the journal database on `127.0.0.1:5432`, and the server listens on `8080`. If another local PostgreSQL or application holds one of them, do not stop it: move Everstate instead. The override file stays outside the repository. Any free ports work.

    printf 'services:\n  journal-db:\n    ports: !override ["127.0.0.1:55432:5432"]\n' > /tmp/everstate-ports.yaml
    docker compose -f compose.yaml -f /tmp/everstate-ports.yaml up -d --wait
    export DATABASE_URL=jdbc:postgresql://127.0.0.1:55432/everstate SERVER_PORT=18080
    (cd server && ./gradlew bootRun)

`scripts/provision-local.sh` runs inside the database container, so it needs no port change. In the terminal where you run the demo or the restore tutorial, also set:

    export BASE_URL=http://127.0.0.1:18080
