#!/usr/bin/env python3
"""A live demo of whole-Quran localisation — one page, no build step, no deps.

    python3 app/server.py --port 8000

It loads the app's real assets (`word_aligned_phonemes.json`, `mushaf.json`),
builds the 3-gram index once (~0.3 s), and then answers, for a chosen ayah and a
chosen amount of damage: *where in the whole Quran is this?*

The page is deliberately blunt about the two outcomes that matter. Either the
locator is **confident** (score above its bar) or it is **silent** — because for a
reciter, a page that jumps to the wrong place is far worse than a page that
waits.
"""
from __future__ import annotations

import argparse
import json
import random
import sys
import time
import urllib.parse
from collections import defaultdict
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from quran_locator import ASSETS, Locator, load_ayat  # noqa: E402

CONFIDENCE = 0.60


def load_text() -> dict[str, str]:
    """Ayah key -> its Uthmani words, straight from the app's mushaf dump."""
    raw = json.loads((ASSETS / "mushaf.json").read_text(encoding="utf-8"))
    words: dict[str, list[str]] = defaultdict(list)
    for page in raw:
        for line in page.get("lines", []):
            for word in line.get("words", []):
                location = word.get("location") or ""
                parts = location.split(":")
                if len(parts) >= 2:
                    words[f"{parts[0]}:{parts[1]}"].append(word.get("word", ""))
    return {key: " ".join(value) for key, value in words.items()}


def corrupt(units: list[str], rate: float, alphabet: list[str], rng: random.Random) -> list[str]:
    out: list[str] = []
    for unit in units:
        roll = rng.random()
        if roll < rate / 3:
            continue
        if roll < 2 * rate / 3:
            out.append(rng.choice(alphabet))
        elif roll < rate:
            out.extend([rng.choice(alphabet), unit])
        else:
            out.append(unit)
    return out


class Demo:
    def __init__(self) -> None:
        started = time.perf_counter()
        self.ayat = load_ayat()
        self.locator = Locator(self.ayat)
        self.text = load_text()
        self.alphabet = sorted({u for _, seq in self.ayat for u in seq})
        self.by_key = {key: units for key, units in self.ayat}
        self.build_ms = round((time.perf_counter() - started) * 1000)
        print(f"loaded {len(self.ayat):,} ayat in {self.build_ms} ms")

    def locate(self, key: str | None, shape: str, length: int, noise: float, seed: int) -> dict:
        rng = random.Random(seed)
        if key is None:
            key = rng.choice(list(self.by_key))
        units = self.by_key.get(key)
        if units is None:
            return {"error": f"no such ayah: {key}"}
        length = max(4, min(length, len(units)))
        start = 0 if shape == "start" else rng.randrange(0, max(1, len(units) - length))
        truth = units[start : start + length]
        heard = corrupt(truth, noise, self.alphabet, rng)
        began = time.perf_counter()
        hits = self.locator.locate(heard)
        elapsed = round((time.perf_counter() - began) * 1000, 1)
        top = hits[0] if hits else None
        return {
            "truth": {
                "ayah": key,
                "text": self.text.get(key, ""),
                "units": len(units),
                "start": start,
                "fragment": truth,
                "heard": heard,
            },
            "hits": [
                {
                    "ayah": hit.ayah,
                    "text": self.text.get(hit.ayah, ""),
                    "score": hit.score,
                    "recall": hit.recall,
                    "matched": hit.matched,
                    "units": hit.units,
                    "place": hit.start,
                    "retrieval_rank": hit.retrieval,
                    "correct_ayah": hit.ayah == key,
                    "place_error": abs(hit.start - start) if hit.ayah == key else None,
                }
                for hit in hits
            ],
            "confident": bool(top and top.score >= CONFIDENCE),
            "correct": bool(top and top.ayah == key),
            "ms": elapsed,
            "noise": noise,
        }


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, default=8000)
    ap.add_argument("--host", default="0.0.0.0")
    args = ap.parse_args()

    demo = Demo()
    here = Path(__file__).resolve().parent

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *a):  # quiet
            pass

        def _send(self, status: int, body: bytes, kind: str) -> None:
            self.send_response(status)
            self.send_header("Content-Type", kind)
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(body)

        def do_GET(self) -> None:
            parsed = urllib.parse.urlparse(self.path)
            if parsed.path in ("/", "/index.html"):
                self._send(200, (here / "index.html").read_bytes(), "text/html; charset=utf-8")
                return
            if parsed.path == "/api/locate":
                q = urllib.parse.parse_qs(parsed.query)
                try:
                    payload = demo.locate(
                        q.get("ayah", [None])[0],
                        q.get("shape", ["middle"])[0],
                        int(q.get("length", ["40"])[0]),
                        float(q.get("noise", ["0.1"])[0]),
                        int(q.get("seed", ["1"])[0]),
                    )
                except Exception as error:  # never 500 on a demo page
                    payload = {"error": str(error)}
                self._send(
                    200,
                    json.dumps(payload, ensure_ascii=False).encode(),
                    "application/json; charset=utf-8",
                )
                return
            if parsed.path == "/api/ayat":
                self._send(
                    200,
                    json.dumps(sorted(demo.by_key), ensure_ascii=False).encode(),
                    "application/json; charset=utf-8",
                )
                return
            self._send(404, b"not found", "text/plain; charset=utf-8")

    server = ThreadingHTTPServer((args.host, args.port), Handler)
    print(f"serving on http://{args.host}:{args.port}")
    server.serve_forever()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
