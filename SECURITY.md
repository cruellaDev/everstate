# Security policy

## Project status

Everstate is a development-stage **v0.1 Core Alpha**. It is **not production ready**, and no release, binary or container image has been published. No Security-focused Review (Tier 2) and no Independent Security and Architecture Assessment (Tier 3) has been performed. See [release gates](docs/architecture/alpha-release-gates.md) and [known limits](docs/architecture/core-alpha-feature-freeze.md).

## Supported versions

There is no released version. Only the current development branch receives fixes.

## Reporting a vulnerability

Report vulnerabilities privately through **GitHub Private Vulnerability Reporting** ("Report a vulnerability" on this repository's Security tab). Do not put vulnerability details in public issues, pull requests or discussions.

Private Vulnerability Reporting was enabled on 2026-12-13, right after the repository became public, and confirmed through the GitHub API and the owner's view. A check from a signed-in non-owner account is still pending. If the option is not shown to you, open a public issue that asks for a private contact channel, **without any vulnerability details**.

Include, where you can:
- the affected commit or file, and the configuration (for example with or without the optional TLS proxy);
- steps to reproduce and the observed impact;
- whether the issue is already public.

## What to expect

This is a single-maintainer project. Reports are handled on a best-effort basis; there is no response-time commitment and no bug bounty. Confirmed issues are fixed under the project's existing severity rules (Critical and High findings block a release until fixed or shown not affected with evidence). For vulnerabilities reported to the project privately, details are published only after a fix and re-verification, or by agreement with the reporter.

Some internal security findings are included in this repository by the maintainer's decision, for example SEC-002 and SEC-003..008 (`docs/reviews/2026-12-08-security-review.md`, `docs/reviews/2026-12-08-sec-002-reproduction.md`) and the pgjdbc advisory material in `docs/security/`. Including them does not mean they are resolved; their status is stated there and in `TECHNICAL_DEBT.md`.

## Scope

- In scope: the server, the JVM SDK, the database migrations and scripts, the optional NGINX TLS proxy configuration, and the build and supply-chain controls in this repository.
- Already public: known findings in third-party images and tools are listed by the Supply Chain CI and in `docs/security/`. Reports about them are welcome when they add new information, for example a fixed upstream version.
- Documented limits (for example the per-instance admission limits and the unkeyed digest chain) are design limits, described in `docs/architecture/core-alpha-feature-freeze.md` §5–§6.
