# Iqra metrics report

`metrics/iqra/collect.py` reads real measurement evidence for Iqra, computes
every displayed number in code and writes `data.json`. `metrics/kit/build.mjs`
turns that JSON into `report.html` beside it (one offline file).

Current snapshot: `data.json` + `report.html` generated 2026-12-28 from a clean
worktree of `origin/main` at `fba8df3`. No numbers are typed by hand.

## Files

- `collect.py` — evidence readers, validation cross-checks, report assembly.
- `data.json` — schema v1 payload (also embedded verbatim in `report.html`).
- `report.html` — single-file offline report (build with `metrics/kit`).
- `metrics/kit/` — generic renderer / validator / verifier / tests.

## Evidence read (default paths)

| Source | Default path | What is used |
| --- | --- | --- |
| Gate log | `/tmp/opencode/metrics-gate.log` | `PASS`/`SKIP`/`FAIL` lines + summary footer; run of `engine/.venv-replay/bin/python engine/replay/run_checks.py` at `fba8df3`, 110s, 45 passed / 8 skipped / 0 failed of 53 |
| Unit-test JUnit XML | `/tmp/opencode/metrics-junit/TEST-*.xml` | 15 classes, 170 tests, 0 failures, 0 skipped, 8.02 s summed test time |
| Gradle log | `/tmp/opencode/metrics-gradle-test.log` | `BUILD SUCCESSFUL in 2m 40s` wall/build time |
| dev409 phone records | `/tmp/opencode/dev409/s-*.json` | 13 pulled sessions (#354…#409), word states per record |
| Simulator log | `/tmp/opencode/sim-final-all.log` | `check lite` / `check full` / `check default` suites and per-session `phone {…} here {…}` tallies for the same 13 sessions |
| Committed records | `dashboard/records/*.json` | 25 records, all build `#336`, 2026-11-12 → 2026-11-30 |
| Repository | `git log`, `git ls-files`, `git show HEAD:<path>` | 411 commits (2026-08-26 → 2026-12-27), 289 tracked text files, 83,279 lines |

The collector refuses to run if a required file is missing or inconsistent
(e.g. pulled record counts disagree with the simulator log's phone column, the
simulator log has a session not on disk, a gate check is not mapped to a
domain, or the gate footer disagrees with the parsed result lines). It never
falls back to invented defaults.

The measured numbers in this snapshot:

- **Gate:** 53 checks — 45 passed, 8 skipped, 0 failed (110 s). All 8 skipped
  checks require the gated model, which the run did not have: `word_rule_sweep`,
  `word_verdicts`, `ctc_parity`, `lock_trace`, `back_policy_sweep`,
  `hesitation_policy`, `pinned_escape`, `handoff_boundary`. Skipped is **not**
  passed.
- **Unit tests:** `android/gradlew testDebugUnitTest` — 170 tests, 15 classes,
  0 failed, 0 skipped; per-class durations from JUnit XML sum to 8.02 s while
  the Gradle build took 2m 40s.
- **dev409 recognition (phone vs simulator replay, different instruments):**
  phone 6,586 C / 179 W / 2,183 UNKNOWN / 164 SKIPPED (9,112 words), judged
  accuracy 6,586 / (6,586 + 179) = 97.354%; local simulator replay of the same
  13 sessions 6,856 C / 183 W / 2,153 UNKNOWN / 132 SKIPPED (9,324 words),
  judged accuracy 97.400%. Counts differ slightly because the replay scores a
  different total of word emissions; they are shown side by side and never
  added or averaged. The phone totals were cross-checked against the
  simulator log's phone column.
- **Simulator harness modes:** `check lite`, `check full`, `check default` —
  17 scenarios, 51 `ok` lines each, 0 failed, each ends `all hold`.
- **Committed records (#336):** 25 files, 9,449 word entries — CORRECT 7,245,
  UNKNOWN 1,744, SKIPPED 60, WRONG 400; judged accuracy 7,245 / (7,245 + 400)
  = 94.8%. Weekly buckets use each record's `startedAt` in local time, Monday
  start.
- **Codebase:** text extensions `.kt .kts .py .xml .js .mjs .ts .sh .gradle
  .md .yml .yaml .toml .properties .html .css`; 83,279 lines in 289 tracked
  files, comments and blank lines included; JSON data and binaries excluded.
  Untracked files are not in `git ls-files`; tracked lines are read from the
  `HEAD` blobs with `git show HEAD:<path>`, so uncommitted working-tree edits
  (including local `AGENTS.md` changes) are excluded and the snapshot is
  strictly of tracked `HEAD`.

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

- **Overview KPIs:** gate checks passed (45 of 53), unit tests passed (170),
  phone judged-word accuracy (6,586 of 6,765 judged words = 97.4%; 6,765 of
  9,112 total words judged) with per-session sparkline, and words in committed
  records (cumulative weekly sparkline) explicitly marked as the older #336
  baseline.
- **Gate & unit tests:** gate outcome share bar, skipped-check list, checks by
  domain beside per-class unit-test counts and JUnit durations.
- **Recognition — phone vs simulator (dev409):** phone and simulator all-word
  state shares side by side, per-session judged accuracy chart on a 94–100%
  axis (note says so), host self-check table, and the session table with
  phone-minus-simulator Δ in percentage points. On narrow screens raw counts
  and the date column are hidden so Session, Phone acc, Sim acc and Δ stay
  visible.
- **Committed records (build #336):** word-state share for the older #336
  baseline and weekly table with judged accuracy and Δ vs previous week;
  raw state counts hide on narrow screens.
- **Codebase & activity:** one tracked-text-lines table by area (files, lines,
  share, inline bar) and a commits-per-week / cumulative line chart with area
  fill and peak/zero-stretch annotations.
- **Provenance & method:** compact scope and limits (six bullets each).

Judged-word accuracy is always `CORRECT / (CORRECT + WRONG)`. `UNKNOWN` and
`SKIPPED` are not judged: they are excluded from that denominator and included
in all-word shares. Gate domains extend `dashboard/collect.py`'s taxonomy with
`two_witnesses` (engine) and `one_voice_parity` (reader); the collector asserts
every check in the log is mapped exactly once and nothing mapped is absent.

## Caveats and deliberate exclusions

- **Harness vs device.** Host simulator replay and the phone record are
  separate instruments; their counts differ and are never combined. Simulator
  harness mode runs are host-only evidence.
- **Skipped checks are not passes.** No check silently counts toward passed.
- **Historical baselines.** `dashboard/records` is build `#336` (Nov 2026) and
  is shown as a historical baseline, not current-build performance.
- **Old emulator pull excluded.** `/tmp/opencode/emulator-pull` (emulator build
  `#384`) uses a folded v1 aggregate (`k` and `a` fields with different
  semantics); it was intentionally left out rather than reinterpreted. Nothing
  from it is in `data.json`.
- **No previous gate/test snapshot.** Gate and unit-test KPIs carry no delta
  badge because no comparable previous run is on disk.
- **Local evidence is not committed.** The logs under `/tmp/opencode` and the
  phone pulls are local evidence. `data.json` and `report.html` capture the
  resulting snapshot; `generatedAt` changes on every refresh.
- **Timestamps.** Session dates and weekly buckets use the machine's local
  timezone (the evidence machine is UTC+02:00); timestamps are documented in
  `window` strings. Weekly gates/commits start Monday.
- **Codebase counts** are lines including comments/blank lines, not SLOC, and
  exclude JSON data and untracked files.
- **Generated by:** `metrics/iqra/collect.py`; rendered by `metrics/kit`;
  kit design adapted from Hugging Face hub-stats (Apache-2.0).
