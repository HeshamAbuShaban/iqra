#!/usr/bin/env node
// Self-tests for the metrics kit: validator, builder, stats helpers, offline scan,
// end-to-end browser verification, and fault injection to prove checks can fail.
// Usage: node test/run.mjs [--keep] [--chrome path]

import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, statSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import * as stats from "../stats.mjs";
import { validateData } from "../validate.mjs";
import { escapeJsonForHtml, injectData, MARKER } from "../build.mjs";
import { offlineScan, extractStats, deepEqual } from "../verify.mjs";

const HERE = dirname(fileURLToPath(import.meta.url));
const KIT = resolve(HERE, "..");
const FIXTURE = join(HERE, "fixtures", "sample.json");
const argv = process.argv.slice(2);
const keep = argv.includes("--keep");
let chromeArgs = [];
const ci = argv.indexOf("--chrome");
if (ci >= 0 && argv[ci + 1]) chromeArgs = ["--chrome", argv[ci + 1]];

const tmp = mkdtempSync(join(tmpdir(), "metrics-kit-test-"));
const fixture = JSON.parse(readFileSync(FIXTURE, "utf8"));
const clone = (v) => structuredClone(v);

let passed = 0, failed = 0;
const failures = [];
function test(name, fn) {
  try {
    fn();
    passed++;
    console.log(`ok ${passed + failed} - ${name}`);
  } catch (e) {
    failed++;
    failures.push({ name, error: e });
    console.log(`FAIL - ${name}\n      ${e.message.split("\n").join("\n      ")}`);
  }
}
function node(script, args, timeout = 90000) {
  return spawnSync(process.execPath, [join(KIT, script), ...args], {
    encoding: "utf8",
    timeout,
    cwd: KIT,
  });
}
function expectError(errors, re, label) {
  assert.ok(Array.isArray(errors) && errors.some((e) => re.test(e)), `${label}: expected error matching ${re}, got ${JSON.stringify(errors)}`);
}
function mutate(fn) {
  const d = clone(fixture);
  fn(d);
  return validateData(d);
}

// ---------------------------------------------------------------- validator
test("validator accepts the reference fixture", () => {
  assert.deepEqual(validateData(fixture), []);
});

const badCases = [
  ["share total mismatch", (d) => { d.sections[0].blocks[0].total = 54; }, /does not equal the sum/],
  ["share segments all zero without total", (d) => { const b = d.sections[0].blocks[0]; b.segments = [{ label: "None", value: 0 }]; delete b.total; }, /sum to 0/],
  ["missing block source", (d) => { delete d.sections[0].blocks[0].source; }, /source/],
  ["blank block window", (d) => { d.sections[0].blocks[0].window = "  "; }, /window/],
  ["missing KPI provenance", (d) => { delete d.kpis[0].source; }, /source/],
  ["missing KPI window", (d) => { delete d.kpis[0].window; }, /window/],
  ["bad KPI format", (d) => { d.kpis[0].format = "usd"; }, /format must be one of/],
  ["bad palette color", (d) => { d.kpis[0].color = "red"; }, /color must be one of/],
  ["NaN KPI value", (d) => { d.kpis[0].value = NaN; }, /finite number or null/],
  ["Infinity KPI value", (d) => { d.kpis[0].value = Infinity; }, /finite number or null/],
  ["line series length mismatch", (d) => { d.sections[0].blocks[3].modes[0].series[0].values.pop(); }, /length 5 != xs length 6/],
  ["line mode duplicate id", (d) => { d.sections[0].blocks[3].modes[1].id = "weekly"; }, /duplicate mode id/],
  ["line with both series and modes", (d) => { d.sections[0].blocks[3].series = [{ key: "x", label: "X", color: "s1", values: [1, 2, 3, 4, 5, 6] }]; }, /exactly one of "series" or "modes"/],
  ["line yTicks out of range", (d) => { d.sections[0].blocks[3].yTicks = 9; }, /yTicks/],
  ["line yMin above a data point", (d) => { d.sections[0].blocks[3].yMin = 10; }, /below yMin/],
  ["column opt is not boolean", (d) => { d.sections[0].blocks[6].columns[0].opt = "yes"; }, /opt: must be boolean/],
  ["negative share segment", (d) => { d.sections[0].blocks[0].segments[0].value = -1; }, /finite number >= 0/],
  ["table row share above total", (d) => { d.sections[0].blocks[6].rows[0].words = 1200; }, /outside 0\.\.1000/],
  ["duplicate row id", (d) => { d.sections[0].blocks[6].rows[1].id = "r1"; }, /duplicate row id/],
  ["duplicate block id", (d) => { d.sections[0].blocks[1].id = d.sections[0].blocks[0].id; }, /duplicate id/],
  ["section id collides with KPI id", (d) => { d.sections[0].id = d.kpis[0].id; }, /duplicate id/],
  ["unknown top-level field", (d) => { d.generatedBy = "guess"; }, /unknown field "generatedBy"/],
  ["unknown block field", (d) => { d.sections[0].blocks[0].mystery = 1; }, /unknown field "mystery"/],
  ["unknown column type", (d) => { d.sections[0].blocks[6].columns[0].type = "chart"; }, /type: must be one of/],
  ["delta column missing prevKey", (d) => { delete d.sections[0].blocks[6].columns[4].prevKey; }, /prevKey/],
  ["bar column without denominator", (d) => { const b = d.sections[0].blocks[6]; delete b.total; }, /requires block-level "total"/],
  ["defaultSort on unknown column", (d) => { d.sections[0].blocks[6].defaultSort.key = "nope"; }, /no column "nope"/],
  ["sparkline shorter than two points", (d) => { d.kpis[0].sparkline = { xs: ["a"], values: [1] }; }, /at least 2 points/],
  ["spark column with one numeric point", (d) => { d.sections[0].blocks[6].rows[0].trend = [null, 3, null, null]; }, /at least 2 numeric points/],
  ["text block without content", (d) => { const b = d.sections[1].blocks[0]; delete b.items; }, /provide "paragraphs" and\/or "items"/],
  ["unsupported schema version", (d) => { d.schema = 2; }, /schema: must be 1/],
  ["bad generatedAt", (d) => { d.meta.generatedAt = "yesterday"; }, /generatedAt/],
  ["status missing verdict", (d) => { delete d.sections[0].blocks[7].verdict; }, /missing required field "verdict"/],
  ["status verdict bad tone", (d) => { d.sections[0].blocks[7].verdict.tone = "mauve"; }, /tone: color must be one of/],
  ["status duplicate state key", (d) => { d.sections[0].blocks[7].states[1].key = "proven"; }, /duplicate state key/],
  ["status state bad color", (d) => { d.sections[0].blocks[7].states[0].color = "red"; }, /color must be one of/],
  ["status row unknown state", (d) => { d.sections[0].blocks[7].rows[0].state = "nope"; }, /must match a defined state key/],
  ["status duplicate row id", (d) => { d.sections[0].blocks[7].rows[1].id = "r_proven"; }, /duplicate row id/],
  ["status missing remaining", (d) => { delete d.sections[0].blocks[7].rows[0].remaining; }, /missing required field "remaining"/],
  ["status blocking not boolean", (d) => { d.sections[0].blocks[7].states[0].blocking = "no"; }, /blocking: must be boolean/],
];
for (const [name, fn, re] of badCases) {
  test(`validator rejects: ${name}`, () => expectError(mutate(fn), re, name));
}

test("validator accepts nulls everywhere legitimately optional", () => {
  const d = clone(fixture);
  d.subtitle = "";
  d.kpis[0].value = null;
  d.kpis[0].prev = null;
  delete d.kpis[0].sparkline;
  d.sections[0].blocks[0].segments = [{ label: "Nothing", value: 0 }];
  d.sections[0].blocks[0].total = 0;
  assert.deepEqual(validateData(d), []);
});

test("validator accepts yMin/yTicks and opt columns", () => {
  const d = clone(fixture);
  d.sections[0].blocks[3].yMin = 0;
  d.sections[0].blocks[3].yTicks = 6;
  d.sections[0].blocks[6].columns[0].opt = true;
  assert.deepEqual(validateData(d), []);
});

test("validator accepts semantic tokens unknown and skipped", () => {
  const d = clone(fixture);
  d.kpis[0].color = "unknown";
  d.sections[0].blocks[0].segments[1].color = "skipped";
  d.sections[0].blocks[6].rows[0].tone = "unknown";
  assert.deepEqual(validateData(d), []);
});

// ---------------------------------------------------------------- stats.mjs
const approx = (a, b, eps = 1e-9) => assert.ok(Math.abs(a - b) < eps, `expected ${a} ≈ ${b}`);
test("stats: sum / mean / median / quantile ignore nulls and return null when empty", () => {
  assert.equal(stats.sum([1, 2, 3]), 6);
  assert.equal(stats.sum([null, 2, 3]), 5);
  assert.equal(stats.sum([null, undefined]), null);
  assert.equal(stats.mean([2, 4, 6]), 4);
  assert.equal(stats.median([1, 2, 3, 4]), 2.5);
  assert.equal(stats.median([5]), 5);
  assert.equal(stats.quantile([1, 2, 3, 4, 5], 0.25), 2);
  assert.equal(stats.quantile([], 0.5), null);
  assert.throws(() => stats.sum(["7"]), RangeError);
  assert.throws(() => stats.median([NaN]), RangeError);
});
test("stats: stdev (sample vs population)", () => {
  approx(stats.stdev([2, 4, 4, 4, 5, 5, 7, 9]), 2.138089935, 1e-6);
  approx(stats.stdev([2, 4, 4, 4, 5, 5, 7, 9], { sample: false }), 2, 1e-9);
  assert.equal(stats.stdev([1]), null);
});
test("stats: shareOf / pctChange / ppChange refuse missing data", () => {
  assert.equal(stats.shareOf(25, 200), 0.125);
  assert.equal(stats.shareOf(0, 100), 0);
  assert.equal(stats.shareOf(5, 0), null);
  assert.equal(stats.shareOf(null, 10), null);
  approx(stats.pctChange(120, 100), 0.2);
  approx(stats.pctChange(50, 100), -0.5);
  assert.equal(stats.pctChange(1, 0), null);
  assert.equal(stats.pctChange(null, 4), null);
  approx(stats.ppChange(0.62, 0.58), 0.04, 1e-12);
  assert.equal(stats.ppChange(0.5, null), null);
});
test("stats: meanCI95 uses t distribution and handles constant data", () => {
  const ci = stats.meanCI95([10, 12, 11, 13, 12]);
  approx(ci.mean, 11.6);
  approx(ci.halfWidth, 1.415487, 1e-4);
  approx(ci.low, 10.184513, 1e-4);
  approx(ci.high, 13.015487, 1e-4);
  assert.equal(ci.n, 5);
  assert.deepEqual(stats.meanCI95([7, 7, 7]), { mean: 7, n: 3, stdev: 0, halfWidth: 0, low: 7, high: 7 });
  assert.equal(stats.meanCI95([1]), null);
});
test("stats: wilsonInterval", () => {
  const w = stats.wilsonInterval(50, 100);
  approx(w.p, 0.5);
  approx(w.low, 0.4038, 0.001);
  approx(w.high, 0.5962, 0.001);
  assert.equal(stats.wilsonInterval(1, 0), null);
  assert.equal(stats.wilsonInterval(11, 10), null);
  const edge = stats.wilsonInterval(0, 10);
  assert.equal(edge.low, 0);
  assert.ok(edge.high > 0 && edge.high < 0.4);
});
test("stats: linearSlope", () => {
  approx(stats.linearSlope([0, 1, 2, 3], [1, 3, 5, 7]), 2);
  approx(stats.linearSlope([0, null, 2, 4], [0, 100, 4, 8]), 2);
  assert.equal(stats.linearSlope([1, 1, 1], [2, 3, 4]), null);
  assert.equal(stats.linearSlope([1], [2]), null);
  assert.throws(() => stats.linearSlope([1, 2], [1]), TypeError);
});

// ---------------------------------------------------------------- build.mjs
const built = join(tmp, "report.html");
const dataPath = join(tmp, "sample.json");
writeFileSync(dataPath, JSON.stringify(fixture, null, 2));

test("build: injects data, escapes HTML-breaking characters, round-trips through extractStats", () => {
  const evil = clone(fixture);
  evil.subtitle = "</script><img src=x onerror=alert(1)>&\u2028\u2029";
  evil.sections[0].blocks[0].note = "<!-- -->";
  assert.deepEqual(validateData(evil), []);
  const html = injectData(readFileSync(join(KIT, "template.html"), "utf8"), evil);
  assert.ok(!html.includes("</script><img src=x"), "raw closing script tag leaked from JSON");
  assert.ok(escapeJsonForHtml("<>&\u2028\u2029") === "\\u003c\\u003e\\u0026\\u2028\\u2029");
  assert.ok(deepEqual(extractStats(html), evil));
});

test("build: CLI writes a valid single-file report", () => {
  const r = node("build.mjs", [dataPath, "--out", built]);
  assert.equal(r.status, 0, r.stderr);
  assert.match(r.stdout, /wrote .*4 KPIs, 2 sections, 9 blocks/);
  const html = readFileSync(built, "utf8");
  assert.deepEqual(extractStats(html), fixture);
  assert.ok(!html.includes(MARKER));
  assert.deepEqual(offlineScan(html), []);
});

test("build: --check passes when fresh and fails when stale or missing", () => {
  let r = node("build.mjs", [dataPath, "--out", built, "--check"]);
  assert.equal(r.status, 0, r.stderr);
  assert.match(r.stdout, /up to date/);
  const staleData = join(tmp, "stale.json");
  const d = clone(fixture);
  d.title = "Fixture — changed title";
  writeFileSync(staleData, JSON.stringify(d, null, 2));
  r = node("build.mjs", [staleData, "--out", built, "--check"]);
  assert.equal(r.status, 1);
  assert.match(r.stderr, /STALE/);
  r = node("build.mjs", [dataPath, "--out", join(tmp, "nope.html"), "--check"]);
  assert.equal(r.status, 1);
  assert.match(r.stderr, /STALE: .* does not exist/);
});

test("build: rejects invalid data without writing output", () => {
  const badData = join(tmp, "bad.json");
  const d = clone(fixture);
  d.sections[0].blocks[0].total = 999;
  writeFileSync(badData, JSON.stringify(d));
  const out = join(tmp, "bad-report.html");
  const r = node("build.mjs", [badData, "--out", out]);
  assert.equal(r.status, 1);
  assert.match(r.stderr, /INVALID/);
  assert.ok(!existsSync(out));
});

test("build: rejects templates without exactly one marker", () => {
  const src = readFileSync(join(KIT, "template.html"), "utf8");
  const zero = join(tmp, "zero.html"), two = join(tmp, "two.html");
  writeFileSync(zero, src.replace(MARKER, ""));
  writeFileSync(two, src.replace(MARKER, MARKER + MARKER));
  let r = node("build.mjs", [dataPath, "--out", join(tmp, "z.html"), "--template", zero]);
  assert.equal(r.status, 1);
  assert.match(r.stderr, /exactly one/);
  r = node("build.mjs", [dataPath, "--out", join(tmp, "t.html"), "--template", two]);
  assert.equal(r.status, 1);
  assert.match(r.stderr, /exactly one/);
});

test("build: rejects unparseable JSON", () => {
  const broken = join(tmp, "broken.json");
  writeFileSync(broken, "{ not json");
  const r = node("build.mjs", [broken, "--out", join(tmp, "broken.html")]);
  assert.equal(r.status, 1);
  assert.match(r.stderr, /cannot read\/parse/);
});

// ---------------------------------------------------------------- offline scan
test("offline scan: clean report passes; each external or network pattern fails", () => {
  const html = readFileSync(built, "utf8");
  assert.deepEqual(offlineScan(html), []);
  const cases = [
    ["http URL", (h) => h.replace("</body>", '<img src="https://example.com/pixel.png" alt=""></body>'), /embedded media|http\(s\) URL/],
    ["link tag", (h) => h.replace("</head>", '<link rel="stylesheet" href="x.css"></head>'), /<link> tag/],
    ["script src", (h) => h.replace("</body>", '<script src="x.js"></script></body>'), /<script src>/],
    ["CSS @import", (h) => h.replace("</style>", "@import 'x.css';\n</style>"), /@import/],
    ["CSS url()", (h) => h.replace("</style>", "body{background:url(x.png)}\n</style>"), /url\(\)/],
    ["font face", (h) => h.replace("</style>", "@font-face{font-family:x;src:local(x)}\n</style>"), /@font-face/],
    ["unsanitized http", (h) => h.replace("</body>", "<!-- see http://example.org --></body>"), /http\(s\) URL/],
    ["fetch call", (h) => h.replace("window.__reportReady = true;", "window.__reportReady = true; fetch('data.json');"), /fetch\(\)/],
    ["WebSocket", (h) => h.replace("window.__reportReady = true;", "window.__reportReady = true; new WebSocket('ws://x');"), /WebSocket/],
    ["leftover marker", (h) => h.replace("</body>", `<!-- ${MARKER} --></body>`), /template marker/],
    ["extra script", (h) => h.replace("</body>", "<script>1</script></body>"), /exactly 2 inline/],
  ];
  for (const [name, fn, re] of cases) {
    const errs = offlineScan(fn(html));
    expectError(errs, re, name);
  }
  assert.deepEqual(offlineScan("<svg xmlns=\"http://www.w3.org/2000/svg\"></svg><script></script><script></script>"), []);
});

test("extractStats rejects missing or duplicated stats blocks", () => {
  assert.throws(() => extractStats("<html></html>"), /exactly one stats/);
  const html = readFileSync(built, "utf8");
  const m = html.match(/<script type="application\/json" id="stats">[\s\S]*?<\/script>/)[0];
  assert.throws(() => extractStats(html.replace(m, m + m)), /exactly one stats/);
});

// ---------------------------------------------------------------- browser verify
const shots = join(tmp, "shots");
let validOutput = "";
test("verify: fixture report passes browser verification with screenshots", () => {
  const r = node("verify.mjs", [dataPath, "--report", built, "--screenshots", shots, ...chromeArgs], 120000);
  validOutput = r.stdout + r.stderr;
  assert.equal(r.status, 0, validOutput);
  assert.match(r.stdout, /offline scan: clean/);
  assert.match(r.stdout, /embedded JSON: matches data\.json/);
  assert.match(r.stdout, /VERIFIED/);
  assert.match(r.stdout, /4 KPIs, 9 blocks, 24 table cells, 4 chart modes/);
  for (const f of ["desktop-light.png", "desktop-dark.png", "mobile-light.png"]) {
    const p = join(shots, f);
    assert.ok(existsSync(p), `missing screenshot ${f}`);
    const b = readFileSync(p);
    assert.ok(statSync(p).size > 5000, `${f} suspiciously small`);
    assert.equal(b.subarray(0, 8).toString("hex"), "89504e470d0a1a0a");
  }
  const html = readFileSync(built, "utf8");
  assert.deepEqual(extractStats(html), fixture);
});

const faultDir = join(tmp, "faults");
mkdirSync(faultDir, { recursive: true });
function runFault(name, mutateHtml, expect) {
  test(`verify rejects fault: ${name}`, () => {
    let html = readFileSync(built, "utf8");
    const next = mutateHtml(html);
    assert.notEqual(next, html, "fault injection did not change the report");
    const p = join(faultDir, `${name.replace(/[^a-z0-9]+/gi, "-")}.html`);
    writeFileSync(p, next);
    const r = node("verify.mjs", [dataPath, "--report", p, ...chromeArgs], 60000);
    assert.notEqual(r.status, 0, `expected verify to fail for ${name}\n${r.stdout}`);
    const out = r.stdout + r.stderr;
    assert.match(out, /FAILED/);
    assert.match(out, expect);
  });
}
runFault("embedded json tampered",
  (h) => h.replace('"value":45', '"value":46'),
  /embedded JSON differs from data\.json/);
runFault("displayed KPI value mutated after render",
  (h) => h.replace("window.__reportReady = true;", "window.__reportReady = true; document.querySelector('[data-role=\"value\"]').textContent = '999';"),
  /KPI "gate_passed"\.value: DOM "999"/);
runFault("external image injected",
  (h) => h.replace("</body>", '<img src="https://example.com/pixel.png" alt=""></body>'),
  /offline scan: found an embedded media\/resource tag/);
runFault("leftover template marker injected",
  (h) => h.replace("</body>", `<!-- ${MARKER} --></body>`),
  /template marker/);
runFault("table sort direction broken",
  (h) => h.replace("if (sortState && sortState.ci === th.cellIndex) dir = -sortState.dir;", "if (sortState && sortState.ci === th.cellIndex) dir = sortState.dir;"),
  /sort by "words" \(asc\)/);
runFault("chart stroke color changed",
  (h) => h.replace("stroke: s.css", "stroke: \"#123456\""),
  /stroke/);
runFault("x-axis tick labels overlap",
  (h) => h.replace("if (l < prevRight + 8) continue;", "if (false) continue;"),
  /x-axis tick labels overlap/);
runFault("theme toggle broken",
  (h) => h.replace('themeBtn.textContent = "Theme: " + t;', 'themeBtn.textContent = "Theme";'),
  /theme light/);
runFault("semantic tokens collapsed to one color",
  (h) => h.replace("--unknown: var(--s4); --skipped: var(--other);", "--unknown: var(--other); --skipped: var(--other);"),
  /semantic tokens \[light\]: --unknown and --skipped/);
runFault("muted text contrast regression",
  (h) => h.replace("--ink: #171612; --ink-2: #48463f; --muted: #69665c;", "--ink: #171612; --ink-2: #48463f; --muted: #999999;"),
  /contrast \[light\] --muted on (card|page)/);
runFault("keyboard focus ring removed",
  (h) => h.replace(":where(a, button, [tabindex]):focus-visible { outline: 2px solid var(--focus); outline-offset: 2px; border-radius: 4px; }", ":where(a, button, [tabindex]):focus-visible { outline: none; }"),
  /keyboard focus-visible ring missing/);
runFault("table keyboard sort disabled",
  (h) => h.replace('if (evt.key === "Enter" || evt.key === " ") {', 'if (evt.key === "NoSuchKey") {'),
  /sort by "words"/);
runFault("chart keyboard live announcement disabled",
  (h) => h.split("if (speak) announce(title, rows);").join("if (false) announce(title, rows);"),
  /live region/);
runFault("pinned tooltip dismissed on pointer leave",
  (h) => h.split('hit.addEventListener("pointerleave", () => { if (!pinned) { activeIndex = null; hideAll(); } });').join('hit.addEventListener("pointerleave", () => { activeIndex = null; hideAll(); });'),
  /pinned tooltip disappeared/);
runFault("percentage chart tooltip delta uses relative percent",
  (h) => h.replace('const deltaMode = (f === "pct" || f === "pct0") ? "pp" : "pct";', 'const deltaMode = "pct";'),
  /tooltip rows/);
runFault("optional table column not hidden on mobile",
  (h) => h.replace("@media (max-width: 600px) { .opt { display: none; } }", ""),
  /is optional but visible at 390px/);
runFault("status verdict label mutated after render",
  (h) => h.replace("window.__reportReady = true;", "window.__reportReady = true; document.querySelector('[data-role=\"verdict-label\"]').textContent = 'Cleared';"),
  /status_panel"\.verdict\.label: DOM "Cleared"/);
runFault("status state count mutated after render",
  (h) => h.replace("window.__reportReady = true;", "window.__reportReady = true; document.querySelector('[data-state-count=\"proven\"] [data-role=\"count\"]').textContent = '9';"),
  /states\[proven\]: count "9"/);
runFault("status row dot color changed",
  (h) => h.replace("window.__reportReady = true;", "window.__reportReady = true; document.querySelector('[data-status-row=\"r_proven\"] [data-state-dot]').style.background = '#123456';"),
  /status "status_panel" \[light\] row "r_proven": rendered dot/);
runFault("status mobile header not collapsed",
  (h) => h.replace("  .status-row.status-head { display: none; }", "  .status-row.status-head { display: grid; }"),
  /status "status_panel" \[mobile\]: column header is visible/);
runFault("status track contrast regression",
  (h) => h.replace("--track: #e8e4d8;", "--track: #8a8578;"),
  /contrast \[light\] --ink-2 on --track/);

// ---------------------------------------------------------------- done
console.log("");
if (keep) console.log(`kept temp dir: ${tmp}`);
else rmSync(tmp, { recursive: true, force: true });
if (failed) {
  console.error(`${failed} failed, ${passed} passed`);
  for (const f of failures) console.error(`\n--- ${f.name}\n${f.error.stack || f.error.message}`);
  process.exit(1);
}
console.log(`${passed} passed`);
