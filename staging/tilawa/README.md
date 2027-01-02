# staging/tilawa — أين أنا في المصحف؟ (whole-Quran localisation MVP)

Iqra's engine is handed a page and checks the words on it. This project asks the
inverse question on the same data: **given a stream of sounds and no idea where
it came from, which ayah is it, and where inside it?**

The assets are the app's own: `word_aligned_phonemes.json` (6,236 ayat, 311,886
units) and `mushaf.json`. No audio, no model, no build step.

| path | what it is |
|---|---|
| `quran_locator.py` | unit 3-gram retrieval (IDF) over the whole muṣḥaf, then the exact aligner from `wird/engine/aligner.py` inside the best candidates, mapped back to a position in the ayah |
| `tools/measure_quran.py` | the harness that produced every number in `docs/MEASUREMENTS-QURAN.md` |
| `app/server.py` + `app/index.html` | a live demo page: pick an ayah, a fragment shape and a damage level, watch the engine look |
| `docs/MEASUREMENTS-QURAN.md` | the table, including the abstention columns |
| `docs/ANSWER.md` | what Tilawa v5 and TinyASR are each good for, with the receipts |

## Headline

A 60-unit fragment of real Quran is localised to the right ayah **100%** of the
time with up to **40%** of its sounds damaged. A 40-unit mid-ayah fragment:
100%, with the position inside the ayah right 93–100% of the time. A two-word
fragment: 67–90%, and the engine **stays silent** rather than guess — when it
does answer, it is right 83–90% of the time.

That last property is the design rule this MVP adds: a page that jumps wrongly is
worse than a page that waits.

## Run it

```bash
python3 app/server.py --port 8000
python3 tools/measure_quran.py --trials 120 --out docs
```

Requires nothing but the Python standard library, and the assets that are already
committed in the app.
