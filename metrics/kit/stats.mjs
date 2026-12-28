// Zero-dependency statistics helpers for metrics collectors (data.json producers).
// Every function ignores null/undefined entries as "missing" and refuses non-finite
// input rather than silently propagating NaN. Empty input returns null, never 0.

function numbers(values, name = "values") {
  if (!Array.isArray(values)) throw new TypeError(`${name}: expected an array`);
  const out = [];
  for (const v of values) {
    if (v === null || v === undefined) continue;
    if (typeof v !== "number" || !Number.isFinite(v)) {
      throw new RangeError(`${name}: expected finite numbers or null, got ${JSON.stringify(v)}`);
    }
    out.push(v);
  }
  return out;
}

export function sum(values) {
  const xs = numbers(values);
  return xs.length ? xs.reduce((a, b) => a + b, 0) : null;
}

export function mean(values) {
  const xs = numbers(values);
  return xs.length ? xs.reduce((a, b) => a + b, 0) / xs.length : null;
}

export function median(values) {
  return quantile(values, 0.5);
}

// Linear-interpolation quantile (R type 7 / numpy default), q in [0, 1].
export function quantile(values, q) {
  const xs = numbers(values).sort((a, b) => a - b);
  if (!xs.length) return null;
  if (!(q >= 0 && q <= 1)) throw new RangeError("quantile: q must be in [0, 1]");
  const pos = (xs.length - 1) * q;
  const lo = Math.floor(pos), hi = Math.ceil(pos);
  return xs[lo] + (xs[hi] - xs[lo]) * (pos - lo);
}

export function stdev(values, { sample = true } = {}) {
  const xs = numbers(values);
  if (xs.length < 2) return null;
  const m = xs.reduce((a, b) => a + b, 0) / xs.length;
  const ss = xs.reduce((a, b) => a + (b - m) ** 2, 0);
  return Math.sqrt(ss / (xs.length - (sample ? 1 : 0)));
}

// Fraction of a total; null when missing or undefined (never 0 for missing data).
export function shareOf(part, total) {
  if (part == null || total == null) return null;
  if (!Number.isFinite(part) || !Number.isFinite(total)) throw new RangeError("shareOf: non-finite input");
  if (total === 0) return null;
  return part / total;
}

// Relative change as a fraction (0.1 = +10%). Null when undefined or prev is 0.
export function pctChange(cur, prev) {
  if (cur == null || prev == null) return null;
  if (!Number.isFinite(cur) || !Number.isFinite(prev)) throw new RangeError("pctChange: non-finite input");
  if (prev === 0) return null;
  return (cur - prev) / Math.abs(prev);
}

// Absolute change in percentage points (0.62 - 0.58 -> 0.04), as a fraction.
export function ppChange(cur, prev) {
  if (cur == null || prev == null) return null;
  if (!Number.isFinite(cur) || !Number.isFinite(prev)) throw new RangeError("ppChange: non-finite input");
  return cur - prev;
}

// Two-sided t critical values at 95% confidence for small samples (df = 1..30).
const T95 = [
  12.706, 4.303, 3.182, 2.776, 2.571, 2.447, 2.365, 2.306, 2.262, 2.228,
  2.201, 2.179, 2.160, 2.145, 2.131, 2.120, 2.110, 2.101, 2.093, 2.086,
  2.080, 2.074, 2.069, 2.064, 2.060, 2.056, 2.052, 2.048, 2.045, 2.042,
];
const T95_INF = 1.96;

// Mean with a 95% confidence interval (t distribution, large-n normal fallback).
export function meanCI95(values) {
  const xs = numbers(values);
  const n = xs.length;
  if (n < 2) return null;
  const m = xs.reduce((a, b) => a + b, 0) / n;
  const s = stdev(xs, { sample: true });
  if (!(s > 0)) return { mean: m, n, stdev: s, halfWidth: 0, low: m, high: m };
  const t = n - 1 <= T95.length ? T95[n - 2] : T95_INF;
  const halfWidth = (t * s) / Math.sqrt(n);
  return { mean: m, n, stdev: s, halfWidth, low: m - halfWidth, high: m + halfWidth };
}

// Wilson score interval for a binomial proportion.
export function wilsonInterval(successes, trials, z = 1.96) {
  if (successes == null || trials == null) return null;
  if (!Number.isFinite(successes) || !Number.isFinite(trials) || !Number.isFinite(z)) {
    throw new RangeError("wilsonInterval: non-finite input");
  }
  if (trials <= 0 || successes < 0 || successes > trials) return null;
  const n = trials, p = successes / n, z2 = z * z;
  const denom = 1 + z2 / n;
  const center = (p + z2 / (2 * n)) / denom;
  const margin = (z * Math.sqrt((p * (1 - p)) / n + z2 / (4 * n * n))) / denom;
  return { p, n, low: Math.max(0, center - margin), high: Math.min(1, center + margin) };
}

// Ordinary least-squares slope of y on x. Null when x has no variance or < 2 pairs.
export function linearSlope(xs, ys) {
  if (!Array.isArray(xs) || !Array.isArray(ys) || xs.length !== ys.length) {
    throw new TypeError("linearSlope: xs and ys must be equal-length arrays");
  }
  const pairs = [];
  for (let i = 0; i < xs.length; i++) {
    if (xs[i] == null || ys[i] == null) continue;
    if (!Number.isFinite(xs[i]) || !Number.isFinite(ys[i])) throw new RangeError("linearSlope: non-finite input");
    pairs.push([xs[i], ys[i]]);
  }
  if (pairs.length < 2) return null;
  const mx = pairs.reduce((a, p) => a + p[0], 0) / pairs.length;
  const my = pairs.reduce((a, p) => a + p[1], 0) / pairs.length;
  let num = 0, den = 0;
  for (const [x, y] of pairs) {
    num += (x - mx) * (y - my);
    den += (x - mx) ** 2;
  }
  return den === 0 ? null : num / den;
}
