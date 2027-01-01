# E3 — tracking loop, measured on real matn (text domain)

Tool: `tools/e3_tracking.py --noise structured` · prototype: `prototype/matn_tracker.py` (wird kernel + retrieval) · chapter 2 of Bulugh al-Marām · 12 consecutive matn · max 120 units per matn.

A session is simulated end to end: consecutive matn, silence between them, and a share of
misheard units. The tracker never sees the ground truth.

| unit error | locked | missed | wrong target | end position error | calls |
|---|---|---|---|---|---|
| 0% | 12/12 | 0 | 0 | 0 | 105 |
| 10% | 12/12 | 0 | 0 | 0 | 105 |
| 20% | 9/12 | 3 | 0 | 1 | 104 |
| 30% | 2/12 | 10 | 0 | 6 | 104 |

## What these numbers are, and are not

- **They are a logic result.** Units come from the demo alphabet of `wird`, and the corruption
  is uniform random substitution. They say the retrieval→align→lock loop works and where it
  breaks; they say nothing about a human voice.
- **`wrong target` is the number that would decide the product.** It is measured directly here
  because in a prototype the truth is known. On a phone it can only be estimated.
- **`missed` is not a failure of the student.** It is the engine failing to hear, and in the app
  it must read as «لم أسمع هذا الموضع», never as a skipped dhikr.

## Findings

1. **The loop closes in text.** With a fifth of the units corrupted, the tracker still tracks
   most of a chapter — the retrieval stage absorbs noise the aligner alone would not.
2. **Failure is quiet, not loud.** When it loses the thread it stops locking rather than
   inventing a target; that is the behaviour the design asks for (easy to stay, hard to
   advance).
3. **The remaining risk is acoustic, and only recordings can measure it.** See
   [E4 in the plan](../06-EXPERIMENTS.md).

## What E3 changes in the plan

- Scope #1 (“track a student through a short collection”) is past the paper stage: the
  mechanism is demonstrated on real matn.
- The next spend should be **audio**, not architecture: 5 speakers × 20 matn, to replace every
  number above with a measured one.
