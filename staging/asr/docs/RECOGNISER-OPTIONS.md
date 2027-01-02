# Arabic recognisers worth considering, and what each costs us

Written 2027-01-01, for one question: **what turns a quiet human voice saying an
adhkar into the unit stream `wird/engine/tracker.py` consumes?**

Every option below was checked for licence, size and Arabic accuracy at the time
of writing. Numbers marked *(secondary)* come from publisher tables quoted by
third parties, not from a run of our own; nothing here has been run on our audio,
because there is no audio yet.

## The table

| engine | licence | Arabic support | size | on-device | streaming | what it would cost us |
|---|---|---|---|---|---|---|
| **TinyASR** (Telegram) | Apache-2.0 (repo, verified) | yes — 12 tags incl. `ar-EG`; FLEURS 5.0% *(secondary)*, Casablanca EG 31.6% *(secondary)* | 29.8 MiB pack, ~120 MiB RAM | yes, CPU only | yes (greedy pass + full-context second pass) | Rust/C build, JNI shim, one 30 MB asset. Best licence/accuracy/size trade in this list |
| **Whisper** (Small / Large-v3) | MIT | yes, weaker than TinyASR on Arabic *(secondary: 28.0% vs 5.0% on FLEURS Small)* | 488 MB / 3.1 GB | Large is not; Small is marginal on phones | no (30 s windows) | far too big for a phone app, and worse in Arabic — useful only as a reference decoder on a laptop |
| **Google ML Kit** (on-device ASR) | proprietary, free to use | limited Arabic on-device coverage | ~50 MB *(secondary)* | yes | yes | closed, no control over the model, no context biasing, no timestamps we can rely on |
| **Apple Speech** | proprietary | Arabic exists, quality varies *(secondary)* | ~182 MB *(secondary)* | yes | yes | iOS only; irrelevant for an Android-first app |
| **Vosk** (Kaldi) | Apache-2.0 | Arabic models exist; accuracy on MSA read speech only | 40 MB–1.3 GB depending on model *(unverified)* | yes | yes | old acoustic models, no dialect tags, but the most permissive fallback |
| **sherpa-onnx** (k2-fsa) | Apache-2.0 | runs Zipformer/Conformer ONNX; Arabic requires a model we do not have | runtime ~20 MB + model | yes | yes | it is a *runtime*, not a model: usable as the execution engine for an ONNX export of TinyASR's Arabic pack |
| **HF Arabic ASR** (various) | mixed, often CC-BY-NC | yes | 300 MB+ | rarely | rarely | licences usually forbid shipping; large; wrong shape for a phone |

## Why TinyASR leads

1. **Licence.** Apache-2.0 covers code and weights, confirmed from the repository
   itself. Whisper is MIT and Vosk Apache-2.0 too, but neither gives a 30 MB
   model with this accuracy in Arabic.
2. **Dialect tags.** `ar-EG` is a first-class label in the same pack, and the
   file's own VAD thresholds (0.10 on / 0.06 off) are tuned for soft speech.
   Adhkar are said quietly; a VAD tuned for dictation clips them.
3. **Context biasing.** `set_context_phrases` lets us bias the decoder toward
   the adhkar text we already know. No other option in the table offers that
   under a permissive licence.
4. **Shape.** Word timestamps and an end-of-turn head are exactly what the
   tracker needs to stop guessing about silence.

## What TinyASR does *not* solve

Our own measurement (`staging/wird/docs/MEASUREMENTS-WORDS.md`, three seeds per
rate, 27 adhkar): at 5% word error — TinyASR's best Arabic figure — the tracker
tracks 17.3 of 27 adhkar and gets 5.0 of 16 repeat counts right. At the Egyptian
colloquial 31.6% it tracks 0.3 of 27.

So the recogniser is not the whole gap. Two independent things must be true:

* the recogniser's word error on **quiet, memorised adhkar** must be well under
  10%, and the dialect matters more than the model card suggests; and
* the engine must stop needing every dhikr to latch first time
  (`wird/docs/ROADMAP.md` Phase 0b).

## Decision

Do not integrate a recogniser yet. Do, in this order:

1. fix the engine's noise tolerance and prove it with the word-level harness;
2. then build the TinyASR `ar-EG` path behind a `Recogniser` interface, with a
   stub that emits units so the app plumbing is testable without the model;
3. measure on real recordings from real people (Phase 2) and publish the number,
   including the bad ones.

The one thing not to do is pick the recogniser by its headline WER on read MSA
and then discover in Cairo that the product does not work.
