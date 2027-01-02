#!/usr/bin/env python3
"""Measure the whole-Quran locator on the real mushaf.

Iqra's engine is handed a page and checks it. This asks the harder question: if
the app did **not** know where the reciter was, could it find out — in the whole
Quran, from a mid-ayah start, with a third of the sounds wrong?

    python3 tools/measure_quran.py --trials 200 --out docs

Three fragment shapes, because they are three different products:

* **ayah start** — the reciter begins an ayah. What you get if the app knows the
  page and you check the transition.
* **mid-ayah** — 40 units from the middle of an ayah. What you get when someone
  resumes a memorised page out loud, or opens the app mid-page.
* **short** — 15 units, about two words. What "open the app and start speaking"
  actually looks like.

Correctness is two numbers, not one: **the right ayah**, and **the right place
inside it** (start position within 8 units).
"""
from __future__ import annotations

import argparse
import json
import random
import statistics
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from quran_locator import Locator, load_ayat  # noqa: E402

NOISE = (0.0, 0.05, 0.10, 0.20, 0.30, 0.40)
FRAGMENTS = {
    "ayah start (60 units)": ("start", 60),
    "mid-ayah (40 units)": ("middle", 40),
    "short (15 units)": ("middle", 15),
}
ALPHABET_SEED = 7
#: When the locator may move the app's page: a share of the heard stream *and*
#: an absolute amount of evidence. The ratio alone let two-word fragments answer
#: with 90% precision, which for a reciter is not good enough — a page that jumps
#: wrongly is worse than a page that waits. Twelve matched units is about three
#: words.
CONFIDENCE = 0.60
MIN_MATCHED = 12


def corrupt(units: list[str], rate: float, alphabet: list[str], rng: random.Random) -> list[str]:
    """Sound-level damage: substitution, drop, insert — like a recogniser's output."""
    out: list[str] = []
    for unit in units:
        roll = rng.random()
        if roll < rate / 3:            # dropped
            continue
        elif roll < 2 * rate / 3:      # replaced by another sound
            out.append(rng.choice(alphabet))
        elif roll < rate:              # a sound the table does not have
            out.extend([rng.choice(alphabet), unit])
        else:
            out.append(unit)
    return out


def trial(locator: Locator, index: int, shape: str, length: int, rate: float, alphabet):
    """One trial. The ayah and the start are drawn from a seed that does **not**
    depend on the noise rate, so every rate is measured on the same ayat and the
    rows are comparable instead of being four different experiments."""
    picker = random.Random(ALPHABET_SEED * 1000 + index)
    doc = picker.randrange(len(locator.ayat))
    key, units = locator.ayat[doc]
    if len(units) < length + 4:
        return None
    start = 0 if shape == "start" else picker.randrange(0, len(units) - length)
    truth = units[start : start + length]
    rng = random.Random(ALPHABET_SEED * 7919 + index * 31 + int(rate * 1000))
    heard = corrupt(truth, rate, alphabet, rng)
    began = time.perf_counter()
    hits = locator.locate(heard)
    elapsed = (time.perf_counter() - began) * 1000
    top = hits[0] if hits else None
    return {
        "ayah": key,
        "guessed": top.ayah if top else "",
        "top1": bool(top and top.ayah == key),
        "top5": any(h.ayah == key for h in hits),
        "place_error": abs(top.start - start) if (top and top.ayah == key) else None,
        "matched": top.matched if top else 0,
        "ms": elapsed,
        "score": top.score if top else 0.0,
    }


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--trials", type=int, default=120)
    ap.add_argument("--out", default="docs")
    ap.add_argument("--diagnose", type=int, default=0, help="print this many top-1 failures")
    args = ap.parse_args()

    began = time.perf_counter()
    ayat = load_ayat()
    locator = Locator(ayat)
    built = time.perf_counter() - began
    units = sum(len(u) for _, u in ayat)
    print(f"{len(ayat):,} ayat, {units:,} units, {len(locator.idf):,} distinct 3-grams")
    print(f"index built in {built*1000:.0f} ms")

    alphabet = sorted({u for _, seq in ayat for u in seq})
    rows: dict[str, dict[str, dict]] = {}
    for label, (shape, length) in FRAGMENTS.items():
        for rate in NOISE:
            results = [
                trial(locator, index, shape, length, rate, alphabet)
                for index in range(args.trials)
            ]
            results = [r for r in results if r]
            top1 = sum(1 for r in results if r["top1"]) / len(results)
            top5 = sum(1 for r in results if r["top5"]) / len(results)
            # The deployable question is not "how often is it right" but "when it
            # answers confidently, how often is it right" — an app that says
            # nothing is better than one that jumps to the wrong page.
            loud = [
                r for r in results
                if r["score"] >= CONFIDENCE and r["matched"] >= MIN_MATCHED
            ]
            confident = sum(1 for r in loud if r["top1"]) / len(loud) if loud else 0.0
            places = [r["place_error"] for r in results if r["place_error"] is not None]
            row = {
                "trials": len(results),
                "top1": round(top1, 3),
                "top5": round(top5, 3),
                "place_within_8": round(
                    sum(1 for p in places if p <= 8) / len(results), 3
                ) if places else 0.0,
                "confident_rate": round(len(loud) / len(results), 3),
                "precision_when_confident": round(confident, 3),
                "median_ms": round(statistics.median(r["ms"] for r in results), 1),
                "p95_ms": round(
                    sorted(r["ms"] for r in results)[min(len(results) - 1, int(0.95 * len(results)))], 1
                ),
            }
            rows.setdefault(label, {})[f"{rate:.0%}"] = row
            if args.diagnose:
                shown = 0
                for r in results:
                    if r["top1"] or shown >= args.diagnose:
                        continue
                    shown += 1
                    print(
                        f"    miss: truth {r['ayah']}  guessed {r['guessed']}"
                        f"  score {r['score']:.2f}"
                    )
            print(
                f"  {label:24s} noise {rate:>4.0%}: top1 {row['top1']:5.1%}  top5 {row['top5']:5.1%}"
                f"  place±8 {row['place_within_8']:5.1%}"
                f"  confident {row['confident_rate']:5.1%}@ {row['precision_when_confident']:5.1%}"
                f"  {row['median_ms']:6.1f} ms"
            )

    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    body = [
        "# Whole-Quran localisation, measured on the real mushaf",
        "",
        f"Generated by `tools/measure_quran.py`. Data: `word_aligned_phonemes.json` from the app's",
        f"assets — {len(ayat):,} ayat, {units:,} units, {len(locator.idf):,} distinct 3-grams,",
        f"index built in {built*1000:.0f} ms. Trials per cell: {args.trials}.",
        "",
        "* **top1** — the right ayah came first.",
        "* **top5** — the right ayah is in the returned list.",
        "* **place±8** — the located start is within 8 units of the truth (only meaningful when the",
        "  ayah is right).",
        "",
    ]
    for label, cells in rows.items():
        body.append(f"## {label}")
        body.append("")
        body.append(
            "| noise | top1 | top5 | place±8 | answers (score ≥ "
            f"{CONFIDENCE}, ≥{MIN_MATCHED} matched) | right when it answers | median ms | p95 ms |"
        )
        body.append("|---|---|---|---|---|---|---|---|")
        for rate, row in cells.items():
            body.append(
                f"| {rate} | {row['top1']:.1%} | {row['top5']:.1%} | {row['place_within_8']:.1%} "
                f"| {row['confident_rate']:.1%} | {row['precision_when_confident']:.1%} "
                f"| {row['median_ms']} | {row['p95_ms']} |"
            )
        body.append("")
    (out / "MEASUREMENTS-QURAN.md").write_text("\n".join(body) + "\n", encoding="utf-8")
    (out / "MEASUREMENTS-QURAN.json").write_text(
        json.dumps({"ayat": len(ayat), "units": units, "build_ms": round(built * 1000),
                    "trials": args.trials, "rows": rows}, indent=2, ensure_ascii=False) + "\n",
        encoding="utf-8",
    )
    print(f"wrote {out / 'MEASUREMENTS-QURAN.md'}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
