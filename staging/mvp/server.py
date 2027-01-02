#!/usr/bin/env python3
"""The MVP, running on real data, with no recogniser in the loop.

Two projects, one page, one standard-library server:

* **وِرد** — a real adhkar session over the MIT morning corpus (34 adhkar). You
  paste (or dictate) what was said; the engine decides where that is, which
  dhikr it completed, and how many passes are left. It also *refuses* when the
  evidence is not there, which is the whole point.
* **متن** — a real hadith matn check over An-Nawawi's forty (42 records, Unlicense).
  You paste what you memorised; it says which matn it is, how much of it came
  back, and which words did not.

    python3 server.py --port 8100
"""

from __future__ import annotations

import argparse
import json
import sys
import urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))

import matn_bridge  # noqa: E402
import wird_bridge  # noqa: E402


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, default=8100)
    ap.add_argument("--host", default="0.0.0.0")
    args = ap.parse_args()

    print("loading adhkar corpus …", flush=True)
    adhkar = wird_bridge.Session()
    print(f"  {adhkar.total} adhkar", flush=True)
    print("loading hadith matn …", flush=True)
    matn = matn_bridge.Checker()
    print(f"  {len(matn.records)} matn", flush=True)

    here = ROOT

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *a):
            pass

        def _json(self, payload: dict) -> None:
            body = json.dumps(payload, ensure_ascii=False).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(body)

        def do_POST(self) -> None:
            length = int(self.headers.get("Content-Length") or 0)
            raw = self.rfile.read(length) if length else b"{}"
            try:
                payload = json.loads(raw or b"{}")
            except json.JSONDecodeError:
                payload = {}
            path = urllib.parse.urlparse(self.path).path
            try:
                if path == "/api/wird/feed":
                    reply = adhkar.feed(str(payload.get("text", "")), float(payload.get("noise", 0)))
                elif path == "/api/wird/pause":
                    reply = adhkar.pause()
                elif path == "/api/wird/next":
                    reply = adhkar.jump_ahead()
                elif path == "/api/wird/reset":
                    reply = adhkar.reset()
                elif path == "/api/matn/check":
                    reply = matn.check(str(payload.get("text", "")))
                else:
                    reply = {"error": "unknown endpoint"}
            except Exception as error:  # a demo must never 500 silently
                reply = {"error": f"{type(error).__name__}: {error}"}
            self._json(reply)

        def do_GET(self) -> None:
            path = urllib.parse.urlparse(self.path).path
            if path in ("/", "/index.html"):
                body = (here / "index.html").read_bytes()
                self.send_response(200)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)
                return
            if path == "/api/wird/state":
                self._json(adhkar.state())
                return
            if path == "/api/matn/list":
                self._json(
                    {
                        "records": [
                            {"id": r.id, "number": r.number, "matn": r.matn}
                            for r in matn.records
                        ]
                    }
                )
                return
            self.send_response(404)
            self.end_headers()

    server = ThreadingHTTPServer((args.host, args.port), Handler)
    print(f"serving on http://{args.host}:{args.port}", flush=True)
    server.serve_forever()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
