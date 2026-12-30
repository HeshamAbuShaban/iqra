# Iqra metrics report

`metrics/iqra/collect.py` reads real measurement evidence for Iqra, computes
every displayed number in code and writes `data.json`. `metrics/kit/build.mjs`
turns that JSON into `report.html` beside it (one offline file).

Current snapshot: `data.json` + `report.html` generated 2026-12-30 at `HEAD`
`9cb58c2`, from gate and unit-test evidence captured 2026-12-29, all 94
pulled phone sessions (including build `#413`) and the current simulator
evidence. No numbers are typed by hand. The collector reads the committed tree
at that revision, so the metrics commit that follows this snapshot is not
counted in its codebase figures; re-run the collector at a later revision to
refresh.

## Files

- `collect.py` — evidence readers, validation cross-checks, progress/readiness assembly.
- `data.json` — schema v1 payload (also embedded verbatim in `report.html`).
- `report.html` — single-file offline report (build with `metrics/kit`).
- `metrics/kit/` — generic renderer / validator / verifier / tests.

## Evidence read (default paths)

| Source | Default path | What is used |
| --- | --- | --- |
| Gate log | `/tmp/opencode/metrics-gate.log` | `PASS`/`SKIP`/`FAIL` lines + summary footer; run of `engine/.venv-replay/bin/python engine/replay/run_checks.py` at `9cb58c2`, 314s, 53 passed / 0 skipped / 0 failed of 53 |
| Unit-test JUnit XML | `/tmp/opencode/metrics-junit/TEST-*.xml` | 15 classes, 170 tests, 0 failures, 0 skipped, 10.65 s summed test time |
| Gradle log | `/tmp/opencode/metrics-gradle-test.log` | `BUILD SUCCESSFUL in 1m 38s` wall/build time |
| Phone sessions | `/tmp/opencode/iqra-phone-sessions/s-*.json` | 94 pulled sessions across 14 builds (`#336` → `#413`), 2026-11-12 → 2026-12-29, 32,714 words |
| Simulator replay log | `/tmp/opencode/sim-records-all-413.log` | Per-session `phone {…} here {…}` tallies for the 91 non-empty sessions plus `phone` / `here` aggregate lines; phone column cross-checked against every non-empty phone record; `here` totals kept separate |
| Simulator harness log | `/tmp/opencode/sim-current-checks.log` | `check default` / `check lite` / `check full` blocks: 19 scenarios and 60 `ok` assertions per mode, 0 failed, all hold, logged 2026-12-29 |
| Committed records | `dashboard/records/*.json` | 25 records, all build `#336`, 2026-11-12 → 2026-11-30; every file is JSON-identical to its pulled phone copy |
| Docs anchors | `docs/CORE_GAPS.md`, `docs/DEVICE_TESTS.md`, `docs/CORE_LOGIC.md`, `docs/TAJWEED_AND_MEMORISATION.md`, `.github/workflows/build.yml` | Exact normalized phrases backing each readiness row; each phrase must be found or collection fails |
| Repository | `git log <rev>`, `git ls-tree -r <rev>`, `git show <rev>:<path>` | 416 commits (2026-08-26 → 2026-12-30), 301 tracked text files, 90,014 lines at `9cb58c2` |

The collector refuses to run if a required file is missing or inconsistent:
pulled record state counts must agree with the simulator log's `phone` column
for all 91 non-empty sessions and with the aggregate line, the simulator log
must cover exactly the non-empty phone sessions (the 3 empty-emission records
are accounted for explicitly), committed records must equal their pulled
copies, every gate check must map to one domain exactly once, gate footer
counts must match parsed result lines, and every readiness anchor phrase must
exist in the named document. It never falls back to invented defaults.

## Measured numbers in this snapshot

- **Gate:** 53 checks — 53 passed, 0 skipped, 0 failed (314 s). The
  skipped-check block reports that none were skipped in this run. The collector
  still handles skipped checks explicitly: when present they are not passes and
  stay in the gate-domain denominator.
- **Unit tests:** `android/gradlew testDebugUnitTest` — 170 tests, 15 classes,
  0 failed, 0 skipped; per-class durations from JUnit XML sum to 10.65 s while
  the Gradle build took 1m 38s. The KPI shows passed tests (`170 of 170`) and
  carries the failed/skipped counts in its line.
- **Phone recognition, all 94 sessions (14 builds, `#336` → `#413`):**
  32,714 words — CORRECT 25,558, UNKNOWN 6,017, SKIPPED 347, WRONG 792.
  Judged words = 26,350; judged accuracy = 25,558 / (25,558 + 792) =
  96.994% (displayed 97.0%); correct-word share = 25,558 / 32,714 = 78.126%
  (displayed 78.1%). Weekly buckets (Monday start, local UTC+02:00) cover
  8 weeks from `2026-11-09` (4 sessions, 1,319 words, 95.17% judged accuracy,
  82.1% correct-word share, 55 WRONG) to `2026-12-28` (8 sessions, 2,328 words,
  99.95% judged accuracy, 86.8% correct-word share, 1 WRONG).
- **Latest build `#413`:** 2 sessions, 585 words — CORRECT 505, UNKNOWN 78,
  SKIPPED 2, WRONG 0; judged accuracy 100.0% (505/505), correct-word share
  86.3%; moves 50, reversals 2, gateClosed 17, frameErrors 0, advisories 0;
  both sessions name model `quranlab-p-arabic-v3`.
- **Simulator replay (separate instrument):** `here` tallies over 91 non-empty
  sessions — 32,983 words: CORRECT 26,162, UNKNOWN 5,881, SKIPPED 467,
  WRONG 473; judged 26,635; judged accuracy 26,162 / (26,162 + 473) = 98.224%
  (displayed 98.2%); correct-word share 79.320% (displayed 79.3%). Counts
  differ from the phone because the two instruments judged different sets
  (26,350 vs 26,635 words); they are shown side by side and never added or
  averaged. The 3 empty-emission records have no simulator rows.
- **Record quality and models:** frameErrors total 0 across all 94 records;
  3,046 advisories across 39 sessions; 792/792 WRONG rows carry the kind split
  (`wsub`/`wmiss`), 9 also carry `hd`/`rt`/`dw`; 6 sessions have zero judged
  words (3 have empty emission logs, 3 have only UNKNOWN/SKIPPED words). The
  `model` field is present on 14 sessions (`#406`, `#409`, `#413`), all
  `quranlab-p-arabic-v3`; 80 older sessions omit it.
- **Simulator harness:** `check default`, `check lite` and `check full` — each
  runs the same 19 scenarios and 60 `ok` assertions; 180 assertion results
  across the three modes, 0 failed, each ends `all hold`. These are host-only
  harness checks, not a replay of the phone sessions.
- **Committed records (`#336`):** 25 files, 9,449 words — CORRECT 7,245,
  UNKNOWN 1,744, SKIPPED 60, WRONG 400; judged accuracy 94.768% (displayed
  94.8%). All 25 are JSON-identical to the pulled phone copies; they are used
  as a historical cross-check and not duplicated as a report section.
- **Readiness checklist:** 6 areas, 4 blocking. Blocking: Real mistakes &
  device handoff (Partial), Device verification of recent fixes (Unverified on
  device), Memorisation & muraja'ah core (Missing), Setup & alternate voice
  engine (Unverified on device). Non-blocking: Tajweed & coverage limits
  (Bounded by design), Gate/tests/CI foundation (Proven). The verdict banner
  reads "Not alpha-ready — 4 blocking items"; each row separates measured
  evidence from what remains.
- **Codebase:** text extensions `.kt .kts .py .xml .js .mjs .ts .jsx .tsx .sh
  .gradle .md .yml .yaml .toml .properties .html .css`; 90,014 lines in 301
  tracked files, comments and blank lines included; JSON data and binaries
  excluded. 416 commits over 127 days; peak 72 commits in the week of
  `2026-10-12`; longest zero-commit stretch 3 weeks (`2026-11-09` →
  `2026-11-23`). Untracked files are not in `git ls-tree`; tracked lines are
  read from the `9cb58c2` tree with `git show 9cb58c2:<path>`, so uncommitted
  working-tree edits are excluded.

## How to refresh

From the repository root:

```sh
# 1. Capture fresh gate + unit-test evidence (paths configurable below)
engine/.venv-replay/bin/python engine/replay/run_checks.py > /tmp/opencode/metrics-gate.log 2>&1
(cd android && ./gradlew testDebugUnitTest) > /tmp/opencode/metrics-gradle-test.log 2>&1
rm -rf /tmp/opencode/metrics-junit && mkdir -p /tmp/opencode/metrics-junit
cp android/app/build/test-results/testDebugUnitTest/TEST-*.xml /tmp/opencode/metrics-junit/

# 2. Pull current phone sessions into /tmp/opencode/iqra-phone-sessions,
#    replay them into /tmp/opencode/sim-records-all-413.log and capture the
#    simulator harness checks into /tmp/opencode/sim-current-checks.log.

# 3. Collect, build, verify
python3 metrics/iqra/collect.py
node metrics/kit/build.mjs metrics/iqra/data.json
node metrics/kit/verify.mjs metrics/iqra/data.json --screenshots /tmp/opencode/iqra-report-shots
node metrics/kit/build.mjs metrics/iqra/data.json --check
node metrics/kit/test/run.mjs
```

`collect.py` options (defaults shown):

| Flag | Default |
| --- | --- |
| `--gate-log` | `/tmp/opencode/metrics-gate.log` |
| `--junit-dir` | `/tmp/opencode/metrics-junit` |
| `--gradle-log` | `/tmp/opencode/metrics-gradle-test.log` |
| `--sessions` | `/tmp/opencode/iqra-phone-sessions` |
| `--sim-log` | `/tmp/opencode/sim-records-all-413.log` |
| `--sim-harness-log` | `/tmp/opencode/sim-current-checks.log` |
| `--records` | `<repo>/dashboard/records` |
| `--out` | `metrics/iqra/data.json` |
| `--facts` | print computed facts to stderr |

The phone pulls, simulator replay/harness logs and gate/unit-test logs are
external evidence (captured from the device and local harness); they cannot be
recreated from the repo alone. The collector is strict: refresh the evidence
first or pass explicit paths. Gate/unit-test windows use the log file's mtime
date; the window strings in `data.json` name the run date and revision.

## Reading the report

- **Overview KPIs:** gate checks passed (53 of 53), unit tests passed (170 of
  170), phone judged-word accuracy (25,558 of 26,350 judged words = 97.0%;
  26,350 of 32,714 total words judged) with per-week sparkline, and phone words
  recorded (32,714 across 94 sessions and 14 builds) with a cumulative sparkline.
- **Progress since day one:** weekly judged accuracy and correct-word share
  line chart on a 70–100% axis (axis start derived from the data), latest build
  `#413` word-state share, week-by-week table with Δ in percentage points, a
  weekly/cumulative words chart, and a plain-text summary of what changed.
- **Readiness — alpha / beta:** the kit's `status` checklist block with verdict
  banner, state count pills, computed blocking total and six rows (area, state,
  measured evidence, what remains). Desktop uses a four-column layout; on
  narrow screens rows stack with labelled fields.
- **Recognition evidence by phone build:** phone and simulator state shares side
  by side (semantic `unknown`/`skipped` tokens), per-build table (14 builds),
  judged accuracy per session across all 94 sessions (phone vs simulator, gaps
  for zero-judged sessions) and the complete session table with phone-minus-
  simulator Δ in percentage points and a note explaining the different judged
  sets. Narrow screens hide Date and raw state counts while keeping Session,
  Phone acc, Sim acc, Δ, Correct share and Words visible.
- **Gate & tests:** gate outcome share bar (using semantic `skipped`),
  skipped-check statement, checks by domain with Checks, Passed, Skipped,
  Failed and Passed share (skipped stays in the denominator), per-class unit
  test counts and JUnit durations, and the simulator harness table.
- **Codebase & activity:** tracked-text-lines table by area (files, lines,
  share, inline bar) and a commits-per-week / cumulative line chart with area
  fill and peak/zero-stretch annotations.
- **Provenance & method:** what was measured, definitions and deliberate
  exclusions.

Judged-word accuracy is always `CORRECT / (CORRECT + WRONG)`. Correct-word
share is `CORRECT / all words`; `UNKNOWN` and `SKIPPED` are not judged, stay
outside the accuracy denominator and remain in all-word shares. Gate domains
extend `dashboard/collect.py`'s taxonomy with `two_witnesses` (engine) and
`one_voice_parity` (reader); the collector asserts every check in the log is
mapped exactly once and nothing mapped is absent.

Interaction and accessibility: theme toggle cycles auto → light → dark;
sortable headers activate by click or Enter/Space and retain focus; every chart
and sparkline is keyboard-focusable, steps points with arrows/Home/End, shows
`pp` deltas for percentage charts, announces values in a polite live region and
pins on tap until Escape, outside tap or scroll. Focus-visible rings, reduced
motion, light/dark contrast (palette, body, muted, focus, status chips) and
optional mobile column visibility are checked by `verify.mjs` against the built
report.

## Caveats and deliberate exclusions

- **Harness vs device.** Host simulator replay, the simulator harness and the
  phone record are separate instruments; their counts differ and are never
  combined. Simulator harness mode runs are host-only evidence.
- **Empty and unjudged sessions.** Three `#336`/`#394` records have empty
  emission logs and no words; the simulator has no rows for them. Three other
  sessions contain only UNKNOWN/SKIPPED words, so zero-judged sessions show
  `—` for accuracy (never 0%), while their correct-word share is still computed
  from total words.
- **Skipped checks are not passes.** The current run has 0 skipped; when
  skipping occurs, no check silently counts toward passed and skipped checks
  remain in the gate-domain denominator. The scope note and KPI wording adapt
  to the actual gate log.
- **Model field coverage.** Older sessions omit the `model` field; model names
  are reported only where the records carry them (14 sessions on `#406`,
  `#409`, `#413`). It is not inferred for the other 80 sessions.
- **Readiness is an evidence assessment.** Each readiness row quotes validated
  document anchors and computes measured counts; the document anchors are
  checked by substring (normalized whitespace and markdown) and must be kept in
  sync when the source docs change. It is not a release promise.
- **Old emulator pull excluded.** `/tmp/opencode/emulator-pull` (emulator build
  `#384`) uses a folded v1 aggregate (`k` and `a` fields with different
  semantics); it was intentionally left out rather than reinterpreted. Nothing
  from it is in `data.json`. Build `#384` phone sessions are separate records
  and are included.
- **No previous gate/test snapshot.** Gate and unit-test KPIs carry no delta
  badge because no comparable previous run is on disk.
- **Local evidence is not committed.** The logs under `/tmp/opencode` and the
  phone pulls are local evidence. `data.json` and `report.html` capture the
  resulting snapshot; `generatedAt` changes on every refresh. `build --check`
  verifies that `report.html` matches the current `data.json`, not that
  `data.json` is reproducible without the evidence files.
- **Timestamps.** Session dates and weekly buckets use the machine's local
  timezone (the evidence machine is UTC+02:00); timestamps are documented in
  `window` strings. Weekly gates/commits start Monday.
- **Codebase counts** are lines including comments/blank lines, not SLOC, and
  exclude JSON data and untracked files.
- **Generated by:** `metrics/iqra/collect.py`; rendered by `metrics/kit`
  (including the `status` checklist block); kit design adapted from Hugging
  Face hub-stats (Apache-2.0).
