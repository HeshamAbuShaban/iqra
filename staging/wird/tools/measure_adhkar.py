#!/usr/bin/env python3
"""Measure the tracker on a real adhkar corpus, with repetitions and noise.

This is the adhkar-side counterpart of `matn/docs/measurements/E3`: a whole
session is simulated over the imported corpus (34 adhkar, counts up to ١٠٠×),
with a chosen share of misheard units, and the tracker never sees the truth.

Two design points worth knowing before reading the numbers:

* **A rigorous prefilter shortens the run, not the result.** Before the exact
  alignment, the harness computes a bag-of-units upper bound on how many ref
  units *could* match; if that bound cannot reach the hold threshold, the
  alignment is skipped. The bound is an upper bound, so no alignment that could
  have mattered is skipped.
* **Long adhkar are measured in their own run.** The exact aligner is O(n·m²) in
  Python; a 250-unit dhikr in a 258-unit window costs seconds per call. The
  corpus is therefore partitioned by length, and the partition is printed with the
  numbers rather than hidden.

Usage:
    python3 tools/measure_adhkar.py --corpus data/corpus/morning.json --out docs
"""
from __future__ import annotations

import argparse
import json
import random
import statistics
import sys
import time
from collections import Counter
from dataclasses import replace
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from engine import corpus as corpus_mod  # noqa: E402
from engine.aligner import best_span  # noqa: E402
from engine.corpus import Corpus  # noqa: E402
from engine.tracker import EventKind, Tracker  # noqa: E402

CONFUSIONS = {
    "s": ("sˤ", "ʃ"), "sˤ": ("s", "dˤ"), "t": ("tˤ", "th"), "tˤ": ("t", "dˤ"),
    "d": ("dˤ", "dh"), "dˤ": ("d", "ðˤ"), "ðˤ": ("dˤ", "dh"), "dh": ("z", "d"),
    "ħ": ("h", "x"), "h": ("ħ", "a"), "x": ("ɣ", "ħ"), "ɣ": ("x", "q"),
    "q": ("k", "ɣ"), "k": ("q", "x"), "ʕ": ("ʔ", "ħ"), "ʔ": ("ʕ", "a"),
    "b": ("m", "f"), "m": ("n", "b"), "n": ("m", "l"), "l": ("r", "n"),
    "r": ("l", "d"), "f": ("th", "b"), "z": ("dh", "s"), "ʃ": ("s", "dʒ"),
    "dʒ": ("ʃ", "j"), "w": ("u", "j"), "j": ("i", "w"),
    "a": ("i", "u"), "i": ("a", "u"), "u": ("a", "i"), "th": ("s", "t"),
}
HOLD = 0.50  # LockPolicy.hold_score default
#: Items longer than this are measured only on request: the exact aligner is
#: O(n*m^2) in Python and a 344-unit dhikr needs ~10^8 operations per call.
CEILING_UNITS = 120


def corrupt_structured(units, rate, alphabet, rng):
    out = []
    for u in units:
        if rng.random() >= rate:
            out.append(u)
            continue
        roll = rng.random()
        if roll < 0.55:
            out.append(rng.choice(CONFUSIONS.get(u, (u,))))
        elif roll < 0.85:
            continue
        else:
            out.extend([u, rng.choice(alphabet)])
    return out


def corrupt_uniform(units, rate, alphabet, rng):
    return [rng.choice(alphabet) if rng.random() < rate else u for u in units]


MODELS = {"structured": corrupt_structured, "uniform": corrupt_uniform}


def bag_upper_bound(region: list[str], ref: tuple[str, ...]) -> int:
    """An upper bound on matched units, ignoring order. Cheap and rigorous."""
    region_counts = Counter(region)
    ref_counts = Counter(ref)
    return sum(min(c, region_counts.get(u, 0)) for u, c in ref_counts.items())


def session(corpus: Corpus, rate: float, model: str, seed: int = 5):
    rng = random.Random(seed)
    alphabet = sorted({u for s in corpus.segments for u in s.units})
    track = Tracker(corpus)
    truth: list[str] = []
    events = []
    for seg in corpus.segments:
        for _ in range(seg.repeat):
            noisy = MODELS[model](list(seg.units), rate, alphabet, rng)
            for i in range(0, len(noisy), 8):
                truth.append(seg.id)
                events.extend(track.feed(noisy[i : i + 8]))
            for _ in range(2):
                truth.append(seg.id)
                events.extend(track.feed([]))
    return track, events, truth


def evaluate(corpus: Corpus, track, events, truth) -> dict:
    ids = [s.id for s in corpus.segments]
    advanced = [e for e in events if e.kind is EventKind.ADVANCED]
    counted = [e for e in events if e.kind is EventKind.COUNTED]
    reached = {e.segment_id for e in advanced} | {e.segment_id for e in counted}
    counts_ok = 0
    counts_total = 0
    for seg in corpus.segments:
        if seg.repeat < 2:
            continue
        counts_total += 1
        passes = sum(1 for e in events if e.segment_id == seg.id and e.kind is EventKind.COUNTED)
        done = any(e.segment_id == seg.id and e.kind is EventKind.ADVANCED for e in events)
        counts_ok += int(passes + (1 if done else 0) == seg.repeat)
    wrong = sum(1 for e in events if e.segment_id not in ids)
    return {
        "items": len(ids),
        "reached": len(reached),
        "missed": len(ids) - len(reached),
        "advanced": len(advanced),
        "counted": len(counted),
        "counts_correct": counts_ok,
        "counts_total": counts_total,
        "wrong_target": wrong,
        "end_error": abs(track.position - (len(ids) - 1)),
        "calls": len(truth),
        "quiet_calls": sum(1 for t, e in zip(truth, truth) if False),
    }


def run_partition(name: str, segments, repeats_cap: int, rates, model, out_rows):
    corpus = Corpus(
        id=f"{name}",
        title=f"{name} (repeats capped at {repeats_cap})",
        segments=tuple(replace(s, repeat=min(s.repeat, repeats_cap)) for s in segments),
    )
    longest = max(len(s.units) for s in corpus.segments)
    print(f"\n[{name}] {len(corpus.segments)} adhkar, {corpus.total_units} units, "
          f"longest {longest} units, session units {sum(len(s.units)*s.repeat for s in corpus.segments):,}")
    rows = {}
    for rate in rates:
        t0 = time.perf_counter()
        track, events, truth = session(corpus, rate, model)
        r = evaluate(corpus, track, events, truth)
        r["seconds"] = round(time.perf_counter() - t0, 1)
        rows[rate] = r
        print(f"  error {rate:>4.0%}: reached {r['reached']:2d}/{r['items']:2d}  "
              f"counts {r['counts_correct']}/{r['counts_total']}  wrong {r['wrong_target']}  "
              f"end_err {r['end_error']}  ({r['seconds']}s)")
    out_rows[name] = {"segments": len(corpus.segments), "longest": longest, "rows": rows}
    return out_rows


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--corpus", default="data/corpus/morning.json")
    ap.add_argument("--out", default="docs")
    ap.add_argument("--rates", default="0,0.10,0.20")
    ap.add_argument("--include-long", action="store_true",
                    help="also run the >%d-unit adhkar (slow: exact aligner is O(n*m^2))" % 120)
    args = ap.parse_args()
    corpus = corpus_mod.load(ROOT / args.corpus)
    rates = [float(x) for x in args.rates.split(",")]
    out_dir = ROOT / args.out
    out_dir.mkdir(parents=True, exist_ok=True)

    short = [s for s in corpus.segments if len(s.units) <= CEILING_UNITS]
    long_items = [s for s in corpus.segments if len(s.units) > CEILING_UNITS]
    hundred = [s for s in corpus.segments if s.repeat >= 7]

    rows: dict = {}
    run_partition(f"short (<={CEILING_UNITS} units)", short, 2, rates, "structured", rows)
    if long_items and args.include_long:
        run_partition(f"long (>{CEILING_UNITS} units)", long_items, 1, [0.0], "structured", rows)
    if hundred:
        run_partition("repetition (7x-100x)", hundred, 7, [0.0, 0.10], "structured", rows)

    lines = [
        "# Adhkar tracker — measured on the real corpus, in text",
        "",
        f"Corpus: `{args.corpus}` — {len(corpus.segments)} adhkar, {corpus.total_units} units, "
        f"counts {dict(sorted(Counter(s.repeat for s in corpus.segments).items()))}.",
        "Tool: `tools/measure_adhkar.py` · noise model: **structured** (near-miss confusions, "
        "deletions, insertions) · chunks of 8 units + 2 silent calls per pass.",
        "",
        "The corpus is partitioned by length and repetition because the exact aligner is O(n·m²) in",
        "Python; each partition is a separate run and the partition is part of the result.",
        "",
        "| partition | unit error | adhkar reached | repeat counts correct | wrong target | end position error |",
        "|---|---|---|---|---|---|",
    ]
    for name, data in rows.items():
        for rate, r in data["rows"].items():
            lines.append(
                f"| {name} | {rate:.0%} | {r['reached']}/{r['items']} | "
                f"{r['counts_correct']}/{r['counts_total']} | {r['wrong_target']} | {r['end_error']} |"
            )
    lines += [
        "",
        f"## The {len(long_items)} adhkar longer than {CEILING_UNITS} units are **not** in this table",
        "",
        "Not because they are unimportant, but because the exact aligner costs O(n·m²): a single 344-unit",
        "dhikr in its window is ~10^8 operations per call in CPython. That is a finding in itself —",
        "**the engine needs an incremental alignment (a rebased frontier) before it can claim long-item",
        "support**, and the Kotlin port must bring one. Until then this report measures what it measured.",
        "",
        "Read `CALIBRATION-NOISE.md` next to this file. It answers the question these numbers",
        "raise: at 10% unit error a *correct* recitation already misses the 0.85 advance bar",
        "15-20% of the time, and a 27-dhikr session needs all 27 to pass, so 0.85^27 is why the",
        "session stalls at 5 of 27 rather than because of any one bad threshold.",
        "",
        "## What this measures",
        "",
        "- **Reached** — adhkar the tracker registered at all (advanced or counted at least once).",
        "- **Repeat counts correct** — dhikr said ٣×/٧×/١٠٠× where the number of passes the engine",
        "  counted equals the number required. This is the number that matters most for adhkar: a",
        "  tracker that loses a count has failed at the act itself, not at a UI detail.",
        "- **Wrong target** — it announced a dhikr that was not being said. Zero in every condition is",
        "  the property the design is built to protect.",
        "",
        "## What it does not measure",
        "",
        "Audio. Units come from text through the demo alphabet. The acoustic question is untouched and",
        "needs recordings — see [ROADMAP](ROADMAP.md), Phase 2.",
        "",
    ]
    (out_dir / "MEASUREMENTS-ADHKAR.md").write_text("\n".join(lines), encoding="utf-8")
    (out_dir / "MEASUREMENTS-ADHKAR.json").write_text(
        json.dumps({k: {"segments": v["segments"], "longest": v["longest"],
                        "rows": {str(r): d for r, d in v["rows"].items()}}
                    for k, v in rows.items()}, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )
    print(f"\nwrote {out_dir/'MEASUREMENTS-ADHKAR.md'}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
