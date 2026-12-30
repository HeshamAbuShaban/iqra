#!/usr/bin/env node
// Independently verify a built metrics report:
//   1. re-validate data.json, re-scan the HTML for external resources,
//   2. confirm embedded JSON === data.json,
//   3. load the file in headless Chromium (zero network), recompute every visible
//      number/string from data.json, check sorting, hover tooltips, chart geometry,
//      theme toggle and mobile overflow, optionally saving screenshots.
// Usage: node verify.mjs <data.json> [--report report.html] [--chrome path] [--screenshots dir]

import { existsSync, mkdirSync, readFileSync, statSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import { validateData, COLORS } from "./validate.mjs";
import { launchChrome, closeChrome, evaluate, waitFor, screenshot, findChrome, sleep } from "./cdp.mjs";

const MARKER = "/*__DATA__*/";
const TOKENS = COLORS;
const tokenColor = (t, fallback = "s1") => `var(--${TOKENS.includes(t) ? t : fallback})`;
const LIGHT_BG = "rgb(241, 239, 231)";
const DARK_BG = "rgb(13, 17, 16)";
const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];

// ---------- formatters (must stay identical to template.html) ----------
function groupInt(n) {
  const neg = n < 0;
  const s = String(Math.round(Math.abs(n)));
  return (neg ? "-" : "") + s.replace(/\B(?=(\d{3})+(?!\d))/g, ",");
}
function fmt(v, f) {
  if (v == null) return "—";
  switch (f || "int") {
    case "int": return groupInt(v);
    case "dec1": return Number(v).toFixed(1);
    case "dec2": return Number(v).toFixed(2);
    case "pct": return (Number(v) * 100).toFixed(1) + "%";
    case "pct0": return Math.round(Number(v) * 100) + "%";
    default: return String(v);
  }
}
function deltaInfo(cur, prev, mode = "pct", digits = 1, fmtName = "int") {
  if (cur == null || prev == null) return null;
  const diff = cur - prev;
  if (diff === 0) {
    const text = mode === "pct" ? (0).toFixed(digits) + "%" : mode === "pp" ? (0).toFixed(digits) + " pp" : fmt(0, fmtName);
    return { dir: 0, text, value: 0 };
  }
  const sign = diff > 0 ? "▲" : "▼";
  if (mode === "pct") {
    if (prev === 0) return { dir: Math.sign(diff), text: sign + " new", value: diff > 0 ? Infinity : -Infinity };
    const p = (diff / Math.abs(prev)) * 100;
    return { dir: Math.sign(diff), text: sign + " " + Math.abs(p).toFixed(digits) + "%", value: p };
  }
  if (mode === "pp") {
    const p = diff * 100;
    return { dir: Math.sign(diff), text: sign + " " + Math.abs(p).toFixed(digits) + " pp", value: p };
  }
  return { dir: Math.sign(diff), text: sign + " " + fmt(Math.abs(diff), fmtName), value: diff };
}
const deltaClass = (dir) => (dir > 0 ? "up" : dir < 0 ? "down" : "flat");
function fmtDateTick(s) {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(s);
  if (!m) return s;
  return MONTHS[Number(m[2]) - 1] + " " + m[3];
}

function shareOf(row, col, block) {
  const value = row[col.valueKey];
  if (value == null) return null;
  const denom = col.totalKey != null ? row[col.totalKey] : block.total;
  if (denom == null || denom === 0) return null;
  return value / denom;
}
function barWidth(frac) {
  const w = frac == null || frac <= 0 ? 0 : Math.max(1, Math.min(1, frac) * 100);
  return w.toFixed(2);
}

// ---------- chart geometry mirror (must stay identical to template.html) ----------
function niceMax(v) {
  if (!(v > 0)) return 1;
  const p = 10 ** Math.floor(Math.log10(v));
  for (const m of [1, 1.5, 2, 2.5, 3, 4, 5, 6, 8, 10]) if (m * p >= v) return m * p;
  return 10 * p;
}
function lineGeometry(spec, mode, W, H) {
  const xs = mode.xs || spec.xs;
  const vals = mode.series.flatMap((s) => s.values.filter((v) => v != null));
  const narrow = W < 460;
  const m = { t: 8, r: narrow ? 54 : 112, b: 18, l: 46 };
  const iw = W - m.l - m.r, ih = H - m.t - m.b;
  const min = spec.yMin != null ? spec.yMin : 0;
  let max = niceMax(vals.length ? Math.max(...vals) : 1);
  if (max <= min) max = min + 1;
  const x = (i) => m.l + (xs.length === 1 ? iw / 2 : (i / (xs.length - 1)) * iw);
  const y = (v) => m.t + ih - ((v - min) / (max - min)) * ih;
  return { xs, m, iw, ih, min, max, x, y };
}
function runsFor(values, x, y) {
  const runs = [];
  let run = [];
  values.forEach((v, i) => {
    if (v == null) { if (run.length) runs.push(run); run = []; return; }
    run.push({ x: x(i), y: y(v) });
  });
  if (run.length) runs.push(run);
  return runs;
}
function curveFor(pts) {
  if (!pts.length) return "";
  if (pts.length === 1) return "M" + pts[0].x.toFixed(1) + "," + pts[0].y.toFixed(1);
  const m = pts.length - 1;
  const dx = [], delta = [];
  for (let i = 0; i < m; i++) {
    dx.push(pts[i + 1].x - pts[i].x);
    delta.push(dx[i] ? (pts[i + 1].y - pts[i].y) / dx[i] : 0);
  }
  const slope = new Array(pts.length);
  slope[0] = delta[0];
  slope[m] = delta[m - 1];
  for (let i = 1; i < m; i++) {
    if (delta[i - 1] * delta[i] <= 0) slope[i] = 0;
    else {
      const w1 = 2 * dx[i] + dx[i - 1];
      const w2 = dx[i] + 2 * dx[i - 1];
      slope[i] = (w1 + w2) / (w1 / delta[i - 1] + w2 / delta[i]);
    }
  }
  for (let i = 0; i < m; i++) {
    if (delta[i] === 0) { slope[i] = 0; slope[i + 1] = 0; }
    else {
      const a = slope[i] / delta[i], b = slope[i + 1] / delta[i];
      const s = a * a + b * b;
      if (s > 9) { const t = 3 / Math.sqrt(s); slope[i] = t * a * delta[i]; slope[i + 1] = t * b * delta[i]; }
    }
  }
  let d = "M" + pts[0].x.toFixed(1) + "," + pts[0].y.toFixed(1);
  for (let i = 0; i < m; i++) {
    const h = dx[i];
    const c1x = pts[i].x + h / 3, c1y = pts[i].y + slope[i] * h / 3;
    const c2x = pts[i + 1].x - h / 3, c2y = pts[i + 1].y - slope[i + 1] * h / 3;
    d += "C" + c1x.toFixed(1) + "," + c1y.toFixed(1) + " " + c2x.toFixed(1) + "," + c2y.toFixed(1) + " " + pts[i + 1].x.toFixed(1) + "," + pts[i + 1].y.toFixed(1);
  }
  return d;
}
function pathFor(values, x, y) {
  let d = "", n = 0;
  for (const run of runsFor(values, x, y)) { d += curveFor(run); n += run.length; }
  return { d, n };
}
function pathPairs(d) {
  return (d.match(/[MLC]/g) || []).length;
}
function countNums(arr) {
  return arr.filter((v) => v != null).length;
}

// ---------- offline scan ----------
export function offlineScan(html) {
  const errs = [];
  if (html.includes(MARKER)) errs.push(`template marker ${MARKER} is still present`);
  // The SVG namespace is an identifier, never a network fetch; drop it before scanning for URLs.
  const hay = html.split("http://www.w3.org/2000/svg").join("");
  const rules = [
    [/<link\b/i, "a <link> tag"],
    [/<script\b[^>]*\bsrc\s*=/i, "<script src>"],
    [/<(img|iframe|video|audio|source|embed|object)\b/i, "an embedded media/resource tag"],
    [/@import\b/i, "CSS @import"],
    [/url\s*\(/i, "a CSS url() reference"],
    [/@font-face\b/i, "an embedded web font"],
    [/https?:\/\//i, "an http(s) URL"],
    [/\bfetch\s*\(/, "a fetch() call"],
    [/\bXMLHttpRequest\b/, "XMLHttpRequest"],
    [/\bWebSocket\b/, "WebSocket"],
    [/\bEventSource\b/, "EventSource"],
    [/\bsendBeacon\b/, "sendBeacon"],
  ];
  for (const [re, what] of rules) {
    const m = re.exec(hay);
    if (m) {
      const at = hay.slice(Math.max(0, m.index - 30), m.index + 60).replace(/\s+/g, " ");
      errs.push(`found ${what}: …${at}…`);
    }
  }
  const scripts = html.match(/<script\b/gi) || [];
  if (scripts.length !== 2) errs.push(`expected exactly 2 inline <script> blocks (JSON + runtime), found ${scripts.length}`);
  return errs;
}

export function extractStats(html) {
  const re = /<script type="application\/json" id="stats">([\s\S]*?)<\/script>/g;
  const ms = [...html.matchAll(re)];
  if (ms.length !== 1) throw new Error(`expected exactly one stats JSON block, found ${ms.length}`);
  return JSON.parse(ms[0][1]);
}

export function deepEqual(a, b) {
  if (a === b) return true;
  if (typeof a !== typeof b) return false;
  if (a === null || b === null) return a === b;
  if (Array.isArray(a)) {
    if (!Array.isArray(b) || a.length !== b.length) return false;
    return a.every((x, i) => deepEqual(x, b[i]));
  }
  if (typeof a === "object") {
    if (Array.isArray(b)) return false;
    const ka = Object.keys(a), kb = Object.keys(b);
    if (ka.length !== kb.length) return false;
    return ka.every((k) => Object.prototype.hasOwnProperty.call(b, k) && deepEqual(a[k], b[k]));
  }
  return false;
}

function flattenBlocks(data) {
  const out = [];
  for (const sec of data.sections) for (const b of sec.blocks) out.push(b);
  return out;
}
function initialOrder(data, spec) {
  if (spec.type !== "table" || !spec.defaultSort) return spec.rows.map((r) => r.id);
  const col = spec.columns.find((c) => c.key === spec.defaultSort.key);
  const dir = spec.defaultSort.dir === "asc" ? 1 : -1;
  return sortedRowIds(spec, col, dir);
}
function sortValues(spec, col) {
  return spec.rows.map((row) => {
    switch (col.type) {
      case "label": return row[col.key] == null ? null : String(row[col.key]);
      case "value": return row[col.key] == null ? null : Number(row[col.key]);
      case "text": return row[col.key] == null ? null : String(row[col.key]);
      case "share":
      case "bar": return shareOf(row, col, spec);
      case "delta": {
        const info = deltaInfo(row[col.valueKey], row[col.prevKey], col.mode || "pct", col.digits ?? 1, col.format || "int");
        return info ? info.value : null;
      }
      default: return null;
    }
  });
}
function sortedRowIds(spec, col, dir) {
  const vals = sortValues(spec, col);
  const ci = spec.columns.indexOf(col);
  return spec.rows
    .map((row, idx) => ({ id: row.id, idx, v: vals[idx] }))
    .sort((a, b) => {
      if (a.v == null && b.v == null) return a.idx - b.idx;
      if (a.v == null) return 1;
      if (b.v == null) return -1;
      const cmp = typeof a.v === "string" || typeof b.v === "string" ? String(a.v).localeCompare(String(b.v)) : a.v - b.v;
      return cmp * dir || a.idx - b.idx;
    })
    .map((x) => x.id);
}
function firstNonNull(spec, col) {
  return sortValues(spec, col).find((v) => v != null);
}
function lineMode(spec, state) {
  return spec.modes ? spec.modes[state.modeIndex] : spec;
}
function tooltipRowsForIndex(spec, mode, i) {
  const f = spec.format || "int";
  const dm = (f === "pct" || f === "pct0") ? "pp" : "pct";
  return mode.series.map((s) => {
    const v = s.values[i];
    let txt = fmt(v, f);
    const prev = i > 0 ? s.values[i - 1] : null;
    if (v != null && prev != null) {
      const di = deltaInfo(v, prev, dm, 1, f);
      if (di) txt += "  " + di.text;
    }
    return { label: s.label, value: txt };
  });
}
function expectedLive(title, rows) {
  return title + ": " + rows.map((r) => r.label + " " + r.value).join(", ");
}
function parseRgb(s) {
  const m = /rgba?\(([^)]+)\)/.exec(s || "");
  if (!m) return null;
  const parts = m[1].split(/[,\s/]+/).filter(Boolean).slice(0, 3).map(Number);
  return parts.length === 3 && parts.every(Number.isFinite) ? parts : null;
}
function relLum(rgb) {
  const f = (c) => {
    const v = c / 255;
    return v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4;
  };
  return 0.2126 * f(rgb[0]) + 0.7152 * f(rgb[1]) + 0.0722 * f(rgb[2]);
}
function contrastRatio(a, b) {
  const ra = parseRgb(a), rb = parseRgb(b);
  if (!ra || !rb) return null;
  const la = relLum(ra), lb = relLum(rb);
  return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
}

function parseArgs(argv) {
  const args = { data: null, report: null, chrome: null, screenshots: null, help: false };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === "--help" || a === "-h") args.help = true;
    else if (a === "--report") args.report = argv[++i];
    else if (a === "--chrome") args.chrome = argv[++i];
    else if (a === "--screenshots") args.screenshots = argv[++i];
    else if (a.startsWith("-")) throw new Error(`unknown option ${a}`);
    else if (!args.data) args.data = a;
    else throw new Error(`unexpected argument ${a}`);
  }
  return args;
}

// ---------- in-page snapshots (run inside Chromium) ----------
function SNAPSHOT_FN() {
  const q = (sel, root = document) => root.querySelector(sel);
  const qa = (sel, root = document) => [...root.querySelectorAll(sel)];
  const attr = (n, a) => (n ? n.getAttribute(a) : null);
  const text = (n) => (n ? n.textContent : null);
  const rect = (n) => {
    if (!n) return null;
    const r = n.getBoundingClientRect();
    return { left: r.left, top: r.top, width: r.width, height: r.height };
  };
  const kpis = qa("[data-kpi]").map((card) => ({
    id: card.dataset.kpi,
    label: text(q(".label", card)),
    value: text(q('[data-role="value"]', card)),
    unit: text(q(".unit", card)),
    delta: text(q('[data-role="delta"]', card)),
    deltaClass: attr(q('[data-role="delta"]', card), "class"),
    line: text(q('[data-role="line"]', card)),
    src: text(q('[data-role="provenance"]', card)),
    hasSpark: !!q(".spark svg", card),
    sparkD: qa(".spark path[data-spark]", card).map((p) => attr(p, "d")),
    sparkA11y: (() => {
      const svg = q(".spark svg", card);
      return svg ? { tabindex: attr(svg, "tabindex"), role: attr(svg, "role"), aria: attr(svg, "aria-label") } : null;
    })(),
  }));
  const blocks = qa("[data-block]").map((b) => {
    const base = {
      id: b.dataset.block,
      type: b.dataset.blockType,
      title: text(q(".ch h3", b)),
      subtitle: text(q(".ch p", b)),
      note: text(q(".note", b)),
      foot: text(q(".foot", b)),
      src: attr(b, "data-source"),
      window: attr(b, "data-window"),
      empty: text(q(".empty", b)),
    };
    if (base.type === "table") {
      const tb = q("table", b);
      base.headers = qa("thead th", tb).map((th) => ({
        col: th.dataset.col,
        label: text(q(".hlabel", th)),
        sortable: th.classList.contains("sortable"),
        ariaSort: attr(th, "aria-sort"),
        arrow: text(q(".arrow", th)),
        tabindex: attr(th, "tabindex"),
        scope: attr(th, "scope"),
      }));
      base.rows = qa("tbody tr", tb).map((tr) => ({
        id: tr.dataset.rowId,
        cells: qa("td", tr).map((td) => ({
          col: td.dataset.col,
          text: text(td),
          sort: td.hasAttribute("data-sort") ? td.getAttribute("data-sort") : null,
          barWidth: td.hasAttribute("data-bar-width") ? td.getAttribute("data-bar-width") : null,
          deltaClass: attr(q(".up, .down, .flat", td), "class"),
          sparkD: qa("svg path", td).map((p) => p.getAttribute("d")),
        })),
      }));
    } else if (base.type === "share") {
      base.segments = qa("[data-share-seg]", b).map((n) => ({
        label: n.dataset.shareSeg,
        width: n.dataset.shareWidth,
        styleWidth: n.style.width,
        bg: getComputedStyle(n).backgroundColor,
      }));
      base.rows = qa("[data-share-row]", b).map((r) => ({
        label: r.dataset.shareRow,
        shownLabel: text(q('[data-role="label"]', r)),
        value: text(q('[data-role="value"]', r)),
        pct: text(q('[data-role="pct"]', r)),
      }));
    } else if (base.type === "line") {
      base.legend = qa("[data-legend-item]", b).map((n) => ({ key: n.dataset.legendItem, text: text(n) }));
      base.modes = qa("[data-mode]", b).map((n) => ({ id: n.dataset.mode, label: text(n), pressed: n.getAttribute("aria-pressed") }));
      const svg = q(".chart svg", b);
      if (svg) {
        base.svgBox = attr(svg, "viewBox");
        base.svgRect = rect(svg);
        base.svgA11y = { tabindex: attr(svg, "tabindex"), role: attr(svg, "role"), aria: attr(svg, "aria-label") };
        base.paths = qa("path[data-series]", svg).map((p) => ({ key: p.dataset.series, d: p.getAttribute("d"), stroke: p.style.stroke || attr(p, "stroke") }));
        base.hit = rect(q("rect.hit", svg));
        base.ticks = qa("text[data-axis-tick]", svg).map((n) => {
          const bb = n.getBBox();
          return { text: text(n), x: bb.x, y: bb.y, w: bb.width, h: bb.height };
        });
      }
    } else if (base.type === "text") {
      base.paragraphs = qa(".prose", b).map((n) => text(n));
      base.items = qa(".prose-list li", b).map((n) => text(n));
    } else if (base.type === "status") {
      const verdict = q('[data-role="verdict"]', b);
      base.verdict = {
        label: text(q('[data-role="verdict-label"]', b)),
        detail: text(q('[data-role="verdict-detail"]', b)),
        tone: attr(verdict, "data-tone"),
        accent: verdict ? getComputedStyle(verdict).borderLeftColor : null,
      };
      base.stateCounts = qa("[data-state-count]", b).map((n) => ({
        key: n.dataset.stateCount,
        blocking: n.dataset.stateBlocking,
        label: text(q('[data-role="state-label"]', n)),
        count: text(q('[data-role="count"]', n)),
        dot: q("[data-state-dot]", n) ? getComputedStyle(q("[data-state-dot]", n)).backgroundColor : null,
      }));
      base.blockingCount = text(q('[data-role="blocking-count"]', b));
      base.statusRows = qa("[data-status-row]", b).map((r) => ({
        id: r.dataset.statusRow,
        state: r.dataset.state,
        stateLabel: text(q('[data-field="state"] [data-role="state-label"]', r)),
        stateDot: q('[data-field="state"] [data-state-dot]', r) ? getComputedStyle(q('[data-field="state"] [data-state-dot]', r)).backgroundColor : null,
        area: text(q('[data-field="area"]', r)),
        evidence: text(q('[data-field="evidence"]', r)),
        remaining: text(q('[data-field="remaining"]', r)),
      }));
    }
    return base;
  });
  return {
    title: document.title,
    h1: text(q("#title")),
    subtitle: text(q("#subtitle")),
    meta: qa("#meta .chip").map((n) => text(n)),
    nav: qa("#nav a").map((a) => ({ text: text(a), href: attr(a, "href") })),
    footer: text(q("#footer")),
    themeAttr: attr(document.documentElement, "data-theme"),
    themeBtn: text(q("#theme")),
    bg: getComputedStyle(document.body).backgroundColor,
    overflow: { doc: document.documentElement.scrollWidth, body: document.body.scrollWidth, inner: window.innerWidth },
    kpis,
    blocks,
  };
}
function TIP_FN() {
  const tip = document.getElementById("tip");
  return {
    display: getComputedStyle(tip).display,
    title: (tip.querySelector(".t") || {}).textContent ?? null,
    rows: [...tip.querySelectorAll(".r")].map((r) => ({
      label: r.querySelector("span").textContent,
      value: r.querySelector("b").textContent,
    })),
  };
}
const snapshot = (client) => evaluate(client, `(${SNAPSHOT_FN.toString()})()`);
const tipState = (client) => evaluate(client, `(${TIP_FN.toString()})()`);
async function click(client, expression) {
  await evaluate(client, `${expression}.click(); true`);
  await sleep(40);
}
async function movePointer(client, x, y) {
  await client.send("Input.dispatchMouseEvent", { type: "mouseMoved", x, y, button: "none" });
  await sleep(45);
}
async function blockOrder(client, id) {
  const js = `(() => {
    const b = [...document.querySelectorAll('[data-block]')].find(x => x.dataset.block === ${JSON.stringify(id)});
    const tb = b.querySelector('table');
    return {
      ids: [...tb.tBodies[0].rows].map(r => r.dataset.rowId),
      headers: [...tb.tHead.rows[0].cells].map(th => ({
        col: th.dataset.col, ariaSort: th.getAttribute('aria-sort'),
        arrow: (th.querySelector('.arrow') || {}).textContent || null
      }))
    };
  })()`;
  return evaluate(client, js);
}

// ---------- static checks against data.json ----------
function checkReportChrome(data, snap, fail) {
  if (snap.title !== data.title) fail(`document.title: got ${JSON.stringify(snap.title)}, expected ${JSON.stringify(data.title)}`);
  if (snap.h1 !== data.title) fail(`h1: got ${JSON.stringify(snap.h1)}, expected ${JSON.stringify(data.title)}`);
  const expSub = data.subtitle ? data.subtitle : null;
  if ((snap.subtitle || null) !== expSub) fail(`subtitle: got ${JSON.stringify(snap.subtitle)}, expected ${JSON.stringify(expSub)}`);
  const expMeta = [];
  if (data.meta.sourceRevision) expMeta.push(`revision ${data.meta.sourceRevision}`);
  if (data.meta.generatedAt) expMeta.push(`snapshot ${String(data.meta.generatedAt).slice(0, 10)}`);
  if (!deepEqual(snap.meta, expMeta)) fail(`meta chips: got ${JSON.stringify(snap.meta)}, expected ${JSON.stringify(expMeta)}`);
  const expNav = [];
  if (data.kpis.length) expNav.push({ text: "Overview", href: "#overview" });
  for (const s of data.sections) expNav.push({ text: s.title, href: `#${s.id}` });
  if (!deepEqual(snap.nav, expNav)) fail(`nav: got ${JSON.stringify(snap.nav)}, expected ${JSON.stringify(expNav)}`);
  const footNeed = [data.meta.generatedAt, data.meta.sourceRevision, data.meta.window, data.meta.footer, "Hugging Face hub-stats (Apache-2.0)"].filter((s) => s);
  for (const s of footNeed) if (!snap.footer.includes(s)) fail(`footer is missing ${JSON.stringify(s)}`);
}

function checkKpis(data, snap, fail) {
  if (snap.kpis.length !== data.kpis.length) {
    fail(`KPI count: got ${snap.kpis.length}, expected ${data.kpis.length}`);
    return 0;
  }
  let count = 0;
  data.kpis.forEach((k, i) => {
    const s = snap.kpis[i];
    const p = `KPI "${k.id}"`;
    if (s.id !== k.id) fail(`${p}: order/id mismatch, got "${s.id}"`);
    if (s.label !== k.label) fail(`${p}.label: got ${JSON.stringify(s.label)}, expected ${JSON.stringify(k.label)}`);
    const ev = fmt(k.value, k.format);
    if (s.value !== ev) fail(`${p}.value: DOM ${JSON.stringify(s.value)} != expected ${JSON.stringify(ev)}`);
    const eu = k.unit ? k.unit : null;
    if ((s.unit || null) !== eu) fail(`${p}.unit: DOM ${JSON.stringify(s.unit)} != expected ${JSON.stringify(eu)}`);
    const di = deltaInfo(k.value, k.prev, "pct", k.deltaDigits ?? 1, k.format);
    if (di) {
      if (s.delta !== di.text) fail(`${p}.delta: DOM ${JSON.stringify(s.delta)} != expected ${JSON.stringify(di.text)}`);
      const ec = "kd " + deltaClass(di.dir);
      if (s.deltaClass !== ec) fail(`${p}.deltaClass: DOM ${JSON.stringify(s.deltaClass)} != expected ${JSON.stringify(ec)}`);
    } else {
      if (s.delta != null) fail(`${p}.delta: expected absent, got ${JSON.stringify(s.delta)}`);
    }
    const eline = k.line ? k.line : null;
    if ((s.line || null) !== eline) fail(`${p}.line: DOM ${JSON.stringify(s.line)} != expected ${JSON.stringify(eline)}`);
    const esrc = `${k.source} · ${k.window}`;
    if (s.src !== esrc) fail(`${p}.src: DOM ${JSON.stringify(s.src)} != expected ${JSON.stringify(esrc)}`);
    if (s.hasSpark !== !!k.sparkline) fail(`${p}.spark: hasSpark=${s.hasSpark}, expected ${!!k.sparkline}`);
    if (k.sparkline) {
      const a = s.sparkA11y || {};
      if (a.tabindex !== "0" || a.role !== "img" || !a.aria || !a.aria.includes(k.label) || !/arrow keys/i.test(a.aria)) {
        fail(`${p}.spark: interactive accessibility attributes missing (${JSON.stringify(a)})`);
      }
      const nums = countNums(k.sparkline.values);
      if (s.sparkD.length !== 1) fail(`${p}.spark: expected 1 path, got ${s.sparkD.length}`);
      else {
        const d = s.sparkD[0];
        if (/NaN|Infinity/.test(d)) fail(`${p}.spark: non-finite coordinate in path`);
        if (pathPairs(d) !== nums) fail(`${p}.spark: ${pathPairs(d)} points != ${nums} numeric values`);
      }
    }
    count++;
  });
  return count;
}

function checkBlockStatic(data, spec, s, fail) {
  const p = `block "${spec.id}"`;
  if (!s) { fail(`${p}: missing from DOM`); return; }
  if (s.type !== spec.type) fail(`${p}.type: got ${s.type}, expected ${spec.type}`);
  if (s.title !== spec.title) fail(`${p}.title: got ${JSON.stringify(s.title)}, expected ${JSON.stringify(spec.title)}`);
  const esub = spec.subtitle ? spec.subtitle : null;
  if ((s.subtitle || null) !== esub) fail(`${p}.subtitle: got ${JSON.stringify(s.subtitle)}, expected ${JSON.stringify(esub)}`);

  if (spec.type === "text") {
    if (!deepEqual(s.paragraphs, spec.paragraphs || [])) fail(`${p}.paragraphs mismatch`);
    if (!deepEqual(s.items, spec.items || [])) fail(`${p}.items mismatch`);
    return;
  }
  const ef = `Source: ${spec.source} · Window: ${spec.window}`;
  if (s.foot !== ef) fail(`${p}.foot: got ${JSON.stringify(s.foot)}, expected ${JSON.stringify(ef)}`);
  if (s.src !== spec.source) fail(`${p}.source attr: got ${JSON.stringify(s.src)}`);
  if (s.window !== spec.window) fail(`${p}.window attr: got ${JSON.stringify(s.window)}`);
  const enote = spec.note ? spec.note : null;
  if ((s.note || null) !== enote) fail(`${p}.note: got ${JSON.stringify(s.note)}, expected ${JSON.stringify(enote)}`);

  if (spec.type === "table") {
    const cols = spec.columns;
    if (s.headers.length !== cols.length) fail(`${p}: header count ${s.headers.length} != ${cols.length}`);
    cols.forEach((c, i) => {
      const h = s.headers[i] || {};
      if (h.col !== c.key) fail(`${p}: header[${i}] col ${JSON.stringify(h.col)} != ${JSON.stringify(c.key)}`);
      const elabel = c.label || "";
      if (h.label !== elabel) fail(`${p}.${c.key}: header label ${JSON.stringify(h.label)} != ${JSON.stringify(elabel)}`);
      const esortable = c.type !== "spark" && c.label !== "";
      if (h.sortable !== esortable) fail(`${p}.${c.key}: sortable=${h.sortable}, expected ${esortable}`);
      if (h.scope !== "col") fail(`${p}.${c.key}: scope ${JSON.stringify(h.scope)} != "col"`);
      if (esortable && h.tabindex !== "0") fail(`${p}.${c.key}: sortable header is not keyboard-focusable (tabindex=${JSON.stringify(h.tabindex)})`);
      if (!esortable && h.tabindex != null) fail(`${p}.${c.key}: non-sortable header has tabindex=${JSON.stringify(h.tabindex)}`);
      const ds = spec.defaultSort && spec.defaultSort.key === c.key ? spec.defaultSort.dir : null;
      const earia = ds ? (ds === "asc" ? "ascending" : "descending") : null;
      if ((h.ariaSort || null) !== earia) fail(`${p}.${c.key}: aria-sort ${JSON.stringify(h.ariaSort)} != ${JSON.stringify(earia)}`);
      const ear = ds ? (ds === "asc" ? "↑" : "↓") : null;
      if ((h.arrow || null) !== ear) fail(`${p}.${c.key}: arrow ${JSON.stringify(h.arrow)} != ${JSON.stringify(ear)}`);
    });
    const order = initialOrder(data, spec);
    const gotOrder = s.rows.map((r) => r.id);
    if (!deepEqual(gotOrder, order)) fail(`${p}: initial row order ${JSON.stringify(gotOrder)} != ${JSON.stringify(order)}`);
    for (const row of spec.rows) {
      const sr = s.rows.find((r) => r.id === row.id);
      if (!sr) { fail(`${p}: row "${row.id}" missing`); continue; }
      if (sr.cells.length !== cols.length) { fail(`${p}.${row.id}: cell count ${sr.cells.length} != ${cols.length}`); continue; }
      cols.forEach((c, i) => {
        const cell = sr.cells[i];
        const cp = `${p}.${row.id}.${c.key}`;
        if (cell.col !== c.key) fail(`${cp}: cell col ${JSON.stringify(cell.col)}`);
        let etext, esort = null, edelta = null, ebar = null, esparkN = null;
        const v = row[c.key];
        if (c.type === "label") {
          etext = v == null ? "—" : String(v);
          esort = v == null ? null : String(v);
        } else if (c.type === "value") {
          etext = fmt(v, c.format || "int") + (c.suffix || "");
          esort = v == null ? null : String(Number(v));
        } else if (c.type === "text") {
          etext = v == null ? "—" : String(v);
          esort = v == null ? null : String(v);
        } else if (c.type === "share") {
          const frac = shareOf(row, c, spec);
          etext = frac == null ? "—" : (frac * 100).toFixed(1) + "%";
          esort = frac == null ? null : String(frac);
        } else if (c.type === "bar") {
          const frac = shareOf(row, c, spec);
          etext = null;
          esort = frac == null ? null : String(frac);
          ebar = barWidth(frac);
        } else if (c.type === "delta") {
          const info = deltaInfo(row[c.valueKey], row[c.prevKey], c.mode || "pct", c.digits ?? 1, c.format || "int");
          etext = info ? info.text : "—";
          esort = info ? String(info.value) : null;
          edelta = info ? deltaClass(info.dir) : null;
        } else if (c.type === "spark") {
          if (Array.isArray(v)) esparkN = countNums(v);
          else etext = "—";
        }
        if (etext != null && cell.text !== etext) fail(`${cp}: text ${JSON.stringify(cell.text)} != expected ${JSON.stringify(etext)}`);
        if ((cell.sort || null) !== esort) fail(`${cp}: data-sort ${JSON.stringify(cell.sort)} != expected ${JSON.stringify(esort)}`);
        if (c.type === "bar") {
          if (cell.barWidth !== ebar) fail(`${cp}: bar width ${JSON.stringify(cell.barWidth)} != expected ${JSON.stringify(ebar)}`);
        }
        if (c.type === "delta") {
          if ((cell.deltaClass || null) !== edelta) fail(`${cp}: delta class ${JSON.stringify(cell.deltaClass)} != expected ${JSON.stringify(edelta)}`);
        }
        if (c.type === "spark") {
          if (esparkN != null) {
            if (cell.sparkD.length !== 1) fail(`${cp}: expected 1 spark path, got ${cell.sparkD.length}`);
            else {
              if (/NaN|Infinity/.test(cell.sparkD[0])) fail(`${cp}: non-finite spark coordinate`);
              if (pathPairs(cell.sparkD[0]) !== esparkN) fail(`${cp}: spark points ${pathPairs(cell.sparkD[0])} != ${esparkN}`);
            }
          } else if (cell.sparkD.length !== 0) fail(`${cp}: expected no spark path for missing data`);
        }
      });
    }
  } else if (spec.type === "share") {
    const total = spec.total != null ? spec.total : spec.segments.reduce((a, x) => a + x.value, 0);
    const f = spec.format || "int";
    if (!(total > 0)) {
      if (s.empty !== "No data") fail(`${p}.empty: got ${JSON.stringify(s.empty)}, expected "No data"`);
      if (s.segments.length || s.rows.length) fail(`${p}: expected no segments/list for zero total`);
      return;
    }
    if (s.empty != null) fail(`${p}.empty: expected none, got ${JSON.stringify(s.empty)}`);
    if (s.segments.length !== spec.segments.length) fail(`${p}: segment count ${s.segments.length} != ${spec.segments.length}`);
    spec.segments.forEach((seg, i) => {
      const ss = s.segments[i] || {};
      const ew = ((seg.value / total) * 100).toFixed(2) + "%";
      if (ss.label !== seg.label) fail(`${p}.segments[${i}]: label ${JSON.stringify(ss.label)} != ${JSON.stringify(seg.label)}`);
      if (ss.width !== ew) fail(`${p}.${seg.label}: width ${JSON.stringify(ss.width)} != ${JSON.stringify(ew)}`);
      if (!(ss.styleWidth.endsWith("%") && Math.abs(parseFloat(ss.styleWidth) - parseFloat(ew)) < 1e-9)) {
        fail(`${p}.${seg.label}: style width ${JSON.stringify(ss.styleWidth)} != ${JSON.stringify(ew)}`);
      }
    });
    if (s.rows.length !== spec.segments.length) fail(`${p}: legend row count ${s.rows.length} != ${spec.segments.length}`);
    spec.segments.forEach((seg, i) => {
      const sr = s.rows[i] || {};
      const ep = ((seg.value / total) * 100).toFixed(1) + "%";
      if (sr.label !== seg.label || sr.shownLabel !== seg.label) fail(`${p}.${seg.label}: legend label mismatch`);
      if (sr.value !== fmt(seg.value, f)) fail(`${p}.${seg.label}: legend value ${JSON.stringify(sr.value)} != ${JSON.stringify(fmt(seg.value, f))}`);
      if (sr.pct !== ep) fail(`${p}.${seg.label}: legend pct ${JSON.stringify(sr.pct)} != ${JSON.stringify(ep)}`);
    });
  } else if (spec.type === "line") {
    const state = { modeIndex: 0 };
    const mode = lineMode(spec, state);
    const xs = mode.xs || spec.xs;
    const expEmpty = mode.series.every((sr) => sr.values.every((v) => v == null));
    if (spec.modes) {
      if (s.modes.length !== spec.modes.length) fail(`${p}: mode button count ${s.modes.length} != ${spec.modes.length}`);
      spec.modes.forEach((m, i) => {
        const sm = s.modes[i] || {};
        if (sm.id !== m.id || sm.label !== m.label) fail(`${p}: mode[${i}] label/id mismatch`);
        if (sm.pressed !== (i === 0 ? "true" : "false")) fail(`${p}: mode[${i}] aria-pressed=${sm.pressed}`);
      });
    } else if (s.modes.length) fail(`${p}: unexpected mode buttons`);
    if (expEmpty) {
      if (s.empty !== "No data") fail(`${p}.empty: got ${JSON.stringify(s.empty)}, expected "No data"`);
      if (s.paths) fail(`${p}: expected no chart for all-null series`);
      return;
    }
    if (s.empty != null) fail(`${p}.empty: expected none, got ${JSON.stringify(s.empty)}`);
    checkLineMode(spec, mode, s, fail, p);
  } else if (spec.type === "status") {
    const v = s.verdict || {};
    if (v.label !== spec.verdict.label) fail(`${p}.verdict.label: DOM ${JSON.stringify(v.label)} != expected ${JSON.stringify(spec.verdict.label)}`);
    if (v.detail !== spec.verdict.detail) fail(`${p}.verdict.detail: DOM ${JSON.stringify(v.detail)} != expected ${JSON.stringify(spec.verdict.detail)}`);
    if (v.tone !== spec.verdict.tone) fail(`${p}.verdict.tone: DOM ${JSON.stringify(v.tone)} != expected ${JSON.stringify(spec.verdict.tone)}`);
    const defs = new Map(spec.states.map((st) => [st.key, st]));
    if (s.stateCounts.length !== spec.states.length) {
      fail(`${p}: state count pills ${s.stateCounts.length} != ${spec.states.length}`);
    } else {
      spec.states.forEach((st, i) => {
        const sc = s.stateCounts[i];
        const expectedCount = String(spec.rows.filter((r) => r.state === st.key).length);
        if (sc.key !== st.key) fail(`${p}.states[${i}]: key ${JSON.stringify(sc.key)} != ${JSON.stringify(st.key)}`);
        if (sc.label !== st.label) fail(`${p}.states[${st.key}].label: DOM ${JSON.stringify(sc.label)} != expected ${JSON.stringify(st.label)}`);
        if (sc.blocking !== String(!!st.blocking)) fail(`${p}.states[${st.key}]: blocking attr ${JSON.stringify(sc.blocking)} != ${JSON.stringify(String(!!st.blocking))}`);
        if (sc.count !== expectedCount) fail(`${p}.states[${st.key}]: count ${JSON.stringify(sc.count)} != expected ${JSON.stringify(expectedCount)}`);
      });
    }
    const blocking = spec.rows.filter((r) => { const st = defs.get(r.state); return st && st.blocking; }).length;
    const eb = `${blocking} blocking ${blocking === 1 ? "item" : "items"}`;
    if (s.blockingCount !== eb) fail(`${p}.blocking-count: DOM ${JSON.stringify(s.blockingCount)} != expected ${JSON.stringify(eb)}`);
    if (s.statusRows.length !== spec.rows.length) fail(`${p}: status rows ${s.statusRows.length} != ${spec.rows.length}`);
    spec.rows.forEach((row, i) => {
      const sr = s.statusRows[i] || {};
      const st = defs.get(row.state) || { label: row.state };
      if (sr.id !== row.id) fail(`${p}.rows[${i}].id: DOM ${JSON.stringify(sr.id)} != expected ${JSON.stringify(row.id)}`);
      if (sr.state !== row.state) fail(`${p}.${row.id}.state: DOM ${JSON.stringify(sr.state)} != expected ${JSON.stringify(row.state)}`);
      if (sr.stateLabel !== st.label) fail(`${p}.${row.id}.state-label: DOM ${JSON.stringify(sr.stateLabel)} != expected ${JSON.stringify(st.label)}`);
      if (sr.area !== row.area) fail(`${p}.${row.id}.area: DOM ${JSON.stringify(sr.area)} != expected ${JSON.stringify(row.area)}`);
      if (sr.evidence !== row.evidence) fail(`${p}.${row.id}.evidence: DOM ${JSON.stringify(sr.evidence)} != expected ${JSON.stringify(row.evidence)}`);
      if (sr.remaining !== row.remaining) fail(`${p}.${row.id}.remaining: DOM ${JSON.stringify(sr.remaining)} != expected ${JSON.stringify(row.remaining)}`);
    });
  }
}

function checkTicksGeometry(ticks, svgBox, fail, p) {
  if (!ticks || !ticks.length) { fail(`${p}: no x-axis tick labels`); return; }
  const vw = Number((svgBox || "").split(" ")[2]);
  for (const t of ticks) {
    if (!(t.w > 0) || !(t.h > 0)) { fail(`${p}: x-axis tick ${JSON.stringify(t.text)} has no rendered size`); continue; }
    if (t.x < -0.5 || t.x + t.w > vw + 0.5) fail(`${p}: x-axis tick ${JSON.stringify(t.text)} overflows the chart (${t.x.toFixed(1)}..${(t.x + t.w).toFixed(1)} of ${vw})`);
  }
  const sorted = [...ticks].sort((a, b) => a.x - b.x);
  for (let i = 1; i < sorted.length; i++) {
    const a = sorted[i - 1], b = sorted[i];
    if (a.x + a.w > b.x + 0.5) fail(`${p}: x-axis tick labels overlap: ${JSON.stringify(a.text)} and ${JSON.stringify(b.text)}`);
  }
}
function checkLineTicks(spec, mode, sb, fail, p) {
  if (!sb || !sb.svgBox) return;
  const ticks = sb.ticks || [];
  checkTicksGeometry(ticks, sb.svgBox, fail, p);
  const xs = mode.xs || spec.xs;
  const allowed = xs.map(fmtDateTick);
  let last = -1;
  for (const t of ticks) {
    const idx = allowed.indexOf(t.text);
    if (idx < 0) { fail(`${p}: x-axis tick ${JSON.stringify(t.text)} is not a formatted xs label`); continue; }
    if (idx <= last) { fail(`${p}: x-axis tick labels out of order or duplicated (${JSON.stringify(t.text)})`); break; }
    last = idx;
  }
  if (ticks.length && ticks[0].text !== allowed[0] && allowed.filter((a) => a === allowed[0]).length === 1) {
    const firstPos = allowed.indexOf(ticks[0].text);
    if (firstPos > 0) fail(`${p}: first x-axis tick is ${JSON.stringify(ticks[0].text)}, expected ${JSON.stringify(allowed[0])}`);
  }
}
function checkLineMode(spec, mode, s, fail, p) {
  const legend = s.legend || [];
  const expLegend = mode.series.length > 1 ? mode.series.length : 0;
  if (legend.length !== expLegend) fail(`${p}: legend count ${legend.length} != ${expLegend}`);
  if (expLegend) mode.series.forEach((sr, i) => {
    const sl = legend[i] || {};
    if (sl.key !== sr.key || sl.text !== sr.label) fail(`${p}: legend[${i}] got ${JSON.stringify(sl)}, expected ${sr.label}`);
  });
  if (!s.svgBox) { fail(`${p}: chart SVG missing`); return; }
  const a = s.svgA11y || {};
  if (a.tabindex !== "0" || a.role !== "img" || !a.aria || !a.aria.includes(spec.title) || !/arrow keys/i.test(a.aria)) {
    fail(`${p}: chart interactive accessibility attributes missing (${JSON.stringify(a)})`);
  }
  const [vw, vh] = s.svgBox.split(" ").slice(2).map(Number);
  const H = spec.height || 220;
  if (!Number.isFinite(vw) || !Number.isFinite(vh)) { fail(`${p}: bad viewBox ${s.svgBox}`); return; }
  if (vh !== H) fail(`${p}: viewBox height ${vh} != expected ${H}`);
  const g = lineGeometry(spec, mode, vw, H);
  if (!s.paths || s.paths.length !== mode.series.length) { fail(`${p}: path count ${s.paths ? s.paths.length : 0} != ${mode.series.length}`); return; }
  mode.series.forEach((sr, i) => {
    const sp = s.paths[i];
    const ep = pathFor(sr.values, g.x, g.y);
    if (sp.key !== sr.key) fail(`${p}: path[${i}] key ${JSON.stringify(sp.key)} != ${JSON.stringify(sr.key)}`);
    if (/NaN|Infinity/.test(sp.d)) fail(`${p}.${sr.key}: non-finite chart coordinate`);
    if (sp.d !== ep.d) fail(`${p}.${sr.key}: chart path does not match recomputed data (got ${pathPairs(sp.d)} pts, expected ${ep.n})`);
    const ec = tokenColor(sr.color);
    if (sp.stroke !== ec) fail(`${p}.${sr.key}: stroke ${JSON.stringify(sp.stroke)} != expected ${JSON.stringify(ec)}`);
  });
}

async function pressKey(client, key) {
  const map = {
    Enter: { code: "Enter", vk: 13, text: "\r" },
    " ": { code: "Space", vk: 32, text: " " },
    Tab: { code: "Tab", vk: 9 },
    Escape: { code: "Escape", vk: 27 },
    ArrowLeft: { code: "ArrowLeft", vk: 37 },
    ArrowRight: { code: "ArrowRight", vk: 39 },
    ArrowUp: { code: "ArrowUp", vk: 38 },
    ArrowDown: { code: "ArrowDown", vk: 40 },
    Home: { code: "Home", vk: 36 },
    End: { code: "End", vk: 35 },
  };
  const m = map[key] || { code: key, vk: 0 };
  const base = { key, code: m.code, windowsVirtualKeyCode: m.vk, nativeVirtualKeyCode: m.vk };
  await client.send("Input.dispatchKeyEvent", { type: "keyDown", ...base, ...(m.text ? { text: m.text } : {}) });
  await client.send("Input.dispatchKeyEvent", { type: "keyUp", ...base });
  await sleep(55);
}
async function liveText(client) {
  return evaluate(client, `(() => { const n = document.getElementById('sr-status'); return n ? n.textContent : null; })()`);
}
async function scrollBlock(client, id) {
  await evaluate(client, `(() => { const b = [...document.querySelectorAll('[data-block]')].find(x => x.dataset.block === ${JSON.stringify(id)}); b.scrollIntoView({ block: 'center' }); return true; })()`);
  await sleep(60);
}
async function clickMode(client, blockId, modeId) {
  await evaluate(client, `(() => { const b = [...document.querySelectorAll('[data-block]')].find(x => x.dataset.block === ${JSON.stringify(blockId)}); const btn = [...b.querySelectorAll('[data-mode]')].find(x => x.dataset.mode === ${JSON.stringify(modeId)}); btn.click(); return true; })()`);
  await sleep(60);
}

async function checkTableSorts(client, data, fail, stats) {
  for (const spec of flattenBlocks(data).filter((b) => b.type === "table")) {
    const cols = spec.columns;
    let state = null;
    if (spec.defaultSort) state = { ci: cols.findIndex((c) => c.key === spec.defaultSort.key), dir: spec.defaultSort.dir === "asc" ? 1 : -1 };
    const numeric = cols.filter((c) => c.type !== "spark" && c.label !== "" && ["value", "share", "bar", "delta"].includes(c.type));
    const chosen = numeric.slice(0, 2);
    if (!chosen.length) {
      const c = cols.find((x) => x.type !== "spark" && x.label !== "");
      if (c) chosen.push(c);
    }
    for (const col of chosen) {
      const ci = cols.indexOf(col);
      const dir = state && state.ci === ci ? -state.dir : (typeof firstNonNull(spec, col) === "string" ? 1 : -1);
      const focusJs = `(() => { const b = [...document.querySelectorAll('[data-block]')].find(x => x.dataset.block === ${JSON.stringify(spec.id)}); const th = [...b.querySelectorAll('thead th')].find(x => x.dataset.col === ${JSON.stringify(col.key)}); if (!th) return null; th.focus(); return { active: document.activeElement === th, tabindex: th.getAttribute('tabindex') }; })()`;
      const focused = await evaluate(client, focusJs);
      if (!focused || !focused.active || focused.tabindex !== "0") {
        fail(`table "${spec.id}" sort by "${col.key}": header is not keyboard focusable (${JSON.stringify(focused)})`);
      }
      const key = stats.sortClicks % 2 === 0 ? "Enter" : " ";
      await pressKey(client, key);
      state = { ci, dir };
      const order = await blockOrder(client, spec.id);
      const expected = sortedRowIds(spec, col, dir);
      const dirName = dir > 0 ? "asc" : "desc";
      if (!deepEqual(order.ids, expected)) fail(`table "${spec.id}" sort by "${col.key}" (${dirName}) via ${JSON.stringify(key)}: got ${JSON.stringify(order.ids)}, expected ${JSON.stringify(expected)}`);
      const h = order.headers[ci] || {};
      const earia = dir > 0 ? "ascending" : "descending";
      if (h.ariaSort !== earia) fail(`table "${spec.id}" sort by "${col.key}": aria-sort ${JSON.stringify(h.ariaSort)} != ${JSON.stringify(earia)}`);
      const ear = dir > 0 ? "↑" : "↓";
      if (h.arrow !== ear) fail(`table "${spec.id}" sort by "${col.key}": arrow ${JSON.stringify(h.arrow)} != ${JSON.stringify(ear)}`);
      order.headers.forEach((hh, i2) => {
        if (i2 !== ci && (hh.ariaSort || hh.arrow)) fail(`table "${spec.id}": header "${hh.col}" still shows a sort marker`);
      });
      const stillFocused = await evaluate(client, `(() => { const b = [...document.querySelectorAll('[data-block]')].find(x => x.dataset.block === ${JSON.stringify(spec.id)}); const th = [...b.querySelectorAll('thead th')].find(x => x.dataset.col === ${JSON.stringify(col.key)}); return document.activeElement === th; })()`);
      if (!stillFocused) fail(`table "${spec.id}" sort by "${col.key}": focus was lost after keyboard sort`);
      stats.sortClicks++;
    }
  }
}

async function checkLineHover(client, spec, mode, mi, i, fail, stats) {
  const modeLabel = spec.modes ? ` [${mode.id}]` : "";
  const label = `line "${spec.id}"${modeLabel} @${i}`;
  await scrollBlock(client, spec.id);
  const geo = await evaluate(client, `(() => { const b = [...document.querySelectorAll('[data-block]')].find(x => x.dataset.block === ${JSON.stringify(spec.id)}); const svg = b.querySelector('.chart svg'); if (!svg) return null; const r = svg.getBoundingClientRect(); return { left: r.left, top: r.top, width: r.width, height: r.height, box: svg.getAttribute('viewBox') }; })()`);
  if (!geo) { fail(`${label}: no chart SVG for hover`); return; }
  const [vw, vh] = geo.box.split(" ").slice(2).map(Number);
  const g = lineGeometry(spec, mode, vw, vh);
  const x = g.x(i), y = g.m.t + g.ih / 2;
  const hitL = geo.left + (geo.width / vw) * g.m.l;
  const hitR = geo.left + (geo.width / vw) * (g.m.l + g.iw);
  const cx = Math.min(hitR - 1, Math.max(hitL + 1, geo.left + (geo.width / vw) * x));
  await movePointer(client, cx, geo.top + (geo.height / vh) * y);
  const tip = await tipState(client);
  const xs = mode.xs || spec.xs;
  if (tip.display !== "block") fail(`${label}: tooltip did not open (display=${tip.display})`);
  if (tip.title !== xs[i]) fail(`${label}: tooltip title ${JSON.stringify(tip.title)} != ${JSON.stringify(xs[i])}`);
  const erows = tooltipRowsForIndex(spec, mode, i);
  if (!deepEqual(tip.rows, erows)) fail(`${label}: tooltip rows ${JSON.stringify(tip.rows)} != expected ${JSON.stringify(erows)}`);
  stats.tooltips++;
  await movePointer(client, 2, 2);
  const away = await tipState(client);
  if (away.display !== "none") fail(`${label}: tooltip still visible after pointer left`);
}

async function checkLineSpec(client, data, spec, fail, stats) {
  const modeIndexes = spec.modes ? spec.modes.map((_, i) => i) : [0];
  for (const mi of modeIndexes) {
    const modeLabel = spec.modes ? ` [${spec.modes[mi].id}]` : "";
    if (mi === 0) {
      const snap0 = await snapshot(client);
      const sb0 = snap0.blocks.find((x) => x.id === spec.id);
      const mode0 = spec.modes ? spec.modes[0] : spec;
      if (!mode0.series.every((s) => s.values.every((v) => v == null)) && sb0) {
        checkLineTicks(spec, mode0, sb0, fail, `line "${spec.id}"${modeLabel}`);
      }
    } else {
      const modeId = spec.modes[mi].id;
      if (stats.modeStaleChecks === 0) {
        const opened = await evaluate(client, `(() => { const b = [...document.querySelectorAll('[data-block]')].find(x => x.dataset.block === ${JSON.stringify(spec.id)}); const svg = b.querySelector('.chart svg'); if (!svg) return false; svg.focus(); return document.activeElement === svg; })()`);
        if (opened) {
          await pressKey(client, "Home");
          const before = await tipState(client);
          if (before.display !== "block") fail(`line "${spec.id}": keyboard tooltip did not open before mode switch`);
          await clickMode(client, spec.id, modeId);
          const after = await tipState(client);
          if (after.display !== "none") fail(`line "${spec.id}": stale tooltip remained after mode switch`);
          stats.modeStaleChecks++;
        }
      } else {
        await clickMode(client, spec.id, modeId);
      }
      const snap2 = await snapshot(client);
      const sb = snap2.blocks.find((x) => x.id === spec.id);
      if (!sb) { fail(`line "${spec.id}": block missing after mode click`); continue; }
      spec.modes.forEach((m, j) => {
        const sm = sb.modes[j] || {};
        if (sm.pressed !== (j === mi ? "true" : "false")) fail(`line "${spec.id}": mode "${m.id}" aria-pressed=${sm.pressed}, expected ${j === mi}`);
      });
      const mode = spec.modes[mi];
      if (mode.series.every((s) => s.values.every((v) => v == null))) {
        if (sb.empty !== "No data") fail(`line "${spec.id}" [${modeId}]: expected "No data" placeholder`);
      } else {
        checkLineMode(spec, mode, sb, fail, `line "${spec.id}" [${modeId}]`);
        checkLineTicks(spec, mode, sb, fail, `line "${spec.id}" [${modeId}]`);
      }
    }
    const mode = spec.modes ? spec.modes[mi] : spec;
    const xs = mode.xs || spec.xs;
    const idxs = [];
    for (let i = 0; i < xs.length; i++) if (mode.series.some((s) => s.values[i] != null)) { idxs.push(i); break; }
    for (let i = xs.length - 1; i >= 0; i--) if (mode.series.some((s) => s.values[i] != null)) { idxs.push(i); break; }
    for (const i of [...new Set(idxs)]) await checkLineHover(client, spec, mode, mi, i, fail, stats);
    stats.lineCharts++;
  }
  if (spec.modes && spec.modes.length > 1) {
    await clickMode(client, spec.id, spec.modes[0].id);
    for (const [idx, key] of [[1, "Enter"], [0, " "]]) {
      const id = spec.modes[idx].id;
      const focused = await evaluate(client, `(() => { const b = [...document.querySelectorAll('[data-block]')].find(x => x.dataset.block === ${JSON.stringify(spec.id)}); const btn = [...b.querySelectorAll('[data-mode]')].find(x => x.dataset.mode === ${JSON.stringify(id)}); if (!btn) return null; btn.focus(); return { active: document.activeElement === btn }; })()`);
      if (!focused || !focused.active) { fail(`line "${spec.id}": mode button "${id}" not keyboard focusable`); break; }
      await pressKey(client, key);
      const st = await evaluate(client, `(() => { const b = [...document.querySelectorAll('[data-block]')].find(x => x.dataset.block === ${JSON.stringify(spec.id)}); const btn = [...b.querySelectorAll('[data-mode]')].find(x => x.dataset.mode === ${JSON.stringify(id)}); return { active: document.activeElement === btn, pressed: btn ? btn.getAttribute('aria-pressed') : null }; })()`);
      if (st.pressed !== "true") fail(`line "${spec.id}": keyboard ${JSON.stringify(key)} did not activate mode "${id}"`);
      if (!st.active) fail(`line "${spec.id}": focus lost from mode button "${id}" after keyboard activation`);
      const snapK = await snapshot(client);
      const sbK = snapK.blocks.find((x) => x.id === spec.id);
      const modeK = spec.modes[idx];
      if (sbK && !modeK.series.every((s) => s.values.every((v) => v == null))) {
        checkLineMode(spec, modeK, sbK, fail, `line "${spec.id}" [${id}] keyboard`);
        checkLineTicks(spec, modeK, sbK, fail, `line "${spec.id}" [${id}] keyboard`);
      }
      stats.modeKeys++;
    }
  }
}

async function checkSparkHovers(client, data, fail, stats) {
  for (const k of data.kpis) {
    if (!k.sparkline) continue;
    const xs = k.sparkline.xs, vals = k.sparkline.values, n = xs.length;
    const idxs = [];
    for (let i = 0; i < n; i++) if (vals[i] != null) { idxs.push(i); break; }
    for (let i = n - 1; i >= 0; i--) if (vals[i] != null) { idxs.push(i); break; }
    for (let i = 0; i < n; i++) if (vals[i] == null) { idxs.push(i); break; }
    for (const i of [...new Set(idxs)]) {
      const label = `KPI "${k.id}" spark @${i}`;
      await evaluate(client, `(() => { const c = [...document.querySelectorAll('[data-kpi]')].find(x => x.dataset.kpi === ${JSON.stringify(k.id)}); c.scrollIntoView({ block: 'center' }); return true; })()`);
      await sleep(60);
      const rect = await evaluate(client, `(() => { const c = [...document.querySelectorAll('[data-kpi]')].find(x => x.dataset.kpi === ${JSON.stringify(k.id)}); const svg = c.querySelector('.spark svg'); if (!svg) return null; const r = svg.getBoundingClientRect(); return { left: r.left, top: r.top, width: r.width, height: r.height }; })()`);
      if (!rect) { fail(`${label}: sparkline SVG missing`); continue; }
      const frac = n === 1 ? 0.5 : i / (n - 1);
      const px = Math.min(rect.width - 1, Math.max(1, rect.width * frac));
      await movePointer(client, rect.left + px, rect.top + rect.height / 2);
      const tip = await tipState(client);
      const expectedTitle = `${k.label} · ${xs[i]}`;
      const expectedRow = { label: "Value", value: fmt(vals[i], k.sparkFormat || k.format) };
      if (tip.display !== "block") fail(`${label}: tooltip did not open (display=${tip.display})`);
      if (tip.title !== expectedTitle) fail(`${label}: title ${JSON.stringify(tip.title)} != ${JSON.stringify(expectedTitle)}`);
      if (!deepEqual(tip.rows, [expectedRow])) fail(`${label}: rows ${JSON.stringify(tip.rows)} != expected ${JSON.stringify([expectedRow])}`);
      stats.tooltips++;
      await movePointer(client, 2, 2);
      const away = await tipState(client);
      if (away.display !== "none") fail(`${label}: tooltip still visible after pointer left`);
    }
  }
}

async function checkShareHovers(client, data, fail, stats) {
  for (const spec of flattenBlocks(data).filter((b) => b.type === "share")) {
    const total = spec.total != null ? spec.total : spec.segments.reduce((a, x) => a + x.value, 0);
    if (!(total > 0)) continue;
    const seg = spec.segments.find((x) => x.value > 0);
    if (!seg) continue;
    const label = `share "${spec.id}" "${seg.label}"`;
    await scrollBlock(client, spec.id);
    const rect = await evaluate(client, `(() => { const b = [...document.querySelectorAll('[data-block]')].find(x => x.dataset.block === ${JSON.stringify(spec.id)}); const seg = [...b.querySelectorAll('[data-share-seg]')].find(x => x.dataset.shareSeg === ${JSON.stringify(seg.label)}); if (!seg) return null; const r = seg.getBoundingClientRect(); return { left: r.left, top: r.top, width: r.width, height: r.height }; })()`);
    if (!rect || rect.width <= 0) { fail(`${label}: segment has no box for hover`); continue; }
    await movePointer(client, rect.left + rect.width / 2, rect.top + rect.height / 2);
    const tip = await tipState(client);
    const f = spec.format || "int";
    const etext = `${fmt(seg.value, f)} · ${((seg.value / total) * 100).toFixed(1)}%`;
    if (tip.display !== "block") fail(`${label}: tooltip did not open (display=${tip.display})`);
    if (tip.title !== spec.title) fail(`${label}: title ${JSON.stringify(tip.title)} != ${JSON.stringify(spec.title)}`);
    if (!deepEqual(tip.rows, [{ label: seg.label, value: etext }])) fail(`${label}: rows ${JSON.stringify(tip.rows)} != expected`);
    const hot = await evaluate(client, `(() => { const b = [...document.querySelectorAll('[data-block]')].find(x => x.dataset.block === ${JSON.stringify(spec.id)}); const hot = [...b.querySelectorAll('[data-share-row].hot')].map(x => x.dataset.shareRow); return hot; })()`);
    if (!deepEqual(hot, [seg.label])) fail(`${label}: hover-linked legend rows ${JSON.stringify(hot)} != expected ${JSON.stringify([seg.label])}`);
    stats.tooltips++;
    await movePointer(client, 2, 2);
    const away = await tipState(client);
    if (away.display !== "none") fail(`${label}: tooltip still visible after pointer left`);
    const hotAway = await evaluate(client, `(() => { const b = [...document.querySelectorAll('[data-block]')].find(x => x.dataset.block === ${JSON.stringify(spec.id)}); return [...b.querySelectorAll('[data-share-row].hot')].length; })()`);
    if (hotAway !== 0) fail(`${label}: legend row stayed highlighted after pointer left`);
  }
}

async function checkFocusVisible(client, fail, stats) {
  await evaluate(client, `(() => { if (document.activeElement && document.activeElement.blur) document.activeElement.blur(); return true; })()`);
  await pressKey(client, "Tab");
  const info = await evaluate(client, `(() => { const a = document.activeElement; if (!a) return null; const cs = getComputedStyle(a); return { id: a.id, tag: a.tagName, outlineStyle: cs.outlineStyle, outlineWidth: parseFloat(cs.outlineWidth) || 0 }; })()`);
  if (!info || info.id !== "theme") { fail(`keyboard focus: first Tab focused ${JSON.stringify(info)}, expected #theme`); return; }
  if (info.outlineStyle === "none" || info.outlineWidth < 2) fail(`keyboard focus-visible ring missing on #theme (${JSON.stringify(info)})`);
  stats.focusChecks++;
  await evaluate(client, `(() => { if (document.activeElement && document.activeElement.blur) document.activeElement.blur(); return true; })()`);
}

async function resolveTokens(client) {
  return evaluate(client, `(() => {
    const probe = document.createElement('span');
    probe.style.cssText = 'position:absolute;left:-9999px;top:-9999px;visibility:hidden';
    document.body.appendChild(probe);
    const read = (name) => { probe.style.color = 'var(' + name + ')'; return getComputedStyle(probe).color; };
    const tokens = {};
    for (const t of ${JSON.stringify(COLORS)}) tokens[t] = read('--' + t);
    const extra = {};
    for (const v of ['--ink', '--ink-2', '--muted', '--up', '--down', '--focus', '--card', '--page', '--track', '--chip-bg']) extra[v] = read(v);
    const pageBg = getComputedStyle(document.body).backgroundColor;
    const card = document.querySelector('.summary, .c');
    const cardBg = card ? getComputedStyle(card).backgroundColor : pageBg;
    probe.remove();
    return { tokens, extra, pageBg, cardBg };
  })()`);
}

async function checkContrast(client, theme, fail, stats) {
  const t = await resolveTokens(client);
  const pairs = [];
  for (const tok of COLORS) pairs.push([`token ${tok}`, t.tokens[tok], t.cardBg, 3.0]);
  pairs.push(["--ink on page", t.extra["--ink"], t.pageBg, 4.5]);
  pairs.push(["--ink-2 on card", t.extra["--ink-2"], t.cardBg, 4.5]);
  pairs.push(["--muted on card", t.extra["--muted"], t.cardBg, 4.5]);
  pairs.push(["--muted on page", t.extra["--muted"], t.pageBg, 4.5]);
  pairs.push(["--up on card", t.extra["--up"], t.cardBg, 4.5]);
  pairs.push(["--down on card", t.extra["--down"], t.cardBg, 4.5]);
  pairs.push(["--focus on card", t.extra["--focus"], t.cardBg, 3.0]);
  pairs.push(["--ink on --track", t.extra["--ink"], t.extra["--track"], 4.5]);
  pairs.push(["--ink-2 on --track", t.extra["--ink-2"], t.extra["--track"], 4.5]);
  pairs.push(["--ink on --chip-bg", t.extra["--ink"], t.extra["--chip-bg"], 4.5]);
  pairs.push(["--ink-2 on --chip-bg", t.extra["--ink-2"], t.extra["--chip-bg"], 4.5]);
  for (const [name, fg, bg, min] of pairs) {
    const cr = contrastRatio(fg, bg);
    if (cr == null) fail(`contrast [${theme}] ${name}: cannot parse colors ${JSON.stringify(fg)} on ${JSON.stringify(bg)}`);
    else if (cr < min) fail(`contrast [${theme}] ${name}: ${cr.toFixed(2)}:1 on ${bg}, expected >= ${min}:1`);
    stats.contrastChecks++;
  }
  if (t.tokens.unknown === t.tokens.skipped) fail(`semantic tokens [${theme}]: --unknown and --skipped resolve to the same color (${t.tokens.unknown})`);
  return t;
}

async function checkShareColors(client, data, resolved, theme, fail, stats) {
  const snap = await snapshot(client);
  for (const spec of flattenBlocks(data).filter((b) => b.type === "share")) {
    const total = spec.total != null ? spec.total : spec.segments.reduce((a, x) => a + x.value, 0);
    if (!(total > 0)) continue;
    const sb = snap.blocks.find((b) => b.id === spec.id);
    if (!sb) continue;
    spec.segments.forEach((seg, i) => {
      const actual = sb.segments[i] && sb.segments[i].bg;
      const tok = seg.color || "s1";
      const expected = resolved.tokens[tok];
      if (actual !== expected) fail(`share "${spec.id}" segment "${seg.label}" [${theme}]: rendered color ${JSON.stringify(actual)} != token ${tok} (${JSON.stringify(expected)})`);
      stats.colorChecks++;
    });
  }
}

async function checkStatusColors(client, data, resolved, theme, fail, stats) {
  const snap = await snapshot(client);
  for (const spec of flattenBlocks(data).filter((b) => b.type === "status")) {
    const sb = snap.blocks.find((b) => b.id === spec.id);
    if (!sb) continue;
    const p = `status "${spec.id}"`;
    const v = sb.verdict || {};
    const eacc = resolved.tokens[spec.verdict.tone] || resolved.tokens.s1;
    if (v.accent !== eacc) fail(`${p} [${theme}]: verdict accent ${JSON.stringify(v.accent)} != token ${spec.verdict.tone} (${JSON.stringify(eacc)})`);
    const defs = new Map(spec.states.map((st) => [st.key, st]));
    (sb.stateCounts || []).forEach((sc, i) => {
      const def = spec.states[i];
      if (!def) return;
      const edot = resolved.tokens[def.color] || resolved.tokens.other;
      if (sc.dot !== edot) fail(`${p} [${theme}] state "${def.key}": rendered dot ${JSON.stringify(sc.dot)} != token ${def.color} (${JSON.stringify(edot)})`);
      stats.colorChecks++;
    });
    (sb.statusRows || []).forEach((sr) => {
      const def = defs.get(sr.state) || { color: "other" };
      const edot = resolved.tokens[def.color] || resolved.tokens.other;
      if (sr.stateDot !== edot) fail(`${p} [${theme}] row "${sr.id}": rendered dot ${JSON.stringify(sr.stateDot)} != token ${def.color} (${JSON.stringify(edot)})`);
      stats.colorChecks++;
    });
  }
}

async function checkStatusResponsive(client, data, mobile, fail, stats) {
  for (const spec of flattenBlocks(data).filter((b) => b.type === "status")) {
    const label = `status "${spec.id}" [${mobile ? "mobile" : "desktop"}]`;
    const info = await evaluate(client, `(() => {
      const b = [...document.querySelectorAll('[data-block]')].find((x) => x.dataset.block === ${JSON.stringify(spec.id)});
      if (!b) return null;
      const head = b.querySelector('.status-row.status-head');
      const rows = [...b.querySelectorAll('[data-status-row]')].map((r) => ({
        id: r.dataset.statusRow,
        cols: getComputedStyle(r).gridTemplateColumns,
        fields: [...r.querySelectorAll('[data-field]')].map((f) => {
          const before = getComputedStyle(f, '::before');
          return { field: f.dataset.field, label: f.dataset.label || '', content: before.content, display: before.display };
        }),
      }));
      return { headDisplay: head ? getComputedStyle(head).display : null, rows };
    })()`);
    if (!info) { fail(`${label}: missing from DOM`); continue; }
    if (mobile) {
      if (info.headDisplay !== "none") fail(`${label}: column header is visible (display=${JSON.stringify(info.headDisplay)})`);
      for (const r of info.rows) {
        const tracks = r.cols.trim().split(/\s+/).filter(Boolean);
        if (tracks.length !== 1) fail(`${label}: row "${r.id}" grid has ${tracks.length} columns (${JSON.stringify(r.cols)}), expected single column`);
        for (const f of r.fields) {
          if (!f.content || f.content === "none" || f.content === "normal") fail(`${label}: row "${r.id}" field "${f.field}" has no collapsed label (content=${JSON.stringify(f.content)})`);
          else if (!f.content.includes(f.label)) fail(`${label}: row "${r.id}" field "${f.field}" label ${JSON.stringify(f.content)} does not match ${JSON.stringify(f.label)}`);
        }
      }
    } else {
      if (info.headDisplay === "none") fail(`${label}: column header is hidden on desktop`);
      for (const r of info.rows) {
        const tracks = r.cols.trim().split(/\s+/).filter(Boolean);
        if (tracks.length !== 4) fail(`${label}: row "${r.id}" grid has ${tracks.length} columns (${JSON.stringify(r.cols)}), expected 4`);
      }
    }
    for (const r of info.rows) stats.statusChecks += r.fields.length;
  }
}

async function checkReducedMotion(client, fail, stats) {
  await client.send("Emulation.setEmulatedMedia", { features: [{ name: "prefers-reduced-motion", value: "reduce" }] });
  await sleep(50);
  const d = await evaluate(client, `(() => { const sels = ['#theme', 'nav.sections a', '.seg button', '.sharelist .srow']; const out = {}; for (const sel of sels) { const el = document.querySelector(sel); if (!el) continue; const cs = getComputedStyle(el); out[sel] = { transitionDuration: cs.transitionDuration, animationDuration: cs.animationDuration }; } return out; })()`);
  for (const [sel, v] of Object.entries(d)) {
    if (v.transitionDuration.split(",").some((x) => parseFloat(x) > 0)) fail(`reduced motion: ${sel} transitionDuration=${v.transitionDuration}, expected 0s`);
    if (v.animationDuration.split(",").some((x) => parseFloat(x) > 0)) fail(`reduced motion: ${sel} animationDuration=${v.animationDuration}, expected 0s`);
  }
  await client.send("Emulation.setEmulatedMedia", { features: [] });
  await sleep(30);
  stats.reducedMotion++;
}

async function checkLineKeyboard(client, spec, fail, stats) {
  const mode = spec.modes ? spec.modes[0] : spec;
  const modeLabel = spec.modes ? ` [${spec.modes[0].id}]` : "";
  const p = `line "${spec.id}"${modeLabel}`;
  if (mode.series.every((s) => s.values.every((v) => v == null))) return;
  await scrollBlock(client, spec.id);
  const focused = await evaluate(client, `(() => { const b = [...document.querySelectorAll('[data-block]')].find(x => x.dataset.block === ${JSON.stringify(spec.id)}); const svg = b.querySelector('.chart svg'); if (!svg) return null; svg.focus(); return { active: document.activeElement === svg, tabindex: svg.getAttribute('tabindex') }; })()`);
  if (!focused || !focused.active || focused.tabindex !== "0") { fail(`${p}: chart SVG not keyboard focusable (${JSON.stringify(focused)})`); return; }
  const xs = mode.xs || spec.xs;
  const steps = [["Home", 0], ["ArrowRight", Math.min(1, xs.length - 1)], ["End", xs.length - 1], ["ArrowLeft", Math.max(0, xs.length - 2)]];
  for (const [key, idx] of steps) {
    await pressKey(client, key);
    const tip = await tipState(client);
    const rows = tooltipRowsForIndex(spec, mode, idx);
    if (tip.display !== "block") { fail(`${p} key ${key}: tooltip did not open (display=${tip.display})`); continue; }
    if (tip.title !== xs[idx]) fail(`${p} key ${key}: tooltip title ${JSON.stringify(tip.title)} != ${JSON.stringify(xs[idx])}`);
    if (!deepEqual(tip.rows, rows)) fail(`${p} key ${key}: tooltip rows ${JSON.stringify(tip.rows)} != expected ${JSON.stringify(rows)}`);
    const live = await liveText(client);
    const elive = expectedLive(xs[idx], rows);
    if (live !== elive) fail(`${p} key ${key}: live region ${JSON.stringify(live)} != expected ${JSON.stringify(elive)}`);
    stats.chartKeys++;
  }
  await pressKey(client, "Escape");
  const esc = await tipState(client);
  if (esc.display !== "none") fail(`${p}: Escape did not hide keyboard tooltip`);
  await evaluate(client, `(() => { const b = [...document.querySelectorAll('[data-block]')].find(x => x.dataset.block === ${JSON.stringify(spec.id)}); const svg = b.querySelector('.chart svg'); if (svg) svg.blur(); return true; })()`);
  await sleep(30);
  stats.keyboardCharts++;
}

async function checkSparkKeyboard(client, k, fail, stats) {
  const xs = k.sparkline.xs, vals = k.sparkline.values, n = xs.length;
  const f = k.sparkFormat || k.format;
  const p = `KPI "${k.id}" spark keyboard`;
  await evaluate(client, `(() => { const c = [...document.querySelectorAll('[data-kpi]')].find(x => x.dataset.kpi === ${JSON.stringify(k.id)}); c.scrollIntoView({ block: 'center' }); return true; })()`);
  await sleep(60);
  const focused = await evaluate(client, `(() => { const c = [...document.querySelectorAll('[data-kpi]')].find(x => x.dataset.kpi === ${JSON.stringify(k.id)}); const svg = c.querySelector('.spark svg'); if (!svg) return null; svg.focus(); return { active: document.activeElement === svg, tabindex: svg.getAttribute('tabindex') }; })()`);
  if (!focused || !focused.active || focused.tabindex !== "0") { fail(`${p}: sparkline SVG not keyboard focusable (${JSON.stringify(focused)})`); return; }
  const steps = [["Home", 0], ["ArrowRight", Math.min(1, n - 1)], ["End", n - 1], ["ArrowLeft", Math.max(0, n - 2)]];
  for (const [key, idx] of steps) {
    await pressKey(client, key);
    const tip = await tipState(client);
    const title = `${k.label} · ${xs[idx]}`;
    const rows = [{ label: "Value", value: fmt(vals[idx], f) }];
    if (tip.display !== "block") { fail(`${p} key ${key}: tooltip did not open (display=${tip.display})`); continue; }
    if (tip.title !== title) fail(`${p} key ${key}: title ${JSON.stringify(tip.title)} != ${JSON.stringify(title)}`);
    if (!deepEqual(tip.rows, rows)) fail(`${p} key ${key}: rows ${JSON.stringify(tip.rows)} != expected ${JSON.stringify(rows)}`);
    const live = await liveText(client);
    const elive = expectedLive(title, rows);
    if (live !== elive) fail(`${p} key ${key}: live region ${JSON.stringify(live)} != expected ${JSON.stringify(elive)}`);
    stats.chartKeys++;
  }
  await pressKey(client, "Escape");
  const esc = await tipState(client);
  if (esc.display !== "none") fail(`${p}: Escape did not hide keyboard tooltip`);
  await evaluate(client, `(() => { const c = [...document.querySelectorAll('[data-kpi]')].find(x => x.dataset.kpi === ${JSON.stringify(k.id)}); const svg = c.querySelector('.spark svg'); if (svg) svg.blur(); return true; })()`);
  await sleep(30);
  stats.keyboardSparklines++;
}

async function checkChartTouchPin(client, data, fail, stats) {
  const spec = flattenBlocks(data).find((b) => b.type === "line" && (b.modes ? b.modes[0] : b).series.some((s) => s.values.some((v) => v != null)));
  if (!spec) return;
  const mode = spec.modes ? spec.modes[0] : spec;
  const xs = mode.xs || spec.xs;
  const valid = [];
  for (let i = 0; i < xs.length; i++) if (mode.series.some((s) => s.values[i] != null)) valid.push(i);
  if (!valid.length) return;
  const idx = valid[Math.floor(valid.length / 2)];
  const p = `line "${spec.id}" touch`;
  await scrollBlock(client, spec.id);
  await movePointer(client, 2, 2);
  await client.send("Emulation.setTouchEmulationEnabled", { enabled: true, maxTouchPoints: 1 });
  await sleep(60);
  const geo = await evaluate(client, `(() => { const b = [...document.querySelectorAll('[data-block]')].find(x => x.dataset.block === ${JSON.stringify(spec.id)}); const svg = b.querySelector('.chart svg'); if (!svg) return null; const r = svg.getBoundingClientRect(); return { left: r.left, top: r.top, width: r.width, height: r.height, box: svg.getAttribute('viewBox') }; })()`);
  if (!geo) { fail(`${p}: no chart SVG for touch`); await client.send("Emulation.setTouchEmulationEnabled", { enabled: false }); return; }
  const [vw, vh] = geo.box.split(" ").slice(2).map(Number);
  const g = lineGeometry(spec, mode, vw, vh);
  const cx = Math.round(geo.left + (geo.width / vw) * g.x(idx));
  const cy = Math.round(geo.top + (geo.height / vh) * (g.m.t + g.ih / 2));
  const tap = async (x, y) => {
    await client.send("Input.dispatchTouchEvent", { type: "touchStart", touchPoints: [{ x, y, radiusX: 2, radiusY: 2, force: 1, id: 1 }] });
    await sleep(35);
    await client.send("Input.dispatchTouchEvent", { type: "touchEnd", touchPoints: [] });
    await sleep(80);
  };
  await tap(cx, cy);
  const tip = await tipState(client);
  const title = xs[idx];
  const rows = tooltipRowsForIndex(spec, mode, idx);
  if (tip.display !== "block") fail(`${p}: tap did not pin tooltip (display=${tip.display})`);
  if (tip.title !== title) fail(`${p}: pinned title ${JSON.stringify(tip.title)} != ${JSON.stringify(title)}`);
  if (!deepEqual(tip.rows, rows)) fail(`${p}: pinned rows ${JSON.stringify(tip.rows)} != expected ${JSON.stringify(rows)}`);
  await client.send("Input.dispatchMouseEvent", { type: "mouseMoved", x: 2, y: 2, button: "none" });
  await sleep(60);
  const still = await tipState(client);
  if (still.display !== "block") fail(`${p}: pinned tooltip disappeared after pointer moved away (display=${still.display})`);
  await tap(4, 4);
  const after = await tipState(client);
  if (after.display !== "none") fail(`${p}: outside tap did not dismiss pinned tooltip (display=${after.display})`);
  await client.send("Emulation.setTouchEmulationEnabled", { enabled: false });
  await sleep(40);
  stats.touchPins++;
}

async function checkColumnVisibility(client, data, mobile, fail, stats) {
  for (const spec of flattenBlocks(data).filter((b) => b.type === "table")) {
    if (!spec.columns.some((c) => c.opt)) continue;
    const got = await evaluate(client, `(() => { const b = [...document.querySelectorAll('[data-block]')].find(x => x.dataset.block === ${JSON.stringify(spec.id)}); if (!b) return null; return [...b.querySelectorAll('thead th')].map((th) => ({ col: th.dataset.col, display: getComputedStyle(th).display })); })()`);
    if (!got) { fail(`table "${spec.id}": missing for column visibility check`); continue; }
    spec.columns.forEach((c, i) => {
      const d = got[i] && got[i].display;
      const where = mobile ? "390px" : "desktop";
      if (c.opt && mobile && d !== "none") fail(`table "${spec.id}" column "${c.key}" is optional but visible at ${where} (display=${d})`);
      if (c.opt && !mobile && d === "none") fail(`table "${spec.id}" column "${c.key}" is optional but hidden at ${where}`);
      if (!c.opt && d === "none") fail(`table "${spec.id}" key column "${c.key}" is hidden at ${where}`);
      stats.columnChecks++;
    });
  }
}

function checkNoOverflow(snap, fail, label) {
  const o = snap.overflow;
  if (o.doc > o.inner + 1 || o.body > o.inner + 1) fail(`${label}: horizontal overflow (doc=${o.doc}, body=${o.body}, viewport=${o.inner})`);
}
function checkMobileSnap(snap, fail, label) {
  if (snap.overflow.inner !== 390) fail(`${label}: viewport width ${snap.overflow.inner} != 390`);
  checkNoOverflow(snap, fail, label);
  for (const b of snap.blocks) {
    if (b.paths) for (const p of b.paths) if (/NaN|Infinity/.test(p.d)) fail(`${label}: non-finite path in chart "${b.id}" after resize`);
    if (b.type === "line" && b.svgBox) checkTicksGeometry(b.ticks || [], b.svgBox, fail, `${label} line "${b.id}"`);
  }
  for (const k of snap.kpis) for (const d of k.sparkD || []) if (/NaN|Infinity/.test(d)) fail(`${label}: non-finite spark in KPI "${k.id}" after resize`);
}

export async function runBrowserVerification(data, reportAbs, opts = {}) {
  const failures = [];
  const fail = (m) => failures.push(m);
  const stats = {
    requests: 0, kpis: 0, blocks: 0, cells: 0, lineCharts: 0, tooltips: 0, sortClicks: 0,
    focusChecks: 0, contrastChecks: 0, colorChecks: 0, reducedMotion: 0, modeStaleChecks: 0, modeKeys: 0,
    chartKeys: 0, keyboardCharts: 0, keyboardSparklines: 0, touchPins: 0, columnChecks: 0, statusChecks: 0, screenshots: [],
  };
  const chrome = findChrome(opts.chrome);
  if (!chrome) throw new Error("Chromium/Chrome not found; pass --chrome <path> or set CHROME_PATH");
  const browser = await launchChrome(chrome);
  const client = browser.client;
  try {
    const requests = [], pageErrors = [], consoleErrors = [];
    client.on("Network.requestWillBeSent", (p) => { if (p.request && p.request.url) requests.push(p.request.url); });
    client.on("Runtime.exceptionThrown", (p) => {
      const d = p.exceptionDetails || {};
      pageErrors.push((d.exception && d.exception.description) || d.text || "page exception");
    });
    client.on("Runtime.consoleAPICalled", (p) => {
      if (p.type === "error") consoleErrors.push((p.args || []).map((a) => a.value ?? a.description ?? "").join(" "));
    });
    await client.send("Network.enable");
    await client.send("Page.enable");
    await client.send("Runtime.enable");
    await client.send("Log.enable");
    await client.send("Emulation.setDeviceMetricsOverride", { width: 1280, height: 900, deviceScaleFactor: 1, mobile: false });
    const reportUrl = pathToFileURL(reportAbs).href;
    await client.send("Page.navigate", { url: reportUrl });
    await waitFor(() => evaluate(client, "window.__reportReady === true && document.readyState === 'complete'"), 15000);
    await sleep(250);

    const unexpected = requests.filter((u) => u !== reportUrl && !u.startsWith("data:"));
    if (unexpected.length) fail(`unexpected network requests: ${JSON.stringify(unexpected)}`);
    stats.requests = requests.length;
    if (pageErrors.length) fail(`page exceptions: ${pageErrors.join(" | ")}`);
    if (consoleErrors.length) fail(`console errors: ${consoleErrors.join(" | ")}`);

    const snap = await snapshot(client);
    checkReportChrome(data, snap, fail);
    stats.kpis = checkKpis(data, snap, fail);
    const specs = flattenBlocks(data);
    stats.blocks = specs.length;
    if (snap.blocks.length !== specs.length) fail(`block count: DOM ${snap.blocks.length} != expected ${specs.length}`);
    specs.forEach((spec, i) => {
      const sb = snap.blocks.find((x) => x.id === spec.id);
      if (i < snap.blocks.length && snap.blocks[i].id !== spec.id) fail(`block order: DOM[${i}] "${snap.blocks[i].id}" != expected "${spec.id}"`);
      checkBlockStatic(data, spec, sb, fail);
      if (spec.type === "table") stats.cells += spec.rows.length * spec.columns.length;
    });
    await checkColumnVisibility(client, data, false, fail, stats);
    await checkStatusResponsive(client, data, false, fail, stats);

    await checkFocusVisible(client, fail, stats);
    await checkReducedMotion(client, fail, stats);

    const themeState = () => evaluate(client, `(() => ({ attr: document.documentElement.getAttribute('data-theme'), btn: document.getElementById('theme').textContent, bg: getComputedStyle(document.body).backgroundColor }))()`);
    const clickTheme = async () => { await click(client, "document.getElementById('theme')"); return themeState(); };
    let ts = await themeState();
    if (ts.attr != null || ts.btn !== "Theme: auto") fail(`initial theme: attr=${JSON.stringify(ts.attr)}, btn=${JSON.stringify(ts.btn)}`);
    ts = await clickTheme();
    if (ts.attr !== "light" || ts.btn !== "Theme: light" || ts.bg !== LIGHT_BG) fail(`theme light: ${JSON.stringify(ts)}, expected bg ${LIGHT_BG}`);
    const tokensLight = await checkContrast(client, "light", fail, stats);
    await checkShareColors(client, data, tokensLight, "light", fail, stats);
    await checkStatusColors(client, data, tokensLight, "light", fail, stats);
    ts = await clickTheme();
    if (ts.attr !== "dark" || ts.btn !== "Theme: dark" || ts.bg !== DARK_BG) fail(`theme dark: ${JSON.stringify(ts)}, expected bg ${DARK_BG}`);
    const tokensDark = await checkContrast(client, "dark", fail, stats);
    await checkShareColors(client, data, tokensDark, "dark", fail, stats);
    await checkStatusColors(client, data, tokensDark, "dark", fail, stats);
    ts = await clickTheme();
    if (ts.attr != null || ts.btn !== "Theme: auto" || (ts.bg !== LIGHT_BG && ts.bg !== DARK_BG)) fail(`theme auto: ${JSON.stringify(ts)}`);

    if (opts.screenshots) {
      mkdirSync(opts.screenshots, { recursive: true });
      ts = await clickTheme();
      if (ts.attr !== "light") fail(`theme light before desktop screenshot: ${JSON.stringify(ts)}`);
      await sleep(100);
      const p1 = join(opts.screenshots, "desktop-light.png");
      const m1 = await screenshot(client, p1);
      stats.screenshots.push({ path: p1, ...m1 });
      ts = await clickTheme();
      if (ts.attr !== "dark") fail(`theme dark before desktop screenshot: ${JSON.stringify(ts)}`);
      await sleep(100);
      const p2 = join(opts.screenshots, "desktop-dark.png");
      const m2 = await screenshot(client, p2);
      stats.screenshots.push({ path: p2, ...m2 });
      await client.send("Emulation.setDeviceMetricsOverride", { width: 390, height: 844, deviceScaleFactor: 2, mobile: true });
      await sleep(450);
      ts = await clickTheme();
      ts = await clickTheme();
      if (ts.attr !== "light") fail(`theme light before mobile screenshot: ${JSON.stringify(ts)}`);
      await sleep(150);
      await checkColumnVisibility(client, data, true, fail, stats);
      await checkStatusResponsive(client, data, true, fail, stats);
      const snapM = await snapshot(client);
      checkMobileSnap(snapM, fail, "mobile screenshot");
      const p3 = join(opts.screenshots, "mobile-light.png");
      const m3 = await screenshot(client, p3);
      stats.screenshots.push({ path: p3, ...m3 });
      await client.send("Emulation.setDeviceMetricsOverride", { width: 1280, height: 900, deviceScaleFactor: 1, mobile: false });
      await sleep(400);
      checkNoOverflow(await snapshot(client), fail, "desktop after restore");
    } else {
      await client.send("Emulation.setDeviceMetricsOverride", { width: 390, height: 844, deviceScaleFactor: 2, mobile: true });
      await sleep(450);
      await checkColumnVisibility(client, data, true, fail, stats);
      await checkStatusResponsive(client, data, true, fail, stats);
      checkMobileSnap(await snapshot(client), fail, "mobile emulation");
      await client.send("Emulation.setDeviceMetricsOverride", { width: 1280, height: 900, deviceScaleFactor: 1, mobile: false });
      await sleep(400);
    }

    await checkTableSorts(client, data, fail, stats);
    for (const spec of specs) if (spec.type === "line") await checkLineSpec(client, data, spec, fail, stats);
    await checkSparkHovers(client, data, fail, stats);
    await checkShareHovers(client, data, fail, stats);
    for (const spec of specs) if (spec.type === "line") await checkLineKeyboard(client, spec, fail, stats);
    for (const k of data.kpis) if (k.sparkline) await checkSparkKeyboard(client, k, fail, stats);
    await checkChartTouchPin(client, data, fail, stats);

    return { failures, stats, requests, pageErrors, consoleErrors };
  } finally {
    await closeChrome(browser);
  }
}

async function main() {
  let args;
  try { args = parseArgs(process.argv.slice(2)); }
  catch (e) { console.error(`verify: ${e.message}`); process.exit(2); }
  if (args.help || !args.data) {
    console.log("Usage: node verify.mjs <data.json> [--report report.html] [--chrome path] [--screenshots dir]");
    process.exit(args.help ? 0 : 2);
  }
  const dataPath = resolve(args.data);
  const reportPath = resolve(args.report || join(dirname(dataPath), "report.html"));
  let data, html;
  try { data = JSON.parse(readFileSync(dataPath, "utf8")); }
  catch (e) { console.error(`verify: cannot parse ${args.data}: ${e.message}`); process.exit(1); }
  const dataErrors = validateData(data);
  if (dataErrors.length) {
    console.error(`INVALID ${args.data} (${dataErrors.length} error${dataErrors.length === 1 ? "" : "s"}):`);
    for (const e of dataErrors) console.error(`  - ${e}`);
    process.exit(1);
  }
  console.log(`data: valid (${data.kpis.length} KPIs, ${data.sections.length} sections, ${flattenBlocks(data).length} blocks)`);
  try { html = readFileSync(reportPath, "utf8"); }
  catch (e) { console.error(`verify: cannot read report ${args.report || reportPath}: ${e.message}`); process.exit(1); }

  const failures = [];
  const scanErrs = offlineScan(html);
  if (scanErrs.length) failures.push(...scanErrs.map((e) => `offline scan: ${e}`));
  else console.log("offline scan: clean (single file, no external resources or network APIs)");

  let embedded = null;
  try { embedded = extractStats(html); }
  catch (e) { failures.push(`embedded JSON: ${e.message}`); }
  if (embedded) {
    if (deepEqual(embedded, data)) console.log("embedded JSON: matches data.json");
    else failures.push("embedded JSON differs from data.json (stale report or edited data)");
  }

  const chrome = findChrome(args.chrome);
  if (!chrome) {
    failures.push("Chromium/Chrome not found (install Chromium, pass --chrome <path>, or set CHROME_PATH)");
  } else {
    let result = null;
    try {
      result = await runBrowserVerification(data, reportPath, {
        chrome: args.chrome,
        screenshots: args.screenshots ? resolve(args.screenshots) : null,
      });
    } catch (e) {
      failures.push(`browser verification crashed: ${e.message}`);
    }
    if (result) {
      failures.push(...result.failures);
      const st = result.stats;
      console.log(`browser: loaded in headless Chromium (${st.requests} request${st.requests === 1 ? "" : "s"}, ${result.pageErrors.length} page errors)`);
      console.log(`checks: ${st.kpis} KPIs, ${st.blocks} blocks, ${st.cells} table cells, ${st.lineCharts} chart modes, ${st.tooltips} hover tooltips, ${st.sortClicks} keyboard sorts, ${st.chartKeys} keyboard chart steps, ${st.touchPins} touch pin, ${st.contrastChecks} contrast pairs, ${st.focusChecks} focus ring, ${st.columnChecks} column visibility checks, ${st.statusChecks} status field checks, reduced motion checked, theme toggle exercised, mobile layout checked`);
      for (const s of st.screenshots) console.log(`screenshot: ${s.path} (${s.width}x${s.height})`);
    }
  }
  if (failures.length) {
    console.error(`\nFAILED (${failures.length}):`);
    for (const f of failures) console.error(`  - ${f}`);
    process.exit(1);
  }
  console.log("\nVERIFIED: displayed values, chart paths, interactions and offline constraints all match data.json");
}
if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main().catch((e) => { console.error(`verify: fatal: ${e.stack || e.message}`); process.exit(1); });
}
