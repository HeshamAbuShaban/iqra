#!/usr/bin/env python3
"""Regenerate the progress ledger: collect data, then render HTML + Markdown.

Run after any commit/gate/session update. No runtime dependencies. Does not
run the gate; call engine/replay/run_checks.py separately to refresh
dashboard/gate.log, then run this.
"""
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent

def main() -> int:
    subprocess.run([sys.executable, str(HERE / "collect.py")], cwd=ROOT, check=True)
    subprocess.run([sys.executable, str(HERE / "render.py")], cwd=ROOT, check=True)
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
