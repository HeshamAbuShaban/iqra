# E3b — the granularity fix, measured

Tool: `tools/e3b_phrase.py --noise structured` · chapter 2 · 12 consecutive matn, identical sessions and noise for both trackers.

| unit error | whole-matn locked | whole end error | phrase locked | phrase end error |
|---|---|---|---|---|
| 0% | 12/12 | 0 | 10/12 | 1 |
| 10% | 12/12 | 0 | 8/12 | 1 |
| 20% | 9/12 | 1 | 7/12 | 1 |
| 30% | 2/12 | 6 | 1/12 | 4 |

## Findings

1. **The hypothesis was that granularity caused the cliff. The measurement says no.** On these
   sessions the whole-matn lock is at least as good as the phrase-level one at every noise
   level, and better at 0–20%. The hypothesis is recorded here as a measured negative result,
   because a hypothesis that failed, with the number that killed it, is worth more than a
   passing check that proves nothing.
2. **Why it failed is diagnosable, not mysterious.** The phrase tracker cut the matn at
   arbitrary 12-unit boundaries, demanded 70% recall of every phrase, and added a
   switch-on-first-phrase rule — three new ways to stall where the whole-matn lock had one.
   The lesson is that a coarser, accumulating score is more forgiving than a chain of
   independent per-phrase decisions.
3. **The noise model matters more than the tracker.** The same tracker goes from 5/12 to 9/12
   at the same nominal error rate when uniform substitution is replaced with near-miss
   confusion + deletions. Any conclusion about “how much error it tolerates” must name the
   model that produced it.
4. **Both are text-domain instruments.** Neither says anything about a human voice; that is E4,
   and it needs recordings.
