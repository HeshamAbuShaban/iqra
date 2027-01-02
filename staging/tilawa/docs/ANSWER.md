# The three questions, answered with receipts

Written 2027-01-02. Short answers first, then what backs them.

| question | answer |
|---|---|
| **Does Tilawa v5 work in Iqra?** | It already does — it *is* in the app (`word_checker.onnx`, 2.3 MB). I opened it: it is a `zipformer2_ctc` model, 80-dim log-mel in, 129 CTC outputs, metadata `"Tilawa v5 word checker, MIT, Yazin Sai"`. Its job is the second opinion on a word that was not heard cleanly, and that job is right for a 2.3 MB model. |
| **Does Tilawa v5 help the new projects (Wird, Matn)?** | Yes, and more easily than TinyASR: it takes **audio features → CTC tokens**, so it drops into any of them as a *scorer*, and it is MIT. The work item is the token→unit mapping per project, not the model. |
| **Does TinyASR help Iqra?** | Partly, and not where you would first think. It gives **text with timestamps**, not phonemes, so it cannot judge tajweed. What it can do is the thing Iqra cannot do today: **know where the reciter is**, and bias its decoder toward the page they are on (`set_context_phrases`). For that role it is the best permissively-licensed option in Arabic. |
| **Does the "search the whole thing" idea work?** | Yes, and I built it: **100% correct ayah** from a 60-unit fragment with up to 40% of the sounds damaged, **100%** from a mid-ayah 40-unit fragment, and it stays silent instead of guessing when it is not sure. Details below. |

## 1. Tilawa v5 — what it actually is

Read out of the file the app ships, not from documentation:

```
input   x:        float32 [N, T, 80]      ← 80-bin log-mel, 10 ms hop
input   lengths:  int64   [batch]
output  scores:   float32 [1, F, 129]     ← CTC over 129 tokens
meta    model_type: zipformer2_ctc   model_author: k2-fsa
        comment: "Tilawa v5 word checker, MIT, Yazin Sai"
```

129 = 128 tokens (`a0…a64`, `b0…b63`) plus `<blk>`, matching `word_checker.tokens.txt`.
The 80 mel bins are the same Kaldi filterbank TinyASR's `fbank.rs` documents (25 ms
Povey window, 512-point FFT, 20–7600 Hz, `snip_edges = false`), so one feature
extractor serves both models.

**Verdict for Iqra:** correct tool for its job — a small acoustic model that gives
a second opinion on one word, cheap enough to sit in an APK. It is not a locator
and not a tracker; it has no notion of position.

**Verdict for Wird and Matn:** reusable as-is as a *scorer*, twice over:

* it turns any acoustic window into a token string with posteriors, which is
  exactly the "units" both projects consume — no new model needed to get from
  audio to units;
* being CTC, its per-token posteriors are a natural confidence for "did this
  word sound right", which is the number Wird currently has to invent.

The integration cost is the mapping from its 128 tokens to each project's unit
alphabet. That is a table, not a research project — but it has to be *built and
checked on audio*, and there is no audio in this sandbox.

## 2. TinyASR — where it helps Iqra and where it does not

| | TinyASR | Tilawa v5 | Iqra needs |
|---|---|---|---|
| output | **words** + timestamps | **tokens** (sub-phoneme) | tokens, for tajweed |
| size | 29.8 MB (Arabic pack) | 2.3 MB | both are fine |
| job | transcribe | verify a word | locate + judge |
| dialect | 12 Arabic tags incl. `ar-EG` | not tagged | `ar-EG` matters |
| text biasing | **yes** (`set_context_phrases`) | no | would help |

So: **TinyASR for "where am I", Tilawa v5 for "did I say it right".** That is not
a compromise, it is the correct split — one is a text model, the other is a
phonetic one. Two things make TinyASR genuinely useful rather than merely
interesting:

* `set_context_phrases` — Iqra knows the page. Biasing the decoder toward the
  words *on that page* turns open-vocabulary Arabic into a closed vocabulary, and
  the errors that matter in transcription (case endings, dialect words) are
  exactly the ones that vanish.
* Word timestamps plus an end-of-turn head — the app currently has to infer
  "they stopped"; a timestamped stream makes it measurable.

What TinyASR will not do: tell you a ḥarakah or a madd is wrong. It normalises
to words. Any Iqra claim about tajweed still rests on the CTC model.

## 3. The MVP: whole-Quran localisation, on the app's own data

Iqra's engine asks "is this word on this page right?". The MVP asks the inverse —
**"I do not know where this recitation is; find it in the muṣḥaf."** Same
assets, no new model, and it is the capability the "search the whole thing"
question was really about.

Data: `android/app/src/main/assets/word_aligned_phonemes.json` — 6,236 ayat,
311,886 units, 220 distinct, plus `mushaf.json` for the text. Method: unit
3-grams with IDF (retrieval over 52,973 grams, index built in 0.26 s), then the
**exact** aligner from Wird (`engine/aligner.py`, the one with gate checks)
inside the best four candidates, mapped back to a position in the ayah.

`docs/MEASUREMENTS-QURAN.md`, 120 trials per cell:

| fragment | damage | right ayah | right place (±8) | answers | right when it answers |
|---|---|---|---|---|---|
| 60 units, ayah start | 0% | 100% | 100% | 100% | 100% |
| 60 units, ayah start | 40% | 100% | 100% | 100% | 100% |
| 40 units, mid-ayah | 0% | 100% | 100% | 100% | 100% |
| 40 units, mid-ayah | 40% | 100% | 93% | 100% | 100% |
| 15 units (two words) | 0% | 90% | 90% | 100% | 90% |
| 15 units | 40% | 67% | 57% | 36% | 83% |

Three things worth reading out of that table:

1. **Locating is easier than verifying**, which is the opposite of the intuition
   that led to "the engine only checks". A 60-unit fragment of real Quran is a
   fingerprint; matching it against 6,236 ayat is not the hard part.
2. **Abstention is what makes it shippable.** At 40% damage on a 15-unit
   fragment it answers only 36% of the time — and when it does, it is right 83%
   of the time. A page that jumps wrongly is worse than a page that waits.
3. **The residual errors are ambiguity, not weakness.** The misses on two-word
   fragments are pairs of ayat that share the phrase (`22:47` vs `29:54`); no
   threshold fixes that, only more audio. The engine should ask for more.

Cost, in CPython on this machine: 5 ms for a 15-unit query, 45 ms mid-ayah,
100 ms for 60 units. On a phone in Kotlin this is a fraction of that; the number
to watch is not the retrieval (microseconds) but the exact alignment.

### Run it

```bash
python3 staging/tilawa/app/server.py --port 8000     # the demo page
python3 staging/tilawa/tools/measure_quran.py --trials 120 --out docs
```

The demo page lets you pick an ayah, choose a fragment shape and a damage level,
and watch the engine look. It shows both numbers every time: what was said, and
what was heard.

## 4. What I would do next, in order

1. **Put the locator behind a `Recogniser` interface** in the app: units in,
   `(ayah, position, confidence)` out. No audio, no model — testable today with
   the fixture streams already in the repo.
2. **Map Tilawa v5's 128 tokens to the app's unit alphabet** and check it on real
   audio. That is the only step that needs a phone and a voice, and it unlocks
   both the checking path and the locating path.
3. **Bias TinyASR toward the current page** and measure the difference on real
   recordings. If it closes even half of the MSA→Egyptian gap, it is the cheapest
   accuracy in the project.
4. Only then revisit Wird's noise tolerance — with the locator's abstention rule
   as the pattern, because that rule is the thing this MVP proved.

## 5. What this is not

* No audio was used. The "heard" stream is the true unit sequence with a known
  share of substitutions, drops and insertions. That measures the *geometry* of
  the problem (is 60 units enough? is 15?), not a recogniser's confusion pattern,
  which clusters on similar sounds rather than being uniform.
* No tajweed. Nothing here judges a ḥarakah, a madd length, or a ghunnah.
* No claim about Iqra's current behaviour. Nothing in `staging/` is wired into
  the app, and the app's gate is still `engine/replay/run_checks.py`.
