# Handoff — two projects parked inside the Iqra checkout

This directory is temporary by construction. It exists because the GitHub connection available to the
agent could push to existing repositories but was refused permission to create new ones
(`403 createRepository`). You asked to work in a branch of the open Iqra repo and separate the projects
later on your machine; this is that arrangement, made explicit.

| Directory | Project | Kind |
|---|---|---|
| `staging/wird/` | **وِرد** — hands-free tracking kernel for adhkar and awrad | working code + gate |
| `staging/matn/` | **متن** — feasibility study and prototype for hadith-matn memorisation | study + experiments |
| `staging/matn/tools/` | the measurement harness that produced every number in `matn/docs/measurements/` | scripts |
| `staging/matn/prototype/` | two trackers built for E3/E3b: whole-matn lock, and the phrase-level variant that lost | prototype |
| `staging/asr/` | **the front-end question** — TinyASR read from its own model file, the recogniser survey, and what word error does to a session | research + tooling |
| `staging/tilawa/` | **whole-Quran localisation MVP** — find the ayah and the position from the sounds alone, on the app's real assets, with a live demo page | working MVP + numbers |
| `staging/mvp/` | **وِرد ومتن — the shippable slice** — text in, decision out: a live adhkar session over Wird's real engine (34 adhkar) and a hadith-matn checker over An-Nawawi's forty (42 records, Unlicense), with abstention. No ASR model, no downloads, page on `:8100` | working MVP + numbers |

## Separating them

```bash
./staging/split-into-repos.sh           # writes ../adhkar-and-hadith-repos/{wird,matn}
./staging/split-into-repos.sh --push    # ...and creates both on GitHub
```

Each output directory is a fresh repository with a single root commit: **no Iqra history, no Iqra
files**. After it succeeds you can delete `staging/` from your working copy, and the branch that carried
it can be discarded.

## What was actually done in here

- `wird`: 42 executable checks (up from 36): a unit n-gram retrieval index with five checks of its own,
  and an alphabet fix that came from running the demo table over 10,982 real hadith records
  (invisible Unicode marks, punctuation and numerals are editorial; foreign letters still raise).
- `matn`: four experiments built and run against an open dataset — E1 corpus separation and diacritics,
  E2 retrieval over 8,984 matn, E3 a full simulated session, E3b the phrase-level tracker that was
  recommended in the plan and **measured worse**. Numbers in `matn/docs/measurements/`.

## What must not happen

- Never merge this branch into `main`. `staging/` is not part of the app and must not ship in an APK.
- The gate of the app is still `engine/replay/run_checks.py`. Nothing here is evidence about Iqra, and
  nothing here should be read as a change to Iqra's behaviour.
