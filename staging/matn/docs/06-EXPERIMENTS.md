# Four experiments, 3–4 weeks, before any app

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
| ✓ | ✓ | ✓ | ✓ | Build the full product (12–16 weeks) |
| ✓ | ✓ | ✓ | ✗ | Position + retrieval; grading later (8–10 weeks) |
| ✓ | ✓ | ✗ | – | Change the model (ladder 2/3); re-run E2–E3 before UI work |
| ✓ | ✗ | – | – | Product becomes "choose the matn, engine follows inside it"; retrieval returns later |
| ✗ | – | – | – | It is a corpus project first: budget 2–3 months of data work |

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
