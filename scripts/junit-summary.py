"""Summarize Gradle JUnit XML for CI evidence. Usage: junit-summary.py <label> <results-dir> <output-dir>

Writes sanitized copies of the XML (test stdout/stderr removed, so application logs never leave the runner; failure
messages and stack traces are kept) plus summary.json to <output-dir>, and appends a Markdown table to
$GITHUB_STEP_SUMMARY when set. Evidence only: it never decides pass/fail, the Gradle test step remains the gate.
"commit" is the checkout that was actually tested (git, after checkout; a synthetic merge on pull_request runs);
"artifactLabel" is the HEAD_SHA used in artifact names (the PR head, or the pushed commit); it is not the tested commit. The full source record is source.json (ci-source-evidence.py).
"""
import glob, json, os, pathlib, subprocess, sys
import xml.etree.ElementTree as ET

label, results, output = sys.argv[1], pathlib.Path(sys.argv[2]), pathlib.Path(sys.argv[3])
output.mkdir(parents=True, exist_ok=True)
totals = {"tests": 0, "failures": 0, "errors": 0, "skipped": 0}
failed = []
files = sorted(glob.glob(str(results / "TEST-*.xml")))
for path in files:
    tree = ET.parse(path)
    suite = tree.getroot()
    for key in totals:
        totals[key] += int(suite.get(key, 0))
    for parent in list(suite.iter()):
        for child in list(parent):
            if child.tag in ("system-out", "system-err"):
                parent.remove(child)
    for case in suite.iter("testcase"):
        if case.find("failure") is not None or case.find("error") is not None:
            failed.append(f"{case.get('classname')}.{case.get('name')}")
    tree.write(output / pathlib.Path(path).name, encoding="utf-8", xml_declaration=True)

summary = {
    "label": label,
    "commit": subprocess.check_output(["git", "rev-parse", "HEAD"], text=True).strip(),
    "tree": subprocess.check_output(["git", "rev-parse", "HEAD^{tree}"], text=True).strip(),
    "artifactLabel": os.environ.get("HEAD_SHA"),
    "workflowSha": os.environ.get("GITHUB_SHA"),
    "runner": f"{os.environ.get('RUNNER_OS', 'local')}/{os.environ.get('RUNNER_ARCH', 'unknown')}",
    "resultFiles": len(files),
    **totals,
    "passed": totals["tests"] - totals["failures"] - totals["errors"] - totals["skipped"],
    "failedTests": failed,
}
(output / "summary.json").write_text(json.dumps(summary, indent=2) + "\n")
lines = [f"### {label} test results",
         f"Tested checkout `{summary['commit']}` (tree `{summary['tree']}`, artifact label `{summary['artifactLabel']}`), runner {summary['runner']}",
         "", "| result files | tests | passed | failures | errors | skipped |", "|---|---|---|---|---|---|",
         f"| {len(files)} | {totals['tests']} | {summary['passed']} | {totals['failures']} | {totals['errors']} | {totals['skipped']} |"]
if not files:
    lines.append("\n**No JUnit XML found: the tests did not run to completion.**")
lines += [f"- failed: `{name}`" for name in failed]
text = "\n".join(lines) + "\n"
print(text)
if os.environ.get("GITHUB_STEP_SUMMARY"):
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as handle:
        handle.write(text)
