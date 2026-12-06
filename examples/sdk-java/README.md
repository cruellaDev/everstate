# Java SDK installation recovery

Run from the repository root:

```sh
bash scripts/test-sdk-integration.sh
```

This compiles and executes `InstallationRecovery` through the actual SDK against a packaged server, a restricted database runtime role and the repository's pinned PostgreSQL service. It backs up and restores a separate synthetic customer database, detects one missing registration and one stale revoked installation and downloads a review-only report. The journal is not restored. The script removes only its own temporary Compose project/volume.

`SdkIntegration` additionally checks real API operations and an actual append-response-loss proxy. No external installation, payment or job is executed. See [SDK quickstart](../../docs/developer/sdk-quickstart.md) for prerequisites, trust boundaries and distinctions from mock tests and database commit-ACK/failover tests.
