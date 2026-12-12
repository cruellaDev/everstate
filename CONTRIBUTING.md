# Contributing

Thank you for your interest. Everstate is a development-stage v0.1 Core Alpha maintained by one person, so reviews are best-effort.

## Current scope: Core Alpha feature freeze

The feature set is frozen ([feature freeze](docs/architecture/core-alpha-feature-freeze.md)). Contributions accepted during the freeze:
- security, defect, compatibility and operational-stability fixes;
- tests, CI evidence and verification improvements;
- documentation.

New product capabilities, API operations or data-format changes are not accepted until the owner lifts or amends the freeze. Open an issue to discuss them first.

Security vulnerabilities: follow [SECURITY.md](SECURITY.md), not a public issue.

## Developer Certificate of Origin (DCO)

Every commit in a contribution must be signed off under the [Developer Certificate of Origin 1.1](https://developercertificate.org/):

```
Signed-off-by: Your Name <your.email@example.com>
```

`git commit -s` adds this line. By signing off you certify that you have the right to submit the contribution under the project's licence. The DCO applies to new contributions; earlier history is not rewritten. There is no CLA and no copyright assignment: you keep the copyright of your contribution, which is licensed under the [Apache License 2.0](LICENSE).

## AI-assisted contributions

AI-assisted contributions are welcome. The person who submits and signs off is responsible for the contribution's accuracy, for its tests and evidence, and for having the right to contribute it. Do not submit generated content that reproduces third-party code or text you are not allowed to license.

## Pull requests

- Target `integration/core-alpha`. One change per pull request.
- Each pull request runs the CI lanes (Server, JVM SDK, Quickstart, Container and Browser, Health, Supply Chain) and gets a code review. Release evidence is tied to an exact commit; the maintainer records which commit each verification covers. A green functional suite never overrides a red Supply Chain gate.
- Dependency changes go through the supply-chain process in [docs/architecture/supply-chain.md](docs/architecture/supply-chain.md) (lockfiles and verification metadata).
- Do not weaken a gate, add a security exception or a risk acceptance in a contribution; those are owner decisions under the existing policies.
- State what you verified and how. Do not claim results you did not run.
