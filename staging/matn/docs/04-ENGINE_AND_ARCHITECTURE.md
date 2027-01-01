# Engine and architecture — what transfers, what must be new

The sibling project [wird](https://github.com/HeshamAbuShaban/wird) already carries Iqra's core: one
alphabet, contiguous-span alignment, a lock that needs sustained evidence, a watermark that stops
echo-counting. Hadith reuses all of it — and needs **one new stage** plus two policy changes.

## The one new stage: retrieval before alignment

Adhkar: "which of these 20 dhikr is this?" → bounded forward band.
Hadith: "which of these 1,400 matn is this?" → the band is meaningless. Searching every matn each window
is O(corpus), and a lucky match jumps a hundred hadith.

```
units ──► RETRIEVE (coarse, top-k) ──► ALIGN (exact, k candidates) ──► LOCK (sustained) ──► POSITION
          unit 3-gram inverted index      best_span / DP per matn        streak + watermark
```

| Retrieval design | How | Cost | Expected |
|---|---|---|---|
| **Unit n-gram inverted index** (start here) | index 3-grams of units → posting lists → weighted overlap (BM25-ish) | ~1 day, ms per query | top-5 ≥ 95% on a decent transcript |
| Character n-gram + fuzzy | tolerant of insertions | +1 day | better under noise |
| Embedding/vector search | small encoder over unit strings | days + model size | unnecessary for 2M units |
| Hybrid | n-gram candidates → DP re-rank | +2 days | the shipping choice |

The retrieval stage is **also the whole product for "which hadith is this?"** (scope #3), so it is not a
detour: it is the feature users notice first.

## What transfers unchanged

| From wird | Reuse | Note |
|---|---|---|
| `aligner.ref_to_query` + `coverage` / `heard_coverage` | as-is | the DP kernel is text-agnostic |
| `best_span` (compact contiguous span) | as-is | still the defence against "coverage somewhere" |
| `LockKernel` (consecutive + cooldown) | as-is | thresholds need re-measurement for longer texts |
| watermark | as-is | identical-neighbour protection for duplicated matn |
| `SpokenText` alphabet tagging | as-is | same hard-error rule |
| gate design (executable checks, loud SKIPs) | as-is | add retrieval + segmentation checks |
| "never accuse" policy | as-is, stricter | [08](08-RISKS_AND_ETHICS.md) |

## What must be new or changed

### 1. Hierarchical position, not a single index
```
collection → book → chapter → occurrence (matn) → phrase index
```
A session belongs to a chapter (usually), so the band applies at chapter level and the global position
is derived. Chapter jumps are explicit user choices, never inferred.

### 2. ~~Phrase-level alignment inside a matn~~ — **built, measured, rejected**
The plan said: split each matn into 3–12 unit phrases and advance phrase by phrase, as Iqra advances
word by word. It was built (`prototype/phrase_tracker.py`) and run against the coarse lock on identical
sessions: **it is worse at every noise level** (7/12 vs 9/12 matn locked at 20% unit error).

Why: arbitrary 12-unit cuts, a per-phrase recall bar, and a switch rule on the first phrase add three
independent ways to stall, while the coarse lock accumulates one score over the whole matn. A coarse,
accumulating decision is more forgiving than a chain of small ones.

What replaces it is open, and each option needs its own experiment before it becomes a recommendation:
semantic boundaries at breath pauses (needs audio), a tail-aware score that credits reaching the end of
the matn, or the second listener from Iqra. Do not resurrect the phrase plan without a number.

### 3. Variant sets
Each occurrence carries `accepted_variants[]` (edition + the teacher's assignment). The tracker aligns
against all and keeps the best `best_span`. A difference between two variants is never a mistake — the
*absence* of a match in every variant may become a question.

### 4. Two modes with different evidence standards
| Mode | Purpose | Standard |
|---|---|---|
| **Track** (default) | position + what was not heard | lock-level, forgiving, no per-word claims |
| **Test** (opt-in) | "did I keep the wording?" | second listener + 0.80 heard guard + variant set; output is a *question* |

Never mix them in the same counter — that is what makes accuracy unmeasurable.

### 5. A sanad-tolerant front region
Open the alignment with a free prefix that can absorb the chain (or its absence): the student may say
«عن عمر» or skip to «قال رسول الله ﷺ». Implement as `openStart`, mirroring Iqra's second-listener API.

### 6. Latency and on-device budget
| Item | Target |
|---|---|
| audio frame → units | < 300 ms |
| retrieval over 2M units | < 20 ms |
| alignment of k=5 candidates | < 30 ms |
| UI latch after last phrase | < 1.5 s p95 |
| model + index size | < 120 MB, offline |

## Reference architecture (Android, Kotlin)

```
 AudioRecord ─► VAD/SpeechGate ─► Recogniser (sherpa-onnx / CTC) ─► units
                                                                    │
                                       MatnIndex (mmap, no server) ─► Retrieve top-k
                                                                    │
                                       Align+Lock (ported kernel) ─► position + events
                                                                    │
                                         UI: one screen, a count, a quiet progress bar
```

Everything except the microphone and the model is pure logic and must be runnable in CI, as in
`wird/engine/replay/run_checks.py`. If a claim about behaviour cannot be executed in a test, it is not a
claim yet.

## Interfaces (draft)

```kotlin
interface Recogniser { fun hear(audio: ShortArray): List<String> }      // same as Iqra
interface MatnIndex   { fun search(units: List<String>, k: Int): List<Scored<OccurrenceId>> }
interface HifzTracker {
    fun feed(units: List<String>): List<HifzEvent>   // PhraseHeard / PhraseUnheard / Moved / SessionEnd
    fun snapshot(): TrackerState                     // position, phrase, watermark
}
```

Note what is missing on purpose: no `advance()`, no `next()`, no `markWrong()`. The engine moves on
evidence; a manual advance is a separate, recorded user action at the app layer.
