# Recovery Journal prototype
Java 21, Gradle 8.14.3, Docker required. Run gradle test in this directory.
Internal service only; no public API or production guarantees. Project-level locking serializes writes; benchmark before changing. Separate migration/runtime database roles are needed to enforce append-only privileges. Dependency pins and tests await CI verification.
