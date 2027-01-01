# Four experiments, 3–4 weeks, before any app

> **Status, 2027-01-01:** E1, E2 and E3 were built and run (plus a fourth, E3b, that killed one of
> this plan's own recommendations). E4 needs speakers and a teacher and has not started. Numbers:
> [measurements/SUMMARY](measurements/SUMMARY.md). Tools: `tools/`.

Each is designed to be able to **fail**, and to fail cheaply. Order matters: each narrows the next.

## E1 — Can the corpus be made clean and citable? (2–3 days)

**Do:** import الأربعون النووية (42) and a sample of 100 from عمدة الأحكام from two independent sources
(e.g. a CC0/Unlicense dataset and a Shamela-style edition export). Build the record schema in
[02](02-CORPUS_AND_LICENSING.md). Diff them.

**Measure:** matn/sanad separation, diacritic coverage, citation completeness, text differences between
sources.

**Kill criterion:** if more than 5% of the sample cannot be matched to a printed-edition reference with
a named verifier, the corpus pipeline *is* the project — stop and budget accordingly.

**Deliverable:** `corpus/nawawi42.json` + `docs/measurements/E1.md`. Data **not** committed if the source
licence forbids it.

**Result (run):** see [E1-CORPUS](measurements/E1-CORPUS.md). Separation works on 93–98% of records
per collection; the real finding is **diacritic coverage** — Riyāḍ al-Ṣāliḥīn in this dataset is 1.2%
vowelled, which makes it unusable for a unit table until another edition is used. No record carries an
edition or a named verifier, so our own citation gate is 0% until a human does that work.

## E2 — Does voice retrieval work? (1 week)

**Do:** record 100 matn (one speaker is enough to start), read normally rather than performatively.
Transcribe with the candidate model to units, build a 3-gram inverted index, measure top-1/top-5.

**Kill criterion:** top-5 < 80% on clean audio. If retrieval cannot find the matn, tracking cannot start
there; the product collapses to "you choose the hadith, the engine follows".

**Note:** this also yields the first honest number about the acoustic model on hadith prose — the thing
[03](03-RECOGNITION_CHALLENGES.md) refuses to guess.

## E3 — Does alignment hold on hadith prose? (1 week)

**Do:** run `wird`'s `best_span` / `coverage` over the E2 transcripts against the true matn's units.
Measure `recall`, `heard_coverage`, and the score distribution for *correct* reads.

**Kill criterion:** median recall of a correct read < 0.80. Iqra's numbers say a correct reading should
sit near 1.0 against its own table; a median below 0.8 means the alphabet/table is wrong (fix that, not
the threshold). If it is wrong for prose specifically, the model is out of domain and ladder step 2 or 3
in [03](03-RECOGNITION_CHALLENGES.md) is mandatory.

**Deliverable:** score histogram + a first pass at `advance_score`/`consecutive` for phrase-level locks.

**Result (run):** see [E3-TRACKING-structured](measurements/E3-TRACKING-structured.md). A full chapter
of Bulugh al-Marām tracks 12/12 matn with no unit error, 9/12 at 20%, 2/12 at 30% — and **zero** wrong
targets in every condition. The engine fails by going quiet, which is the designed failure.

### E3b — a hypothesis this plan got wrong (added after E3)

E3's cliff was attributed to granularity ("lock the whole matn ⇔ lock phrase by phrase"). Both trackers
were built and run on identical sessions: **the phrase-level tracker is worse at every noise level**
(9/12 vs 7/12 at 20%). Arbitrary 12-unit boundaries, a per-phrase recall bar and an extra switch rule
created three ways to stall where the coarse lock had one.

The recommendation in [04](04-ENGINE_AND_ARCHITECTURE.md) is retracted accordingly. What replaces it is
an open question: semantic boundaries at breath pauses, a tail-aware score, or the second listener —
each needs its own measurement, not an argument.

## E4 — How precise can an accusation be? (2–3 weeks, needs 5+ speakers and a teacher)

**Do:** collect sessions with deliberate wording changes (drop a word, swap a word, «قال» → «يقول») plus
sessions with authentic *variants* that are not mistakes. Run the guard chain: alignment + 0.80 heard
coverage + second listener + variant set.

**Measure:** accusation precision (teacher-adjudicated), variant false-positive rate.

**Kill criterion:** precision < 90% or variant false positives > 5% → **cut grading**. Ship position +
retrieval + "here is what I did not hear". That is a success of the study, not a failure of the project.

## What each outcome implies

| E1 | E2 | E3 | E4 | Decision |
|---|---|---|---|---|
| E1 | E2 | E3 | E4 | Decision | measured? |
|---|---|---|---|---|---|
| ✓ | ✓ | ✓ | ✓ | Build the full product (12–16 weeks) | E1/E2/E3 ✓, E4 pending |
| ✓ | ✓ | ✓ | ✗ | Position + retrieval; grading later (8–10 weeks) | **current position** |
| ✓ | ✓ | ✗ | – | Change the model; re-run E2–E3 before UI work | not triggered |
| ✓ | ✗ | – | – | Product becomes "choose the matn, engine follows inside it" | not triggered |
| ✗ | – | – | – | Corpus project first: 2–3 months of data work | not triggered |

## Cost (engineer-time, no salaries)

| Item | Estimate |
|---|---|
| E1 | 3 days |
| E2 | 5 days (incl. recording setup) |
| E3 | 4 days |
| E4 | 15 days (recruitment dominates) |
| **Total** | **~5–6 engineer-weeks** |

That is the price of knowing whether the idea is real. Building the app first costs three months and
teaches less.
