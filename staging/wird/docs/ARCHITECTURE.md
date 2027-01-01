# Architecture

Five small modules and one gate. No Android, no audio, no model in this repository — by design, so the
logic can be executed on every push instead of hoped for on a device.

```
                 units since last call                position + evidence
  Recogniser ───────────────────────► Tracker ───────────────────────────► UI / record
  (outside)                          │
                                     ├── buffer (rolling, ≥ longest dhikr)
                                     ├── watermark (only new audio counts)
                                     ├── best_span per candidate in band
                                     ├── LockKernel per dhikr (streak + cooldown)
                                     └── events: COUNTED / ADVANCED / SKIPPED / FINISHED
```

| Module | Responsibility | Cannot |
|---|---|---|
| `spoken.py` | Arabic text → units, tagged with the alphabet that produced them | know about audio, positions, or a person |
| `corpus.py` | ordered dhikr list; every entry cited; rejects mixed alphabets | accept text without a source |
| `aligner.py` | DP alignment, coverage, heard-vs-correct, compact contiguous span | move any state |
| `lock.py` | one window of evidence → NONE / PROGRESS / COMPLETE | know where it is in the session |
| `tracker.py` | position, repetition index, watermark, forward band, event log | judge a person, accuse, or go back |

`aligner` and `lock` are pure; `tracker` holds the only mutable state and it is serialisable
(position, repeat_index, watermark, buffer).

## The pipeline for one window

1. **Ingest.** New units are appended to the rolling buffer; the buffer is trimmed to
   `longest dhikr + margin`, updating `buffer_start` so absolute indices stay meaningful.
2. **Restrict.** Everything before the watermark is discarded. This is the rule that makes repetition
   counting honest.
3. **Locate.** `best_span` for the current dhikr and for at most `resync_band` dhikr ahead.
4. **Decide.** The current dhikr's `LockKernel` sees `(score, span length)`; ahead candidates only
   accumulate a jump streak, and a jump also requires the current dhikr to be quiet or dominated.
5. **Emit.** `COUNTED`, `ADVANCED`, `SKIPPED`, `FINISHED` — each with score, span and window index.
6. **Record.** `Tracker.record()` returns the evidence trail; it never contains a judgement.

## Interface with a future app

```kotlin
interface Recogniser {                 // same shape as Iqra's
    fun hear(audio: ShortArray): List<String>   // units, in the pinned alphabet
}
tracker.feed(recogniser.hear(chunk)).forEach { ui.show(it) }
```

The app owns microphone, VAD, model, screen. The engine owns whether the position moved, and why.

## Budgets

| Concern | Now | Target |
|---|---|---|
| units buffered | longest dhikr + 8 | same |
| candidates per window | 1 + resync_band | 1 + 2 |
| `best_span` cost | O(window × dhikr²) ≈ 10⁴ ops | fine on a phone |
| full replay (62 windows) | < 1 s in CPython | gate budget 10 s |

Cost depends on the window and the length of the dhikr being checked, never on the size of the book.
