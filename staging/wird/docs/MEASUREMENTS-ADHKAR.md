# Adhkar tracker — measured on the real corpus, in text

Corpus: `data/corpus/morning.json` — 34 adhkar, 3115 units, counts {1: 18, 3: 8, 4: 2, 7: 1, 10: 2, 100: 3}.
Tool: `tools/measure_adhkar.py` · noise model: **structured** (near-miss confusions, deletions, insertions) · chunks of 8 units + 2 silent calls per pass.

The corpus is partitioned by length and repetition because the exact aligner is O(n·m²) in
Python; each partition is a separate run and the partition is part of the result.

| partition | unit error | adhkar reached | repeat counts correct | wrong target | end position error |
|---|---|---|---|---|---|
| short (<=120 units) | 0% | 27/27 | 16/16 | 0 | 0 |
| short (<=120 units) | 10% | 5/27 | 3/16 | 0 | 21 |
| short (<=120 units) | 20% | 0/27 | 0/16 | 0 | 26 |
| repetition (7x-100x) | 0% | 6/6 | 6/6 | 0 | 0 |
| repetition (7x-100x) | 10% | 5/6 | 2/6 | 0 | 0 |

## The 7 adhkar longer than 120 units are **not** in this table

Not because they are unimportant, but because the exact aligner costs O(n·m²): a single 344-unit
dhikr in its window is ~10^8 operations per call in CPython. That is a finding in itself —
**the engine needs an incremental alignment (a rebased frontier) before it can claim long-item
support**, and the Kotlin port must bring one. Until then this report measures what it measured.

Read `CALIBRATION-NOISE.md` next to this file. It answers the question these numbers
raise: at 10% unit error a *correct* recitation already misses the 0.85 advance bar
15-20% of the time, and a 27-dhikr session needs all 27 to pass, so 0.85^27 is why the
session stalls at 5 of 27 rather than because of any one bad threshold.

## What this measures

- **Reached** — adhkar the tracker registered at all (advanced or counted at least once).
- **Repeat counts correct** — dhikr said ٣×/٧×/١٠٠× where the number of passes the engine
  counted equals the number required. This is the number that matters most for adhkar: a
  tracker that loses a count has failed at the act itself, not at a UI detail.
- **Wrong target** — it announced a dhikr that was not being said. Zero in every condition is
  the property the design is built to protect.

## What it does not measure

Audio. Units come from text through the demo alphabet. The acoustic question is untouched and
needs recordings — see [ROADMAP](ROADMAP.md), Phase 2.
