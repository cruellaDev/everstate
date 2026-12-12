"""Record the source a CI job actually verified. Usage: ci-source-evidence.py <lane> [--out FILE] [--summary] [--baseline PATH]...

The checked-out commit and tree come from git after checkout, never from the event payload. On pull_request runs
GitHub checks out a synthetic merge of the PR head into the base, so the payload's PR head and base are recorded
separately, for comparison only. --baseline records an extra checkout (e.g. a fixed compatibility ref) as a
baseline input: it is never evidence for the candidate. Prints the JSON; --out also writes it; --summary appends
it to $GITHUB_STEP_SUMMARY. Exits non-zero when a checkout cannot be identified, so missing evidence never passes.
"""
import argparse, json, os, pathlib, re, subprocess

def git(path, *args):
    return subprocess.check_output(["git", "-C", path, *args], text=True).strip()

def identify(path):
    # The path must be a checkout root; otherwise git walks up and would report the enclosing repository's commit.
    if pathlib.Path(git(path, "rev-parse", "--show-toplevel")).resolve() != pathlib.Path(path).resolve():
        raise SystemExit(f"Not a checkout root: {path}")
    commit, tree = git(path, "rev-parse", "HEAD"), git(path, "rev-parse", "HEAD^{tree}")
    if not (re.fullmatch(r"[0-9a-f]{40}", commit) and re.fullmatch(r"[0-9a-f]{40}", tree)):
        raise SystemExit(f"Cannot identify the checkout at {path}")
    # The raw commit object keeps its parent lines even in a shallow clone; read the headers as bytes because the
    # message may use any encoding.
    raw = subprocess.check_output(["git", "-C", path, "cat-file", "commit", commit])
    parents = [line.split()[1].decode() for line in raw.split(b"\n\n", 1)[0].splitlines() if line.startswith(b"parent ")]
    return {"checkout": commit, "tree": tree, "parents": parents}

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("lane")
    parser.add_argument("--out")
    parser.add_argument("--summary", action="store_true")
    parser.add_argument("--baseline", action="append", default=[])
    args = parser.parse_args()
    env = os.environ.get
    payload = json.loads(pathlib.Path(env("GITHUB_EVENT_PATH")).read_text()) if env("GITHUB_EVENT_PATH") else {}
    pr = payload.get("pull_request") or {}
    source = identify(".")
    record = {
        "lane": args.lane,
        "role": "candidate",
        "repository": env("GITHUB_REPOSITORY"),
        "event": env("GITHUB_EVENT_NAME", "local"),
        "ref": env("GITHUB_REF"),
        "eventSha": env("GITHUB_SHA"),
        "prNumber": pr.get("number"),
        "prHead": (pr.get("head") or {}).get("sha"),
        "prBase": (pr.get("base") or {}).get("sha"),
        **source,
        "checkoutMatchesEventSha": source["checkout"] == env("GITHUB_SHA") if env("GITHUB_SHA") else None,
        "prHeadIsParent": source["parents"][-1:] == [(pr.get("head") or {}).get("sha")] if pr else None,
        "workflow": env("GITHUB_WORKFLOW"),
        "workflowRef": env("GITHUB_WORKFLOW_REF"),
        "job": env("GITHUB_JOB"),
        "runId": env("GITHUB_RUN_ID"),
        "runAttempt": env("GITHUB_RUN_ATTEMPT"),
        "runner": {"os": env("RUNNER_OS"), "arch": env("RUNNER_ARCH"), "image": env("ImageOS"), "imageVersion": env("ImageVersion")},
        "baselines": [{"path": path, "role": "compatibility-baseline (not candidate evidence)", **identify(path)} for path in args.baseline],
    }
    text = json.dumps(record, indent=2) + "\n"
    print(text, end="")
    if args.out:
        out = pathlib.Path(args.out)
        out.parent.mkdir(parents=True, exist_ok=True)
        out.write_text(text)
    if args.summary and env("GITHUB_STEP_SUMMARY"):
        with open(env("GITHUB_STEP_SUMMARY"), "a") as handle:
            handle.write(f"### Verified source ({args.lane})\n```json\n{text}```\n")

if __name__ == "__main__":
    main()
