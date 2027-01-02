#!/usr/bin/env python3
"""Fetch a TinyASR language pack from GitHub and verify it.

Hugging Face is the publisher's model hub, but `huggingface.co` is not reachable
from this sandbox (nor is `objects.githubusercontent.com`, so release assets are
out). `api.github.com` is, and the tinyasr repository keeps the same packs in
`models/` in-tree, so the pack can be fetched through the contents API and the
result checked against a hash we recorded once.

    python3 tools/fetch_pack.py ar --out /home/user/data

Weights are deliberately **not** committed to this repository: they are 30 MB
per language, they are Apache-2.0 but not ours, and the point of this directory
is the reader and the plan, not redistributing models.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import subprocess
import sys
import urllib.request
from pathlib import Path

REPO = "dkaraush/tinyasr"

#: sha256 of the gzipped Arabic pack as published on 2027-01-01. `inspect_tzf.py`
#: prints the hash of whatever it reads, so a mismatch is visible, not silent.
KNOWN = {
    "ar": {
        "bytes": 31288207,
        "sha256": "5fe1ead077de58c3ad899b9ca8f25bf64797872ca8f8a380d41a8ed927e8cbb4",
        "params": 72465084,
        "tensors": 795,
        "pieces": 12320,
    }
}


def gh_raw(path: str) -> bytes:
    """Read one file through the GitHub contents API (works without HF)."""
    url = f"https://api.github.com/repos/{REPO}/contents/{path}"
    token = subprocess.run(
        ["gh", "auth", "token"], capture_output=True, text=True, check=False
    ).stdout.strip()
    request = urllib.request.Request(
        url,
        headers={
            "Accept": "application/vnd.github.raw",
            "User-Agent": "wird-asr-fetch",
            **({"Authorization": f"Bearer {token}"} if token else {}),
        },
    )
    with urllib.request.urlopen(request, timeout=600) as response:
        return response.read()


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("language", choices=sorted(KNOWN), help="language pack to fetch")
    ap.add_argument("--out", default=".", help="directory to write the pack into")
    ap.add_argument("--force", action="store_true")
    args = ap.parse_args()

    meta = KNOWN[args.language]
    target = Path(args.out) / f"{args.language}.tzf.gz"
    if target.exists() and not args.force:
        print(f"{target} already exists ({target.stat().st_size:,} bytes); --force to refetch")
    else:
        print(f"fetching models/{args.language}.tzf.gz from {REPO} …")
        blob = gh_raw(f"models/{args.language}.tzf.gz")
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(blob)
        print(f"wrote {target} ({len(blob):,} bytes)")

    data = target.read_bytes()
    digest = hashlib.sha256(data).hexdigest()
    checks = {
        "bytes": len(data),
        "sha256": digest,
    }
    ok = checks["bytes"] == meta["bytes"] and digest == meta["sha256"]
    print(json.dumps(checks, indent=2))
    if not ok:
        print(
            "MISMATCH: the published pack changed. Re-run inspect_tzf.py and update KNOWN "
            "with the new hash rather than trusting this file.",
            file=sys.stderr,
        )
        return 1
    print("verified: byte count and sha256 match the recorded pack")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
