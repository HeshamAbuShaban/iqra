# Metrics report kit

Turn a JSON file of **measured** numbers into one self-contained offline HTML
report. Zero dependencies: Node 22+ for the build/verify tools (global
`WebSocket` is used to drive headless Chromium), Python 3 only for whatever
collector you write around it.

The visual language (palette, typography, cards, charts, tables) follows the
Hugging Face [hub-stats](https://huggingface.co/spaces/huggingface/hub-stats)
Space (Apache-2.0), but the renderer here is generic and declarative: adding a
metric is a `data.json` edit, not an HTML edit. The only HTML change needed for
a new project is in your collector.

## Guarantees

- **Offline, single file.** `build.mjs` injects the JSON into `template.html`.
  CSS, JS and SVG are inline. `verify.mjs` fails on any `http(s)://` URL (the
  XML namespace `http://www.w3.org/2000/svg` is the sole exception), `<link>`,
  media tag, `@import`, `url()`, `@font-face`, `fetch()`, `WebSocket` or extra
  `<script>`.
- **Operable without a mouse.** Native controls for theme/nav/mode tabs;
  sortable table headers are focusable and toggle with Enter/Space; every
  chart and sparkline is focusable, steps points with arrows/Home/End,
  announces values in a polite live region, pins on tap/click and dismisses on
  Escape, outside tap or scroll. `verify.mjs` drives real CDP key and touch
  events.
- **Accessible by default.** Visible `:focus-visible` rings, text and palette
  contrast checked in light and dark themes, distinct semantic tokens
  (`unknown`, `skipped`), optional table columns that hide below 600px while
  key columns stay visible, and a reduced-motion media query zeroing
  transitions and animations.
- **Nothing is hand-typed into the page.** Every displayed number is either
  copied from `data.json` or computed in the page from row fields (shares,
  deltas, bar widths), and `verify.mjs` recomputes all of them from
  `data.json` and compares.
- **Missing is not zero.** `null` renders `—`; an empty chart or zero-total
  share renders `No data`; a zero denominator yields `—`. `null` points break
  a line instead of dropping to the axis.
- **Provenance is mandatory.** Every KPI and every numeric block carries a
  non-empty `source` and `window`, displayed in the card/footer. Text blocks
  are exempt.
- **Numbers that would lie are rejected.** The validator refuses `NaN` /
  `Infinity`, negative shares, share segments whose sum differs from
  `total`, out-of-range bar fractions, mismatched series lengths, duplicate
  ids, unknown fields and bad formats.

## Files

```
metrics/kit/
  template.html   HTML + CSS + runtime renderer, with one /*__DATA__*/ marker
  validate.mjs    strict schema + arithmetic validator (shared by build/verify)
  build.mjs       injects escaped JSON; --check detects a stale report
  verify.mjs      offline scan, embedded-JSON equality, headless browser audit
  cdp.mjs         minimal zero-dependency Chromium DevTools Protocol client
  stats.mjs       statistics helpers for collectors (null-safe, no NaN)
  test/run.mjs    self-tests + fault injection (80 checks)
  test/fixtures/sample.json  fixture exercising every component and null path
```

## Quick start

```sh
# write your data.json (schema v1) with a collector, then:
node metrics/kit/build.mjs metrics/<project>/data.json
# -> writes report.html beside data.json

node metrics/kit/verify.mjs metrics/<project>/data.json \
  --screenshots /tmp/myproject-shots
# -> VERIFIED, or exits 1 with every failed check listed

node metrics/kit/build.mjs metrics/<project>/data.json --check   # CI stale guard
node metrics/kit/test/run.mjs                                     # kit self-test
```

CLI flags:

- `build.mjs <data.json> [--out report.html] [--template file.html] [--check]`
- `verify.mjs <data.json> [--report report.html] [--chrome path] [--screenshots dir]`
- `test/run.mjs [--keep] [--chrome path]`

`verify` finds Chromium via `--chrome`, `$CHROME_PATH`, Playwright's cached
`chromium-*` under `~/.cache/ms-playwright`, then system paths. `--screenshots`
writes `desktop-light.png`, `desktop-dark.png` and `mobile-light.png` (390 CSS
px). Those three PNGs should be looked at after any template or data change;
the automated checks prove values, geometry and overflow, not taste.

## Data schema v1

Unknown keys, missing required fields and bad types are validation errors.
`id`s must be unique across all KPIs, sections and blocks.

```json
{
  "schema": 1,
  "title": "Project — metrics",
  "subtitle": "optional one-line context",
  "meta": {
    "generatedAt": "2026-01-15T10:00:00Z",
    "sourceRevision": "optional",
    "window": "optional footer summary",
    "footer": "optional caveat / provenance line"
  },
  "kpis": [ /* >= 1 */ ],
  "sections": [ /* >= 1 */ ]
}
```

`meta.generatedAt` must be an ISO date-time string. `build.mjs` never reads the
clock: `--check` verifies that `report.html` matches the current `data.json`,
not that `data.json` is reproducible. A collector may stamp the collection run
here; if you need byte-identical reports, pass a fixed timestamp.

### KPI

```json
{
  "id": "gate_passed", "label": "Gate checks passed",
  "value": 53, "format": "int", "unit": "of 53",
  "line": "0 skipped · 0 failed",
  "prev": 50, "deltaDigits": 1,
  "sparkline": { "xs": ["2025-12-08", "..."], "values": [40, 41, null, 44] },
  "sparkFormat": "int", "color": "s1",
  "source": "engine/replay/run_checks.py", "window": "HEAD 145aba2 · 2026-12-29"
}
```

- `value` is a finite number or `null`. `format` is required.
- `unit` and `line` are optional strings rendered beside/below the big number.
- `prev` + `deltaDigits` (0–2, default 1) render a percentage-change badge
  against `prev`. KPI deltas are always `pct` mode; omit `prev` when there is
  no previous measurement. `prev: 0` with a non-zero value renders `▲ new` /
  `▼ new`.
- `sparkline` needs at least 2 points, equal-length `xs`/`values` and at least
  2 non-null numeric values. `null`s leave gaps. Omit it when there is no
  trend. `sparkFormat` defaults to `format`.
- `color` picks the sparkline color (palette token, default `s1`).

### Section

```json
{ "id": "gate", "title": "Gate & unit tests", "subtitle": "optional", "blocks": [ /* >= 1 */ ] }
```

### Blocks

Common fields: `id`, `type`, `title`, required `source` and `window` for all
non-text blocks, optional `subtitle`, `note`, and `span` (`3, 4, 5, 6, 7, 8,
12` on a 12-column grid; default `12`). Blocks flow in a 12-column CSS grid;
under 1100px wide spans collapse, under 760px every card becomes full width.

**`line`** — line chart with optional mode tabs.

```json
{
  "id": "commits", "type": "line", "span": 12,
  "title": "Commits per week", "subtitle": "...",
  "xs": ["2026-08-24", "2026-08-31", "..."],
  "format": "int", "height": 220,
  "series": [ { "key": "c", "label": "Commits", "color": "s1", "values": [40, 0, 9] } ],
  "note": "...", "source": "...", "window": "..."
}
```

Or replace `series` with `modes` (never both):

```json
"modes": [
  { "id": "weekly", "label": "Weekly", "series": [ ... ] },
  { "id": "cumulative", "label": "Cumulative", "xs": ["optional override"], "series": [ ... ] }
]
```

- `xs` is a non-empty array of non-empty strings. Dates `YYYY-MM-DD` are
  rendered as `Mon DD` on the axis; other strings pass through. Tick labels
  are thinned automatically so they never overlap, and the first tick is
  always shown.
- Each series has a unique `key`, `label`, palette-token `color` and `values`
  of exactly `xs.length` finite numbers or `null`. `null` breaks the path.
  Lines use monotone-cubic curves that do not overshoot the data; a
  single-series chart gets a soft area fill and no redundant legend.
- `format` formats values (default `int`); charts use one linear y-axis from
  `yMin` (default 0) to a nice maximum. Set `yMin` to zoom a narrow range
  (every value must be `>= yMin`; validator rejects values below it) and say
  so in the subtitle. `yTicks` (integer 2–8, default 4) sets the number of
  y-axis intervals. `height` is 120–420 px (default 220).
- An all-null series/mode renders `No data`. With more than one mode, tabs
  switch datasets without reloading (click or keyboard Enter/Space).
- Chart tooltips compare each point to the previous one: percentage-formatted
  charts show percentage points (`pp`), other formats show relative percent.
  Hover inspects; click/tap pins; outside tap or scroll releases the pin.
  Focused charts step with Left/Right/Home/End and announce the title and rows
  in `#sr-status`; Escape hides. The SVG carries `role="img"`, `tabindex="0"`
  and an aria-label naming the title and key controls.
- End labels (`Series value`) are drawn at the last non-null point and
  nudged apart; under 460px width only the values are shown.

**`share`** — stacked share bar + legend rows.

```json
{
  "id": "states", "type": "share", "span": 4, "title": "Phone word states",
  "segments": [
    { "label": "CORRECT", "value": 6586, "color": "s3" },
    { "label": "WRONG", "value": 179, "color": "s8" }
  ],
  "total": 6765, "format": "int", "note": "...", "source": "...", "window": "..."
}
```

- Segment `value` must be a finite number `>= 0`; labels are unique.
- If `total` is present it must equal the sum of segment values (tolerance
  `1e-9 * max(1, total)`). If omitted, `total` is the sum; segments summing to
  0 must be omitted instead of shown empty. `total: 0` renders `No data`.
- `format` formats segment values; percentages are always `value/total*100`
  with one decimal.

**`table`** — sortable table with inline bars, shares, deltas and sparklines.

```json
{
  "id": "classes", "type": "table", "span": 12, "title": "Unit test classes",
  "columns": [
    { "key": "name", "label": "Test class", "type": "label" },
    { "key": "tests", "label": "Tests", "type": "value", "format": "int" },
    { "key": "share", "label": "Share", "type": "bar", "valueKey": "tests", "color": "s1" },
    { "key": "time", "label": "Time", "type": "value", "format": "dec2", "suffix": " s" },
    { "key": "acc", "label": "Acc", "type": "value", "format": "pct" },
    { "key": "acc_delta", "label": "Δ pp", "type": "delta",
      "valueKey": "acc", "prevKey": "prev_acc", "mode": "pp", "digits": 1 }
  ],
  "rows": [
    { "id": "r1", "name": "WitnessTest", "tests": 24, "time": 0.28, "acc": 0.97, "prev_acc": 0.95 }
  ],
  "total": 170,
  "defaultSort": { "key": "tests", "dir": "desc" },
  "note": "...", "source": "...", "window": "..."
}
```

Any column may set `"opt": true`; optional columns stay in the DOM and remain
sortable but are hidden below 600px so key columns fit on a phone. Put key
accuracy/delta columns first.

Column types:

| `type` | fields | rendering |
| --- | --- | --- |
| `label` | `key,label,type,wrap?,colorKey?,opt?` | left-aligned text, optional palette swatch from `row[colorKey]` |
| `value` | `key,label,type,format?,suffix?,wrap?,opt?` | right-aligned formatted number + suffix |
| `text` | `key,label,type,wrap?,opt?` | left-aligned string |
| `share` | `key,label,type,valueKey,totalKey?,opt?` | `row[valueKey] / denom` as `NN.N%` |
| `bar` | `key,label,type,valueKey,totalKey?,color?,colorKey?,opt?` | inline bar, width = clamped fraction |
| `delta` | `key,label,type,valueKey,prevKey,mode?,digits?,format?,opt?` | `row[valueKey]` − `row[prevKey]` badge |
| `spark` | `key,label,type,color?,opt?` | tiny sparkline of a numeric/null array in `row[key]` |

- Row `id` must be a non-empty unique string in the table. Every row must
  supply the column's `key` (for `label`/`value`/`text`/`spark`) or
  `valueKey`/`prevKey`/`totalKey` as applicable. Extra row fields are allowed
  and must be strings, finite numbers, `null`, or arrays of numbers/`null`.
- `share`/`bar` denominator is `row[totalKey]` if given, else block `total`
  (required when `totalKey` is absent). With a zero denominator the cell shows
  `—` (and a bar width of 0). Values must lie in `0..denom`.
- `bar` width is `max(1, min(1, frac)) * 100` to two decimals for positive
  fractions, else 0; the fraction is still exposed in `data-bar-width`.
- `spark` cells accept arrays of length >= 2 with >= 2 numeric points, or
  `null` for no data.
- Sortable headers get `scope="col"`, `tabindex="0"`, `cursor: pointer` and
  `aria-sort`/arrow markers. Activating one (click, or Enter/Space when
  focused) toggles direction; focus stays on the header after re-render.
  `defaultSort` must name a sortable column (any column except `spark` and the
  blank-labelled decorative bar columns) with `dir: "asc" | "desc"`. Default
  for unknown columns is ascending text / descending numeric. `null` cells
  sort last, ties are stable.

**`text`** — plain prose card; `source`/`window`/`note` are not used.

```json
{
  "id": "method", "type": "text", "span": 6, "title": "Method",
  "paragraphs": ["optional"], "items": ["optional bullet"]
}
```

**`status`** — evidence checklist with a verdict banner, state counts and
blocking count; four fields per row.

```json
{
  "id": "readiness", "type": "status", "span": 12,
  "title": "Readiness checklist", "subtitle": "...",
  "verdict": { "label": "Not ready", "detail": "...", "tone": "s8" },
  "states": [
    { "key": "proven", "label": "Proven", "color": "s3", "blocking": false },
    { "key": "missing", "label": "Missing", "color": "s8", "blocking": true }
  ],
  "rows": [
    { "id": "r1", "area": "Core", "state": "missing",
      "evidence": "measured evidence", "remaining": "what remains" }
  ],
  "note": "...", "source": "...", "window": "..."
}
```

- `verdict` requires non-empty `label` and `detail` and a palette-token
  `tone`; its accent bar and the state dots use resolved palette tokens, checked
  in both themes.
- `states` defines the allowed row states: unique `key`s, non-empty `label`,
  palette-token `color` and boolean `blocking`. State counts and the
  `N blocking items` total are computed from `rows` by the renderer, not
  supplied in the data. Every row's `state` must match a defined key; row
  `id`s must be unique.
- Rows carry required non-empty `id`, `area`, `state`, `evidence` and
  `remaining`. Desktop renders a four-column grid (Area, State, Measured
  evidence, What remains) with a visible header; under 760px the header hides
  and each row collapses to one column with collapsed field labels.
- `status` is a non-text block, so non-empty `source` and `window` are required
  like `line`, `share` and `table`. Verifier checks every verdict/state/row
  string, counts, blocking total, dot/accent colors and the desktop/mobile grid
  layout.

### Formats, colors, spans

- Formats: `int` (grouped integer, `Math.round`), `dec1`, `dec2`, `pct`
  (fraction → `97.4%`), `pct0` (fraction → `97%`).
- Palette tokens: `s1` blue, `s2` orange, `s3` green, `s4` amber, `s5` pink,
  `s6` green-2, `s7` violet, `s8` red, `other` gray, plus semantic `unknown`
  (amber, aliases `s4`) and `skipped` (gray, aliases `other`). Use semantic
  tokens for data states; `unknown` and `skipped` resolve to distinct colors
  from each other in both themes. Light and dark values are defined in
  `:root` / dark overrides in `template.html`; data stores tokens, never hex
  values. Raw colors in data are rejected by the validator.
- Spans: `3, 4, 5, 6, 7, 8, 12`.

### Delta rules (table cells and KPI badges)

- Either side `null` → `—` (flat/muted, no arrow).
- `cur === prev` → `0.0%` / `0.0 pp` / `0` with class `flat`.
- `pct`: `(cur - prev) / abs(prev) * 100`; if `prev === 0` and values differ →
  `▲ new` / `▼ new` (sort value ±Infinity); otherwise `▲`/`▼` + absolute value
  with `digits` decimals + `%`.
- `pp`: `(cur - prev) * 100`, formatted like `pct` but with `pp` suffix.
- `abs`: absolute difference formatted with the column's `format`.
- `▲` is green (`--up`), `▼` gray (`--down`), zero muted. The renderer's
  `fmt`/`deltaInfo` are mirrored exactly in `verify.mjs`; change both together.

### Computed fields in share/bar cells

`share` and `bar` ignore any precomputed percentage in the row and compute it
from raw numerator/denominator, so a number cannot drift from its counts.
Similarly, `delta` columns compute from two raw numeric fields. The verifier
recomputes all of them.

## What verification proves

`verify.mjs <data.json>` runs, in order:

1. Schema validation (the same `validateData` used by `build.mjs`).
2. `offlineScan`: rejects leftover marker, `<link>`, `<script src>`, media
   tags, `@import`, `url()`, `@font-face`, any `http(s)://` URL (the SVG
   namespace is the sole exception), `fetch(`, `WebSocket`, wrong script
   count.
3. Embedded JSON (`<script id="stats">`) must deep-equal `data.json`.
4. Headless Chromium opens the file once over `file://`: exactly one request,
   zero page/console errors.
5. Recomputed DOM audit:
   - Header: title, subtitle, meta chips, nav links.
   - KPIs: label, value, unit, line, delta text/class, provenance text,
     sparkline path vs recomputed points, interactive accessibility attributes.
   - Blocks: order, title, subtitle, notes, footer/source/window attributes;
   - Shares: segment labels, widths (`data-share-width` and inline style),
     legend values and percentages.
   - Tables: headers, `scope`/`tabindex`, sortable flags, every cell's text,
     raw sort value, delta class, bar width, sparkline point count — compared
     to formulas recomputed here from `data.json`.
   - Line charts: legend (empty for single-series charts), mode buttons and
     `aria-pressed`, SVG viewBox and interactive attributes, path `d` vs
     recomputed smooth-curve geometry and colors, x-axis ticks in order with
     no overlap and contained in the viewBox.
   - Text blocks: paragraphs and bullets.
   - Status blocks: verdict label/detail/tone, state count pills with labels,
     blocking flags and computed row counts, computed blocking total, every
     row's id/state/label/area/evidence/remaining; in light and dark themes the
     verdict accent and state dots resolve to the declared palette tokens.
     Contrast pairs include `--ink`/`--ink-2` on `--track` and `--chip-bg`.
     Desktop rows use four columns with a visible header; mobile rows collapse
     to one column, hide the header and show matching `data-label` field labels.
6. Interactions (real CDP input events):
   - Theme toggle cycles auto → light → dark and checks background colors;
     light/dark contrast ratios for all palette tokens, body text, muted text,
     up/down deltas and focus color; distinct `unknown` vs `skipped` tokens;
     share segment colors match resolved tokens.
   - First Tab produces a visible focus-visible ring; `prefers-reduced-motion:
     reduce` zeroes transitions/animations.
   - Table header sorting via real Enter/Space key presses for the first
     numeric columns of every table (order, `aria-sort`, arrow, single active
     marker, focus retained).
   - Line mode switches by click and keyboard Enter/Space, with stale tooltip
     cleared on switch.
   - Hover tooltips for line points (first/last non-null) and comparisons, KPI
     sparklines (first/last/null), share segments; tooltip hides on pointer
     leave.
   - Keyboard chart inspection on every line chart and sparkline
     (Home/ArrowRight/End/ArrowLeft) checks tooltip title/rows and live-region
     text, then Escape hides; percentage charts show pp deltas.
   - Touch tap on a line chart pins the tooltip, moving the pointer away keeps
     it, and an outside tap dismisses it.
7. Mobile emulation at 390 CSS px: no document/body horizontal overflow,
   finite chart/spark paths, regenerated x-axis ticks still contained and not
   overlapping; optional columns hidden while key columns stay visible; table
   overflow scrolls inside its card.
8. Optional PNG screenshots (desktop light, desktop dark, mobile light).

Fault injection in `test/run.mjs` proves these checks can fail: tampered JSON,
a runtime that overwrites a KPI DOM value, injected external image, leftover
marker, broken sort toggle, changed chart stroke, overlapping axis labels,
broken theme toggle, collapsed semantic tokens, muted-text contrast
regression, removed focus ring, disabled keyboard sorting, silenced live
region, pin dismissed on pointer leave, relative-percent delta on a percentage
chart, an optional mobile column left visible, and status verdict/count/dot
mutations, a status header left visible on mobile and status track-contrast
regressions. The validator, stats helpers, build `--check`, offline scan
patterns and marker rejection have their own negative cases (80 total).

## stats.mjs (for collectors)

Zero-dependency ESM helpers. All ignore `null`/`undefined` entries and refuse
non-finite numbers with `RangeError`; empty input returns `null`, never 0.

`sum`, `mean`, `median`, `quantile(values, q)` (linear interpolation),
`stdev(values, {sample})`, `shareOf(part, total)` (null when total is 0),
`pctChange(cur, prev)` (fraction; null when prev is 0), `ppChange(cur, prev)`
(fraction difference), `meanCI95(values)` (t-distribution 95% interval; null
for n<2; constant data yields a zero-width interval),
`wilsonInterval(successes, trials, z=1.96)` (null when trials <= 0 or
successes out of range), `linearSlope(xs, ys)` (null for <2 pairs or zero x
variance), `stdev(values, {sample:true})` (null for <2 values).

Collectors compute the numbers, then write them into `data.json`; they must
not rely on the template to do statistical work beyond the specified derived
shares/deltas. Keep raw counts in the row when a share or delta will be
derived, so the verifier can recompute independently.

## Reusing this kit in another project

1. Copy `metrics/kit/` unchanged, or keep it shared. Do not put project
   specifics in the kit.
2. Write a collector (Python or Node) that reads real files/commands and
   writes `data.json` schema v1 next to `report.html`. Rules:
   - every displayed value comes from a file, command or git, computed in code;
   - write `null` (or omit optional fields) when data is missing — never 0;
   - give every KPI/block a `source` naming the file/tool and a `window`
     naming the run/date/range/session set;
   - require evidence files to exist instead of silently falling back;
   - never combine two instruments in one number (show them side by side).
3. Run `build.mjs`, `verify.mjs --screenshots <tmp>`, open the screenshots and
   inspect top cards, tables and charts at desktop and mobile widths, then
   write a short README listing exact refresh commands and what each metric is
   not.
4. Add a tiny generated-data staleness check to CI:
   `node metrics/kit/build.mjs metrics/<project>/data.json --check`.
5. If you extend the schema, update `validate.mjs`, `template.html` and
   `verify.mjs` together, and add positive + fault-injection tests to
   `test/run.mjs`.

Reusable agent prompt:

> Build/refresh the metrics report for `<project>`. Collect only real
> measurements from `<sources>` using `metrics/kit/stats.mjs`/your own
> collector, write `metrics/<project>/data.json` (schema v1 in
> `metrics/kit/README.md`) with no invented numbers and `null` for gaps. Run
> `node metrics/kit/build.mjs`, `node metrics/kit/verify.mjs --screenshots
> /tmp/<project>-shots`, inspect the screenshots, and report what was verified
> versus what is missing. Do not commit or push unless asked.

## Known limits

- Static snapshot only: no fetching, no live filters or date pickers; refresh
  by re-running the collector and build.
- Line charts: single linear y-axis from `yMin` (default 0) to a nice max;
  monotone-cubic curves and a soft area fill for single-series charts. No log
  scale, dual axes, stacked series, custom point annotations or shaded bands.
  One `format` per chart. `height` 120–420. The collector, not the renderer,
  writes any axis-truncation wording in `subtitle`.
- Tables: no pagination, no nested headers, no inline links or HTML; all text
  is inserted via `textContent` (plain text only). Sorting is client-side over
  the rows present. Wide tables scroll horizontally inside their card rather
  than reflowing; optional (`opt: true`) columns are removed from view below
  600px while remaining in the DOM and sortable.
- Text blocks are plain paragraphs/bullets; no Markdown, emphasis, or links.
- Status blocks are static checklists: one verdict, a flat set of states and
  rows with four text fields; no nested rows or interactive filtering. On
  screens narrower than 760px each row stacks into one column with labelled
  fields.
- `http(s)://` anywhere in data or template fails verification (including in
  text blocks and HTML comments), except the SVG namespace identifier
  `http://www.w3.org/2000/svg`. Do not put URLs in the report; cite local paths
  or bare names.
- Charts and sparklines need at least 2 numeric points; a single measurement
  belongs in a KPI value or table cell, not a sparkline.
- `int` formats round to the nearest integer; put decimals in `dec1`/`dec2`.
- Theme preference is stored in `localStorage` under `theme`; failure to
  access storage is ignored and the page falls back to auto.
- Verification needs Chromium/Chrome and Node 22+; the build itself needs only
  Node. The kit's tests use a temp directory under the OS tmpdir and clean it
  unless `--keep` is passed.

## Attribution

Design tokens, layout patterns and interaction ideas adapted from the Hugging
Face hub-stats Space, Apache-2.0:
<https://huggingface.co/spaces/huggingface/hub-stats>. This kit's generic
schema, validator, runtime, collector helpers and verifier are an independent
implementation; the report footer carries the attribution line.
