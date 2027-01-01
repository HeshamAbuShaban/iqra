# Metrics and gates — how we avoid lying to ourselves

Iqra's rule: **a verdict is an accusation.** Here that rule governs the *project*: any sentence about
accuracy must be a measurement we can re-run.

## Layer 1 — Corpus (no audio)

| Metric | Definition | Gate |
|---|---|---|
| matn/sanad separation accuracy | % of a 100-hadith sample where the split is right by human review | ≥ 98% |
| diacritic coverage | % of matn characters carrying vowels | ≥ 95% |
| citation completeness | % with collection+book+number+edition+verifier | 100% |
| duplicate detection | % of exact-duplicate matn collapsed into `variant_of`/occurrence | 100% |

## Layer 2 — Units (text only)

| Metric | Definition | Gate |
|---|---|---|
| self-recall | `best_span().recall` of a matn's own text against its units | 1.00 by construction |
| alphabet stability | same text + same table → same units across runs and machines | identical hash |
| out-of-vocabulary rate | % of corpus characters with no unit mapping | 0% (hard error) |

## Layer 3 — Retrieval (audio, no grading)

| Metric | Definition | Gate |
|---|---|---|
| top-1 accuracy | correct occurrence ranked first | ≥ 80% |
| top-5 recall | correct occurrence in the first five | ≥ 95% |
| cross-variant robustness | top-5 when the student recites a *different authentic variant* | ≥ 90% |
| latency | ms per query on a mid-range phone | < 20 ms |

## Layer 4 — Tracking (position)

| Metric | Definition | Gate |
|---|---|---|
| end-of-session position error | \|claimed phrase − true phrase\| at session end | ≤ 1 phrase in 95% of sessions |
| false advance rate | advanced while the student was still on the previous phrase | < 3% |
| silent rate | phrases heard but not latched | < 15% |
| latch latency | last word → UI update | < 1.5 s p95 |

## Layer 5 — Grading (opt-in, the dangerous one)

| Metric | Definition | Gate |
|---|---|---|
| accusation precision | % of "possible difference" statements a reviewing teacher agrees with | ≥ 95% |
| accusation recall | % of real wording changes detected | ≥ 60% (deliberately modest) |
| variant false-positive rate | flagging an authentic variant as a difference | < 2% |
| wording of statements | all phrased as engine uncertainty, with audio evidence | 100% by review |

## Measured baselines (2027-01-01, text domain)

Read these as the floor a future audio run must beat, not as product numbers.

| metric | baseline | source |
|---|---|---|
| matn/sanad separation | 93.3–97.8% per collection | `E1-CORPUS.md` |
| diacritic coverage | 78–79% (Bukhārī, Bulūgh) · **1.2%** (Riyāḍ) | `E1-CORPUS.md` |
| citation completeness (our gate) | **0%** — no edition, no verifier in the dataset | `E1-CORPUS.md` |
| retrieval top-5 | 99.2% clean · 92.1% at 25% unit error | `E2-RETRIEVAL.md` |
| retrieval top-1 by occurrence | 85.3% clean (duplicates cap it) | `E2-RETRIEVAL.md` |
| tracking, matn locked | 12/12 clean · 9/12 at 20% · 2/12 at 30% (structured noise) | `E3-TRACKING-structured.md` |
| wrong-target locks | 0 / 418 windows | `E3-TRACKING-*.md` |

## Rules that make the numbers honest

1. **Name the condition.** Every metric carries its acoustic condition (quiet / street / mosque /
   whisper) and speaker count. A number without a condition is marketing.
2. **Record the bad cases.** The sessions where the engine failed are the only data that improves it.
3. **No tuning on the test set.** Split by *speaker*, not by segment: a student reciting 40 matn leaks
   their own acoustics across any random split.
4. **Pre-register the gate.** Write the threshold before measuring. If the measurement misses it, change
   the promise, not the threshold.
5. **Publish the SKIPs.** Anything unmeasured appears in the release notes as unmeasured, exactly as
   `wird`'s gate prints skipped checks.

## The single number that decides the product

**End-of-session position error.** If the engine is right about where you are, everything else is a
feature. If it is wrong, every other feature is noise. Track it first, optimise it last.

## Anti-metrics (things we will not optimise)

- Words per second processed — irrelevant if position is wrong.
- "Errors detected" count — detecting more is not better when some are false.
- Streaks and daily counts — they pressure students; they do not teach them.
