# Kotlin SDK execution recovery

Run from the repository root:

```sh
bash scripts/test-sdk-integration.sh
```

The script compiles and executes `ExecutionRecoveryKt` against the actual server through the Java-compatible SDK. The example records synthetic started/completed/unknown execution claims, compares a deliberately constructed restored-state snapshot and requires review for stale or missing outcomes. It does not execute or retry an external job. Its snapshot is a fixture; the separate Java installation example performs the actual customer-database logical restore.

The SDK itself has no Kotlin runtime requirement. Kotlin compilation and standard library dependencies belong only to the example configuration and are locked and checksum-verified. See [SDK quickstart](../../docs/developer/sdk-quickstart.md) and [integration patterns](../../docs/architecture/integration-patterns.md).
