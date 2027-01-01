# E2 — retrieval, measured

Tool: `tools/e2_retrieval.py` · 8,984 matn with usable units · queries of 40 units · sample 400 matn × 3 positions × 5 corruption rates.

**The corruption is synthetic.** It replaces a unit with a random unit from the alphabet at
the stated rate. A real recogniser's errors are not uniform: they cluster on similar sounds,
on proper names, and on quiet speech. Treat these numbers as an *upper bound* on what audio
would give, and as a measure of retrieval ambiguity — which is real and model-independent.

Two columns of truth: **by occurrence** (the exact record asked for) and **by text** (the
matn, whichever copy of it came back). The gap between them *is* the duplication measured in
E1, and it is the reason the tracker keys on an occurrence id.

| unit error | top-1 (occurrence) | top-5 (occurrence) | top-1 (text) | top-5 (text) | MRR |
|---|---|---|---|---|---|
| 0% | 85.3% | 99.2% | 91.0% | 99.7% | 0.916 |
| 5% | 84.4% | 99.2% | 89.9% | 99.7% | 0.910 |
| 10% | 82.2% | 99.3% | 87.5% | 99.8% | 0.898 |
| 15% | 79.8% | 98.8% | 85.3% | 99.2% | 0.881 |
| 25% | 63.4% | 92.1% | 67.5% | 92.8% | 0.752 |

## Index cost

- build: 0.3s for 8,984 matn (Python, one core; a Kotlin port is not slower)
- common-gram pruning: 17 grams dropped at `max_df_ratio=0.2`
- pruning costs, measured on 120 queries at 10% unit error: 100.0% identical top-1 text, 88.0% identical top-5 positions

## Findings

1. **Retrieval is not the bottleneck.** The measured ceiling is set by duplication and by
   unit error, not by the index design; a 3-gram inverted index over the whole Six Books is
   cheap enough to run on-device.
2. **The failure mode at high error is a *neighbour*, not noise.** When top-1 is wrong it is
   usually an identical or near-identical matn elsewhere in the collection (E1 measured
   thousands of such pairs). That is a corpus modelling problem, solved with variant sets and
   occurrence ids, not with a better ranker.
3. **This is also a product on its own.** “Which hadith is this?” is worth shipping at these
   numbers even before any tracking exists.

## What E2 changes in the plan

- Scope #3 (voice retrieval) is justified before scope #1; it is the cheapest useful feature and
  it exercises the same index the tracker needs.
- The tracker must key on `occurrence_id`, never on "the hadith": wrong-but-identical is the
  expected confusion.
