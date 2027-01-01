# What came from Iqra, and what was deliberately left behind

Iqra is a Qur'an memorisation app: 6,236 ayat, 604 pages, a phoneme-emitting streaming recogniser,
word-level verdicts, a 53-check gate. This repository borrows its *discipline*, keeps three of its
mechanisms, and throws away most of its product.

## Kept, with the reason

| Iqra | Here | Why it survives |
|---|---|---|
| `UnitAligner.kt` — pure Kotlin DP kernel, CI-executable | `aligner.ref_to_query` | Same problem: order-sensitive comparison of two unit sequences with a tie-break that must not drift |
| tie-break `sub > del > ins` | same, pinned by golden values in the gate | Iqra found reordering it silently rewrote verdicts |
| "heard" vs "correct" split | `coverage` vs `heard_coverage` | A substituted unit was attempted; only correct units may justify a claim |
| contiguous-span lesson (`RECOGNITION_ROOT_CAUSE`) | `best_span` (compact + recall) | A skipped passage scores 1.00 on a wide window; adhkar share phrases, so it is worse here |
| lock-on-sustained-evidence | `LockKernel.consecutive` | One frame is a tail, not a person |
| verdicts only *remove* blame | no accusation; `SKIPPED` not `MISSED` | Same ethics, applied to a tracker |
| gate = executable claims; SKIP is loud | `run_checks.py` | "A status is an accusation" |
| corpus-before-tuning | phase order in `ROADMAP.md` | Do not tune thresholds against an unvalidated alphabet |
| synthetic data must be labelled | `SYNTHETIC` in the data file and fixtures module | Never fake data |

## Left behind, with the reason

| Iqra | Why not here |
|---|---|
| 604-page mushaf navigation, page geometry | Adhkar are a short ordered list; there is no page to paint |
| tajweed verdict classes (madd, qalqalah, ghunnah, waqf) | This engine tracks *position*, not recitation quality. Grading a whispered dhikr in a bus is impossible and rude |
| WordChecker / second listener | There are no WRONGs to corroborate; the only hard decision is a positive one |
| per-word colouring UI | Nothing to colour: one dhikr and a count |
| downloadable Qur'an models gating | Out of scope; the engine takes units from whatever `Recogniser` the app provides |
| 26-hour Al-Dosari measurement corpus | Qur'an recitation, not adhkar; the equivalent (10+ speakers of adhkar) does not exist yet |

## The three mechanisms added here

1. **Watermark** — accepted evidence ends at an absolute stream position; only later audio can produce
   the next event. Without it a repeated dhikr counts itself from its own echo.
2. **Repetition state** — `COUNTED` vs `ADVANCED`, so ١٠٠× is a count, not a hundred skips.
3. **Bounded forward band + jump-as-a-claim** — a short text matches by accident more easily than a
   verse, so the engine looks two dhikr ahead at most, and a jump needs the evidence standard of an
   advance plus dominance over the current dhikr.

## File mapping

```
iqra/.../ml/UnitAligner.kt                 →  engine/aligner.py
iqra/docs/CORE_LOGIC.md (Detect→Decode→Judge→Move)  →  engine/tracker.py (Ingest→Locate→Decide→Emit)
iqra/docs/RECOGNITION_ROOT_CAUSE.md        →  engine/spoken.py
iqra/engine/replay/run_checks.py           →  engine/replay/run_checks.py (36 checks, same spirit)
```

Nothing in Iqra was modified to produce this repository.
