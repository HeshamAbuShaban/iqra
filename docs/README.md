# Documentation map

Read this map first, pick one row, then search and read only the slice you need.
The full `docs/` directory is about 9,800 lines; do not bulk-read it.

## Start here

| Document | Read when |
|---|---|
| [CORE_LOGIC.md](CORE_LOGIC.md) | Before touching recognition code. The six pipeline steps in plain English, plus the achieved / not-achieved table. Update it in the same commit as any change to those steps. |
| [PROGRESS.md](PROGRESS.md) | For a generated, dated ledger of measured progress. Check its commit/date before quoting it. |
| [CORE_GAPS.md](CORE_GAPS.md) | To rank what core work remains and what should not be built. |
| [DEVICE_TESTS.md](DEVICE_TESTS.md) | For the tests that only the phone and your voice can provide. |
| [TAJWEED_AND_MEMORISATION.md](TAJWEED_AND_MEMORISATION.md) | Before touching expected phonemes, waqf, madd or memorisation verdicts; records what the engine cannot judge. |
| [MAINTAINING.md](MAINTAINING.md) | To change the app and prove it: the gate, checks, model swap, tajweed rules, open defects. |
| [TODO.md](TODO.md) | For the live backlog and what is parked. |

## Engineering evidence and history

| Document | Read when |
|---|---|
| [LESSONS.md](LESSONS.md) | Before changing a threshold, metric or gate. |
| [DEFECTS_AND_METHOD.md](DEFECTS_AND_METHOD.md) | When a symptom looks familiar; catalogue with the instrument that caught each defect. |
| [HARNESS_FIDELITY_AUDIT.md](HARNESS_FIDELITY_AUDIT.md) | Before trusting an offline test result; harness-vs-device divergences. |
| [RECOGNITION_ROOT_CAUSE.md](RECOGNITION_ROOT_CAUSE.md) | For the recognition root-cause investigation. |
| [REVERSE_ENGINEERING.md](REVERSE_ENGINEERING.md) | Only for Tarteel's architecture and network endpoints. |
| [WORD_ALIGNMENT_4116.md](WORD_ALIGNMENT_4116.md) | Historical and resolved; kept because the reasoning error is instructive. |

## Search-only / answered / briefs

| Document | Status |
|---|---|
| [STATUS.md](STATUS.md) | 3,516-line chronological log. **Never read whole**; use `rg -n` for a specific fix or date and read only the matching slice. |
| [ASK_pause.md](ASK_pause.md) | Answered; points to `CORE_LOGIC.md` ("Pausing"). |
| [ASK_mic_bands.md](ASK_mic_bands.md) | Answered; only for mic spectrum work. |
| [VIDEO_BRIEF.md](VIDEO_BRIEF.md) | Explainer-video brief and prompt kit; not current app behaviour. |

`img/` holds documentation images. The recognition skill
`.opencode/skill/iqra-recognition/SKILL.md` routes engines, replay tools and the
gate contract; it is a map, not a mandate to read every document.
