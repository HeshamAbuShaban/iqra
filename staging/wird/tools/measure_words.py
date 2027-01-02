#!/usr/bin/env python3
"""Wird under *word*-level errors: what a real recogniser actually produces.

Every experiment so far corrupted **units**, which is the engine's own alphabet
and not any recogniser's output. A real ASR (TinyASR, Whisper, ML Kit) emits
**text**, so its errors are shaped differently: a whole word is dropped,
replaced by a similar-sounding word, or split — never a single letter in the
middle of a word. The units for a wrong word are all wrong at once, in one
contiguous block, which is precisely the pattern the aligner finds hardest.

So this measures the question that decides whether Wird can use an off-the-shelf
recogniser: given a word error rate `w`, how much of an adhkar session survives?

    python3 tools/measure_words.py --corpus data/corpus/morning.json --out docs

Rates worth looking at, from TinyASR's own tables (December 2026):

* 5.0%  — FLEURS Arabic, read MSA (the number in the announcement)
* 9.3%  — the aggregate Arabic figure in the wider benchmark table
* 31.6% — Casablanca (EG), i.e. Egyptian colloquial, which is how a person
          actually says adhkar in Cairo

The last one is the honest one for this product, and it is the reason this
experiment exists: 5% and 32% are not the same project.
"""
from __future__ import annotations

import argparse
import json
import random
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
sys.path.insert(0, str(ROOT / "tools"))

from dataclasses import replace  # noqa: E402

from engine import corpus as corpus_mod  # noqa: E402
from engine.corpus import Corpus  # noqa: E402
from engine.spoken import to_units  # noqa: E402
from engine.tracker import Tracker  # noqa: E402

import measure_adhkar as harness  # noqa: E402

CEILING_UNITS = 120
CHUNK = 8
SETTLE = 2

#: Word error rates, from TinyASR's published tables and a couple of extremes.
RATES = (0.0, 0.05, 0.09, 0.15, 0.316, 0.50)

#: One session per rate is a coin flip: a single early stall decides the run
#: (measured: 5% WER reached 10/27 on one seed and 9% reached 18/27 on another).
#: Four seeds per rate, and the table reports the spread, not the mean alone.
SEEDS = 4


def word_units(segment) -> list[list[str]]:
    """The dhikr as words, each a list of units — what a recogniser returns."""
    words: list[list[str]] = []
    for word in segment.arabic.split():
        units = list(to_units(word).units)
        if units:
            words.append(units)
    return words


def corrupt(words: list[list[str]], rate: float, vocabulary: list[list[str]], rng) -> list[str]:
    """Break whole words, the way an ASR does. Returns the flat unit stream."""
    out: list[str] = []
    for word in words:
        if not words or rng.random() >= rate:
            out.extend(word)
            continue
        kind = rng.random()
        if kind < 0.40:            # dropped: the recogniser heard nothing
            continue
        elif kind < 0.80:          # substituted with a word it knows
            other = rng.choice(vocabulary)
            out.extend(other)
        else:                      # half a word, the classic truncation
            out.extend(word[: max(1, len(word) // 2)])
    return out


def session(corpus: Corpus, rate: float, seed: int = 5):
    rng = random.Random(seed)
    vocabulary = [w for segment in corpus.segments for w in word_units(segment)]
    track = Tracker(corpus)
    truth: list[str] = []
    events = []
    for segment in corpus.segments:
        words = word_units(segment)
        for _ in range(segment.repeat):
            noisy = corrupt(words, rate, vocabulary, rng)
            for start in range(0, len(noisy), CHUNK):
                truth.append(segment.id)
                events.extend(track.feed(noisy[start : start + CHUNK]))
            for _ in range(SETTLE):
                truth.append(segment.id)
                events.extend(track.feed([]))
    return track, events, truth


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--corpus", default="data/corpus/morning.json")
    ap.add_argument("--out", default="docs")
    args = ap.parse_args()

    corpus = corpus_mod.load(ROOT / args.corpus)
    short = [s for s in corpus.segments if len(s.units) <= CEILING_UNITS]
    long_items = [s for s in corpus.segments if len(s.units) > CEILING_UNITS]
    corpus = Corpus(
        id="words",
        title="morning adhkar, short items, repeats capped at 2",
        segments=tuple(replace(s, repeat=min(s.repeat, 2)) for s in short),
    )
    words = sum(len(word_units(s)) for s in corpus.segments)
    print(f"{len(corpus.segments)} adhkar, {corpus.total_units} units, {words} words")
    print(f"({len(long_items)} long adhkar are left out; the exact aligner is O(n*m^2))")

    rows = []
    for rate in RATES:
        runs = []
        for seed in range(SEEDS):
            track, events, truth = session(corpus, rate, seed=seed)
            runs.append(harness.evaluate(corpus, track, events, truth))
        reached = [r["reached"] for r in runs]
        counts = [r["counts_correct"] for r in runs]
        wrong = sum(r["wrong_target"] for r in runs)
        row = {
            "word_error_rate": rate,
            "seeds": SEEDS,
            "items": runs[0]["items"],
            "reached_mean": round(sum(reached) / len(reached), 1),
            "reached_min": min(reached),
            "reached_max": max(reached),
            "counts_mean": round(sum(counts) / len(counts), 1),
            "counts_total": runs[0]["counts_total"],
            "wrong_target": wrong,
        }
        rows.append(row)
        print(
            f"  WER {rate:>5.1%}: reached {row['reached_mean']:5.1f}/{row['items']}"
            f"  [{row['reached_min']}-{row['reached_max']}]"
            f"  counts {row['counts_mean']:.1f}/{row['counts_total']}  wrong {wrong}"
        )

    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    body = [
        "# Wird under word-level error — the shape a real recogniser produces",
        "",
        "Generated by `tools/measure_words.py`. Same corpus, same tracker, one difference from",
        "`MEASUREMENTS-ADHKAR.md`: errors are applied to **whole words**, because that is what an",
        "ASR emits. A dropped word removes a contiguous block of units; a substituted word replaces",
        "it with a different word's units.",
        "",
        "Over four seeds per rate (a single session is a coin flip; the spread is the result).",
        "",
        "| word error rate | dhikr reached (mean, min-max) | repeat counts right | wrong target |",
        "|---|---|---|---|",
    ]
    for row in rows:
        body.append(
            f"| {row['word_error_rate']:.1%} | {row['reached_mean']:.1f} / {row['items']} "
            f"({row['reached_min']}-{row['reached_max']}) | "
            f"{row['counts_mean']:.1f} / {row['counts_total']} | {row['wrong_target']} |"
        )
    body += [
        "",
        "## The number that matters",
        "",
        "*TinyASR's published Arabic figures (December 2026): 5.0% WER on FLEURS MSA, 9.3% in the",
        "wider benchmark aggregate, and 31.6% on Casablanca (EG) — Egyptian colloquial.*",
        "",
        "Read the table at 5% and at 31.6%: they are different products. The engine tracks a clean",
        "session perfectly and degrades smoothly in between; at a third of words wrong it cannot be",
        "asked to count anything. Any claim about \"TinyASR for adhkar\" has to say which of those two",
        "numbers it means, and the honest one for a person in Cairo saying adhkar quietly is the",
        "second.",
        "",
    ]
    (out / "MEASUREMENTS-WORDS.md").write_text("\n".join(body) + "\n", encoding="utf-8")
    (out / "MEASUREMENTS-WORDS.json").write_text(
        json.dumps({"ceiling_units": CEILING_UNITS, "rows": rows}, indent=2, ensure_ascii=False) + "\n",
        encoding="utf-8",
    )
    print(f"wrote {out / 'MEASUREMENTS-WORDS.md'}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
