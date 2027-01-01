# Limits — what this repository has *not* shown

Iqra's rule, kept: **never fake data**. A gate that prints green while the thing that decides success
is unmeasured is worse than no gate. This file is the debt list, and `run_checks.py` prints the same
items as SKIPs on every run.

## 1. There is no accuracy number here

`data/morning_sample.json` is a five-dhikr sample stamped `SYNTHETIC`. The replay feeds the engine
**units generated from the text itself**, with optional random corruption. That proves ordering,
counting, cooldown and watermark behaviour. It proves nothing about recognising a voice.

The honest sentence: *the logic is tested; the system is unmeasured.*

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
