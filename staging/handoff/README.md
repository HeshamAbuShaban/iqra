# Handoff — two projects parked inside the Iqra checkout

This directory is temporary by construction. It exists because the GitHub connection available to the
agent could push to existing repositories but was refused permission to create new ones
(`403 createRepository`). You asked to work in a branch of the open Iqra repo and separate the projects
later on your machine; this is that arrangement, made explicit.

| Directory | Project | Kind |
|---|---|---|
| `staging/wird/` | **وِرد** — hands-free tracking kernel for adhkar and awrad | working code + gate |
| `staging/matn/` | **متن** — feasibility study and prototype for hadith-matn memorisation | study + experiments |
| `staging/experiments/` | the measurement harness that produced every number in `matn/docs/measurements/` | scripts |

## Separating them

```bash
./staging/split-into-repos.sh           # writes ../adhkar-and-hadith-repos/{wird,matn}
./staging/split-into-repos.sh --push    # ...and creates both on GitHub
```

Each output directory is a fresh repository with a single root commit: **no Iqra history, no Iqra
files**. After it succeeds you can delete `staging/` from your working copy, and the branch that carried
it can be discarded.

## What must not happen

- Never merge this branch into `main`. `staging/` is not part of the app and must not ship in an APK.
- The gate of the app is still `engine/replay/run_checks.py`. Nothing here is evidence about Iqra, and
  nothing here should be read as a change to Iqra's behaviour.
