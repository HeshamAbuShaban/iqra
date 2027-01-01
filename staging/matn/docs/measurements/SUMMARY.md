# Measurements — one page

Everything here was produced by the tools in `tools/` against open datasets with labelled
provenance. Each report names its own method and its own limits; this page only collects the
numbers so a decision can be made without reading four documents.

| question | what was measured | result | verdict |
|---|---|---|---|
| can the corpus be made clean? | matn/sanad separation over 10,982 records | worst collection 93.3%, 10,379 records usable | **yes**, with named residue |
| can the engine find the matn? | retrieval over 8,984 matn | top-5 99.2% clean, 92.1% at 25% unit error | **yes**, comfortably |
| does the tracking loop hold? | full session, realistic noise model | 12/12 matn locked clean, 9/12 at 20% error, 2/12 at 30% | **yes to ~20%**, then it fades |
| does it ever lock on the wrong matn? | wrong-target count across every condition | 0 in 418 windows | **no false locks observed** |
| is phrase-level tracking better? | same sessions, two trackers | whole-matn 9/12 vs phrase 7/12 at 20% | **no — hypothesis rejected** |

## What is still unmeasured

- **Audio.** Every unit in these experiments came from text through the demo alphabet. No human
  voice, no recogniser, no microphone. The retrieval and tracking numbers bound the *logic*, not
  the product.
- **Accusation precision (E4).** Untouched: it needs speakers, a teacher, and real variants.
- **Whispered speech.** The condition most likely to break everything, and the least convenient
  to collect.

## The three findings that survived measurement

1. **Duplication, not ranking, sets the ceiling.** top-1 by occurrence is ~85% while top-1 by
   text is ~91% on clean input, because the same matn genuinely exists several times. The
   tracker must key on an occurrence id.
2. **The engine fails quiet.** Across every condition of E3 it never announced the wrong matn; it
   stopped locking. That is the behaviour the design demands and the first thing to protect in
   any future change.
3. **A plausible hypothesis died here.** Phrase-level tracking, which the plan recommended as the
   fix for long matn, measured worse than the whole-matn lock at every noise level. The plan is
   corrected in [06-EXPERIMENTS](../06-EXPERIMENTS.md) rather than left flattering.

## How to reproduce

```bash
git clone --depth 1 https://github.com/AhmedBaset/hadith-json /tmp/hadith-json
python3 tools/e1_corpus.py --data-dir /tmp/hadith-json --out ../docs/measurements
python3 tools/e2_retrieval.py --data-dir /tmp/hadith-json --out ../docs/measurements
python3 tools/e3_tracking.py --data-dir /tmp/hadith-json --noise structured
python3 tools/e3b_phrase.py  --data-dir /tmp/hadith-json --noise structured
python3 tools/summary.py
```

The dataset is cloned, never committed: its licence does not allow redistribution here
([02](../02-CORPUS_AND_LICENSING.md)).
