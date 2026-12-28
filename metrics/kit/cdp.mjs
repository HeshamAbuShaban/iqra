// Minimal Chrome DevTools Protocol client (zero dependencies, Node >= 22 with global WebSocket).
import { spawn } from "node:child_process";
import { existsSync, mkdtempSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { homedir, tmpdir } from "node:os";
import { join } from "node:path";

export const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

export function findChrome(explicit) {
  const cands = [];
  if (explicit) cands.push(explicit);
  if (process.env.CHROME_PATH) cands.push(process.env.CHROME_PATH);
  const pw = join(homedir(), ".cache", "ms-playwright");
  if (existsSync(pw)) {
    const dirs = readdirSync(pw).filter((d) => d.startsWith("chromium-")).sort().reverse();
    for (const d of dirs) {
      cands.push(join(pw, d, "chrome-linux", "chrome"));
      cands.push(join(pw, d, "chrome-linux64", "chrome"));
    }
  }
  cands.push("/usr/bin/chromium", "/usr/bin/chromium-browser", "/usr/bin/google-chrome", "/usr/bin/google-chrome-stable");
  for (const c of cands) if (c && existsSync(c)) return c;
  return null;
}

export class CDP {
  constructor(wsUrl) {
    this.wsUrl = wsUrl;
    this.nextId = 1;
    this.pending = new Map();
    this.handlers = new Map();
  }
  open() {
    return new Promise((resolve, reject) => {
      this.ws = new WebSocket(this.wsUrl);
      this.ws.addEventListener("open", () => resolve());
      this.ws.addEventListener("error", () => reject(new Error("cannot connect to Chrome DevTools WebSocket")));
      this.ws.addEventListener("message", (ev) => {
        let msg;
        try { msg = JSON.parse(typeof ev.data === "string" ? ev.data : String(ev.data)); } catch { return; }
        if (msg.id) {
          const p = this.pending.get(msg.id);
          if (!p) return;
          this.pending.delete(msg.id);
          clearTimeout(p.timer);
          if (msg.error) p.reject(new Error(`${msg.error.message || "CDP error"} (${p.method})`));
          else p.resolve(msg.result || {});
        } else if (msg.method) {
          for (const fn of this.handlers.get(msg.method) || []) {
            try { fn(msg.params || {}); } catch { /* listener errors must not break the client */ }
          }
        }
      });
    });
  }
  send(method, params = {}, timeoutMs = 30000) {
    return new Promise((resolve, reject) => {
      const id = this.nextId++;
      const timer = setTimeout(() => {
        this.pending.delete(id);
        reject(new Error(`CDP timeout after ${timeoutMs}ms: ${method}`));
      }, timeoutMs);
      this.pending.set(id, { resolve, reject, method, timer });
      this.ws.send(JSON.stringify({ id, method, params }));
    });
  }
  on(method, fn) {
    if (!this.handlers.has(method)) this.handlers.set(method, []);
    this.handlers.get(method).push(fn);
  }
  close() {
    try { this.ws && this.ws.close(); } catch { /* ignore */ }
  }
}

export async function launchChrome(chromePath) {
  const profileDir = mkdtempSync(join(tmpdir(), "metrics-verify-"));
  const args = [
    "--headless=new", "--no-sandbox", "--disable-gpu", "--disable-dev-shm-usage", "--hide-scrollbars",
    "--remote-debugging-port=0", "--remote-allow-origins=*", `--user-data-dir=${profileDir}`,
    "--no-first-run", "--no-default-browser-check", "--disable-extensions", "--disable-background-networking",
    "--disable-component-update", "--disable-sync", "--metrics-recording-only", "--mute-audio",
    "--disable-default-apps", "about:blank",
  ];
  const proc = spawn(chromePath, args, { stdio: ["ignore", "ignore", "pipe"] });
  let errBuf = "";
  const cleanup = () => {
    try { proc.kill("SIGKILL"); } catch { /* ignore */ }
    try { rmSync(profileDir, { recursive: true, force: true }); } catch { /* ignore */ }
  };
  let wsUrl;
  try {
    wsUrl = await new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error(`Chrome did not expose DevTools in 20s: ${errBuf.slice(-600)}`)), 20000);
      proc.stderr.on("data", (chunk) => {
        errBuf += chunk.toString();
        const m = /DevTools listening on (ws:\/\/[^\s]+)/.exec(errBuf);
        if (m) { clearTimeout(timer); resolve(m[1]); }
      });
      proc.once("exit", (code) => { clearTimeout(timer); reject(new Error(`Chrome exited early (${code}): ${errBuf.slice(-600)}`)); });
    });
  } catch (e) {
    cleanup();
    throw e;
  }
  const port = new URL(wsUrl).port;
  let target = null;
  for (let i = 0; i < 50 && !target; i++) {
    try {
      const list = await (await fetch(`http://127.0.0.1:${port}/json/list`)).json();
      target = list.find((t) => t.type === "page");
    } catch { /* retry */ }
    if (!target) await sleep(100);
  }
  if (!target) {
    cleanup();
    throw new Error("Chrome exposed DevTools but no page target appeared");
  }
  const client = new CDP(target.webSocketDebuggerUrl);
  try {
    await client.open();
  } catch (e) {
    cleanup();
    throw e;
  }
  return { proc, profileDir, client, port };
}

export async function closeChrome(browser) {
  try { browser.client.close(); } catch { /* ignore */ }
  try { browser.proc.kill("SIGKILL"); } catch { /* ignore */ }
  await new Promise((resolve) => {
    if (browser.proc.exitCode != null) resolve();
    else {
      browser.proc.once("exit", resolve);
      setTimeout(resolve, 1500);
    }
  });
  try { rmSync(browser.profileDir, { recursive: true, force: true }); } catch { /* ignore */ }
}

export async function evaluate(client, expression) {
  const r = await client.send("Runtime.evaluate", { expression, returnByValue: true, awaitPromise: true });
  if (r.exceptionDetails) {
    const d = r.exceptionDetails;
    throw new Error(`page evaluate failed: ${(d.exception && d.exception.description) || d.text || "unknown error"}`);
  }
  return r.result ? r.result.value : undefined;
}

export async function waitFor(fn, timeoutMs = 10000, intervalMs = 50) {
  const start = Date.now();
  let last;
  while (Date.now() - start < timeoutMs) {
    try {
      const ok = await fn();
      if (ok) return ok;
    } catch (e) { last = e; }
    await sleep(intervalMs);
  }
  throw new Error(`timed out after ${timeoutMs}ms${last ? `: ${last.message}` : ""}`);
}

export async function screenshot(client, filePath) {
  const metrics = await client.send("Page.getLayoutMetrics");
  const size = metrics.cssContentSize || metrics.contentSize;
  const shot = await client.send("Page.captureScreenshot", {
    format: "png",
    fromSurface: true,
    captureBeyondViewport: true,
    clip: { x: 0, y: 0, width: Math.ceil(size.width), height: Math.ceil(size.height), scale: 1 },
  }, 60000);
  writeFileSync(filePath, Buffer.from(shot.data, "base64"));
  return { width: Math.ceil(size.width), height: Math.ceil(size.height) };
}
