# Recovery Journal prototype
Java 21 and Docker required. Run ./gradlew test in this directory. The checked-in Gradle 8.14.8 wrapper verifies its distribution checksum; dependency locks and verification metadata are enforced. See ../docs/architecture/supply-chain.md for bootstrap trust and update policy.
Internal service only; no public API or production guarantees. Project-level locking serializes writes; benchmark before changing. Separate migration/runtime database roles are needed to enforce append-only privileges. Dependency pins and tests await CI verification.

The tests start PostgreSQL containers without the Testcontainers helper Ryuk. If a test JVM is killed, run `bash scripts/clean-test-containers.sh` from the repository root; it removes only containers of dead Everstate test runs. See [test container cleanup](../docs/architecture/supply-chain.md#test-container-cleanup).
