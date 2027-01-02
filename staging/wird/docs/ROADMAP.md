# Roadmap — with exit criteria, not dates

## Phase 0 — the kernel (done)

- [x] alignment kernel, contiguous span, heard/correct split
- [x] lock with consecutive windows, cooldown, minimum span
- [x] tracker with watermark, repetition, bounded band, jump-as-a-claim
- [x] corpus loader that refuses text without a citation
- [x] 36 executable checks; 4 gaps declared as SKIP

**Exit met:** `run_checks.py` exits 0 and a five-dhikr synthetic session plays through
(`python3 -m engine.replay.demo`).

## Phase 0b — noise tolerance (the open engine problem, 2027-01-01)

Measured, not suspected: at 10% unit error a whole session reaches 5 of 27 adhkar, because a
per-window 0.85 bar is missed by *correct* recitation 15-20% of the time and a session needs every
dhikr to latch (`docs/CALIBRATION-NOISE.md`).

- [ ] ordered, one-to-one, budgeted **coverage**: a monotone frontier over the expected units, spent
      audio bounded by the dhikr's own length. Not the rejected unordered union — see `LIMITS.md` §1b.
      Note: the first frontier attempt (85% coverage, 15% gaps, 1.6× budget) already fixed the ambient
      case but still advanced at 30% noise. The bar and the gap allowance have to be chosen *together*
      against a false-advance number, not against a fixture's opinion of what 30% should do.
- [x] ruled out the search: global search per window, and eager re-anchor, change nothing
      (`MEASUREMENTS-SEARCH.md`); the binding constraint is the "still the same dhikr" evidence rule
- [x] tried jumps on evidence rather than on quiet: no improvement (5% WER 18.5 → 17.3 of 27,
      15% 4.2 → 3.0), reverted. The per-window score is the wrong statistic for *recovery* too
- [ ] **the actual next change:** cumulative evidence over the pass (ordered, one-to-one, with a
      bounded gap allowance and a bounded audio budget), calibrated **jointly** against
      `MEASUREMENTS-WORDS.md` and the gate's 30%-noise fixture, which is the only instrument that
      reads both a real corpus and the safety rules
- [ ] its own checks first: 30% noise must still hold, ambient sound must still never complete,
      identical neighbours must still not double-count
- [ ] only then compare false-advance vs latch rate against the per-window bar on the same corpus

**Exit:** a 27-dhikr session at 10% unit error reaching 24+ adhkar with zero false advances, measured
by `tools/measure_adhkar.py`. Until then the honest claim is: clean sessions work, noisy ones do not.

## Phase 1 — a real alphabet (blocks everything else)

- [ ] choose model (Iqra's phoneme Zipformer; a general Arabic CTC model; a small fine-tune)
- [ ] dump the model's unit inventory → `data/alphabets/<model>-<version>.json`
- [ ] build `SpokenText` for the sample from that inventory
- [ ] record **one** correct recitation of each, measure `best_span().recall` against its own text

**Exit:** correct recitation scores ≥ 0.90 recall. If not, the table is wrong — do not tune thresholds.

## Phase 2 — real recordings, real numbers

- [ ] 10+ speakers × 5 adhkar × 3 conditions (quiet, street, mosque), plus whispered
- [ ] ground truth per window; audio never in Git
- [ ] sweep `advance_score × consecutive × cooldown`; plot false advance vs latch delay
- [ ] publish the numbers in `docs/MEASUREMENTS.md`, including the bad ones

**Exit:** false advance < 2%, latch delay < 1.5 s p95, repeat-count error < 1/100. If no point in the
sweep achieves it, write that down and change the product claim.

## Phase 3 — the corpus

- [ ] resolve licensing (can start immediately, in parallel)
- [ ] morning / evening / sleep corpora with verified references
- [ ] reviewer name and date per entry

## Phase 1b — one recogniser behind an interface (researched, not started)

- [x] survey the Arabic on-device options and verify licences
      (`staging/asr/docs/RECOGNISER-OPTIONS.md`); TinyASR leads: Apache-2.0,
      29.8 MiB Arabic pack, 12 dialect tags including `ar-EG`, context biasing,
      word timestamps
- [x] read the Arabic pack end to end in Python (`staging/asr/tools/inspect_tzf.py`):
      72.5M params, 795 tensors, 12,320 pieces, soft VAD thresholds (0.10/0.06)
- [ ] a `Recogniser` interface with a stub implementation that emits units from a
      fixture — testable in CI with no model, no phone, no audio
- [ ] TinyASR `ar-EG` behind a JNI shim, shipped as a 30 MB asset
- [ ] measure on real recordings before claiming anything

**Exit:** a session on real audio from a real person, with the numbers published
next to the simulated ones in `MEASUREMENTS-WORDS.md`.

## Phase 2b — retrieval (done, 2027-01-01)

- [x] `engine/retrieval.py`: unit 3-gram inverted index, IDF scoring, common-gram pruning
- [x] deterministic ties, empty-query safety, 5 gate checks
- [x] measured elsewhere: top-5 99.2% clean / 92.1% at 25% unit error over 8,984 matn
  (see the sibling study `matn/docs/measurements/E2-RETRIEVAL.md`)

**Exit met:** the module is in the gate, and its behaviour is measured on a corpus 400× larger than an
adhkar session.

## Phase 4 — the app (thin, and late on purpose)

- [ ] one screen: current dhikr, count, quiet progress bar
- [ ] no Next button; an explicit "skip" exists only as a recorded user action in settings
- [ ] local session record: what advanced, when, with what score (no network)
- [ ] battery/thermal: 20 minutes of recognition on a mid-range phone

**Exit:** a person says the morning adhkar with the phone in a pocket and finds the session recorded
correctly afterwards, on a mid-range device, without touching it.

## Explicitly not planned

- Grading tajweed, or telling a person a dhikr was wrong.
- Accounts, sync, social features.
- A "streak" that shames a missed day.
