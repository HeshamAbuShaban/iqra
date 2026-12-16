# The ledger — Iqra, measured

_Generated 16 December 2026 from `main@a914979`._

The visual version is [`dashboard/index.html`](../dashboard/index.html).
This page is the same numbers in a form GitHub can read.

## The headline

| | |
|---|---:|
| Commits | 391 |
| Tagged builds | 3 |
| Days | 112 |
| Pulled sessions | 41 |
| Words heard | 12,996 |
| Words decided (correct + wrong) | 10,490 |
| Accuracy where decided | 94.7% |
| Coverage of everything heard | 76.5% |
| Gate checks | 50 |
| Gate failures | 0 |
| Mutations across checks | 31 |
| Kotlin lines | 27,562 |
| Python lines | 23,392 |
| Documentation | 115,892 words in 50 files |

Accuracy is correct ÷ (correct + wrong). Coverage is correct ÷ everything heard.
A word the engine could not hear is counted as unheard, never as zero.

## Recognition by build

| Build | Sessions | Heard | Correct | Wrong | Unheard | Accuracy | Coverage | Pace |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| #249 | 4 | 878 | 683 | 25 | 170 | 96.5% | 77.8% | 72 |
| #254 | 1 | 0 | 0 | 0 | 0 | — | — | 70 |
| #258 | 5 | 2,017 | 1,437 | 111 | 469 | 92.8% | 71.2% | 66 |
| #260 | 3 | 254 | 199 | 10 | 45 | 95.2% | 78.3% | 60 |
| #262 | 1 | 29 | 26 | 1 | 2 | 96.3% | 89.7% | 41 |
| #271 | 1 | 36 | 26 | 1 | 9 | 96.3% | 72.2% | 41 |
| #272 | 1 | 333 | 322 | 4 | 7 | 98.8% | 96.7% | 62 |
| #336 | 25 | 9,449 | 7,245 | 400 | 1,804 | 94.8% | 76.7% | 95 |

## The gate

50 passed, 0 failed, 0 skipped in 234s on 16 December 2026.

- 50 checks: 42 run anywhere, 7 need the gated dumps.
- 31 mutations across 4 checks.

| Surface | Checks | Mutants |
|---|---:|---:|
| Engine | 22 | 6 |
| Record | 10 | 0 |
| Reader | 12 | 25 |
| Text | 2 | 0 |
| Tooling | 4 | 0 |

## Recent builds

| Date | Build | Subject |
|---|---|---|
| 9 Dec | build 381 | fix(replay): treat the table's two conjunction spellings as one word |
| 8 Dec | build 378 | reader: drop resumeLastRead, the dead half of the double resume jump |
| 5 Dec | build 361 | Regenerate the ledger from main@5f24544 |

## Still open

- **STATUS.md** — 0. Ground truth on the WRONG verdicts — ask the user
- **STATUS.md** — 1. Page turn at a surah end — still not right
- **STATUS.md** — not verified on device
- **CORE_GAPS.md** — THE BIGGEST CORE GAP — the app judges tilawah; the memoriser's job is muraja'ah
- **CORE_GAPS.md** — What it handles poorly (measured, open)
- **CORE_GAPS.md** — Ranked recommendations (core work, in order)

## The documents

| Document | Words | Last touched |
|---|---:|---|
| [`README.md`](../README.md) | 1,799 | 8 Dec |
| [`docs/STATUS.md`](../docs/STATUS.md) | 28,494 | 16 Dec |
| [`docs/CORE_LOGIC.md`](../docs/CORE_LOGIC.md) | 8,406 | 16 Dec |
| [`docs/CORE_GAPS.md`](../docs/CORE_GAPS.md) | 1,351 | 1 Dec |
| [`docs/TODO.md`](../docs/TODO.md) | 5,410 | 1 Dec |
| [`docs/LESSONS.md`](../docs/LESSONS.md) | 2,677 | 31 Oct |
| [`docs/DEFECTS_AND_METHOD.md`](../docs/DEFECTS_AND_METHOD.md) | 6,951 | 5 Oct |
| [`docs/MAINTAINING.md`](../docs/MAINTAINING.md) | 1,537 | 10 Dec |
| [`docs/DEVICE_TESTS.md`](../docs/DEVICE_TESTS.md) | 547 | 1 Nov |
| [`docs/REVERSE_ENGINEERING.md`](../docs/REVERSE_ENGINEERING.md) | 3,099 | 19 Oct |

---

Session numbers come from the pulled record files, deduplicated by start time and
build. The app's on-device history is larger and is not uploaded. The gate is run
separately; this page records the last log beside the checkout.
