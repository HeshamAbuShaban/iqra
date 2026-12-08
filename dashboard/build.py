#!/usr/bin/env python3
"""Regenerate the progress ledger: run the gate, collect, render.

One command, no manual steps: `python3 dashboard/build.py`. It runs the gate,
writes its output to dashboard/gate.log (which collect.py reads for the gate
card), then regenerates data.json, index.html and docs/PROGRESS.md.

`--no-gate` re-renders from the existing gate.log without the ~2 minute gate
run. A failing gate still renders, so the page shows the failure instead of
keeping a stale green, and the process exits non-zero.
"""
import argparse
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent


def run_gate() -> bool:
    gate = ROOT / "engine" / ".venv-replay" / "bin" / "python"
    script = ROOT / "engine" / "replay" / "run_checks.py"
    python = str(gate) if gate.exists() else sys.executable
    result = subprocess.run(
        [python, str(script)], cwd=ROOT, capture_output=True, text=True
    )
    out = result.stdout
    if result.stderr:
        out += ("" if out.endswith("\n") else "\n") + result.stderr
    (HERE / "gate.log").write_text(out)
    sys.stdout.write(out)
    return result.returncode == 0


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--no-gate", action="store_true", help="keep the existing gate.log")
    args = ap.parse_args()

    green = run_gate() if not args.no_gate else True
    subprocess.run([sys.executable, str(HERE / "collect.py")], cwd=ROOT, check=True)
    subprocess.run([sys.executable, str(HERE / "render.py")], cwd=ROOT, check=True)
    if not green:
        print("gate FAILED - the ledger was rendered from the failing run", file=sys.stderr)
    return 0 if green else 1

if __name__ == "__main__":
    raise SystemExit(main())
