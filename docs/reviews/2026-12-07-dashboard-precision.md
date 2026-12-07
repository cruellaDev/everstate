# Dashboard numeric precision correction

## Finding and root cause

The first cumulative main-targeting Codex Code Review of PR62 at `bf05b7713ff5b19be8380fe6b46010906c7310b2` found a P2 in the existing dashboard. Parsing a snapshot into JavaScript Number values and then reserializing it rounds high-precision decimals and integers beyond2^53. Unlike the exact server comparison, the browser could therefore introduce a false payload difference or hide an actual one. This predates the Boot4 migration; it was not dismissed because prior incremental PRs passed.

The same lossy round trip affected report downloads and large version displays. The correction validates the snapshot as a JSON array but sends the original validated text as the resources value, with the resource type independently JSON-escaped. It retains the original successful server response text for download and parses a separate preview. Unsafe version values are not displayed as rounded facts: the UI directs the reader to the exact downloaded report. DOM textContent rendering, auth headers, disabled-download/error behavior, server validation and review-only recovery remain unchanged.

No lossless-JSON dependency, API/schema/digest change, security exception, parser-policy relaxation or automatic recovery is introduced. Raw text must still be valid JSON and the server retains duplicate-key, size, depth, number, Unicode and domain validation. No raw text is evaluated or inserted as HTML.

## Regression evidence

Three regressions were added without removing the two existing browser tests:

1. Actual HTTP append and browser comparison of a precise decimal, large integer and scientific notation must give zero differences.
2. Actual journal integer9007199254740992 versus snapshot9007199254740993 must report PAYLOAD_MISMATCH rather than silently matching.
3. A deliberately mocked large-version report must warn rather than display rounded versions and download byte-identical numeric JSON. This third case is browser response-fixture evidence, not a claim of creating9-quadrillion journal versions.

Against the unmodified packaged Boot4 server, the three new tests failed and both existing tests passed (23.2s): the first two showed exactly the false-difference/hidden-difference failure modes, and the third displayed9007199254740992. Local execution used Playwright1.55.1, installed Chrome158.0.8127.108, Node22.22.3/npm10.9.8 and the pinned Java21/PG17 Docker application. These host Node/npm versions are not the exact CI pins. The patched candidate must pass all five and then the cumulative same-HEAD hosted pinned-toolchain/browser, core, upgrade, SDK, health and supply lanes; previous bf05b77 results cannot be relabeled.

The rebuilt patched application passed all five browser tests in3.6s, exit0, in the same local Chrome/Node/npm environment. No assertion was weakened or deleted. Hosted exact Node22.23.5/npm10.9.9 and bundled browser results remain separate required receipts; local green is not a claim those versions ran locally.

The full branch's supply failure and missing distinct SecurityReview remain independent blockers. This resolved correctness issue does not close TD07/09/10 or alter the20-item debt baseline. See the PR thread for actual current-HEAD receipts and the final candidate manifest for the changed packaged-JAR identity.
