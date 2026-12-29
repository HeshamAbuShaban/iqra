#!/usr/bin/env python3
"""Collect real Iqra measurements into data.json for the metrics kit.

Every number in the output is computed from a file that exists on disk:
  * git history and tracked files at HEAD,
  * a captured gate run log (engine/replay/run_checks.py),
  * JUnit XML + Gradle log from ./gradlew testDebugUnitTest,
  * pulled dev409 phone session records + the simulator replay log,
  * committed records under dashboard/records/.

Nothing is estimated and no number is hard-coded. Missing inputs are an error, not
a silent null: if a source is not on disk, pass its path explicitly or capture it
first. Fields that legitimately have no value (e.g. no previous period) are omitted
or null, and the renderer shows "—".

Run from anywhere:
  python3 metrics/iqra/collect.py
  python3 metrics/iqra/collect.py --out metrics/iqra/data.json --gate-log ...
"""
from __future__ import annotations

import argparse
import json
import math
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from collections import Counter, defaultdict
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]

# Gate domains mirror dashboard/collect.py's taxonomy, extended for checks added
# after that file was written. The collector asserts every check in the log is
# mapped exactly once, so a new check cannot silently fall out of the table.
DOMAINS = {
    "engine": [
        "dp_source_parity", "dp_equivalence", "word_rule_sweep", "word_verdicts",
        "ctc_parity", "lock_trace", "back_policy_sweep", "hesitation_policy",
        "pinned_escape", "handoff_boundary", "jump_rejudge_parity",
        "evidence_window_parity", "arrival_retention_parity",
        "window_anchor_parity", "ahead_window_parity", "standing_word",
        "page_turn_boundary", "final_vowel_parity", "madd_free_parity",
        "waw_conj_parity", "qalqalah_form_parity", "onset_only_parity", "mic_gate",
        "two_witnesses",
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
        "hide_mask_parity", "session_epoch_parity", "live_scope_inherit_parity",
        "latin_wrap_parity", "pause_scope_report", "tone_measurement",
        "one_voice_parity",
    ],
    "text": ["search_parity", "word_alignment_parity"],
    "tooling": ["dead_code", "unused_imports", "doc_check_count", "ring_buffer"],
}
DOMAIN_LABELS = {
    "engine": "Engine",
    "record": "Records",
    "reader": "Reader & UI",
    "text": "Text & search",
    "tooling": "Tooling & hygiene",
}

# Tracked text files counted as "lines". JSON data and binaries are excluded so
# a data dump cannot masquerade as source code.
TEXT_EXT = {
    ".kt", ".kts", ".py", ".xml", ".js", ".mjs", ".ts", ".jsx", ".tsx", ".sh",
    ".gradle", ".md", ".yml", ".yaml", ".toml", ".properties", ".html", ".css",
}
AREA_GROUPS = [
    ("Android app", ("android/",), "s1"),
    ("Engine", ("engine/",), "s2"),
    ("Docs", ("docs/",), "s3"),
    ("Dashboard", ("dashboard/",), "s4"),
    ("Agent tooling", (".opencode/",), "s5"),
    ("Scripts & CI", ("scripts/", ".github/"), "s6"),
    ("Root & reference", ("reference/",), "s7"),
]
STATE_COLORS = {"CORRECT": "s3", "UNKNOWN": "unknown", "SKIPPED": "skipped", "WRONG": "s8"}


def git(*args: str) -> str:
    return subprocess.run(
        ["git", *args], cwd=ROOT, check=True, capture_output=True, text=True
    ).stdout


def read_text(path: Path) -> str:
    if not path.exists():
        raise FileNotFoundError(f"required evidence file is missing: {path}")
    return path.read_text(encoding="utf-8")


def fmt_int(n: int) -> str:
    return f"{n:,}"


def pct_str(part: float, whole: float, digits: int = 1) -> str:
    if whole == 0:
        return "—"
    return f"{100.0 * part / whole:.{digits}f}%"


def local_dt(ts_ms: float | int) -> datetime:
    return datetime.fromtimestamp(ts_ms / 1000.0)


def day_iso(ts_ms: float | int) -> str:
    return local_dt(ts_ms).strftime("%Y-%m-%d")


def mtime_date(path: Path) -> str:
    return datetime.fromtimestamp(path.stat().st_mtime).strftime("%Y-%m-%d")


# --------------------------------------------------------------------------
# gate log
# --------------------------------------------------------------------------

def collect_gate(log_path: Path):
    text = read_text(log_path)
    checks = []
    for line in text.splitlines():
        m = re.match(r"^\s+(PASS|SKIP|FAIL)\s+(\S+)\s+(.*)$", line)
        if m:
            checks.append({"name": m.group(2), "status": m.group(1), "detail": m.group(3).strip()})
    foot = re.search(r"^(\d+) failed, (\d+) skipped, (\d+)s\s*$", text, re.M)
    if not foot:
        raise ValueError(f"gate log {log_path} has no 'N failed, N skipped, Ns' summary line")
    failed_foot, skipped_foot, seconds = map(int, foot.groups())
    status = Counter(c["status"] for c in checks)
    if not checks:
        raise ValueError(f"gate log {log_path} has no check result lines")
    if status.get("FAIL", 0) != failed_foot or status.get("SKIP", 0) != skipped_foot:
        raise ValueError(
            f"gate log {log_path}: parsed FAIL={status.get('FAIL', 0)} SKIP={status.get('SKIP', 0)} "
            f"disagrees with summary FAIL={failed_foot} SKIP={skipped_foot}"
        )
    names = [c["name"] for c in checks]
    if len(names) != len(set(names)):
        raise ValueError("gate log has duplicate check names")
    check_domain = {}
    for domain, names_in in DOMAINS.items():
        for name in names_in:
            if name in check_domain:
                raise ValueError(f"check {name} mapped to two domains")
            check_domain[name] = domain
    unmapped = [n for n in names if n not in check_domain]
    missing = [n for n in check_domain if n not in names]
    if unmapped or missing:
        raise ValueError(f"gate taxonomy mismatch: unmapped={unmapped} missing={missing}")

    def _skipped_all_gated():
        skipped_checks = [c for c in checks if c["status"] == "SKIP"]
        return bool(skipped_checks) and all("needs the gated model" in c["detail"] for c in skipped_checks)

    domains = []
    for domain in DOMAINS:
        rows = [c for c in checks if check_domain[c["name"]] == domain]
        dom_counts = Counter(c["status"] for c in rows)
        domains.append({
            "id": domain, "label": DOMAIN_LABELS[domain],
            "checks": len(rows), "passed": dom_counts.get("PASS", 0),
            "skipped": dom_counts.get("SKIP", 0), "failed": dom_counts.get("FAIL", 0),
        })
    domains.sort(key=lambda r: (-r["checks"], r["id"]))
    return {
        "checks": checks,
        "total": len(checks),
        "passed": status.get("PASS", 0),
        "skipped": status.get("SKIP", 0),
        "failed": status.get("FAIL", 0),
        "seconds": seconds,
        "date": mtime_date(log_path),
        "domains": domains,
        "skipped_all_gated": _skipped_all_gated(),
    }


# --------------------------------------------------------------------------
# gradle unit tests (JUnit XML + build log)
# --------------------------------------------------------------------------

def collect_junit(junit_dir: Path, gradle_log: Path, rev: str):
    if not junit_dir.is_dir():
        raise FileNotFoundError(f"JUnit XML directory is missing: {junit_dir}")
    xmls = sorted(junit_dir.glob("TEST-*.xml"))
    if not xmls:
        raise FileNotFoundError(f"no TEST-*.xml under {junit_dir}")
    classes = []
    for f in xmls:
        root = ET.parse(f).getroot()
        name = root.get("name") or f.stem
        classes.append({
            "id": re.sub(r"[^A-Za-z0-9]+", "_", name),
            "name": name.replace("com.iqra.quran.", ""),
            "tests": int(root.get("tests", 0)),
            "failures": int(root.get("failures", 0)) + int(root.get("errors", 0)),
            "skipped": int(root.get("skipped", 0)),
            "time": float(root.get("time", 0.0)),
        })
    classes.sort(key=lambda c: (-c["tests"], c["name"]))
    wall = None
    log = read_text(gradle_log)
    m = re.search(r"BUILD SUCCESSFUL in ([0-9]+[hms0-9 ]*)", log)
    if m:
        wall = m.group(1).strip()
    return {
        "classes": classes,
        "n_classes": len(classes),
        "tests": sum(c["tests"] for c in classes),
        "failures": sum(c["failures"] for c in classes),
        "skipped": sum(c["skipped"] for c in classes),
        "passed": sum(c["tests"] - c["failures"] - c["skipped"] for c in classes),
        "time": round(sum(c["time"] for c in classes), 2),
        "wall": wall,
        "date": mtime_date(gradle_log),
        "source": "android/app/build/test-results/testDebugUnitTest/TEST-*.xml",
        "window": f"HEAD {rev} · {mtime_date(gradle_log)}",
    }


# --------------------------------------------------------------------------
# dev409 phone records + simulator replay log
# --------------------------------------------------------------------------

def parse_state_block(s: str) -> dict[str, int]:
    return {k: int(v) for k, v in re.findall(r"([A-Z_]+)=(\d+)", s)}


def collect_dev409(dev_dir: Path, sim_log: Path):
    if not dev_dir.is_dir():
        raise FileNotFoundError(f"dev409 record directory is missing: {dev_dir}")
    files = sorted(dev_dir.glob("s-*.json"))
    if not files:
        raise FileNotFoundError(f"no session records s-*.json under {dev_dir}")
    phone = {}
    for f in files:
        stem = f.stem
        d = json.loads(read_text(f))
        cnt = Counter(w.get("st") for w in d.get("words") or [])
        total = sum(cnt.values())
        if total != len(d.get("words") or []):
            raise ValueError(f"{f}: unrecognised word state in record")
        phone[stem] = {
            "stem": stem, "build": str(d.get("build") or "unknown"),
            "started": int(d["startedAt"]), "surah": d.get("surahStart"),
            "states": {k: cnt.get(k, 0) for k in ("CORRECT", "UNKNOWN", "SKIPPED", "WRONG")},
        }

    sim_text = read_text(sim_log)
    marker = "=== records dev409 ==="
    if marker not in sim_text:
        raise ValueError(f"{sim_log} has no '{marker}' section")
    section = sim_text.split(marker, 1)[1]
    sim = {}
    sim_logged_phone = {}
    for line in section.splitlines():
        m = re.match(r"^(\S+)\s+phone\s+\{(.*?)\}\s+here\s+\{(.*?)\}\s*$", line.strip())
        if m:
            sim[m.group(1)] = parse_state_block(m.group(3))
            sim_logged_phone[m.group(1)] = parse_state_block(m.group(2))
    if set(sim) != set(phone):
        raise ValueError(
            f"dev409 sessions and simulator log disagree: only on disk={sorted(set(phone) - set(sim))}, "
            f"only in log={sorted(set(sim) - set(phone))}"
        )
    # Cross-check the phone column of the simulator log against the pulled records.
    for stem, p in phone.items():
        logged = sim_logged_phone[stem]
        for st in ("CORRECT", "UNKNOWN", "SKIPPED", "WRONG"):
            if logged.get(st, 0) != p["states"][st]:
                raise ValueError(f"{stem}: phone {st} {p['states'][st]} != simulator log phone column {logged.get(st, 0)}")
    # Check the trailing aggregate lines, when present.
    for label, store in (("phone", sim_logged_phone), ("here", sim)):
        m = re.search(rf"^{label}\s+\{{([^}}]*)\}}\s*$", section, re.M)
        if m:
            agg = parse_state_block(m.group(1))
            recomputed = {st: sum(v.get(st, 0) for v in store.values()) for st in ("CORRECT", "UNKNOWN", "SKIPPED", "WRONG")}
            for st in recomputed:
                if agg.get(st, 0) != recomputed[st]:
                    raise ValueError(f"sim log {label} total {st}={agg.get(st, 0)} != per-session sum {recomputed[st]}")

    def acc(states: dict[str, int]):
        judged = states["CORRECT"] + states["WRONG"]
        return (states["CORRECT"] / judged) if judged else None

    sessions = []
    for stem in sorted(phone, key=lambda s: phone[s]["started"]):
        p = phone[stem]
        s = {k: sim[stem].get(k, 0) for k in ("CORRECT", "UNKNOWN", "SKIPPED", "WRONG")}
        dt = local_dt(p["started"])
        p_acc, s_acc = acc(p["states"]), acc(s)
        if p_acc is None or s_acc is None:
            raise ValueError(f"{stem}: a session has no judged words (CORRECT+WRONG=0)")
        sessions.append({
            "id": stem,
            "label": f"Surah {p['surah']} · build {p['build']}",
            "build": p["build"],
            "date": dt.strftime("%Y-%m-%d"),
            "axis": f"{MONTHS[dt.month - 1]} {dt.day:02d} {dt:%H:%M}",
            "phone": p["states"],
            "sim": s,
            "phone_acc": round(p_acc, 6),
            "sim_acc": round(s_acc, 6),
            "phone_words": sum(p["states"].values()),
            "sim_words": sum(s.values()),
        })
    return sessions


def collect_sim_harness(sim_log: Path):
    text = read_text(sim_log)
    parts = re.split(r"^=== (.*?) ===\s*$", text, flags=re.M)
    blocks = []
    scenario_sets = []
    for i in range(1, len(parts), 2):
        name = parts[i].strip()
        if not name.startswith("check "):
            continue
        body = parts[i + 1]
        lines = body.splitlines()
        ok = len([l for l in lines if re.match(r"^\s+ok\s", l)])
        fail = len([l for l in lines if re.match(r"^\s+(?:FAIL|fail|not ok|X)\s", l)])
        scenarios = [l.strip() for l in lines if l and not l.startswith((" ", "\t"))
                     and not l.startswith(("Picked up", "all hold"))]
        scenario_sets.append(tuple(scenarios))
        blocks.append({
            "id": name.split(None, 1)[1],
            "mode": name.split(None, 1)[1],
            "scenarios": len(scenarios),
            "assertions": ok,
            "failed": fail,
            "result": "all hold" if "all hold" in lines else "did not hold",
        })
    if not blocks:
        raise ValueError(f"{sim_log} has no '=== check ... ===' blocks")
    return {
        "runs": blocks,
        "date": mtime_date(sim_log),
        "scenarios": len(scenario_sets[0]),
        "same_scenarios": len(set(scenario_sets)) == 1,
    }


# --------------------------------------------------------------------------
# committed records (#336)
# --------------------------------------------------------------------------

def week_monday(d: date) -> date:
    return d - timedelta(days=d.weekday())


def collect_records(records_dir: Path):
    if not records_dir.is_dir():
        raise FileNotFoundError(f"records directory is missing: {records_dir}")
    files = sorted(records_dir.glob("*.json"))
    if not files:
        raise FileNotFoundError(f"no *.json records under {records_dir}")
    sessions = []
    builds = Counter()
    for f in files:
        d = json.loads(read_text(f))
        cnt = Counter(w.get("st") for w in d.get("words") or [])
        if sum(cnt.values()) != len(d.get("words") or []):
            raise ValueError(f"{f}: unrecognised word state in record")
        builds[str(d.get("build"))] += 1
        sessions.append({"started": int(d["startedAt"]), "surah": d.get("surahStart"), "states": cnt})
    if len(builds) != 1:
        raise ValueError(f"records under {records_dir} mix builds: {dict(builds)}")
    by_week = defaultdict(list)
    for s in sessions:
        by_week[week_monday(local_dt(s["started"]).date())].append(s)
    weeks = []
    prev_acc = None
    for wk in sorted(by_week):
        rows = by_week[wk]
        c = sum(r["states"].get("CORRECT", 0) for r in rows)
        w = sum(r["states"].get("WRONG", 0) for r in rows)
        u = sum(r["states"].get("UNKNOWN", 0) for r in rows)
        k = sum(r["states"].get("SKIPPED", 0) for r in rows)
        words = c + w + u + k
        judged = c + w
        a = round(c / judged, 6) if judged else None
        weeks.append({
            "week": wk.isoformat(), "sessions": len(rows), "words": words,
            "correct": c, "wrong": w, "unknown": u, "skipped": k,
            "judged": judged, "acc": a, "prev_acc": prev_acc,
        })
        prev_acc = a
    states = Counter()
    for s in sessions:
        for st in ("CORRECT", "UNKNOWN", "SKIPPED", "WRONG"):
            states[st] += s["states"].get(st, 0)
    first = min(s["started"] for s in sessions)
    last = max(s["started"] for s in sessions)
    return {
        "weeks": weeks, "states": dict(states), "n": len(sessions),
        "build": next(iter(builds)), "first": day_iso(first), "last": day_iso(last),
        "words": sum(states.values()),
        "judged": states["CORRECT"] + states["WRONG"],
    }


# --------------------------------------------------------------------------
# git history + tracked codebase
# --------------------------------------------------------------------------

def collect_git(rev: str, snapshot_date: str):
    raw = git("log", rev, "--format=%H%x02%ct%x02%s").splitlines()
    commits = []
    for line in raw:
        if not line.strip():
            continue
        h, ct, subject = line.split("\x02", 2)
        commits.append({"hash": h, "at": int(ct), "subject": subject})
    if not commits:
        raise ValueError("git log is empty")
    first, last = min(commits, key=lambda c: c["at"]), max(commits, key=lambda c: c["at"])
    counts = Counter()
    for c in commits:
        counts[week_monday(local_dt(c["at"] * 1000).date())] += 1
    w = week_monday(local_dt(first["at"] * 1000).date())
    end = week_monday(local_dt(last["at"] * 1000).date())
    xs, weekly = [], []
    while w <= end:
        xs.append(w.isoformat())
        weekly.append(counts.get(w, 0))
        w += timedelta(days=7)
    cumulative, running = [], 0
    for v in weekly:
        running += v
        cumulative.append(running)
    first_d = local_dt(first["at"] * 1000).date()
    last_d = local_dt(last["at"] * 1000).date()

    tracked = [f for f in git("ls-tree", "-r", "--name-only", rev).splitlines() if f]
    area_stats = {label: {"label": label, "files": 0, "lines": 0, "tone": tone}
                  for label, _, tone in AREA_GROUPS}
    counted_files = 0
    for rel in tracked:
        if Path(rel).suffix.lower() not in TEXT_EXT:
            continue
        label = "Root & reference"
        for cand, prefixes, _ in AREA_GROUPS:
            if any(rel.startswith(pref) for pref in prefixes):
                label = cand
                break
        blob = subprocess.run(
            ["git", "show", f"{rev}:{rel}"], cwd=ROOT, check=True, capture_output=True
        ).stdout
        text = blob.decode("utf-8", errors="replace")
        lines = text.count("\n") + (1 if text and not text.endswith("\n") else 0)
        area_stats[label]["files"] += 1
        area_stats[label]["lines"] += lines
        counted_files += 1
    areas = sorted(area_stats.values(), key=lambda r: (-r["lines"], r["label"]))
    if not sum(a["lines"] for a in areas):
        raise ValueError("no tracked text lines counted")
    tone_by_label = {label: tone for label, _, tone in AREA_GROUPS}
    for a in areas:
        a["tone"] = tone_by_label[a["label"]]
        a["id"] = re.sub(r"[^a-z0-9]+", "_", a["label"].lower()).strip("_")
    return {
        "commits": len(commits), "xs": xs, "weekly": weekly, "cumulative": cumulative,
        "first": first_d.isoformat(), "last": last_d.isoformat(),
        "days": (last_d - first_d).days + 1,
        "hours": round((last["at"] - first["at"]) / 3600.0, 1),
        "areas": areas, "counted_files": counted_files,
        "total_lines": sum(a["lines"] for a in areas),
        "snapshot": snapshot_date, "rev": rev,
    }


# --------------------------------------------------------------------------
# assemble report data
# --------------------------------------------------------------------------

def build_data(args) -> dict:
    rev = git("rev-parse", "--short", "HEAD").strip()
    now = datetime.now(timezone.utc)
    generated_at = now.strftime("%Y-%m-%dT%H:%M:%SZ")
    today = now.astimezone().strftime("%Y-%m-%d")

    gate = collect_gate(Path(args.gate_log).resolve())
    junit = collect_junit(Path(args.junit_dir).resolve(), Path(args.gradle_log).resolve(), rev)
    sessions = collect_dev409(Path(args.dev409).resolve(), Path(args.sim_log).resolve())
    harness = collect_sim_harness(Path(args.sim_log).resolve())
    records = collect_records(Path(args.records).resolve())
    code = collect_git(rev, today)

    # ---- aggregates (computed, never hand-entered) ----
    phone_tot = {st: sum(s["phone"][st] for s in sessions) for st in ("CORRECT", "UNKNOWN", "SKIPPED", "WRONG")}
    sim_tot = {st: sum(s["sim"][st] for s in sessions) for st in ("CORRECT", "UNKNOWN", "SKIPPED", "WRONG")}
    phone_words, sim_words = sum(phone_tot.values()), sum(sim_tot.values())
    phone_judged = phone_tot["CORRECT"] + phone_tot["WRONG"]
    sim_judged = sim_tot["CORRECT"] + sim_tot["WRONG"]
    phone_acc = round(phone_tot["CORRECT"] / phone_judged, 6)
    sim_acc = round(sim_tot["CORRECT"] / sim_judged, 6)
    rec = records
    rec_acc = round(rec["states"]["CORRECT"] / rec["judged"], 6) if rec["judged"] else None
    total_harness_assertions = sum(r["assertions"] for r in harness["runs"])
    harness_failed = sum(r["failed"] for r in harness["runs"])
    harness_all_hold = all(r["result"] == "all hold" for r in harness["runs"])
    rec_cumulative_words, running_words = [], 0
    for w in rec["weeks"]:
        running_words += w["words"]
        rec_cumulative_words.append(running_words)

    acc_y_min = math.floor(min(min(s["phone_acc"], s["sim_acc"]) for s in sessions) * 100) / 100
    acc_axis_label = f"{acc_y_min * 100:g}%"
    phone_judged_by = [s["phone"]["CORRECT"] + s["phone"]["WRONG"] for s in sessions]
    sim_judged_by = [s["sim"]["CORRECT"] + s["sim"]["WRONG"] for s in sessions]
    gap_i = max(
        range(len(sessions)),
        key=lambda i: abs(phone_judged_by[i] - sim_judged_by[i]),
    )
    gap_s = sessions[gap_i]

    gate_src = "engine/replay/run_checks.py"
    gate_win = f"HEAD {rev} · {gate['date']}"
    junit_win = f"HEAD {rev} · {junit['date']}"
    dev_src = "dev409 session records pulled from the phone (s-*.json)"
    dev_win = f"{len(sessions)} sessions · {sessions[0]['date']} → {sessions[-1]['date']}"
    sim_src = "dev409 replay log (sim harness 'here')"
    sim_win = f"same {len(sessions)} dev409 sessions · logged {harness['date']}"
    rec_src = f"dashboard/records/*.json ({rec['n']} files)"
    rec_win = f"{rec['first']} → {rec['last']} · build {rec['build']}"

    # ---- KPIs ----
    if gate["skipped"] == 0:
        gate_skip_text = "0 skipped"
    elif gate["skipped_all_gated"]:
        gate_skip_text = f"{gate['skipped']} skipped (model unavailable)"
    else:
        gate_skip_text = f"{gate['skipped']} skipped"
    kpis = [
        {
            "id": "gate_passed",
            "label": "Gate checks passed",
            "value": gate["passed"],
            "format": "int",
            "unit": f"of {gate['total']}",
            "line": f"{gate_skip_text} · {gate['failed']} failed · {gate['seconds']}s run",
            "color": "s3",
            "source": gate_src,
            "window": gate_win,
        },
        {
            "id": "unit_tests",
            "label": "Unit tests passed",
            "value": junit["passed"],
            "format": "int",
            "unit": f"of {junit['tests']}",
            "line": (
                f"{junit['n_classes']} classes · {junit['failures']} failed · {junit['skipped']} skipped · "
                f"{junit['time']:.2f} s JUnit time"
            ),
            "color": "s1",
            "source": "JUnit XML",
            "window": junit_win,
        },
        {
            "id": "phone_accuracy",
            "label": "Phone accuracy (judged words)",
            "value": phone_acc,
            "format": "pct",
            "line": (
                f"{fmt_int(phone_tot['CORRECT'])} correct · {fmt_int(phone_tot['WRONG'])} wrong · "
                f"{fmt_int(phone_judged)} of {fmt_int(phone_words)} words judged"
            ),
            "color": "s3",
            "sparkline": {
                "xs": [s["axis"] for s in sessions],
                "values": [s["phone_acc"] for s in sessions],
            },
            "sparkFormat": "pct",
            "source": "phone session files",
            "window": dev_win,
        },
        {
            "id": "committed_words",
            "label": "Words in committed records",
            "value": rec["words"],
            "format": "int",
            "line": (
                f"{rec['n']} records · build {rec['build']} baseline · "
                + (f"{pct_str(rec['states']['CORRECT'], rec['judged'])} judged accuracy" if rec_acc is not None else "no judged words")
            ),
            "color": "s2",
            "sparkline": {
                "xs": [w["week"] for w in rec["weeks"]],
                "values": rec_cumulative_words,
            },
            "sparkFormat": "int",
            "source": rec_src,
            "window": rec_win,
        },
    ]

    # ---- section: gate & unit tests ----
    skipped_checks = [c for c in gate["checks"] if c["status"] == "SKIP"]
    if gate["skipped"] and gate["skipped_all_gated"]:
        skip_paragraph = f"{gate['skipped']} checks skipped: gated model unavailable; skipped is not passed."
    elif gate["skipped"] == 0:
        skip_paragraph = "No gate check was skipped in this run."
    else:
        skip_paragraph = f"{gate['skipped']} checks skipped; skipped is not passed."
    skipped_names = ", ".join(c["name"] for c in skipped_checks)
    skipped_block = {
        "id": "skipped_checks",
        "type": "text",
        "span": 7,
        "title": "Skipped gate checks",
        "paragraphs": [skip_paragraph],
    }
    if skipped_names:
        skipped_block["items"] = [skipped_names]
    gate_outcomes = {
        "id": "gate_outcomes",
        "type": "share",
        "span": 5,
        "title": "Gate outcomes",
        "subtitle": f"{gate['total']} checks · {gate['seconds']}s run",
        "segments": [
            {"label": "Passed", "value": gate["passed"], "color": "s3"},
            {"label": "Skipped", "value": gate["skipped"], "color": "skipped"},
            {"label": "Failed", "value": gate["failed"], "color": "s8"},
        ],
        "total": gate["total"],
        "format": "int",
        "source": gate_src,
        "window": gate_win,
    }
    gate_domains = {
        "id": "gate_domains",
        "type": "table",
        "span": 6,
        "title": "Gate checks by domain",
        "subtitle": "Every check in the run, grouped once",
        "columns": [
            {"key": "label", "label": "Domain", "type": "label"},
            {"key": "checks", "label": "Checks", "type": "value", "format": "int"},
            {"key": "passed", "label": "Passed", "type": "value", "format": "int"},
            {"key": "skipped", "label": "Skipped", "type": "value", "format": "int"},
            {"key": "failed", "label": "Failed", "type": "value", "format": "int"},
            {"key": "rate", "label": "Passed share", "type": "share", "valueKey": "passed", "totalKey": "checks"},
        ],
        "rows": gate["domains"],
        "defaultSort": {"key": "checks", "dir": "desc"},
        "note": "Passed share = passed / all checks in the domain; skipped checks stay in the denominator.",
        "source": gate_src,
        "window": gate_win,
    }
    unit_classes = {
        "id": "unit_classes",
        "type": "table",
        "span": 6,
        "title": "Unit test classes",
        "subtitle": f"{junit['n_classes']} classes · {junit['tests']} tests · {junit['time']:.2f} s JUnit time",
        "columns": [
            {"key": "name", "label": "Test class", "type": "label"},
            {"key": "tests", "label": "Tests", "type": "value", "format": "int"},
            {"key": "time", "label": "Time (s)", "type": "value", "format": "dec2"},
        ],
        "rows": junit["classes"],
        "defaultSort": {"key": "tests", "dir": "desc"},
        "note": (
            f"Gradle build took {junit['wall']}." if junit["wall"] else "Per-class JUnit durations."
        ),
        "source": junit["source"],
        "window": junit_win,
    }
    gate_section = {
        "id": "gate",
        "title": "Gate & unit tests",
        "subtitle": "Gate outcomes, skipped checks, domain breakdown and unit-test classes",
        "blocks": [gate_outcomes, skipped_block, gate_domains, unit_classes],
    }

    # ---- section: recognition (dev409) ----
    def states_share(block_id, title, subtitle, states, total, note, source, window):
        return {
            "id": block_id, "type": "share", "span": 6, "title": title, "subtitle": subtitle,
            "segments": [
                {"label": st, "value": states[st], "color": STATE_COLORS[st]}
                for st in ("CORRECT", "UNKNOWN", "SKIPPED", "WRONG")
            ],
            "total": total, "format": "int", "note": note, "source": source, "window": window,
        }

    phone_states = states_share(
        "phone_states", "Phone word states", f"{len(sessions)} phone sessions · all words",
        phone_tot, phone_words,
        f"{fmt_int(phone_judged)} judged · {pct_str(phone_tot['CORRECT'], phone_judged)} accuracy.",
        dev_src, dev_win,
    )
    sim_states = states_share(
        "sim_states", "Simulator replay word states", f"same {len(sessions)} sessions replayed locally",
        sim_tot, sim_words,
        f"{fmt_int(sim_judged)} judged · {pct_str(sim_tot['CORRECT'], sim_judged)} accuracy.",
        sim_src, sim_win,
    )
    accuracy_line = {
        "id": "accuracy_line",
        "type": "line",
        "span": 8,
        "title": "Judged-word accuracy per dev409 session",
        "subtitle": f"Phone record vs local replay in start order · axis starts at {acc_axis_label}",
        "xs": [s["axis"] for s in sessions],
        "format": "pct",
        "height": 190,
        "yMin": acc_y_min,
        "yTicks": 6,
        "series": [
            {"key": "phone", "label": "Phone record", "color": "s1", "values": [s["phone_acc"] for s in sessions]},
            {"key": "sim", "label": "Simulator replay", "color": "s2", "values": [s["sim_acc"] for s in sessions]},
        ],
        "source": "dev409 s-*.json + sim harness 'here' tallies",
        "window": f"{len(sessions)} sessions · {sessions[0]['date']} → {sessions[-1]['date']}",
    }
    session_rows = []
    for s in sessions:
        session_rows.append({
            "id": s["id"], "session": s["label"], "date": s["date"],
            "phone_c": s["phone"]["CORRECT"], "phone_w": s["phone"]["WRONG"],
            "phone_acc": s["phone_acc"],
            "sim_c": s["sim"]["CORRECT"], "sim_w": s["sim"]["WRONG"],
            "sim_acc": s["sim_acc"],
        })
    session_table = {
        "id": "session_table",
        "type": "table",
        "span": 12,
        "title": "dev409 sessions: phone vs simulator replay",
        "subtitle": "Δ = phone − simulator (pp); narrow screens hide Date and raw counts",
        "columns": [
            {"key": "session", "label": "Session", "type": "label"},
            {"key": "phone_acc", "label": "Phone acc", "type": "value", "format": "pct"},
            {"key": "sim_acc", "label": "Sim acc", "type": "value", "format": "pct"},
            {"key": "acc_delta", "label": "Δ acc (pp)", "type": "delta", "valueKey": "phone_acc", "prevKey": "sim_acc", "mode": "pp", "digits": 1},
            {"key": "phone_c", "label": "Phone correct", "type": "value", "format": "int", "opt": True},
            {"key": "phone_w", "label": "Phone wrong", "type": "value", "format": "int", "opt": True},
            {"key": "sim_c", "label": "Simulator correct", "type": "value", "format": "int", "opt": True},
            {"key": "sim_w", "label": "Simulator wrong", "type": "value", "format": "int", "opt": True},
            {"key": "date", "label": "Date", "type": "text", "opt": True},
        ],
        "rows": session_rows,
        "defaultSort": {"key": "date", "dir": "asc"},
        "note": (
            f"Δ compares two instruments over different judged sets ({fmt_int(phone_judged)} phone vs "
            f"{fmt_int(sim_judged)} simulator words in total); largest judged-count gap "
            f"{gap_s['date']}: {fmt_int(phone_judged_by[gap_i])} phone vs "
            f"{fmt_int(sim_judged_by[gap_i])} simulator words."
        ),
        "source": "dev409 s-*.json (phone) + sim harness 'here' (simulator)",
        "window": f"{len(sessions)} sessions · {sessions[0]['date']} → {sessions[-1]['date']}",
    }
    modes_label = " / ".join(r["mode"] for r in harness["runs"])
    same_scen_note = (
        f"each mode runs the same {harness['scenarios']} scenarios" if harness["same_scenarios"]
        else "modes run different scenario sets"
    )
    sim_harness = {
        "id": "sim_harness",
        "type": "table",
        "span": 4,
        "title": "Simulator harness checks",
        "subtitle": f"Logged {harness['date']} · host-only, not the session replay",
        "columns": [
            {"key": "mode", "label": "Mode", "type": "label"},
            {"key": "scenarios", "label": "Scenarios", "type": "value", "format": "int"},
            {"key": "assertions", "label": "Assertions", "type": "value", "format": "int"},
            {"key": "failed", "label": "Failed", "type": "value", "format": "int"},
        ],
        "rows": harness["runs"],
        "note": (
            f"{total_harness_assertions} assertion results across {len(harness['runs'])} modes "
            f"({same_scen_note}); {harness_failed} failed" + ("; all hold." if harness_all_hold else ".")
        ),
        "source": f"sim harness log ({modes_label})",
        "window": f"logged {harness['date']} · {len(harness['runs'])} modes",
    }
    recognition_section = {
        "id": "recognition",
        "title": "Recognition — phone vs simulator (dev409)",
        "subtitle": f"{len(sessions)} phone sessions, {sessions[0]['date']} → {sessions[-1]['date']}. Judged accuracy = CORRECT / (CORRECT + WRONG); instruments stay separate.",
        "blocks": [phone_states, sim_states, accuracy_line, sim_harness, session_table],
    }

    # ---- section: committed records (#336) ----
    rec_states = {
        "id": "rec_states", "type": "share", "span": 4,
        "title": "Committed record word states",
        "subtitle": f"older build {rec['build']} baseline · {rec['n']} records",
        "segments": [
            {"label": st, "value": rec["states"][st], "color": STATE_COLORS[st]}
            for st in ("CORRECT", "UNKNOWN", "SKIPPED", "WRONG")
        ],
        "total": rec["words"], "format": "int",
        "note": f"{fmt_int(rec['words'])} words · {pct_str(rec['states']['CORRECT'], rec['judged'])} judged accuracy.",
        "source": rec_src, "window": rec_win,
    }
    rec_weekly_rows = []
    for w in rec["weeks"]:
        rec_weekly_rows.append({
            "id": f"week_{w['week']}", "week": w["week"], "sessions": w["sessions"],
            "words": w["words"], "correct": w["correct"], "wrong": w["wrong"],
            "unknown": w["unknown"], "skipped": w["skipped"],
            "judged_acc": w["acc"], "prev_acc": w["prev_acc"],
        })
    rec_weekly = {
        "id": "rec_weekly",
        "type": "table",
        "span": 8,
        "title": "Committed records by week",
        "subtitle": "Bucketed by startedAt; weeks start Monday (local time)",
        "columns": [
            {"key": "week", "label": "Week of", "type": "label"},
            {"key": "judged_acc", "label": "Judged acc", "type": "value", "format": "pct"},
            {"key": "acc_delta", "label": "Δ vs prev (pp)", "type": "delta", "valueKey": "judged_acc", "prevKey": "prev_acc", "mode": "pp", "digits": 1},
            {"key": "sessions", "label": "Records", "type": "value", "format": "int"},
            {"key": "words", "label": "Words", "type": "value", "format": "int"},
            {"key": "correct", "label": "Correct", "type": "value", "format": "int", "opt": True},
            {"key": "unknown", "label": "Unknown", "type": "value", "format": "int", "opt": True},
            {"key": "skipped", "label": "Skipped", "type": "value", "format": "int", "opt": True},
            {"key": "wrong", "label": "Wrong", "type": "value", "format": "int", "opt": True},
        ],
        "rows": rec_weekly_rows,
        "defaultSort": {"key": "week", "dir": "asc"},
        "note": "Δ = change from previous week in percentage points; the first week has no prior value. Records and Words stay visible on narrow screens; state counts hide.",
        "source": rec_src, "window": rec_win,
    }
    records_section = {
        "id": "records",
        "title": f"Committed records (build {rec['build']})",
        "subtitle": "Historical baseline by word state and week",
        "blocks": [rec_states, rec_weekly],
    }

    # ---- section: codebase & activity ----
    code_rows = []
    for a in code["areas"]:
        code_rows.append({
            "id": a["id"], "area": a["label"], "files": a["files"], "lines": a["lines"],
            "tone": a["tone"],
        })
    code_table = {
        "id": "code_table", "type": "table", "span": 12,
        "title": "Tracked text lines by area",
        "subtitle": f"{fmt_int(code['total_lines'])} lines in {code['counted_files']} tracked text files at HEAD; untracked work excluded",
        "columns": [
            {"key": "area", "label": "Area", "type": "label", "colorKey": "tone"},
            {"key": "files", "label": "Files", "type": "value", "format": "int"},
            {"key": "lines", "label": "Lines", "type": "value", "format": "int"},
            {"key": "share", "label": "Share", "type": "share", "valueKey": "lines"},
            {"key": "bar", "label": "", "type": "bar", "valueKey": "lines", "colorKey": "tone"},
        ],
        "rows": code_rows, "total": code["total_lines"],
        "defaultSort": {"key": "lines", "dir": "desc"},
        "note": "Lines include comments and blank lines; JSON data and binaries excluded. Types: " + " ".join(sorted(TEXT_EXT)) + ".",
        "source": f"git ls-tree at HEAD {rev}", "window": f"snapshot {code['snapshot']}",
    }
    peak = max(code["weekly"])
    peak_i = code["weekly"].index(peak)
    zero_runs, current_run = [], []
    for i, v in enumerate(code["weekly"]):
        if v == 0:
            current_run.append(i)
        elif current_run:
            zero_runs.append(current_run)
            current_run = []
    if current_run:
        zero_runs.append(current_run)
    zero_note = ""
    if zero_runs:
        longest = max(zero_runs, key=len)
        zs, ze = longest[0], longest[-1]
        cum_before = code["cumulative"][zs - 1] if zs > 0 else 0
        zero_note = (
            f" Longest zero stretch: {len(longest)} weeks "
            f"({code['xs'][zs]} → {code['xs'][ze]}; cumulative stays {fmt_int(cum_before)})."
        )
    commits_line = {
        "id": "commits_line", "type": "line", "span": 12,
        "title": "Commits per week",
        "subtitle": f"{code['commits']} commits from {code['first']} to {code['last']} ({code['days']} days)",
        "xs": code["xs"], "format": "int", "height": 190,
        "modes": [
            {"id": "weekly", "label": "Weekly", "series": [{"key": "commits", "label": "Commits", "color": "s1", "values": code["weekly"]}]},
            {"id": "cumulative", "label": "Cumulative", "series": [{"key": "commits", "label": "Commits", "color": "s1", "values": code["cumulative"]}]},
        ],
        "note": f"Peak: {peak} commits (week of {code['xs'][peak_i]})." + zero_note + " Zero weeks are measured 0, not missing.",
        "source": f"git log at HEAD {rev}", "window": f"{code['first']} → {code['last']} · {len(code['xs'])} weeks",
    }
    codebase_section = {
        "id": "codebase",
        "title": "Codebase & activity",
        "subtitle": "Tracked text by area and commit cadence",
        "blocks": [code_table, commits_line],
    }

    # ---- section: provenance & method ----
    if gate["skipped"] == 0:
        skip_rule = "No gate check was skipped in this run."
    elif gate["skipped_all_gated"]:
        skip_rule = f"All {gate['skipped']} skipped gate checks need the gated model and are not passes."
    else:
        skip_rule = f"{gate['skipped']} gate checks were skipped (not passes); see the skipped-check list for reasons."
    has_384_phone = any(s["build"] == "#384" for s in sessions)
    exclusion_rule = (
        "Excluded: /tmp/opencode/emulator-pull (build #384 emulator aggregate with an incompatible folded schema)."
        + (" The build #384 dev409 phone session above is a separate record and is included." if has_384_phone else "")
    )
    method_scope = {
        "id": "method_scope", "type": "text", "span": 6, "title": "What was measured",
        "items": [
            f"Gate: {gate_src} at {rev}, run {gate['date']}; outcomes and skipped-check reasons are in Gate & unit tests.",
            f"Unit tests: android/gradlew testDebugUnitTest at {rev}; JUnit XML dated {junit['date']}; Gradle build {junit['wall'] or 'time not parsed'}.",
            f"Recognition: {len(sessions)} dev409 phone records ({sessions[0]['date']} → {sessions[-1]['date']}) replayed locally; phone tallies were cross-checked against the replay log's phone column.",
            f"Simulator harness: {len(harness['runs'])} modes ({', '.join(r['mode'] for r in harness['runs'])}) logged {harness['date']}; host-only checks, separate from the session replay.",
            f"Committed records: {rec['n']} files under dashboard/records, all build {rec['build']} ({rec['first']} → {rec['last']}); a historical baseline, not current-build accuracy.",
            f"Codebase: git log and git ls-tree at HEAD {rev}; committed tree only, untracked and working-tree edits excluded.",
        ],
    }
    method_rules = {
        "id": "method_rules", "type": "text", "span": 6, "title": "How to read & limits",
        "items": [
            "Judged-word accuracy = CORRECT / (CORRECT + WRONG); UNKNOWN and SKIPPED stay outside the denominator and inside all-word shares.",
            "The phone and the simulator replay are separate instruments, shown side by side and never averaged.",
            skip_rule,
            "A missing value renders as —, never 0; a zero-commit week is a measured 0.",
            "No previous comparable gate or unit-test run exists in this snapshot, so those KPIs carry no delta badge.",
            exclusion_rule,
        ],
    }
    method_section = {
        "id": "method", "title": "Provenance & method",
        "subtitle": "Sources, definitions and what this report leaves out",
        "blocks": [method_scope, method_rules],
    }

    data = {
        "schema": 1,
        "title": "Iqra — recitation engine metrics",
        "subtitle": "Gate checks, unit tests, device versus simulator tallies, committed session records and repository activity. Every number is computed from a local file; nothing is estimated.",
        "meta": {
            "generatedAt": generated_at,
            "sourceRevision": rev,
            "window": f"gate & tests {gate['date']} · dev409 {sessions[0]['date']} → {sessions[-1]['date']} · committed records {rec['first']} → {rec['last']}",
            "footer": "Snapshot only: measurement logs under /tmp/opencode are local evidence and are not committed. Re-run metrics/iqra/collect.py with the logs present, then node metrics/kit/build.mjs metrics/iqra/data.json, to refresh.",
        },
        "kpis": kpis,
        "sections": [gate_section, recognition_section, records_section, codebase_section, method_section],
    }
    facts = {
        "rev": rev, "gate": gate, "junit": junit, "sessions": sessions, "harness": harness,
        "records_summary": {k: rec[k] for k in ("n", "build", "words", "judged", "states", "first", "last")},
        "phone_tot": phone_tot, "sim_tot": sim_tot, "phone_words": phone_words, "sim_words": sim_words,
        "phone_acc": phone_acc, "sim_acc": sim_acc, "code": {k: code[k] for k in ("commits", "counted_files", "total_lines", "first", "last", "days")},
    }
    return data, facts


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--gate-log", default="/tmp/opencode/metrics-gate.log")
    ap.add_argument("--junit-dir", default="/tmp/opencode/metrics-junit")
    ap.add_argument("--gradle-log", default="/tmp/opencode/metrics-gradle-test.log")
    ap.add_argument("--dev409", default="/tmp/opencode/dev409")
    ap.add_argument("--sim-log", default="/tmp/opencode/sim-final-all.log")
    ap.add_argument("--records", default=str(ROOT / "dashboard/records"))
    ap.add_argument("--out", default=str(HERE / "data.json"))
    ap.add_argument("--facts", action="store_true", help="print a summary of the computed facts to stderr")
    args = ap.parse_args()

    data, facts = build_data(args)
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"wrote {out} ({out.stat().st_size} bytes; {len(data['kpis'])} KPIs, {len(data['sections'])} sections)")
    if args.facts:
        f = facts
        print("facts:", json.dumps({
            "rev": f["rev"],
            "gate": {k: f["gate"][k] for k in ("total", "passed", "skipped", "failed", "seconds", "date")},
            "junit": {k: f["junit"][k] for k in ("n_classes", "tests", "passed", "failures", "skipped", "time", "wall")},
            "phone_tot": f["phone_tot"], "sim_tot": f["sim_tot"], "phone_words": f["phone_words"], "sim_words": f["sim_words"],
            "phone_acc": f["phone_acc"], "sim_acc": f["sim_acc"],
            "records": f["records_summary"], "code": f["code"],
        }, indent=2), file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
