# Limits — what this repository has *not* shown

Iqra's rule, kept: **never fake data**. A gate that prints green while the thing that decides success
is unmeasured is worse than no gate. This file is the debt list, and `run_checks.py` prints the same
items as SKIPs on every run.

## 1. There is no accuracy number here

`data/morning_sample.json` is a five-dhikr sample stamped `SYNTHETIC`. The replay feeds the engine
**units generated from the text itself**, with optional random corruption. That proves ordering,
counting, cooldown and watermark behaviour. It proves nothing about recognising a voice.

The honest sentence: *the logic is tested; the system is unmeasured.*

## 1a. Word-level noise is worse, and that is the shape a real recogniser has

`MEASUREMENTS-WORDS.md` applies errors to whole words instead of units, because
an ASR emits text: a dropped word removes a contiguous block of units, a
substituted word replaces it with another word's units. Three seeds per rate, 27
short adhkar (the seed set is in the tool; the spread matters more than the mean):

| word error rate | adhkar tracked | repeat counts right |
|---|---|---|
| 0% | 27.0 / 27 | 16 / 16 |
| 5% | 17.3 / 27 (15–20) | 5.0 / 16 |
| 9% | 10.0 / 27 (4–22) | 4.3 / 16 |
| 15% | 3.0 / 27 (2–4) | 1.0 / 16 |
| 31.6% | 0.3 / 27 (0–1) | 0 / 16 |

5% is TinyASR's best-case Arabic word error (FLEURS, read MSA); 31.6% is its
Egyptian colloquial figure. So even the best on-device Arabic recogniser we have
is not enough on its own — which is the engine's problem to fix, and it is why
`staging/asr/docs/RECOGNISER-OPTIONS.md` says: do not integrate a recogniser yet.

## 1b. The engine does not survive its own noise model for a whole session

Measured on the real morning corpus (27 short adhkar, `docs/MEASUREMENTS-ADHKAR.md`): a clean session
reaches 27/27 with 16/16 repeat counts correct. At **10% of units misheard it reaches 5/27**, at 20%
it reaches none.

`docs/CALIBRATION-NOISE.md` says why, and it is not a threshold that was set carelessly. At 10% unit
error a *correct* recitation still misses the 0.85 advance bar in 15-20% of windows. A session needs
all 27 latching, so even a zero false-advance design stalls: 0.85^27 ≈ 1%.

So the current design is honest but weak, and the fix is structural, not a nudge:

* a **coverage** rule (the pass has rendered 85% of the dhikr's units, whatever any one window scored)
  was implemented and **rejected**: on the gate's fixtures it advanced at 30% noise and let 200 units
  of ambient sound complete a short dhikr, because a union of matched positions ignores order and
  lets one heard repeated phrase cover every occurrence of it.
* an **ordered frontier** was implemented next: walk the expected units in order, allow at most 15%
  of them to be skipped as gaps, bound the audio spent to 1.6× the dhikr's length, and count the dhikr
  when 85% has been rendered. It fixed the ambient case (200 units of ambient sound no longer complete
  a dhikr) and **still advanced at 30% noise**. Two requirements pull against each other: at 10% error
  a correct recitation only renders ~90%, so the bar cannot go much above 0.85, and at 30% error a
  short dhikr still renders ~70% plus insertions, which reaches 0.85 once gaps are allowed.
* **taking jumps on evidence instead of on quiet did not fix it either.** Removing the "three
  quiet windows" gate so a candidate that meets its own evidence rule can take over changed 5% word
  error from 18.5 to 17.3 of 27 and 15% from 4.2 to 3.0 — inside the noise, and not up. Reverted.
  With the search result below, the conclusion is sharp: **the per-window score is the wrong
  statistic for both latching and recovery**, which is why every rule built on top of it moves
  nothing. Cumulative evidence is the only lever left, and it needs the joint calibration.
* **searching the whole corpus does not fix it.** Measured (`MEASUREMENTS-SEARCH.md`): band,
  eager re-anchor and search-every-window produce *identical* outcomes at 5% and 9% word error, while
  searching costs 1.6-2.7× the time. The mechanism, instrumented: the global search was offered 411
  windows in one stalled session and returned a candidate zero times, because a jump needs three
  consecutive **quiet** windows and adhkar share their vocabulary — audio from a later dhikr keeps
  scoring 0.5-0.6 against the wrong one, so `_quiet` resets and the engine never admits it is lost.
  The lever is the evidence rule for "still the same dhikr", not the search.
* so the next attempt has to **calibrate the bar and the gap allowance together against a measured
  false-advance rate**, not assert "must hold at 30% noise" as a fixture and then tune to it. The gate
  checks below are the requirements; the numbers in them are placeholders until Phase 2 supplies a
  real recogniser.
* the other half is unambiguous: this design needs the recogniser's unit error on adhkar at or below
  ~10%. If a real model does worse, the product claim changes, not the threshold.

## 2. The alphabet is a placeholder

`demo-ipa-lite-v0` maps Arabic letters to loose IPA-ish symbols. No idgham, no ikhfa, no qalqalah, no
madd lengths, no harakat. It exists so the pipeline runs with no model installed.

A shipping engine must generate its table from **the recogniser's own output units**, then re-measure.
Until then, every score computed here is about this table, not about Arabic.

## 3. Nothing has been recorded from a human

Minimum for any claim:

- 10+ speakers, both genders, ages 20–65;
- quiet room, street, mosque; with and without a face mask;
- fast and slow recitation, and the **quiet murmur people actually use** for adhkar — the hard case,
  because adhkar are whispered and whispering degrades every recogniser.

None of that exists here. It is the first task in [ROADMAP.md](ROADMAP.md).

## 4. The product number is unmeasured

The number that decides whether the idea works is **false advance rate**: how often the engine moves
while the person is still on the previous dhikr. `lock.py` is tuned by reasoning, not measurement.
Candidate targets, to be replaced by measurements rather than defended in a meeting:

| Metric | Target | Why |
|---|---|---|
| false advance | < 2% of dhikr | one eaten dhikr destroys trust in the count |
| missed advance (needs a nudge) | < 10% | there is no nudge in the design yet; that is why it matters |
| latch delay after last word | < 1.5 s p95 | longer feels broken even when it is correct |
| repeat-count error | < 1 in 100 for ٣×/٧× dhikr | counting *is* the act of worship |

## 5. The corpus is not shipped

Five adhkar, cited by collection and reference, with a note that the exact hadith numbers must be
verified against a canonical edition before any app ships. No intention here to publish a full
compilation: [CORPUS_AND_SOURCES.md](CORPUS_AND_SOURCES.md) explains why the licensing question is not
a formality.

## 6. Religious care

- This is a **tracker**, not a mufti and not a muqri'. It counts what it thinks it heard.
- A dhikr it cannot hear is **not** a dhikr the person did not say. That is why `SKIPPED` exists and
  `MISSED` does not exist in this codebase.
- Verification of texts and references is a human task with a named responsible person.
