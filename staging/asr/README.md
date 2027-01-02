# staging/asr — the front-end question

Wird's engine consumes *units* (an alphabet of loose IPA-ish symbols). Something
has to turn a quiet human voice into that stream. This directory is the work on
that question: what recognisers exist for Arabic, what they cost, whether we can
read their model files, and what accuracy the engine actually needs.

Nothing here is wired into the app. It is research with receipts.

## Contents

| path | what it is |
|---|---|
| `tools/inspect_tzf.py` | reads a TinyASR `.tzf` pack (port of `Tensors::parse_cursor` from the Rust source) and prints architecture, tensor inventory, tokeniser size, and can dequantise a tensor to check the scale layout |
| `tools/fetch_pack.py` | fetches a pack through the GitHub contents API and verifies its sha256 (Hugging Face is unreachable from this sandbox; the packs are mirrored in the repo) |
| `docs/TINYASR.md` | the fact sheet: verified licence, the Arabic pack read from the file (72.5M params, 12 dialect tags, soft VAD thresholds), and what it would take to integrate |
| `docs/TINYASR-AR-PACK.md` | generated inventory of `ar.tzf.gz` — every setting, the largest tensors, the dequantisation check |
| `docs/TINYASR-AR-PACK.json` | the same, machine-readable: all 795 tensors with shapes and offsets |
| `docs/RECOGNISER-OPTIONS.md` | TinyASR vs Whisper vs ML Kit vs Apple vs Vosk vs sherpa-onnx, with licences and the honest cost of each |
| `docs/SEARCH-NOT-VERIFY.md` | the design argument that came out of this: stop assuming a position, search the corpus, and bias the decoder toward known text |

Weights are not committed. `tools/fetch_pack.py ar --out /home/user/data`
recreates the exact file (31,288,207 bytes,
`sha256 5fe1ead077de58c3ad899b9ca8f25bf64797872ca8f8a380d41a8ed927e8cbb4`).

## Status

* Read and verified: the Arabic pack, end to end, in pure Python.
* Not run: inference. `huggingface.co`, `objects.githubusercontent.com` and
  crates.io are unreachable here, so neither the ONNX exports nor the Rust
  library can be built in this sandbox.
* Measured instead: what word error rates do to the tracker
  (`staging/wird/docs/MEASUREMENTS-WORDS.md`). At 5% WER — TinyASR's best MSA
  figure — 17.3 of 27 adhkar are tracked; at the Egyptian colloquial 31.6%, 0.3.

## The next honest step

A `Recogniser` interface in the app with two implementations: a stub that replays
a fixture's units (testable in CI today), and the TinyASR `ar-EG` path behind a
JNI shim. Then real recordings, then the numbers.

## Reference sources

`vendor/tinyasr-src/` keeps the eight Rust files we actually read (format reader,
fbank, session, file, text, onnx, lib, compat) at upstream commit
`82df8aaa266baacd80f54f80459028dd24e55b31`, Apache-2.0, so the port in
`tools/inspect_tzf.py` can be checked without network access. Nothing imports
them; they are reference, not build input.
