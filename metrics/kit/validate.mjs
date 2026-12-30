// Strict, zero-dependency schema + arithmetic validation for metrics data.json.
// Shared by build.mjs (before embedding) and verify.mjs (before trusting a report).

export const FORMATS = ["int", "dec1", "dec2", "pct", "pct0"];
export const COLORS = ["s1", "s2", "s3", "s4", "s5", "s6", "s7", "s8", "other", "unknown", "skipped"];
export const SPANS = [3, 4, 5, 6, 7, 8, 12];
export const SCHEMA_VERSION = 1;

const EPS = 1e-9;
const isObj = (v) => v !== null && typeof v === "object" && !Array.isArray(v);
const isStr = (v) => typeof v === "string" && v.trim().length > 0;
const isNum = (v) => typeof v === "number" && Number.isFinite(v);
const isInt = (v) => Number.isInteger(v);

function checkKeys(obj, allowed, path, errs) {
  for (const k of Object.keys(obj)) {
    if (!allowed.includes(k)) errs.push(`${path}: unknown field "${k}"`);
  }
}
function checkRequired(obj, keys, path, errs) {
  for (const k of keys) {
    if (!(k in obj)) errs.push(`${path}: missing required field "${k}"`);
  }
}
function checkStrArr(arr, path, errs, { min = 0 } = {}) {
  if (!Array.isArray(arr)) { errs.push(`${path}: must be an array`); return false; }
  if (arr.length < min) errs.push(`${path}: must have at least ${min} item(s)`);
  arr.forEach((s, i) => { if (!isStr(s)) errs.push(`${path}[${i}]: must be a non-empty string`); });
  return true;
}
function checkColor(v, path, errs) {
  if (!COLORS.includes(v)) errs.push(`${path}: color must be one of ${COLORS.join(", ")}`);
}
function checkFormat(v, path, errs) {
  if (!FORMATS.includes(v)) errs.push(`${path}: format must be one of ${FORMATS.join(", ")}`);
}
function checkNonNegative(v, path, errs) {
  if (!isNum(v) || v < 0) errs.push(`${path}: must be a finite number >= 0`);
}
function checkSeriesList(list, xsLen, path, errs) {
  if (!Array.isArray(list) || list.length < 1) {
    errs.push(`${path}: must be a non-empty array of series`);
    return;
  }
  const keys = new Set();
  list.forEach((s, i) => {
    const p = `${path}[${i}]`;
    if (!isObj(s)) { errs.push(`${p}: must be an object`); return; }
    checkKeys(s, ["key", "label", "color", "values"], p, errs);
    checkRequired(s, ["key", "label", "color", "values"], p, errs);
    if (!isStr(s.key)) errs.push(`${p}.key: must be a non-empty string`);
    else if (keys.has(s.key)) errs.push(`${p}.key: duplicate series key "${s.key}"`);
    else keys.add(s.key);
    if (!isStr(s.label)) errs.push(`${p}.label: must be a non-empty string`);
    if (s.color !== undefined) checkColor(s.color, `${p}.color`, errs);
    if (!Array.isArray(s.values)) { errs.push(`${p}.values: must be an array`); return; }
    if (s.values.length !== xsLen) errs.push(`${p}.values: length ${s.values.length} != xs length ${xsLen}`);
    s.values.forEach((v, j) => {
      if (v !== null && !isNum(v)) errs.push(`${p}.values[${j}]: must be a finite number or null`);
    });
  });
}

function validateKpi(k, path, errs) {
  if (!isObj(k)) { errs.push(`${path}: must be an object`); return; }
  const allowed = ["id", "label", "value", "format", "unit", "line", "prev", "deltaDigits", "sparkline", "sparkFormat", "color", "source", "window"];
  checkKeys(k, allowed, path, errs);
  checkRequired(k, ["id", "label", "value", "format", "source", "window"], path, errs);
  for (const f of ["id", "label", "source", "window"]) {
    if (f in k && !isStr(k[f])) errs.push(`${path}.${f}: must be a non-empty string`);
  }
  if ("format" in k) checkFormat(k.format, `${path}.format`, errs);
  if ("value" in k && k.value !== null && !isNum(k.value)) errs.push(`${path}.value: must be a finite number or null`);
  for (const f of ["unit", "line"]) {
    if (f in k && typeof k[f] !== "string") errs.push(`${path}.${f}: must be a string`);
  }
  if ("prev" in k && k.prev !== null && !isNum(k.prev)) errs.push(`${path}.prev: must be a finite number or null`);
  if ("deltaDigits" in k && !(isInt(k.deltaDigits) && k.deltaDigits >= 0 && k.deltaDigits <= 2)) errs.push(`${path}.deltaDigits: must be 0, 1 or 2`);
  if ("color" in k) checkColor(k.color, `${path}.color`, errs);
  if ("sparkFormat" in k) checkFormat(k.sparkFormat, `${path}.sparkFormat`, errs);
  if ("sparkline" in k) {
    const sp = k.sparkline, p = `${path}.sparkline`;
    if (!isObj(sp)) { errs.push(`${p}: must be an object`); return; }
    checkKeys(sp, ["xs", "values"], p, errs);
    checkRequired(sp, ["xs", "values"], p, errs);
    if (Array.isArray(sp.xs)) {
      if (sp.xs.length < 2) errs.push(`${p}.xs: needs at least 2 points`);
      sp.xs.forEach((s, i) => { if (!isStr(s)) errs.push(`${p}.xs[${i}]: must be a non-empty string`); });
    } else errs.push(`${p}.xs: must be an array`);
    if (Array.isArray(sp.values)) {
      if (Array.isArray(sp.xs) && sp.values.length !== sp.xs.length) errs.push(`${p}.values: length ${sp.values.length} != xs length ${sp.xs.length}`);
      let nums = 0;
      sp.values.forEach((v, i) => {
        if (v === null) return;
        if (!isNum(v)) errs.push(`${p}.values[${i}]: must be a finite number or null`);
        else nums++;
      });
      if (nums < 2) errs.push(`${p}.values: needs at least 2 numeric points (omit sparkline when there is no data)`);
    } else errs.push(`${p}.values: must be an array`);
  }
}

function validateLine(b, path, errs) {
  const allowed = ["id", "type", "title", "subtitle", "note", "span", "source", "window", "xs", "series", "modes", "format", "height", "yMin", "yTicks"];
  checkKeys(b, allowed, path, errs);
  checkRequired(b, ["id", "title", "source", "window", "xs"], path, errs);
  const xsOk = checkStrArr(b.xs, `${path}.xs`, errs, { min: 1 });
  if ("format" in b) checkFormat(b.format, `${path}.format`, errs);
  if ("height" in b && (!isNum(b.height) || b.height < 120 || b.height > 420)) errs.push(`${path}.height: must be a number between 120 and 420`);
  if ("yMin" in b && (!isNum(b.yMin) || b.yMin < 0)) errs.push(`${path}.yMin: must be a finite number >= 0`);
  if ("yTicks" in b && !(isInt(b.yTicks) && b.yTicks >= 2 && b.yTicks <= 8)) errs.push(`${path}.yTicks: must be an integer between 2 and 8`);
  const hasSeries = "series" in b, hasModes = "modes" in b;
  if (hasSeries === hasModes) { errs.push(`${path}: provide exactly one of "series" or "modes"`); return; }
  if (hasSeries) {
    if (xsOk) checkSeriesList(b.series, b.xs.length, `${path}.series`, errs);
  } else {
    if (!Array.isArray(b.modes) || b.modes.length < 1) { errs.push(`${path}.modes: must be a non-empty array`); return; }
    const ids = new Set();
    b.modes.forEach((m, i) => {
      const p = `${path}.modes[${i}]`;
      if (!isObj(m)) { errs.push(`${p}: must be an object`); return; }
      checkKeys(m, ["id", "label", "xs", "series"], p, errs);
      checkRequired(m, ["id", "label", "series"], p, errs);
      if (!isStr(m.id)) errs.push(`${p}.id: must be a non-empty string`);
      else if (ids.has(m.id)) errs.push(`${p}.id: duplicate mode id "${m.id}"`);
      else ids.add(m.id);
      if (!isStr(m.label)) errs.push(`${p}.label: must be a non-empty string`);
      let xsLen = b.xs.length;
      if ("xs" in m) {
        if (checkStrArr(m.xs, `${p}.xs`, errs, { min: 1 })) xsLen = m.xs.length;
        else xsLen = -1;
      }
      if (xsLen > 0) checkSeriesList(m.series, xsLen, `${p}.series`, errs);
    });
  }
  if (isNum(b.yMin)) {
    const checkFloor = (series, label) => {
      if (!Array.isArray(series)) return;
      series.forEach((s, i) => {
        if (!s || !Array.isArray(s.values)) return;
        s.values.forEach((v, j) => {
          if (isNum(v) && v < b.yMin) errs.push(`${label}[${i}].values[${j}]: value ${v} is below yMin ${b.yMin}`);
        });
      });
    };
    if (hasSeries) checkFloor(b.series, `${path}.series`);
    if (hasModes && Array.isArray(b.modes)) b.modes.forEach((m, i) => { if (m) checkFloor(m.series, `${path}.modes[${i}].series`); });
  }
}

function validateShare(b, path, errs) {
  const allowed = ["id", "type", "title", "subtitle", "note", "span", "source", "window", "segments", "total", "format"];
  checkKeys(b, allowed, path, errs);
  checkRequired(b, ["id", "title", "source", "window", "segments"], path, errs);
  if ("format" in b) checkFormat(b.format, `${path}.format`, errs);
  if (!Array.isArray(b.segments) || b.segments.length < 1) { errs.push(`${path}.segments: must be a non-empty array`); return; }
  const labels = new Set();
  let sum = 0, sumOk = true;
  b.segments.forEach((s, i) => {
    const p = `${path}.segments[${i}]`;
    if (!isObj(s)) { errs.push(`${p}: must be an object`); return; }
    checkKeys(s, ["label", "value", "color"], p, errs);
    checkRequired(s, ["label", "value"], p, errs);
    if (!isStr(s.label)) errs.push(`${p}.label: must be a non-empty string`);
    else if (labels.has(s.label)) errs.push(`${p}.label: duplicate segment label "${s.label}"`);
    else labels.add(s.label);
    checkNonNegative(s.value, `${p}.value`, errs);
    if (!isNum(s.value) || s.value < 0) sumOk = false; else sum += s.value;
    if ("color" in s) checkColor(s.color, `${p}.color`, errs);
  });
  if ("total" in b) {
    checkNonNegative(b.total, `${path}.total`, errs);
    if (sumOk && isNum(b.total) && Math.abs(b.total - sum) > EPS * Math.max(1, b.total)) {
      errs.push(`${path}.total (${b.total}) does not equal the sum of segment values (${sum})`);
    }
  } else if (sumOk && sum === 0) {
    errs.push(`${path}: segments sum to 0; set total or omit the block`);
  }
}

const COLUMN_KEYS = {
  label: ["key", "label", "type", "wrap", "colorKey", "opt"],
  value: ["key", "label", "type", "format", "suffix", "wrap", "opt"],
  text: ["key", "label", "type", "wrap", "opt"],
  share: ["key", "label", "type", "valueKey", "totalKey", "opt"],
  bar: ["key", "label", "type", "valueKey", "totalKey", "color", "colorKey", "opt"],
  delta: ["key", "label", "type", "valueKey", "prevKey", "mode", "digits", "format", "opt"],
  spark: ["key", "label", "type", "color", "opt"],
};
const COLUMN_TYPES = Object.keys(COLUMN_KEYS);

function validateTable(b, path, errs) {
  const allowed = ["id", "type", "title", "subtitle", "note", "span", "source", "window", "columns", "rows", "total", "defaultSort"];
  checkKeys(b, allowed, path, errs);
  checkRequired(b, ["id", "title", "source", "window", "columns", "rows"], path, errs);
  if ("total" in b) checkNonNegative(b.total, `${path}.total`, errs);
  if (!Array.isArray(b.columns) || b.columns.length < 1) { errs.push(`${path}.columns: must be a non-empty array`); return; }
  if (!Array.isArray(b.rows) || b.rows.length < 1) { errs.push(`${path}.rows: must be a non-empty array`); return; }
  const cols = new Map();
  b.columns.forEach((c, i) => {
    const p = `${path}.columns[${i}]`;
    if (!isObj(c)) { errs.push(`${p}: must be an object`); return; }
    if (!COLUMN_TYPES.includes(c.type)) { errs.push(`${p}.type: must be one of ${COLUMN_TYPES.join(", ")}`); return; }
    checkKeys(c, COLUMN_KEYS[c.type], p, errs);
    checkRequired(c, ["key", "label", "type"], p, errs);
    if (!isStr(c.key)) errs.push(`${p}.key: must be a non-empty string`);
    else if (cols.has(c.key)) errs.push(`${p}.key: duplicate column key "${c.key}"`);
    else cols.set(c.key, c);
    if (typeof c.label !== "string" || (c.type !== "bar" && !c.label.trim())) errs.push(`${p}.label: must be a non-empty string`);
    if (c.type === "value" || c.type === "delta") {
      if ("format" in c) checkFormat(c.format, `${p}.format`, errs);
    }
    if (c.type === "delta") {
      if (!isStr(c.valueKey)) errs.push(`${p}.valueKey: must be a non-empty string`);
      if (!isStr(c.prevKey)) errs.push(`${p}.prevKey: must be a non-empty string`);
      if ("mode" in c && !["pct", "pp", "abs"].includes(c.mode)) errs.push(`${p}.mode: must be pct, pp or abs`);
      if ("digits" in c && !(isInt(c.digits) && c.digits >= 0 && c.digits <= 2)) errs.push(`${p}.digits: must be 0, 1 or 2`);
    }
    if (c.type === "share" || c.type === "bar") {
      if (!isStr(c.valueKey)) errs.push(`${p}.valueKey: must be a non-empty string`);
      if ("totalKey" in c && !isStr(c.totalKey)) errs.push(`${p}.totalKey: must be a non-empty string`);
      if (c.type === "share" && !("totalKey" in c) && !("total" in b)) {
        errs.push(`${p}: share column without totalKey requires block-level "total"`);
      }
      if (c.type === "bar" && !("totalKey" in c) && !("total" in b)) {
        errs.push(`${p}: bar column without totalKey requires block-level "total"`);
      }
      if (c.type === "bar" && "color" in c) checkColor(c.color, `${p}.color`, errs);
    }
    if ((c.type === "label" || c.type === "bar") && "colorKey" in c && !isStr(c.colorKey)) errs.push(`${p}.colorKey: must be a non-empty string`);
    if (c.type === "spark" && "color" in c) checkColor(c.color, `${p}.color`, errs);
    if ("wrap" in c && typeof c.wrap !== "boolean") errs.push(`${p}.wrap: must be boolean`);
    if ("opt" in c && typeof c.opt !== "boolean") errs.push(`${p}.opt: must be boolean`);
    if ("suffix" in c && typeof c.suffix !== "string") errs.push(`${p}.suffix: must be a string`);
  });
  const rowIds = new Set();
  b.rows.forEach((row, ri) => {
    const rp = `${path}.rows[${ri}]`;
    if (!isObj(row)) { errs.push(`${rp}: must be an object`); return; }
    if (!isStr(row.id)) errs.push(`${rp}.id: must be a non-empty string`);
    else if (rowIds.has(row.id)) errs.push(`${rp}.id: duplicate row id "${row.id}"`);
    else rowIds.add(row.id);
    for (const [k, v] of Object.entries(row)) {
      if (v === null || typeof v === "string" || isNum(v)) continue;
      if (Array.isArray(v)) {
        v.forEach((x, xi) => { if (x !== null && !isNum(x)) errs.push(`${rp}.${k}[${xi}]: must be a finite number or null`); });
        continue;
      }
      errs.push(`${rp}.${k}: value must be string, finite number, null, or an array of numbers/nulls`);
    }
    for (const [key, c] of cols) {
      const p = `${rp}.${key}`;
      if (c.type === "label" || c.type === "value" || c.type === "text") {
        if (!(key in row)) { errs.push(`${p}: missing value for column "${key}"`); continue; }
        const v = row[key];
        if (c.type === "label" && v !== null && typeof v !== "string") errs.push(`${p}: label must be string or null`);
        if (c.type === "value" && v !== null && !isNum(v)) errs.push(`${p}: value must be finite number or null`);
        if (c.type === "text" && v !== null && typeof v !== "string") errs.push(`${p}: text must be string or null`);
      } else if (c.type === "share" || c.type === "bar") {
        if (!(c.valueKey in row)) { errs.push(`${path}.rows[${ri}]: missing "${c.valueKey}" for column "${key}"`); continue; }
        const v = row[c.valueKey];
        if (v !== null && !isNum(v)) { errs.push(`${path}.rows[${ri}].${c.valueKey}: must be finite number or null`); continue; }
        let denom;
        if (c.totalKey) {
          if (!(c.totalKey in row)) { errs.push(`${path}.rows[${ri}]: missing "${c.totalKey}" for column "${key}"`); continue; }
          denom = row[c.totalKey];
          if (denom !== null && !isNum(denom)) { errs.push(`${path}.rows[${ri}].${c.totalKey}: must be finite number or null`); continue; }
        } else denom = b.total;
        if (v !== null && denom !== null && denom !== undefined) {
          if (!isNum(denom) || denom < 0) errs.push(`${path}.rows[${ri}]: denominator for "${key}" must be >= 0`);
          else if (denom === 0) {
            if (v !== 0) errs.push(`${path}.rows[${ri}]: value ${v} with zero total for "${key}"`);
          } else if (v < 0 || v > denom + EPS * Math.max(1, denom)) {
            errs.push(`${path}.rows[${ri}]: value ${v} is outside 0..${denom} for column "${key}"`);
          }
        }
      } else if (c.type === "delta") {
        for (const f of [c.valueKey, c.prevKey]) {
          if (!(f in row)) errs.push(`${path}.rows[${ri}]: missing "${f}" for delta column "${key}"`);
          else if (row[f] !== null && !isNum(row[f])) errs.push(`${path}.rows[${ri}].${f}: must be finite number or null`);
        }
      } else if (c.type === "spark") {
        if (!(key in row)) { errs.push(`${p}: missing value for column "${key}"`); continue; }
        const v = row[key];
        if (v === null) continue;
        if (!Array.isArray(v) || v.length < 2) { errs.push(`${p}: spark must be null or an array with at least 2 points`); continue; }
        let nums = 0;
        v.forEach((x, xi) => {
          if (x === null) return;
          if (!isNum(x)) errs.push(`${p}[${xi}]: must be finite number or null`); else nums++;
        });
        if (nums < 2) errs.push(`${p}: spark needs at least 2 numeric points`);
      }
      if ((c.type === "label" || c.type === "bar") && c.colorKey && row[c.colorKey] != null) {
        if (!COLORS.includes(row[c.colorKey])) errs.push(`${path}.rows[${ri}].${c.colorKey}: must be a palette token (${COLORS.join(", ")})`);
      }
    }
  });
  if ("defaultSort" in b) {
    const ds = b.defaultSort;
    if (!isObj(ds)) errs.push(`${path}.defaultSort: must be an object`);
    else {
      checkKeys(ds, ["key", "dir"], `${path}.defaultSort`, errs);
      checkRequired(ds, ["key", "dir"], `${path}.defaultSort`, errs);
      const col = cols.get(ds.key);
      if (!col) errs.push(`${path}.defaultSort.key: no column "${ds.key}"`);
      else if (col.type === "spark" || col.label === "") errs.push(`${path}.defaultSort.key: column "${ds.key}" is not sortable`);
      if (!["asc", "desc"].includes(ds.dir)) errs.push(`${path}.defaultSort.dir: must be "asc" or "desc"`);
    }
  }
}

function validateText(b, path, errs) {
  checkKeys(b, ["id", "type", "title", "span", "paragraphs", "items"], path, errs);
  checkRequired(b, ["id", "title"], path, errs);
  if (!isStr(b.title)) errs.push(`${path}.title: must be a non-empty string`);
  let any = false;
  if ("paragraphs" in b) {
    any = true;
    if (!Array.isArray(b.paragraphs) || b.paragraphs.length < 1) errs.push(`${path}.paragraphs: must be a non-empty array`);
    else b.paragraphs.forEach((s, i) => { if (!isStr(s)) errs.push(`${path}.paragraphs[${i}]: must be a non-empty string`); });
  }
  if ("items" in b) {
    any = true;
    if (!Array.isArray(b.items) || b.items.length < 1) errs.push(`${path}.items: must be a non-empty array`);
    else b.items.forEach((s, i) => { if (!isStr(s)) errs.push(`${path}.items[${i}]: must be a non-empty string`); });
  }
  if (!any) errs.push(`${path}: provide "paragraphs" and/or "items"`);
}

function validateStatus(b, path, errs) {
  checkKeys(b, ["id", "type", "title", "subtitle", "note", "span", "source", "window", "verdict", "states", "rows"], path, errs);
  checkRequired(b, ["id", "title", "source", "window", "verdict", "states", "rows"], path, errs);
  if ("verdict" in b) {
    const v = b.verdict, p = `${path}.verdict`;
    if (!isObj(v)) errs.push(`${p}: must be an object`);
    else {
      checkKeys(v, ["label", "detail", "tone"], p, errs);
      checkRequired(v, ["label", "detail", "tone"], p, errs);
      if (!isStr(v.label)) errs.push(`${p}.label: must be a non-empty string`);
      if (!isStr(v.detail)) errs.push(`${p}.detail: must be a non-empty string`);
      if (!COLORS.includes(v.tone)) errs.push(`${p}.tone: color must be one of ${COLORS.join(", ")}`);
    }
  }
  const stateDefs = new Map();
  if ("states" in b) {
    if (!Array.isArray(b.states) || b.states.length < 1) errs.push(`${path}.states: must be a non-empty array`);
    else b.states.forEach((st, i) => {
      const p = `${path}.states[${i}]`;
      if (!isObj(st)) { errs.push(`${p}: must be an object`); return; }
      checkKeys(st, ["key", "label", "color", "blocking"], p, errs);
      checkRequired(st, ["key", "label", "color", "blocking"], p, errs);
      if (!isStr(st.key)) errs.push(`${p}.key: must be a non-empty string`);
      else if (stateDefs.has(st.key)) errs.push(`${p}.key: duplicate state key "${st.key}"`);
      else stateDefs.set(st.key, st);
      if (!isStr(st.label)) errs.push(`${p}.label: must be a non-empty string`);
      if (st.color !== undefined) checkColor(st.color, `${p}.color`, errs);
      if ("blocking" in st && typeof st.blocking !== "boolean") errs.push(`${p}.blocking: must be boolean`);
    });
  }
  if ("rows" in b) {
    if (!Array.isArray(b.rows) || b.rows.length < 1) errs.push(`${path}.rows: must be a non-empty array`);
    else {
      const rowIds = new Set();
      b.rows.forEach((row, ri) => {
        const p = `${path}.rows[${ri}]`;
        if (!isObj(row)) { errs.push(`${p}: must be an object`); return; }
        checkKeys(row, ["id", "area", "state", "evidence", "remaining"], p, errs);
        checkRequired(row, ["id", "area", "state", "evidence", "remaining"], p, errs);
        if (!isStr(row.id)) errs.push(`${p}.id: must be a non-empty string`);
        else if (rowIds.has(row.id)) errs.push(`${p}.id: duplicate row id "${row.id}"`);
        else rowIds.add(row.id);
        if (!isStr(row.area)) errs.push(`${p}.area: must be a non-empty string`);
        if (!isStr(row.state)) errs.push(`${p}.state: must be a non-empty string`);
        else if (stateDefs.size && !stateDefs.has(row.state)) errs.push(`${p}.state: "${row.state}" must match a defined state key`);
        if (!isStr(row.evidence)) errs.push(`${p}.evidence: must be a non-empty string`);
        if (!isStr(row.remaining)) errs.push(`${p}.remaining: must be a non-empty string`);
      });
    }
  }
}

function validateBlock(b, path, errs) {
  if (!isObj(b)) { errs.push(`${path}: must be an object`); return; }
  if (!isStr(b.id)) errs.push(`${path}.id: must be a non-empty string`);
  if (!isStr(b.title)) errs.push(`${path}.title: must be a non-empty string`);
  if ("subtitle" in b && typeof b.subtitle !== "string") errs.push(`${path}.subtitle: must be a string`);
  if ("note" in b && typeof b.note !== "string") errs.push(`${path}.note: must be a string`);
  if ("span" in b && !SPANS.includes(b.span)) errs.push(`${path}.span: must be one of ${SPANS.join(", ")}`);
  if (b.type !== "text") {
    if (!isStr(b.source)) errs.push(`${path}.source: non-empty provenance string is required`);
    if (!isStr(b.window)) errs.push(`${path}.window: non-empty window string is required`);
  }
  switch (b.type) {
    case "line": validateLine(b, path, errs); break;
    case "share": validateShare(b, path, errs); break;
    case "table": validateTable(b, path, errs); break;
    case "text": validateText(b, path, errs); break;
    case "status": validateStatus(b, path, errs); break;
    default: errs.push(`${path}.type: must be line, share, table, text or status (got ${JSON.stringify(b.type)})`);
  }
}

export function validateData(data) {
  const errs = [];
  if (!isObj(data)) return ["root: data must be a JSON object"];
  checkKeys(data, ["schema", "title", "subtitle", "meta", "kpis", "sections"], "root", errs);
  checkRequired(data, ["schema", "title", "meta", "kpis", "sections"], "root", errs);
  if (data.schema !== SCHEMA_VERSION) errs.push(`root.schema: must be ${SCHEMA_VERSION}`);
  if (!isStr(data.title)) errs.push("root.title: must be a non-empty string");
  if ("subtitle" in data && typeof data.subtitle !== "string") errs.push("root.subtitle: must be a string");

  if (isObj(data.meta)) {
    const allowed = ["generatedAt", "sourceRevision", "window", "footer"];
    checkKeys(data.meta, allowed, "meta", errs);
    if (!isStr(data.meta.generatedAt) || Number.isNaN(Date.parse(data.meta.generatedAt))) {
      errs.push("meta.generatedAt: must be an ISO date-time string");
    }
    for (const f of ["sourceRevision", "window", "footer"]) {
      if (f in data.meta && typeof data.meta[f] !== "string") errs.push(`meta.${f}: must be a string`);
    }
  } else if ("meta" in data) errs.push("root.meta: must be an object");

  const allIds = new Set();
  function claimId(id, path) {
    if (!isStr(id)) return;
    if (allIds.has(id)) errs.push(`${path}: duplicate id "${id}"`);
    allIds.add(id);
  }
  if ("kpis" in data) {
    if (!Array.isArray(data.kpis) || data.kpis.length < 1) errs.push("root.kpis: must be a non-empty array");
    else data.kpis.forEach((k, i) => {
      validateKpi(k, `kpis[${i}]`, errs);
      if (isObj(k)) claimId(k.id, `kpis[${i}].id`);
    });
  }
  if ("sections" in data) {
    if (!Array.isArray(data.sections) || data.sections.length < 1) errs.push("root.sections: must be a non-empty array");
    else data.sections.forEach((sec, si) => {
      const sp = `sections[${si}]`;
      if (!isObj(sec)) { errs.push(`${sp}: must be an object`); return; }
      checkKeys(sec, ["id", "title", "subtitle", "blocks"], sp, errs);
      checkRequired(sec, ["id", "title", "blocks"], sp, errs);
      if (!isStr(sec.id)) errs.push(`${sp}.id: must be a non-empty string`);
      else claimId(sec.id, `${sp}.id`);
      if (!isStr(sec.title)) errs.push(`${sp}.title: must be a non-empty string`);
      if ("subtitle" in sec && typeof sec.subtitle !== "string") errs.push(`${sp}.subtitle: must be a string`);
      if (!Array.isArray(sec.blocks) || sec.blocks.length < 1) { errs.push(`${sp}.blocks: must be a non-empty array`); return; }
      sec.blocks.forEach((b, bi) => {
        validateBlock(b, `${sp}.blocks[${bi}]`, errs);
        if (isObj(b)) claimId(b.id, `${sp}.blocks[${bi}].id`);
      });
    });
  }
  return errs;
}
