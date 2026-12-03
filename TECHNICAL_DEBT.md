# Technical debt and release gates

P0 blocks alpha; P1 must be resolved before affected feature or alpha release; P2 is evidence-driven; P3 is deferred. Reassess on every material change.

| ID | Priority | Status | Item | Exit criterion |
| --- | --- | --- | --- | --- |
| TD-01 | P0 | Open | Container/browser CI | Green latest cumulative head |
| TD-02 | P0 | Open | Runtime role deployment | Separate migration credentials and runtime login; verify actual deployed privileges |
| TD-03 | P0 | Open | Journal integrity | Persist and verify versioned chain; detect corruption; document trusted checkpoint limits |
| TD-04 | P0 | Open | Tenant isolation | Negative tests for every endpoint, including report and future verification |
| TD-05 | P1 | Open | Digest encoding | Stable payload representation, timestamp coverage, fixed vectors and migration policy before persistence |
| TD-06 | P1 | Open | Concurrent writes | Independent connections and same-key/version race tests |
| TD-07 | P1 | Open | Stacked PR integration | Review cumulative diff and CI; owner approval before merging |
| TD-08 | P1 | Open | API errors | Stable error contract before SDK |
| TD-09 | P1 | Open | Dependencies | Lockfiles, vulnerability review and image provenance |
| TD-10 | P0 | Open | External exposure | Actual body limits, TLS, rate limits, key lifecycle and documented retention |
| TD-11 | P1 | Open | Snapshot semantics | Consistent snapshot contract and JSON numeric equality |
| TD-12 | P2 | Deferred | Project lock throughput | Benchmark before changing lock granularity |
| TD-13 | P2 | Deferred | Helm and advanced observability | v0.2; baseline health and diagnostics in alpha |
| TD-14 | P3 | Deferred | External KMS | v0.4; no privileged tamper-resistance claim without trusted anchor |

Do not treat a green build as proof of production readiness. Do not hide failed tests. Record evidence when closing an item.
