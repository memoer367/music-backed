# -*- coding: utf-8 -*-
"""Push a set of files to GitHub via the Git Data API (single commit).

Why: direct `git push` to github.com is unstable on this machine
("Recv failure: Connection was reset"), while api.github.com works fine.

Usage:
    python gh_push.py "commit message" path1 path2 ...

The GitHub token is taken from `git credential fill` (Windows credential manager).
"""
import base64
import json
import subprocess
import sys
import time
import urllib.request

REPO = "memoer367/music-backed"
BRANCH = "deploy"
API = f"https://api.github.com/repos/{REPO}"
ROOT = r"C:\Users\memo9\IdeaProjects\music-backed"


def token():
    out = subprocess.run(
        ["git", "credential", "fill"],
        input="protocol=https\nhost=github.com\n\n",
        capture_output=True, text=True, cwd=ROOT,
    ).stdout
    for line in out.splitlines():
        if line.startswith("password="):
            return line[len("password="):].strip()
    raise SystemExit("no github token in credential store")


TOKEN = token()


def call(method, url, payload=None):
    data = None
    if payload is not None:
        data = json.dumps(payload).encode("utf-8")
    last = None
    for attempt in range(1, 6):
        req = urllib.request.Request(url, data=data, method=method)
        req.add_header("Authorization", f"Bearer {TOKEN}")
        req.add_header("Accept", "application/vnd.github+json")
        if data is not None:
            req.add_header("Content-Type", "application/json")
        try:
            with urllib.request.urlopen(req, timeout=120) as resp:
                return json.loads(resp.read().decode("utf-8"))
        except urllib.error.HTTPError as e:
            body = e.read().decode("utf-8", "replace")
            raise SystemExit(f"{method} {url} -> HTTP {e.code}: {body[:400]}")
        except Exception as e:          # SSL EOF / 连接被重置，等一下重试
            last = e
            print(f"  [retry {attempt}/5] {method} {url.split('/v1/')[-1]} -> {type(e).__name__}")
            time.sleep(3 * attempt)
    raise SystemExit(f"{method} {url} 连续失败: {last}")


def main():
    if len(sys.argv) < 3:
        raise SystemExit(__doc__)
    message = sys.argv[1]
    files = sys.argv[2:]

    ref = call("GET", f"{API}/git/ref/heads/{BRANCH}")
    parent = ref["object"]["sha"]
    print("branch", BRANCH, "head", parent)

    commit = call("GET", f"{API}/git/commits/{parent}")
    base_tree = commit["tree"]["sha"]
    print("base tree", base_tree)

    entries = []
    for f in files:
        path = ROOT + "\\" + f.replace("/", "\\")
        with open(path, "rb") as fh:
            content = fh.read()
        blob = call("POST", f"{API}/git/blobs", {
            "content": base64.b64encode(content).decode("ascii"),
            "encoding": "base64",
        })
        print(f"  blob {f} = {blob['sha'][:8]} ({len(content)} B)")
        entries.append({"path": f.replace("\\", "/"), "mode": "100644",
                        "type": "blob", "sha": blob["sha"]})

    tree = call("POST", f"{API}/git/trees", {"base_tree": base_tree, "tree": entries})
    print("new tree", tree["sha"])

    new_commit = call("POST", f"{API}/git/commits", {
        "message": message, "tree": tree["sha"], "parents": [parent],
    })
    print("new commit", new_commit["sha"])

    call("PATCH", f"{API}/git/refs/heads/{BRANCH}", {"sha": new_commit["sha"], "force": True})
    print("branch updated ->", new_commit["sha"])
    print(new_commit["sha"])


if __name__ == "__main__":
    main()
