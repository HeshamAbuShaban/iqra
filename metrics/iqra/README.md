# Iqra metrics report

`metrics/iqra/collect.py` reads real measurement evidence for Iqra, computes
every displayed number in code and writes `data.json`. `metrics/kit/build.mjs`
turns that JSON into `report.html` beside it (one offline file).

Current snapshot: `data.json` + `report.html` generated 2026-12-29 with fresh
gate and unit-test evidence captured at `HEAD` `145aba2` (2026-12-29). No
numbers are typed by hand. The collector reads the committed tree at that
revision, so the metrics commit that follows this snapshot is not counted in
its codebase figures; re-run the collector at a later revision to refresh.

## Files

- `collect.py` — evidence readers, validation cross-checks, report assembly.
- `data.json` — schema v1 payload (also embedded verbatim in `report.html`).
- `report.html` — single-file offline report (build with `metrics/kit`).
- `metrics/kit/` — generic renderer / validator / verifier / tests.

## Evidence read (default paths)

| Source | Default path | What is used |
| --- | --- | --- |
| Gate log | `/tmp/opencode/metrics-gate.log` | `PASS`/`SKIP`/`FAIL` lines + summary footer; run of `engine/.venv-replay/bin/python engine/replay/run_checks.py` at `145aba2`, 206s, 53 passed / 0 skipped / 0 failed of 53 |
| Unit-test JUnit XML | `/tmp/opencode/metrics-junit/TEST-*.xml` | 15 classes, 170 tests, 0 failures, 0 skipped, 8.38 s summed test time |
| Gradle log | `/tmp/opencode/metrics-gradle-test.log` | `BUILD SUCCESSFUL in 3m 29s` wall/build time |
| dev409 phone records | `/tmp/opencode/dev409/s-*.json` | 13 pulled sessions (#354…#409), word states per record |
| Simulator log | `/tmp/opencode/sim-final-all.log` | `check lite` / `check full` / `check default` suites and per-session `phone {…} here {…}` tallies for the same 13 sessions |
| Committed records | `dashboard/records/*.json` | 25 records, all build `#336`, 2026-11-12 → 2026-11-30 |
| Repository | `git log <rev>`, `git ls-tree -r <rev>`, `git show <rev>:<path>` | 412 commits (2026-08-26 → 2026-12-28), 300 tracked text files, 88,749 lines at `145aba2` |

The collector refuses to run if a required file is missing or inconsistent
(e.g. pulled record counts disagree with the simulator log's phone column, the
simulator log has a session not on disk, a gate check is not mapped to a
domain, or the gate footer disagrees with the parsed result lines). It never
falls back to invented defaults.

The measured numbers in this snapshot:

- **Gate:** 53 checks — 53 passed, 0 skipped, 0 failed (206 s). The skipped-check
  block reports that none were skipped in this run. The collector still handles
  skipped checks explicitly: when present they are not passes and stay in the
  gate-domain denominator.
- **Unit tests:** `android/gradlew testDebugUnitTest` — 170 tests, 15 classes,
  0 failed, 0 skipped; per-class durations from JUnit XML sum to 8.38 s while
  the Gradle build took 3m 29s. The KPI shows passed tests (`170 of 170`) and
  carries the failed/skipped counts in its line.
- **dev409 recognition (phone vs simulator replay, different instruments):**
  phone 6,586 C / 179 W / 2,183 UNKNOWN / 164 SKIPPED (9,112 words), judged
  accuracy 6,586 / (6,586 + 179) = 97.354% (displayed 97.4%); local simulator
  replay of the same 13 sessions 6,856 C / 183 W / 2,153 UNKNOWN / 132 SKIPPED
  (9,324 words), judged accuracy 6,856 / (6,856 + 183) = 97.400% (displayed
  97.4%). Counts differ because the two instruments judged different sets
  (6,765 vs 7,039 words); they are shown side by side and never added or
  averaged. The phone totals were cross-checked against the simulator log's
  phone column; the largest per-session judged-count gap is 2026-12-18 (781
  phone vs 928 simulator words).
- **Simulator harness modes:** `check lite`, `check full`, `check default` —
  each runs the same 17 scenarios and 51 `ok` assertions; 153 assertion results
  across the three modes, 0 failed, each ends `all hold`. These are host-only
  harness checks, not a replay of the phone sessions.
- **Committed records (#336):** 25 files, 9,449 word entries — CORRECT 7,245,
  UNKNOWN 1,744, SKIPPED 60, WRONG 400; judged accuracy 7,245 / (7,245 + 400)
  = 94.8%. Weekly buckets use each record's `startedAt` in local time, Monday
  start.
- **Codebase:** text extensions `.kt .kts .py .xml .js .mjs .ts .jsx .tsx .sh
  .gradle .md .yml .yaml .toml .properties .html .css`; 88,749 lines in 300
  tracked files, comments and blank lines included; JSON data and binaries
  excluded. Untracked files are not in `git ls-tree`; tracked lines are read
  from the `145aba2` tree with `git show 145aba2:<path>`, so uncommitted
  working-tree edits (including local `AGENTS.md` changes) are excluded and
  the snapshot is strictly of the committed tree at `145aba2`.

## How to refresh

From the repository root:

```sh
# 1. Capture fresh gate + unit-test evidence (paths configurable below)
engine/.venv-replay/bin/python engine/replay/run_checks.py > /tmp/opencode/metrics-gate.log 2>&1
(cd android && ./gradlew testDebugUnitTest) > /tmp/opencode/metrics-gradle-test.log 2>&1
rm -rf /tmp/opencode/metrics-junit && mkdir -p /tmp/opencode/metrics-junit
cp android/app/build/test-results/testDebugUnitTest/TEST-*.xml /tmp/opencode/metrics-junit/

# 2. Collect, build, verify
python3 metrics/iqra/collect.py
node metrics/kit/build.mjs metrics/iqra/data.json
node metrics/kit/verify.mjs metrics/iqra/data.json --screenshots /tmp/opencode/iqra-shots
node metrics/kit/build.mjs metrics/iqra/data.json --check
```

`collect.py` options (defaults shown):

| Flag | Default |
| --- | --- |
| `--gate-log` | `/tmp/opencode/metrics-gate.log` |
| `--junit-dir` | `/tmp/opencode/metrics-junit` |
| `--gradle-log` | `/tmp/opencode/metrics-gradle-test.log` |
| `--dev409` | `/tmp/opencode/dev409` |
| `--sim-log` | `/tmp/opencode/sim-final-all.log` |
| `--records` | `<repo>/dashboard/records` |
| `--out` | `metrics/iqra/data.json` |
| `--facts` | print computed facts to stderr |

The dev409 records and simulator log are external evidence (pulled from the
phone and replayed locally); they cannot be recreated from the repo alone.
The collector is strict: refresh the evidence first or pass explicit paths.
Gate/unit-test windows use the log file's mtime date; the window strings in
`data.json` name the run date and revision.

## Reading the report

- **Overview KPIs:** gate checks passed (53 of 53), unit tests passed (170 of
  170), phone judged-word accuracy (6,586 of 6,765 judged words = 97.4%;
  6,765 of 9,112 total words judged) with per-session sparkline, and words in
  committed records (cumulative weekly sparkline) explicitly marked as the
  older #336 baseline.
- **Gate & unit tests:** gate outcome share bar (using semantic `skipped`),
  skipped-check statement, checks by domain with Checks, Passed, Skipped,
  Failed and Passed share (skipped stays in the denominator) beside per-class
  unit-test counts and JUnit durations.
- **Recognition — phone vs simulator (dev409):** phone and simulator all-word
  state shares side by side (semantic `unknown`/`skipped` tokens), per-session
  judged accuracy chart on a 94–100% axis with axis start derived from `yMin`,
  simulator harness table with a Failed column, and the session table with
  phone-minus-simulator Δ in percentage points and a note explaining the
  different judged sets. On narrow screens Date and raw counts are hidden so
  Session, Phone acc, Sim acc, Δ and the note stay visible.
- **Committed records (build #336):** word-state share for the older #336
  baseline and weekly table with judged accuracy and Δ vs previous week;
  state counts hide on narrow screens while Records and Words stay visible.
- **Codebase & activity:** one tracked-text-lines table by area (files, lines,
  share, inline bar) and a commits-per-week / cumulative line chart with area
  fill and peak/zero-stretch annotations.
- **Provenance & method:** compact scope and limits (six bullets each).

Interaction and accessibility: theme toggle cycles auto → light → dark;
sortable headers activate by click or Enter/Space and retain focus; every chart
and sparkline is keyboard-focusable, steps points with arrows/Home/End, shows
`pp` deltas for percentage charts, announces values in a polite live region and
pins on tap until Escape, outside tap or scroll. Focus-visible rings, reduced
motion, light/dark contrast (palette, body, muted, focus) and optional mobile
column visibility are checked by `verify.mjs` against the built report.

Judged-word accuracy is always `CORRECT / (CORRECT + WRONG)`. `UNKNOWN` and
`SKIPPED` are not judged: they are excluded from that denominator and included
in all-word shares. Gate domains extend `dashboard/collect.py`'s taxonomy with
`two_witnesses` (engine) and `one_voice_parity` (reader); the collector asserts
every check in the log is mapped exactly once and nothing mapped is absent.

## Caveats and deliberate exclusions

- **Harness vs device.** Host simulator replay and the phone record are
  separate instruments; their counts differ and are never combined. Simulator
  harness mode runs are host-only evidence.
- **Skipped checks are not passes.** The current run has 0 skipped; when
  skipping occurs, no check silently counts toward passed and skipped checks
  remain in the gate-domain denominator. The scope note and KPI wording adapt
  to the actual gate log.
- **Historical baselines.** `dashboard/records` is build `#336` (Nov 2026) and
  is shown as a historical baseline, not current-build performance.
- **Old emulator pull excluded.** `/tmp/opencode/emulator-pull` (emulator build
  `#384`) uses a folded v1 aggregate (`k` and `a` fields with different
  semantics); it was intentionally left out rather than reinterpreted. Nothing
  from it is in `data.json`. The build `#384` dev409 phone session is a
  separate record and is included with the other 12 phone sessions.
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
- **Generated by:** `metrics/iqra/collect.py`; rendered by `metrics/kit`;
  kit design adapted from Hugging Face hub-stats (Apache-2.0).
