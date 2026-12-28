#!/usr/bin/env node
// Build a single-file offline HTML report from data.json + template.html.
//   node build.mjs <data.json> [--out <report.html>] [--template <template.html>] [--check]
// Default output: report.html beside data.json. --check exits 1 if the existing report is stale.

import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { validateData } from "./validate.mjs";

export const MARKER = "/*__DATA__*/";
const HERE = dirname(fileURLToPath(import.meta.url));
const DEFAULT_TEMPLATE = join(HERE, "template.html");

export function escapeJsonForHtml(json) {
  return json
    .replace(/</g, "\\u003c")
    .replace(/>/g, "\\u003e")
    .replace(/&/g, "\\u0026")
    .replace(/\u2028/g, "\\u2028")
    .replace(/\u2029/g, "\\u2029");
}

export function injectData(template, data) {
  const parts = template.split(MARKER);
  if (parts.length !== 2) {
    throw new Error(`template must contain exactly one ${MARKER} marker (found ${parts.length - 1})`);
  }
  return parts[0] + escapeJsonForHtml(JSON.stringify(data)) + parts[1];
}

function parseArgs(argv) {
  const args = { data: null, out: null, template: DEFAULT_TEMPLATE, check: false };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === "--check") args.check = true;
    else if (a === "--out" || a === "-o") args.out = argv[++i];
    else if (a === "--template" || a === "-t") args.template = argv[++i];
    else if (a === "--help" || a === "-h") args.help = true;
    else if (a.startsWith("-")) throw new Error(`unknown option ${a}`);
    else if (!args.data) args.data = a;
    else throw new Error(`unexpected argument ${a}`);
  }
  return args;
}

function main() {
  let args;
  try { args = parseArgs(process.argv.slice(2)); }
  catch (e) { console.error(`build: ${e.message}`); process.exit(2); }
  if (args.help || !args.data) {
    console.log("Usage: node build.mjs <data.json> [--out report.html] [--template template.html] [--check]");
    process.exit(args.help ? 0 : 2);
  }
  const dataPath = resolve(args.data);
  const outPath = resolve(args.out || join(dirname(dataPath), "report.html"));
  const templatePath = resolve(args.template);

  let data;
  try {
    data = JSON.parse(readFileSync(dataPath, "utf8"));
  } catch (e) {
    console.error(`build: cannot read/parse ${dataPath}: ${e.message}`);
    process.exit(1);
  }
  const errors = validateData(data);
  if (errors.length) {
    console.error(`INVALID ${args.data} (${errors.length} error${errors.length === 1 ? "" : "s"}):`);
    for (const e of errors) console.error(`  - ${e}`);
    process.exit(1);
  }
  let template;
  try {
    template = readFileSync(templatePath, "utf8");
  } catch (e) {
    console.error(`build: cannot read template ${templatePath}: ${e.message}`);
    process.exit(1);
  }
  let html;
  try {
    html = injectData(template, data);
  } catch (e) {
    console.error(`build: ${e.message}`);
    process.exit(1);
  }

  const summary = `${data.kpis.length} KPIs, ${data.sections.length} sections, ${data.sections.reduce((n, s) => n + s.blocks.length, 0)} blocks`;
  if (args.check) {
    if (!existsSync(outPath)) {
      console.error(`STALE: ${outPath} does not exist; run node build.mjs ${args.data}`);
      process.exit(1);
    }
    if (readFileSync(outPath, "utf8") !== html) {
      console.error(`STALE: ${outPath} does not match ${args.data} + template; rebuild it`);
      process.exit(1);
    }
    console.log(`up to date: ${args.out || outPath} (${summary})`);
    return;
  }
  mkdirSync(dirname(outPath), { recursive: true });
  writeFileSync(outPath, html);
  console.log(`wrote ${args.out || outPath} (${Buffer.byteLength(html)} bytes; ${summary})`);
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main();
}
