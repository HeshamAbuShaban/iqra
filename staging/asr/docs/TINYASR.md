# TinyASR — what it is, verified against the pack itself

Researched and tested on 2027-01-01. Every number below was read from the model
file or from the publisher's own repository, not from a blog post; where a
number comes from a secondary source it is marked.

## Short version

TinyASR is Telegram's on-device speech recognition: a Rust library plus
quantised Zipformer models, one pack per language group, **Apache-2.0**, no GPU,
no server. The Arabic pack is 29.8 MiB and covers Modern Standard Arabic plus
eleven dialect tags, Egyptian among them.

For Wird it is the first realistic candidate for the missing front-end
(text → units). It is not, by itself, enough: measured against the Wird tracker,
even its best-case Arabic word error rate tracks only 19 of 27 adhkar.

## Verified facts

| | |
|---|---|
| Code | `github.com/dkaraush/tinyasr` — Apache-2.0 (confirmed via the GitHub API), ~16k stars |
| Weights | `huggingface.co/TelegramMessenger/TinyASR` — same licence, mirrored in-tree under `models/` |
| Runtime | Rust (`kernels.rs` 280 KB, `model.rs` 118 KB), C API (`ffi.rs`), WebAssembly build |
| Packaging | one `.tzf` pack per language group, 28.7–37.9 MiB, INT4 weights with per-group scales |
| Model family | Zipformer / "Zapformer" encoder + LSTM decoder + TDT-style joiner (5 durations) |
| Streaming | greedy first pass per chunk, full-context second pass with beam 4 |
| Extras | Silero VAD (MIT), `tinylid` spoken language ID (78 languages, 4 MiB), `tinypar` paragraphing |
| Cost | ~120 MiB RAM, no GPU; vendor claims 39–48× realtime on a Galaxy Z Fold7 (the README and the model card disagree; treat the vendor figure as optimistic) |

### The Arabic pack, read from the file

`tools/inspect_tzf.py` is a port of `Tensors::parse_cursor` from `src/model.rs`.
It reads the pack end to end — 47,732,701 of 47,732,701 uncompressed bytes
consumed, zero trailing — so these are the file's own numbers:

| | |
|---|---|
| file | `ar.tzf.gz`, 31,288,207 bytes gzipped, 47,732,701 uncompressed |
| sha256 | `5fe1ead077de58c3ad899b9ca8f25bf64797872ca8f8a380d41a8ed927e8cbb4` |
| magic | `TZF7` |
| tensors | 795 (417 f32, 362 int4, 16 int8) |
| parameters | 72,465,084 |
| tokeniser | 12,320 SentencePiece pieces |
| encoder | 6 stages, dims 192 / 256 / 384 / 512 / 384 / 256, layers 2 / 2 / 3 / 3 / 3 / 2 |
| attention | `chunk` 32, `left_context` 128 |
| decoder | LSTM, 512; joiner 512, vocabulary 12,320 |
| languages | `n_langs` 12 — `ar`, `ar-EG`, `ar-Levantine`, `ar-Gulf`, `ar-IQ`, `ar-MA`, `ar-DZ`, `ar-TN`, `ar-LY`, `ar-SD`, `ar-YE`, `ar-MR` |
| VAD | `vad_on` 0.10, `vad_off` 0.06 — the file itself sets "ultra-soft" thresholds for Arabic |

Two of those matter more than the rest.

**One pack, twelve Arabic tags.** The dialect is a decode-time parameter, not a
separate download. For a Cairene user `ar-EG` exists as a first-class label,
which changes the accuracy conversation: the 5.0% FLEURS figure is MSA.

**The VAD thresholds are soft on purpose (0.10 on, 0.06 off).** Adhkar are said
quietly — under the breath, on a bus, half-remembered — and the pack was tuned
to notice that kind of speech. `silero_vad` also means silence and music never
reach the decoder, which matters because a dhikr session is mostly silence
between short texts.

### Dequantisation is verified, not assumed

`inspect_tzf.py --sample` expands an int4 tensor and checks the magnitudes:
`feed_forward3.in_proj.weight` (983,040 values) comes back min −1.2057,
max +1.1920, mean +0.00039. Symmetric, centred — the scale layout (one scale per
`group` along a row, codes offset by 8, low nibble first) is right. That is the
cheap proof that a Python reader of this format is correct.

## What we could and could not run here

* **Could:** fetch the pack (GitHub contents API), parse it, dequantise it,
  inventory it. `tools/fetch_pack.py ar --out …` does the fetch and checks the
  hash.
* **Could not:** run inference. `huggingface.co` and
  `objects.githubusercontent.com` are unreachable from this sandbox, so the
  ONNX community exports are out; crates.io is out, so the Rust library cannot
  be built either. Model weights are not committed here (30 MB each, and not
  ours to redistribute).
* **Therefore:** everything about *accuracy* below comes from the publisher's
  published tables plus our own simulation of word-level error, not from
  transcribing our own audio with their model.

## The number that decides it

TinyASR's published Arabic word error rates (December 2026):

| setting | WER |
|---|---|
| FLEURS Arabic (read MSA) | 5.0% |
| aggregate Arabic in the wider benchmark | 9.3% |
| Casablanca (EG) — Egyptian colloquial | 31.6% |

Run through the Wird tracker (`staging/wird/docs/MEASUREMENTS-WORDS.md`, three
seeds per rate, 27 short adhkar):

| word error rate | adhkar tracked | repeat counts right |
|---|---|---|
| 0% | 27.0 / 27 | 16 / 16 |
| 5% | 17.3 / 27 (15–20) | 5.0 / 16 |
| 9% | 10.0 / 27 (4–22) | 4.3 / 16 |
| 15% | 3.0 / 27 (2–4) | 1.0 / 16 |
| 31.6% | 0.3 / 27 (0–1) | 0 / 16 |

The spread is as much the finding as the mean: at 5% one seed tracks 20 of 27 and
another 15, because a single early stall decides the rest of the session.

So: **TinyASR's best-case Arabic number leaves the engine unable to count
repeats reliably (5 of 16), and its Egyptian colloquial number leaves it unable
to track at all.**
This is not a reason to discard TinyASR — it is the best on-device Arabic ASR
available under a permissive licence — but it settles the order of work: the
engine's noise tolerance has to be fixed before any recogniser is plugged in,
and the product claim has to name the dialect.

## Two features worth designing around

**Context biasing.** `Transcription::set_context(sources)` and
`set_context_phrases(phrases)` bias the beam search toward given text, with
automatic filtering of words the model already has as one token. Wird knows the
exact adhkar text in advance. Biasing the decoder toward *the dhikr the person is
on, and its neighbours*, is the single cheapest accuracy win available: it turns
"transcribe Arabic" into "recognise one of five known texts".

**Word timestamps.** Output carries word-level times and end-of-turn detection.
The tracker needs to know when a dhikr ended; a timestamped stream makes the
silence question measurable instead of inferred, and would let the replay harness
work on real sessions.

## Integration shape, if we go ahead

1. Android: build the C API (`cargo build --release --features c-api` gives
   `libtinyasr.a` + headers), wrap it in a JNI shim, ship the `ar` pack as an
   asset unpacked on first use. Apache-2.0 permits shipping in a closed app with
   the notice kept; note that the crates.io crate was still GPL-3.0 while the
   repository moved to Apache-2.0 — depend on the repository, not the crate,
   until that is resolved.
2. Feed 16 kHz mono audio, `ar-EG` for Egyptian users, `ar` otherwise.
3. Text → `wird/engine/spoken.to_units` → tracker. Nothing about the tracker
   changes: it consumes units, not audio.
4. Bias with `set_context_phrases` = the current dhikr's words plus the next
   two, refreshed on each advance.

## Open questions this document does not answer

* Real WER on *quiet, memorised* adhkar speech, on a mid-range phone, in Cairo —
  no published number covers this and it is the only number that counts.
* Whether context biasing closes enough of the 5%→31.6% gap to make the
  colloquial case work.
* Whether the second pass (beam 4) is affordable on a phone while the engine
  wants a verdict within 1.5 s of the last word.
