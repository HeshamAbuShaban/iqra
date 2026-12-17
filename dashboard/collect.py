#!/usr/bin/env python3
"""
Collect the numbers the ledger draws.

Everything here comes from a file that exists: git history, the gate's own
check list, the check scripts, the source tree, the documents, and the session
records pulled off the phone. Nothing is estimated and nothing is invented. A
metric with no data is emitted as null, and the renderer is required to say so
rather than print a zero.

Run:  python3 dashboard/collect.py
      python3 dashboard/collect.py --records ../.iqra-records
"""
from __future__ import annotations

import argparse
import ast
import json
import re
import subprocess
import sys
from collections import Counter, defaultdict
from datetime import datetime, timedelta
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DASH = ROOT / "dashboard"
DEFAULT_RECORDS = [ROOT.parent / ".iqra-records", DASH / "records"]

# The gate's checks, grouped by the surface they defend. A check may appear in
# exactly one group; the collector asserts that below, because a check that
# falls out of the taxonomy would vanish from the ledger's inventory.
DOMAINS = {
    "engine": [
        "dp_source_parity", "dp_equivalence", "word_rule_sweep", "word_verdicts",
        "ctc_parity", "lock_trace", "back_policy_sweep", "hesitation_policy",
        "pinned_escape", "handoff_boundary", "jump_rejudge_parity",
        "evidence_window_parity", "arrival_retention_parity",
        "window_anchor_parity", "ahead_window_parity", "standing_word",
        "page_turn_boundary", "final_vowel_parity", "madd_free_parity",
        "waw_conj_parity", "qalqalah_form_parity", "onset_only_parity", "mic_gate",
    ],
    "record": [
        "archive_parity", "emission_log_replay", "session_stream",
        "session_record_integrity", "record_flush_guard", "session_wav_parity",
        "device_blame_parity", "mistake_kind_parity", "advisory_parity",
        "honest_numbers",
    ],
    "reader": [
        "ui_state_parity", "pref_consumption", "selection_parity",
        "paint_scope_parity", "reader_ink_parity", "reader_chrome_parity",
        "hide_mask_parity",
        "session_epoch_parity", "live_scope_inherit_parity", "latin_wrap_parity",
        "pause_scope_report",
        "tone_measurement",
    ],
    "text": ["search_parity", "word_alignment_parity"],
    "tooling": ["dead_code", "unused_imports", "doc_check_count", "ring_buffer"],
}

AREA_LABELS = {
    "app": "App",
    "engine": "Engine",
    "docs": "Docs",
    "tooling": "Tooling",
    "web": "Web",
    "other": "Other",
}

DOC_KEYS = [
    "README.md",
    "docs/STATUS.md",
    "docs/CORE_LOGIC.md",
    "docs/CORE_GAPS.md",
    "docs/TODO.md",
    "docs/LESSONS.md",
    "docs/DEFECTS_AND_METHOD.md",
    "docs/MAINTAINING.md",
    "docs/DEVICE_TESTS.md",
    "docs/REVERSE_ENGINEERING.md",
]

SKIP_PARTS = (
    "/.git/", "/reference/", "/tools/jadx", "/engine/.venv", "/node_modules/",
    "/android/app/build/", "/android/.gradle/", "/.gradle/", "/build/",
    "/dashboard/records/",
)


# --------------------------------------------------------------------------
# small helpers
# --------------------------------------------------------------------------

def run(*args: str, cwd: Path = ROOT) -> str:
    return subprocess.run(
        list(args), cwd=cwd, check=True, capture_output=True, text=True
    ).stdout


def git(*args: str) -> str:
    return run("git", *args)


def iso(ts: float | int | None) -> str | None:
    if not ts:
        return None
    return datetime.fromtimestamp(ts).astimezone().isoformat(timespec="seconds")


def day(ts: float | int | None) -> str | None:
    if not ts:
        return None
    return datetime.fromtimestamp(ts).astimezone().strftime("%Y-%m-%d")


def week_start(ts: float | int) -> str:
    d = datetime.fromtimestamp(ts).astimezone().date()
    return (d - timedelta(days=d.weekday())).isoformat()


def pct(part: float, whole: float) -> float | None:
    if not whole:
        return None
    return round(100.0 * part / whole, 1)


def safe_int(v) -> int:
    try:
        return int(v)
    except (TypeError, ValueError):
        return 0


def strip_md(s: str) -> str:
    s = re.sub(r"`([^`]*)`", r"\1", s)
    s = re.sub(r"\*\*([^*]*)\*\*", r"\1", s)
    s = re.sub(r"\*([^*]*)\*", r"\1", s)
    return s.strip()


# --------------------------------------------------------------------------
# git: commits, weeks, tags
# --------------------------------------------------------------------------

def collect_git() -> dict:
    log = git(
        "log", "--no-renames", "--numstat",
        "--format=%x01%H%x02%at%x02%s", "--date=unix",
    )
    commits = []
    cur = None
    for line in log.splitlines():
        if line.startswith("\x01"):
            parts = line[1:].split("\x02", 2)
            if len(parts) < 3:
                continue
            cur = {"hash": parts[0], "at": int(parts[1]), "subject": parts[2],
                   "add": 0, "del": 0, "files": 0, "areas": Counter()}
            commits.append(cur)
        elif cur is not None and line.strip():
            cols = line.split("\t")
            if len(cols) != 3:
                continue
            add, dele, path = cols
            a = 0 if add == "-" else safe_int(add)
            d = 0 if dele == "-" else safe_int(dele)
            cur["add"] += a
            cur["del"] += d
            cur["files"] += 1
            cur["areas"][area_of(path)] += a + d

    # One commit, one bar segment: the area that took the most changed lines.
    for c in commits:
        c["area"] = c["areas"].most_common(1)[0][0] if c["areas"] else "other"
        del c["areas"]

    # Weekly bins from the first Monday to the last.
    weeks: dict[str, dict] = {}
    for c in commits:
        w = week_start(c["at"])
        row = weeks.setdefault(w, {
            "week": w, "commits": 0, "add": 0, "del": 0,
            "areas": {k: 0 for k in AREA_LABELS},
        })
        row["commits"] += 1
        row["add"] += c["add"]
        row["del"] += c["del"]
        row["areas"][c["area"]] += 1

    ordered = sorted(weeks.values(), key=lambda r: r["week"])
    if ordered:
        first = datetime.fromisoformat(ordered[0]["week"]).date()
        last = datetime.fromisoformat(ordered[-1]["week"]).date()
        have = {r["week"] for r in ordered}
        d = first
        while d <= last:
            k = d.isoformat()
            if k not in have:
                ordered.append({
                    "week": k, "commits": 0, "add": 0, "del": 0,
                    "areas": {a: 0 for a in AREA_LABELS},
                })
            d += timedelta(days=7)
        ordered.sort(key=lambda r: r["week"])

    # Cumulative net source lines per area, sampled weekly. Binary and asset
    # files never enter numstat as numbers, so this is source churn, not disk.
    cumulative = {a: 0 for a in AREA_LABELS}
    for r in ordered:
        # The per-area net is not in the week row; recompute from commits in
        # that week. A commit's area assignment is already made, so this is the
        # same number the bars carry, expressed as lines rather than commits.
        pass
    by_week_lines = defaultdict(lambda: defaultdict(int))
    for c in commits:
        by_week_lines[week_start(c["at"])][c["area"]] += c["add"] - c["del"]
    for r in ordered:
        for a in AREA_LABELS:
            cumulative[a] += by_week_lines[r["week"]].get(a, 0)
        r["cumulative"] = dict(cumulative)

    first_ts = min((c["at"] for c in commits), default=None)
    last_ts = max((c["at"] for c in commits), default=None)
    days = ((last_ts - first_ts) // 86400 + 1) if first_ts and last_ts else 0

    return {
        "commits": len(commits),
        "first": {"at": first_ts, "date": day(first_ts), "iso": iso(first_ts)},
        "last": {"at": last_ts, "date": day(last_ts), "iso": iso(last_ts)},
        "days": days,
        "weeks": ordered,
        "total_add": sum(c["add"] for c in commits),
        "total_del": sum(c["del"] for c in commits),
    }


def area_of(path: str) -> str:
    p = "/" + path
    if p.startswith("/android/"):
        return "app"
    if p.startswith("/engine/"):
        return "engine"
    if p.startswith("/docs/"):
        return "docs"
    if p.startswith("/web/"):
        return "web"
    if p.startswith(("/tools/", "/scripts/", "/re/", "/reference/", "/.github/",
                     "/.opencode/", "/.agents/", "/agent/", "/work/", "/apk/")):
        return "tooling"
    return "other"


def collect_tags() -> list[dict]:
    raw = git(
        "for-each-ref", "refs/tags",
        "--format=%(refname:short)%09%(creatordate:unix)%09%(objecttype)%09%(subject)",
    )
    out = []
    for line in raw.splitlines():
        cols = line.split("\t", 3)
        if len(cols) < 4:
            continue
        name, ts, objtype, subject = cols
        m = re.search(r"build(\d+)", name)
        build = int(m.group(1)) if m else (0 if name.startswith("v0.1") else None)
        out.append({
            "tag": name,
            "at": safe_int(ts),
            "date": day(safe_int(ts)),
            "iso": iso(safe_int(ts)),
            "type": objtype,
            "subject": subject,
            "build": build,
        })
    out.sort(key=lambda t: (t["at"] or 0, t["tag"]))
    return out


# --------------------------------------------------------------------------
# the gate
# --------------------------------------------------------------------------

def collect_checks() -> dict:
    src = (ROOT / "engine/replay/run_checks.py").read_text(encoding="utf-8")
    tree = ast.parse(src)
    checks = []
    for node in tree.body:
        if isinstance(node, ast.Assign) and any(
            getattr(t, "id", None) == "CHECKS" for t in node.targets
        ):
            for elt in node.value.elts:
                vals = [ast.literal_eval(x) for x in elt.elts]
                checks.append({"name": vals[0], "needs": vals[1], "about": vals[2]})
            break

    domain_of = {}
    for domain, names in DOMAINS.items():
        for n in names:
            if n in domain_of:
                raise SystemExit(f"check {n} is in two domains")
            domain_of[n] = domain
    missing = [c["name"] for c in checks if c["name"] not in domain_of]
    extra = [n for n in domain_of if n not in {c["name"] for c in checks}]
    if missing or extra:
        raise SystemExit(f"check taxonomy out of date: missing={missing} extra={extra}")

    items = []
    for c in checks:
        p = ROOT / "engine/replay" / f"{c['name']}.py"
        mutants = 0
        asserts = 0
        lines = 0
        if p.exists():
            text = p.read_text(encoding="utf-8")
            lines = text.count("\n") + 1
            try:
                t = ast.parse(text)
            except SyntaxError:
                t = None
            if t is not None:
                for node in t.body:
                    if isinstance(node, ast.Assign) and any(
                        getattr(x, "id", None) == "MUTANTS" for x in node.targets
                    ):
                        if isinstance(node.value, ast.List):
                            mutants += len(node.value.elts)
                        elif isinstance(node.value, ast.Dict):
                            mutants += len(node.value.keys)
                for node in ast.walk(t):
                    if isinstance(node, ast.Call) and isinstance(node.func, ast.Name):
                        if node.func.id == "need":
                            asserts += 1
        items.append({
            **c,
            "domain": domain_of[c["name"]],
            "mutants": mutants,
            "asserts": asserts,
            "lines": lines,
            "file": str(p.relative_to(ROOT)) if p.exists() else None,
        })

    domains = []
    for domain in DOMAINS:
        group = [i for i in items if i["domain"] == domain]
        domains.append({
            "key": domain,
            "label": domain.title(),
            "checks": len(group),
            "mutants": sum(i["mutants"] for i in group),
            "dumps": sum(1 for i in group if i["needs"] == "dumps"),
        })

    return {
        "total": len(items),
        "model_free": sum(1 for i in items if i["needs"] == "none"),
        "dumps": sum(1 for i in items if i["needs"] == "dumps"),
        "with_mutants": sum(1 for i in items if i["mutants"]),
        "mutants": sum(i["mutants"] for i in items),
        "domains": domains,
        "items": items,
    }


def collect_gate(checks: dict) -> dict | None:
    log = DASH / "gate.log"
    if not log.exists():
        return None
    text = log.read_text(encoding="utf-8", errors="replace")
    items = {}
    for line in text.splitlines():
        m = re.match(r"\s*(PASS|FAIL|SKIP)\s+(\S+)\s*(.*)$", line)
        if m:
            items[m.group(2)] = {"status": m.group(1), "detail": m.group(3).strip()}
    tail = re.search(r"(\d+)\s+failed,\s+(\d+)\s+skipped,\s*([\d.]+)s", text)
    failed = int(tail.group(1)) if tail else sum(
        1 for v in items.values() if v["status"] == "FAIL")
    skipped = int(tail.group(2)) if tail else sum(
        1 for v in items.values() if v["status"] == "SKIP")
    seconds = float(tail.group(3)) if tail else None
    ran_at = log.stat().st_mtime
    head_at = safe_int(git("log", "-1", "--format=%at").strip())
    return {
        "ran_at": iso(ran_at),
        "ran_day": day(ran_at),
        "stale": bool(head_at and ran_at < head_at),
        "total": len(items),
        "pass": sum(1 for v in items.values() if v["status"] == "PASS"),
        "fail": failed,
        "skip": skipped,
        "seconds": seconds,
        "items": items,
    }


# --------------------------------------------------------------------------
# the source tree
# --------------------------------------------------------------------------

def collect_codebase() -> dict:
    files = [f for f in git("ls-files").splitlines() if f]
    loc = Counter()
    nfiles = Counter()
    md_words = 0
    md_files = 0
    area_loc = Counter()
    asset_bytes = 0
    asset_files = 0
    for rel in files:
        p = ROOT / rel
        if not p.exists():
            continue
        sp = "/" + rel
        if any(part in sp for part in SKIP_PARTS):
            continue
        ext = p.suffix.lower()
        if sp.startswith("/android/app/src/main/assets/"):
            asset_bytes += p.stat().st_size
            asset_files += 1
            continue
        if ext not in {".kt", ".kts", ".py", ".xml", ".js", ".ts", ".jsx", ".tsx",
                       ".sh", ".gradle", ".md", ".yml", ".yaml", ".toml", ".properties"}:
            continue
        try:
            if p.stat().st_size > 2_000_000:
                continue
            text = p.read_text(encoding="utf-8", errors="replace")
        except OSError:
            continue
        lines = text.count("\n") + (1 if text and not text.endswith("\n") else 0)
        if ext == ".md":
            md_files += 1
            md_words += len(text.split())
            continue
        key = {
            ".kt": "Kotlin", ".kts": "Kotlin", ".py": "Python", ".xml": "XML",
            ".js": "JavaScript", ".ts": "TypeScript", ".jsx": "JavaScript",
            ".tsx": "TypeScript", ".sh": "Shell", ".gradle": "Gradle",
            ".yml": "Config", ".yaml": "Config", ".toml": "Config",
            ".properties": "Config",
        }.get(ext, "Other")
        loc[key] += lines
        nfiles[key] += 1
        area_loc[area_of(rel)] += lines

    composition = [
        {"label": k, "lines": v, "files": nfiles[k]}
        for k, v in loc.most_common()
    ]
    return {
        "files": len(files),
        "loc": dict(loc),
        "files_by_lang": dict(nfiles),
        "composition": composition,
        "areas": [{"key": k, "label": AREA_LABELS[k], "lines": v}
                  for k, v in area_loc.most_common()],
        "markdown": {"files": md_files, "words": md_words},
        "assets": {"files": asset_files, "bytes": asset_bytes},
    }


# --------------------------------------------------------------------------
# the records pulled off the phone
# --------------------------------------------------------------------------

def collect_mushaf() -> dict | None:
    """Surah lengths and names, from the same asset the app reads.

    The coverage grid needs a denominator per surah, and the only honest one is
    the surah's own length. Read from the app's asset rather than a second copy:
    a duplicated table drifts, and the dashboard would then draw a coverage
    fraction the app does not share.
    """
    p = ROOT / "android/app/src/main/assets/quran.json"
    if not p.exists():
        return None
    try:
        rows = json.loads(p.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None
    counts: Counter = Counter()
    names: dict[int, str] = {}
    for r in rows:
        sn = safe_int(r.get("surah")) if isinstance(r, dict) else 0
        if not sn:
            continue
        counts[sn] += 1
        if sn not in names and r.get("surah_name_en"):
            names[sn] = str(r["surah_name_en"])
    if not counts:
        return None
    return {"ayah_counts": dict(counts), "names": names}


def median(values: list[float]) -> float | None:
    if not values:
        return None
    v = sorted(values)
    mid = len(v) // 2
    return round(v[mid] if len(v) % 2 else (v[mid - 1] + v[mid]) / 2, 3)


def collect_records(paths: list[Path], mushaf: dict | None = None) -> dict:
    raw_files = []
    for root in paths:
        if root and root.exists():
            raw_files.extend(sorted(root.rglob("*.json")))
    seen: dict[tuple, dict] = {}
    unreadable = 0
    for f in raw_files:
        try:
            d = json.loads(f.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            unreadable += 1
            continue
        if not isinstance(d, dict) or not d.get("startedAt"):
            unreadable += 1
            continue
        key = (d.get("startedAt"), str(d.get("build")))
        if key not in seen or safe_int(d.get("flushedAt")) > safe_int(seen[key].get("flushedAt")):
            seen[key] = d

    sessions = []
    ayat: set[str] = set()
    surahs: set[int] = set()
    advisories: Counter = Counter()
    # surah -> the distinct ayah numbers a pulled record actually judged. A set,
    # because the same surah is recited across dozens of sessions and the grid
    # is a coverage map, not a session count.
    ayat_by_surah: dict[int, set[int]] = defaultdict(set)
    acquitted = 0
    wrong_words = 0
    for d in seen.values():
        words = d.get("words") or []
        st = Counter(w.get("st") for w in words if isinstance(w, dict))
        c, w, s, u = st["CORRECT"], st["WRONG"], st["SKIPPED"], st["UNKNOWN"]
        heard = c + w + s + u
        start = safe_int(d.get("startedAt"))
        end = safe_int(d.get("flushedAt"))
        dur = max(0, min((end - start) / 1000.0, 4 * 3600)) if end else 0
        build = str(d.get("build") or "unknown")
        for a in d.get("ayahStatus") or []:
            if isinstance(a, dict) and a.get("ayah"):
                key = str(a["ayah"])
                ayat.add(key)
                sn = key.split(":", 1)[0]
                an = key.split(":", 1)[1] if ":" in key else ""
                if sn.isdigit() and an.isdigit():
                    ayat_by_surah[int(sn)].add(int(an))
        counters = d.get("counters") or {}
        words = d.get("words") or []
        if isinstance(words, list):
            for wrow in words:
                if not isinstance(wrow, dict):
                    continue
                if wrow.get("st") == "WRONG":
                    wrong_words += 1
                if "wa" in wrow:
                    acquitted += 1
        sn = safe_int(d.get("surahStart"))
        if sn:
            surahs.add(sn)
        for a in d.get("advisories") or []:
            if isinstance(a, dict) and a.get("kind"):
                advisories[a["kind"]] += safe_int(a.get("count")) or 1
        sessions.append({
            "name": f.stem,
            "build": build,
            "build_no": safe_int(re.sub(r"\D", "", build)) if re.search(r"\d", build) else None,
            "at": start,
            "date": day(start / 1000),
            "iso": iso(start / 1000),
            "surah": sn,
            "surah_end": safe_int(d.get("surahNow")),
            "correct": c, "wrong": w, "skipped": s, "unknown": u,
            "judged": c + w,
            "heard": heard,
            "accuracy": pct(c, c + w),
            "coverage": pct(c, heard),
            "wpm": round(float(d.get("wpmEma") or 0), 1) if d.get("wpmEma") else None,
            "duration": round(dur, 1),
            "ended": bool(d.get("ended")),
            "reason": d.get("reason") or "",
            "words": len(words),
            "unheard_share": pct(s + u, heard),
            # Decoder latency, from the record's own counters: the wall-clock
            # gap between audio polls (pollSec) and the work one poll costs
            # (workPollSec). Device numbers, not a harness estimate.
            "poll": round(float(counters.get("pollSec") or 0), 3) or None,
            "work_poll": round(float(counters.get("workPollSec") or 0), 3) or None,
        })
    sessions.sort(key=lambda r: (r["at"] or 0))

    def agg(rows: list[dict]) -> dict:
        c = sum(r["correct"] for r in rows)
        w = sum(r["wrong"] for r in rows)
        s = sum(r["skipped"] for r in rows)
        u = sum(r["unknown"] for r in rows)
        heard = c + w + s + u
        wpm = [r["wpm"] for r in rows if r["wpm"]]
        return {
            "sessions": len(rows),
            "correct": c, "wrong": w, "skipped": s, "unknown": u,
            "judged": c + w,
            "heard": heard,
            "accuracy": pct(c, c + w),
            "coverage": pct(c, heard),
            "unheard_share": pct(s + u, heard),
            "poll": median([r["poll"] for r in rows if r.get("poll")]),
            "work_poll": median([r["work_poll"] for r in rows if r.get("work_poll")]),
            "wpm": round(sum(wpm) / len(wpm), 1) if wpm else None,
            "seconds": round(sum(r["duration"] for r in rows), 1),
            "first": rows[0]["date"] if rows else None,
            "last": rows[-1]["date"] if rows else None,
        }

    by_build: dict[str, list[dict]] = defaultdict(list)
    for r in sessions:
        by_build[r["build"]].append(r)
    builds = []
    for b, rows in by_build.items():
        a = agg(rows)
        a["build"] = b
        a["build_no"] = rows[0]["build_no"]
        builds.append(a)
    builds.sort(key=lambda b: (b["build_no"] is None, b["build_no"] or 0, b["build"]))

    by_week: dict[str, list[dict]] = defaultdict(list)
    for r in sessions:
        by_week[week_start(r["at"] / 1000)].append(r)
    weeks = []
    for wk, rows in sorted(by_week.items()):
        a = agg(rows)
        a["week"] = wk
        weeks.append(a)
    if weeks:
        first = datetime.fromisoformat(weeks[0]["week"]).date()
        last = datetime.fromisoformat(weeks[-1]["week"]).date()
        have = {w["week"] for w in weeks}
        d = first
        while d <= last:
            k = d.isoformat()
            if k not in have:
                a = agg([])
                a["week"] = k
                weeks.append(a)
            d += timedelta(days=7)
        weeks.sort(key=lambda w: w["week"])

    totals = agg(sessions)

    # The 114-cell coverage map. `tested` is distinct ayat this surah has in a
    # pulled record - evidence the device reached them, not a claim of mastery.
    coverage = None
    if mushaf:
        rows = []
        for sn in range(1, 115):
            total = safe_int(mushaf["ayah_counts"].get(sn))
            tested = len(ayat_by_surah.get(sn, ()))
            rows.append({
                "surah": sn,
                "name": mushaf["names"].get(sn, ""),
                "ayahs": total,
                "tested": min(tested, total) if total else tested,
                "share": pct(min(tested, total) if total else tested, total),
            })
        coverage = {
            "surahs": 114,
            "touched": sum(1 for r in rows if r["tested"] > 0),
            "ayat_tested": sum(r["tested"] for r in rows),
            "ayat_total": sum(r["ayahs"] for r in rows),
            "rows": rows,
        }

    return {
        "acquitted": acquitted,
        "wrong_words": wrong_words,
        "coverage": coverage,
        "source_dirs": [str(p) for p in paths if p and p.exists()],
        "raw_files": len(raw_files),
        "unreadable": unreadable,
        "duplicates": len(raw_files) - len(seen),
        "sessions": sessions,
        "totals": totals,
        "builds": builds,
        "weeks": weeks,
        "ayat_seen": len(ayat),
        "surahs_seen": len(surahs),
        "surah_list": sorted(surahs),
        "advisories": [{"kind": k, "count": v} for k, v in advisories.most_common()],
    }


# --------------------------------------------------------------------------
# the documents
# --------------------------------------------------------------------------

def collect_docs() -> dict:
    items = []
    for rel in DOC_KEYS:
        p = ROOT / rel
        if not p.exists():
            continue
        text = p.read_text(encoding="utf-8", errors="replace")
        at = safe_int(git("log", "-1", "--format=%at", "--", rel).strip() or 0)
        items.append({
            "path": rel,
            "title": rel.split("/")[-1].replace(".md", ""),
            "words": len(text.split()),
            "lines": text.count("\n") + 1,
            "at": at,
            "date": day(at),
        })

    fronts = []
    status = ROOT / "docs/STATUS.md"
    if status.exists():
        text = status.read_text(encoding="utf-8", errors="replace")
        m = re.search(r"^## Open, ranked by what is actually hurting you\s*$(.*?)(?=^## |\Z)",
                      text, re.S | re.M)
        if m:
            for line in m.group(1).splitlines():
                b = re.match(r"^\*\*(.+?)\*\*\s*$", line)
                if b:
                    title = strip_md(b.group(1)).rstrip(".")
                    if re.search(r"\b(SOLVED|FIXED|CLOSED)\b", title, re.I):
                        continue
                    fronts.append({"source": "STATUS.md", "title": title})
    gaps = ROOT / "docs/CORE_GAPS.md"
    if gaps.exists():
        text = gaps.read_text(encoding="utf-8", errors="replace")
        for m in re.finditer(r"^## (\d+)\. (.+)$", text, re.M):
            title = strip_md(m.group(2)).strip()
            if title.lower().startswith(("the core job", "what the core", "what the engine")):
                continue
            fronts.append({"source": "CORE_GAPS.md", "title": title})
    # De-duplicate by title, keep first. The status list is the operative one;
    # the core study contributes the larger frame, not eight more rows.
    seen = set()
    unique = []
    for f in fronts:
        k = f["title"].lower()
        if k in seen:
            continue
        seen.add(k)
        unique.append(f)
    status_rows = [f for f in unique if f["source"] == "STATUS.md"][:5]
    gap_rows = [f for f in unique if f["source"] == "CORE_GAPS.md"][:3]
    return {"items": items, "fronts": status_rows + gap_rows}


# --------------------------------------------------------------------------
# assemble
# --------------------------------------------------------------------------

def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--records", action="append", default=None,
                    help="directory of pulled session records (repeatable)")
    ap.add_argument("--out", default=str(DASH / "data.json"))
    args = ap.parse_args()

    record_dirs = [Path(p).expanduser().resolve() for p in args.records] \
        if args.records else DEFAULT_RECORDS

    head = git("rev-parse", "HEAD").strip()
    head_short = git("rev-parse", "--short", "HEAD").strip()
    branch = git("rev-parse", "--abbrev-ref", "HEAD").strip()
    dirty = bool(git("status", "--porcelain").strip())
    head_at = safe_int(git("log", "-1", "--format=%at").strip())

    print("collecting git…", file=sys.stderr)
    gitdata = collect_git()
    tags = collect_tags()
    print("collecting the gate…", file=sys.stderr)
    checks = collect_checks()
    gate = collect_gate(checks)
    print("collecting the source tree…", file=sys.stderr)
    code = collect_codebase()
    print("collecting session records…", file=sys.stderr)
    records = collect_records(record_dirs, collect_mushaf())
    print("collecting documents…", file=sys.stderr)
    docs = collect_docs()

    latest_build = max((t for t in tags if t["build"] is not None),
                       key=lambda t: t["build"], default=None)
    data = {
        "generated_at": iso(datetime.now().timestamp()),
        "source": {
            "commit": head,
            "commit_short": head_short,
            "branch": branch,
            "dirty": dirty,
            "head_at": head_at,
            "head_date": day(head_at),
            "head_iso": iso(head_at),
            "repo": "HeshamAbuShaban/iqra",
        },
        "project": {
            "name": "Iqra",
            "tagline": "recite, and be followed",
            "description": "A second pair of eyes for the hours you practise alone.",
        },
        "git": gitdata,
        "tags": tags,
        "latest_build": latest_build,
        "checks": checks,
        "gate": gate,
        "code": code,
        "records": records,
        "docs": docs,
        "headline": {
            "commits": gitdata["commits"],
            "builds": len(tags),
            "days": gitdata["days"],
            "sessions": records["totals"]["sessions"],
            "words": records["totals"]["heard"],
            "accuracy": records["totals"]["accuracy"],
            "checks": checks["total"],
            "mutants": checks["mutants"],
            "gate_failed": gate["fail"] if gate else None,
            "kotlin": code["loc"].get("Kotlin", 0),
            "python": code["loc"].get("Python", 0),
            "ayat_seen": records["ayat_seen"],
        },
    }
    out = Path(args.out)
    out.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n",
                   encoding="utf-8")
    t = records["totals"]
    print(f"wrote {out.relative_to(ROOT) if out.is_relative_to(ROOT) else out}")
    print(f"  {data['headline']['commits']} commits · {data['headline']['builds']} builds · "
          f"{checks['total']} checks")
    print(f"  {t['sessions']} sessions · {t['heard']} words heard · "
          f"accuracy {t['accuracy']}% · coverage {t['coverage']}%")
    print(f"  gate: {gate['pass'] if gate else '—'} pass, "
          f"{gate['fail'] if gate else '—'} fail, {gate['skip'] if gate else '—'} skip")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
