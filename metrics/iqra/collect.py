#!/usr/bin/env python3
"""Collect real Iqra measurements into data.json for the metrics kit.

Every number in the output is computed from a file that exists on disk:
  * git history and tracked files at HEAD,
  * a captured gate run log (engine/replay/run_checks.py),
  * JUnit XML + Gradle log from ./gradlew testDebugUnitTest,
  * all pulled phone session records + the simulator replay log,
  * the host-only simulator harness log,
  * committed records under dashboard/records/ (cross-checked against the phone pull),
  * anchored statements in the project docs and CI workflow for the readiness checklist.

Nothing is estimated and no number is hard-coded. Missing inputs are an error, not
a silent null: if a source is not on disk, pass its path explicitly or capture it
first. Fields that legitimately have no value (e.g. no previous period, or a
session with no judged words) are null, and the renderer shows "—".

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
STATES = ("CORRECT", "UNKNOWN", "SKIPPED", "WRONG")
STATE_COLORS = {"CORRECT": "s3", "UNKNOWN": "unknown", "SKIPPED": "skipped", "WRONG": "s8"}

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
DOC_FILES = {
    "core_gaps": ROOT / "docs/CORE_GAPS.md",
    "device_tests": ROOT / "docs/DEVICE_TESTS.md",
    "core_logic": ROOT / "docs/CORE_LOGIC.md",
    "tajweed": ROOT / "docs/TAJWEED_AND_MEMORISATION.md",
    "ci": ROOT / ".github/workflows/build.yml",
}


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


def nice_pct_floor(value: float) -> float:
    return max(0.0, math.floor(value * 20.0) / 20.0)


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
# all pulled phone records + simulator replay log
# --------------------------------------------------------------------------

def parse_state_block(s: str) -> dict[str, int]:
    return {k: int(v) for k, v in re.findall(r"([A-Z_]+)=(\d+)", s)}


def collect_sessions(session_dir: Path, sim_log: Path):
    if not session_dir.is_dir():
        raise FileNotFoundError(f"session record directory is missing: {session_dir}")
    files = sorted(session_dir.glob("s-*.json"))
    if not files:
        raise FileNotFoundError(f"no session records s-*.json under {session_dir}")
    phone = {}
    for f in files:
        stem = f.stem
        d = json.loads(read_text(f))
        words = d.get("words") or []
        cnt = Counter(w.get("st") for w in words)
        bad = sorted(k for k in cnt if k not in STATES)
        if bad:
            raise ValueError(f"{f}: unrecognised word state(s): {bad}")
        if sum(cnt.values()) != len(words):
            raise ValueError(f"{f}: word state counts do not sum to word rows")
        states = {k: cnt.get(k, 0) for k in STATES}
        counters = d.get("counters") or {}
        advisories = d.get("advisories") or []
        emissions = d.get("emissions") or []
        wrong_rows = [w for w in words if w.get("st") == "WRONG"]
        phone[stem] = {
            "stem": stem,
            "build": str(d.get("build") or "unknown"),
            "started": int(d["startedAt"]),
            "surah": d.get("surahStart"),
            "states": states,
            "words": len(words),
            "empty_emission": len(emissions) == 0,
            "emissions_len": len(emissions),
            "model": d.get("model"),
            "advisories": len(advisories),
            "frame_errors": int(counters.get("frameErrors", 0) or 0),
            "moves": int(counters.get("moves", 0) or 0),
            "reversals": int(counters.get("reversals", 0) or 0),
            "gate_closed": int(counters.get("gateClosed", 0) or 0),
            "wrong_rows": len(wrong_rows),
            "wrong_with_kind": sum(1 for w in wrong_rows if "wsub" in w and "wmiss" in w),
            "wrong_with_hd": sum(1 for w in wrong_rows if "hd" in w),
        }

    phone_tot_all = {st: sum(p["states"][st] for p in phone.values()) for st in STATES}
    empty_ids = sorted(stem for stem, p in phone.items() if p["empty_emission"])
    for stem in empty_ids:
        if phone[stem]["words"] != 0:
            raise ValueError(f"{stem}: empty emission log but has word rows")

    # The simulator replay log is plain text: per-session lines plus aggregate lines.
    sim_lines = {}
    agg = {}
    for raw in read_text(sim_log).splitlines():
        line = raw.strip()
        if not line:
            continue
        m = re.match(r"^(s-\S+)\s+phone\s+\{(.*?)\}\s+here\s+\{(.*?)\}\s*$", line)
        if m:
            stem = m.group(1)
            if stem in sim_lines:
                raise ValueError(f"sim log has duplicate session line for {stem}")
            sim_lines[stem] = (parse_state_block(m.group(2)), parse_state_block(m.group(3)))
            continue
        m = re.match(r"^(phone|here)\s+\{(.*?)\}\s*$", line)
        if m:
            label = m.group(1)
            if label in agg:
                raise ValueError(f"sim log has duplicate {label} aggregate line")
            agg[label] = parse_state_block(m.group(2))

    extra = sorted(set(sim_lines) - set(phone))
    if extra:
        raise ValueError(f"sim log has sessions not on disk: {extra}")
    missing = sorted(set(phone) - set(sim_lines))
    non_empty_missing = [s for s in missing if s not in empty_ids]
    if non_empty_missing:
        raise ValueError(f"non-empty phone sessions missing from simulator log: {non_empty_missing}")
    if set(sim_lines) != set(phone) - set(empty_ids):
        raise ValueError(
            f"sim log session coverage mismatch: sim={len(sim_lines)} phone={len(phone)} "
            f"empty={len(empty_ids)} missing={missing}"
        )

    for stem, (sim_phone, _here) in sim_lines.items():
        p = phone[stem]
        for st in STATES:
            if sim_phone.get(st, 0) != p["states"][st]:
                raise ValueError(
                    f"{stem}: phone {st} {p['states'][st]} != simulator log phone column {sim_phone.get(st, 0)}"
                )
    if set(agg) != {"phone", "here"}:
        raise ValueError(f"sim log must carry both phone and here aggregate lines; found {sorted(agg)}")
    sim_phone_agg = {st: sum(v[0].get(st, 0) for v in sim_lines.values()) for st in STATES}
    sim_here_agg = {st: sum(v[1].get(st, 0) for v in sim_lines.values()) for st in STATES}
    for st in STATES:
        if agg["phone"].get(st, 0) != sim_phone_agg[st]:
            raise ValueError(f"sim log phone aggregate {st}={agg['phone'].get(st, 0)} != sum {sim_phone_agg[st]}")
        if agg["here"].get(st, 0) != sim_here_agg[st]:
            raise ValueError(f"sim log here aggregate {st}={agg['here'].get(st, 0)} != sum {sim_here_agg[st]}")
        if sim_phone_agg[st] != phone_tot_all[st]:
            raise ValueError(f"phone total {st}={phone_tot_all[st]} != simulator log phone sum {sim_phone_agg[st]}")

    sessions = []
    for stem in sorted(phone, key=lambda s: phone[s]["started"]):
        p = phone[stem]
        sim_states = None
        if stem in sim_lines:
            sim_states = {k: sim_lines[stem][1].get(k, 0) for k in STATES}
        p_judged = p["states"]["CORRECT"] + p["states"]["WRONG"]
        s_judged = (sim_states["CORRECT"] + sim_states["WRONG"]) if sim_states else 0
        p_acc = round(p["states"]["CORRECT"] / p_judged, 6) if p_judged else None
        s_acc = round(sim_states["CORRECT"] / s_judged, 6) if sim_states and s_judged else None
        dt = local_dt(p["started"])
        sessions.append({
            "id": stem,
            "label": f"Surah {p['surah'] if p['surah'] is not None else '?'} · {p['build']}",
            "build": p["build"],
            "started": p["started"],
            "surah": p["surah"],
            "date": dt.strftime("%Y-%m-%d"),
            "axis": f"{MONTHS[dt.month - 1]} {dt.day:02d} {dt:%H:%M:%S}",
            "phone": p["states"],
            "sim": sim_states,
            "phone_acc": p_acc,
            "sim_acc": s_acc,
            "phone_words": p["words"],
            "sim_words": sum(sim_states.values()) if sim_states else 0,
            "empty_emission": p["empty_emission"],
            "model": p["model"],
            "advisories": p["advisories"],
            "frame_errors": p["frame_errors"],
            "moves": p["moves"],
            "reversals": p["reversals"],
            "gate_closed": p["gate_closed"],
            "wrong_rows": p["wrong_rows"],
            "wrong_with_kind": p["wrong_with_kind"],
            "wrong_with_hd": p["wrong_with_hd"],
        })

    phone_tot = {st: sum(s["phone"][st] for s in sessions) for st in STATES}
    sim_tot = {st: sum((s["sim"] or {}).get(st, 0) for s in sessions) for st in STATES}
    if phone_tot != phone_tot_all:
        raise ValueError("phone session totals disagree with per-record sums")
    if sim_tot != sim_here_agg:
        raise ValueError("simulator here totals disagree with aggregate line")
    models = Counter(s["model"] for s in sessions if s["model"])
    zero_judged_ids = sorted(
        s["id"] for s in sessions if s["phone"]["CORRECT"] + s["phone"]["WRONG"] == 0
    )
    return {
        "sessions": sessions,
        "phone_tot": phone_tot,
        "sim_tot": sim_tot,
        "phone_words": sum(phone_tot.values()),
        "sim_words": sum(sim_tot.values()),
        "phone_judged": phone_tot["CORRECT"] + phone_tot["WRONG"],
        "sim_judged": sim_tot["CORRECT"] + sim_tot["WRONG"],
        "empty_ids": empty_ids,
        "sim_omitted_ids": sorted(missing),
        "zero_judged_ids": zero_judged_ids,
        "advisories_total": sum(s["advisories"] for s in sessions),
        "advisories_sessions": sum(1 for s in sessions if s["advisories"] > 0),
        "frame_errors_total": sum(s["frame_errors"] for s in sessions),
        "wrong_rows": sum(s["wrong_rows"] for s in sessions),
        "wrong_with_kind": sum(s["wrong_with_kind"] for s in sessions),
        "wrong_with_hd": sum(s["wrong_with_hd"] for s in sessions),
        "models": dict(models),
        "model_present": sum(models.values()),
        "model_missing": len(sessions) - sum(models.values()),
        "sim_replayed": len(sim_lines),
    }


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
        ok = len([line for line in lines if re.match(r"^\s+ok\s", line)])
        fail = len([line for line in lines if re.match(r"^\s+(?:FAIL|fail|not ok|X)\s", line)])
        scenarios = [line.strip() for line in lines if line and not line.startswith((" ", "\t"))
                     and not line.startswith(("Picked up", "all hold"))]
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
# committed records -> historical cross-check
# --------------------------------------------------------------------------

def crosscheck_committed(records_dir: Path, session_dir: Path):
    if not records_dir.is_dir():
        raise FileNotFoundError(f"records directory is missing: {records_dir}")
    files = sorted(records_dir.glob("*.json"))
    if not files:
        raise FileNotFoundError(f"no *.json records under {records_dir}")
    states = Counter()
    builds = Counter()
    same = 0
    first = None
    last = None
    for f in files:
        d = json.loads(read_text(f))
        pull = session_dir / f"{f.stem}.json"
        if not pull.exists():
            raise ValueError(f"{f.name}: no matching pulled phone session {pull}")
        pd = json.loads(read_text(pull))
        if d != pd:
            raise ValueError(f"{f.name}: committed record differs from pulled phone copy")
        same += 1
        builds[str(d.get("build"))] += 1
        for w in d.get("words") or []:
            states[w.get("st")] += 1
        started = int(d["startedAt"])
        first = started if first is None else min(first, started)
        last = started if last is None else max(last, started)
    return {
        "n": len(files),
        "same": same,
        "builds": sorted(builds),
        "states": {st: states.get(st, 0) for st in STATES},
        "words": sum(states.values()),
        "first": day_iso(first),
        "last": day_iso(last),
    }


# --------------------------------------------------------------------------
# week / build aggregation
# --------------------------------------------------------------------------

def week_monday(d: date) -> date:
    return d - timedelta(days=d.weekday())


def aggregate_weeks(sessions: list[dict]):
    by_week = defaultdict(list)
    for s in sessions:
        by_week[week_monday(local_dt(s["started"]).date())].append(s)
    weeks = []
    prev_acc = None
    for wk in sorted(by_week):
        rows = by_week[wk]
        counts = Counter()
        for s in rows:
            for st in STATES:
                counts[st] += s["phone"][st]
        c, w = counts["CORRECT"], counts["WRONG"]
        judged = c + w
        words = sum(counts.values())
        acc = round(c / judged, 6) if judged else None
        share = round(c / words, 6) if words else None
        weeks.append({
            "week": wk.isoformat(),
            "sessions": len(rows),
            "words": words,
            "correct": c,
            "wrong": w,
            "unknown": counts["UNKNOWN"],
            "skipped": counts["SKIPPED"],
            "judged": judged,
            "acc": acc,
            "correct_share": share,
            "prev_acc": prev_acc,
        })
        prev_acc = acc
    return weeks


def aggregate_builds(sessions: list[dict]):
    by_build = defaultdict(list)
    for s in sessions:
        by_build[s["build"]].append(s)
    out = []
    for build in sorted(by_build, key=lambda b: min(s["started"] for s in by_build[b])):
        rows = by_build[build]
        counts = Counter()
        for s in rows:
            for st in STATES:
                counts[st] += s["phone"][st]
        c, w = counts["CORRECT"], counts["WRONG"]
        judged = c + w
        words = sum(counts.values())
        out.append({
            "build": build,
            "first": rows[0]["date"],
            "last": rows[-1]["date"],
            "sessions": len(rows),
            "words": words,
            "correct": c,
            "wrong": w,
            "unknown": counts["UNKNOWN"],
            "skipped": counts["SKIPPED"],
            "judged": judged,
            "acc": round(c / judged, 6) if judged else None,
            "correct_share": round(c / words, 6) if words else None,
        })
    return out


# --------------------------------------------------------------------------
# docs anchors
# --------------------------------------------------------------------------

def norm_doc(text: str) -> str:
    text = text.replace("\u2019", "'").replace("\u2018", "'")
    text = re.sub(r"[*`]", "", text)
    return re.sub(r"\s+", " ", text).strip()


def load_docs() -> dict[str, str]:
    return {key: norm_doc(read_text(path)) for key, path in DOC_FILES.items()}


def anchor(docs: dict[str, str], key: str, phrase: str) -> str:
    if phrase not in docs[key]:
        rel = DOC_FILES[key].relative_to(ROOT)
        raise ValueError(f"readiness anchor not found in {rel}: {phrase!r}")
    return phrase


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

def build_data(args):
    rev = git("rev-parse", "--short", "HEAD").strip()
    now = datetime.now(timezone.utc)
    generated_at = now.strftime("%Y-%m-%dT%H:%M:%SZ")
    today = now.astimezone().strftime("%Y-%m-%d")

    gate = collect_gate(Path(args.gate_log).resolve())
    junit = collect_junit(Path(args.junit_dir).resolve(), Path(args.gradle_log).resolve(), rev)
    sess = collect_sessions(Path(args.sessions).resolve(), Path(args.sim_log).resolve())
    harness = collect_sim_harness(Path(args.sim_harness_log).resolve())
    rec = crosscheck_committed(Path(args.records).resolve(), Path(args.sessions).resolve())
    code = collect_git(rev, today)
    docs = load_docs()

    sessions = sess["sessions"]
    phone_tot = sess["phone_tot"]
    sim_tot = sess["sim_tot"]
    phone_words, sim_words = sess["phone_words"], sess["sim_words"]
    phone_judged, sim_judged = sess["phone_judged"], sess["sim_judged"]
    phone_acc = round(phone_tot["CORRECT"] / phone_judged, 6) if phone_judged else None
    sim_acc = round(sim_tot["CORRECT"] / sim_judged, 6) if sim_judged else None
    phone_share = round(phone_tot["CORRECT"] / phone_words, 6) if phone_words else None
    sim_share = round(sim_tot["CORRECT"] / sim_words, 6) if sim_words else None
    if phone_acc is None or sim_acc is None:
        raise ValueError("phone or simulator totals have no judged words")
    n_sessions = len(sessions)
    n_builds = len({s["build"] for s in sessions})
    phone_src = "phone session records pulled from device (s-*.json)"
    phone_window = f"{sessions[0]['date']} → {sessions[-1]['date']} · {n_sessions} sessions · {n_builds} builds"
    sim_src = "simulator replay log 'here' tallies"
    sim_window = f"{sess['sim_replayed']} of {n_sessions} sessions replayed · logged {harness['date']}"

    weeks = aggregate_weeks(sessions)
    builds = aggregate_builds(sessions)
    if not weeks or not builds:
        raise ValueError("no weekly/build buckets computed")
    first_week, last_week = weeks[0], weeks[-1]
    first_build, latest_build = builds[0], builds[-1]
    latest_rows = [s for s in sessions if s["build"] == latest_build["build"]]
    latest_tot = {st: sum(s["phone"][st] for s in latest_rows) for st in STATES}
    latest_judged = latest_tot["CORRECT"] + latest_tot["WRONG"]
    latest_words = sum(latest_tot.values())
    latest_acc = round(latest_tot["CORRECT"] / latest_judged, 6) if latest_judged else None
    latest_share = round(latest_tot["CORRECT"] / latest_words, 6) if latest_words else None
    latest_models = Counter(s["model"] for s in latest_rows if s["model"])
    latest_model_text = ", ".join(f"{k} ({v} sessions)" for k, v in sorted(latest_models.items())) or "not named"
    prev_build = builds[-2] if len(builds) > 1 else None
    model_builds = [
        b["build"] for b in builds
        if any(s["build"] == b["build"] and s["model"] for s in sessions)
    ]

    # ---- gate/junit/harness aggregates ----
    total_harness_assertions = sum(r["assertions"] for r in harness["runs"])
    harness_failed = sum(r["failed"] for r in harness["runs"])
    harness_all_hold = all(r["result"] == "all hold" for r in harness["runs"])
    harness_modes = " / ".join(r["mode"] for r in harness["runs"])
    same_scen_note = (
        f"each mode runs the same {harness['scenarios']} scenarios" if harness["same_scenarios"]
        else "modes run different scenario sets"
    )
    gate_src = "engine/replay/run_checks.py"
    gate_window = f"HEAD {rev} · {gate['date']}"
    junit_window = f"HEAD {rev} · {junit['date']}"
    test_wall = junit["wall"] or "time not parsed"
    if gate["skipped"] == 0:
        gate_skip_text = "0 skipped"
    elif gate["skipped_all_gated"]:
        gate_skip_text = f"{gate['skipped']} skipped (model unavailable)"
    else:
        gate_skip_text = f"{gate['skipped']} skipped"

    # ---- anchored doc phrases for the readiness checklist ----
    G, D, CL, TJ, CI = "core_gaps", "device_tests", "core_logic", "tajweed", "ci"
    a_kind_clean = anchor(docs, G, "the kind split clean on every wrong row")
    a_evidence_chain = anchor(docs, G, "The evidence chain is closed")
    a_no_phone_406 = anchor(
        docs, D,
        "No such phone run or #406 reproduction has been obtained; this section is a test plan, not a measured result.",
    )
    a_orig_phone_test = anchor(docs, D, "The original phone test is still outstanding")
    a_sim_only = anchor(docs, CL, "Simulated only; not confirmed on a device.")
    a_fixed_code = anchor(docs, CL, "Fixed in code. Not yet confirmed on a device.")
    a_unexplained = anchor(docs, CL, "71% of the DEVICE class (108 of 152).")
    a_absent = anchor(docs, G, "Absent — zero occurrences in code.")
    a_peek = anchor(docs, G, "Peek accounting in memorisation mode")
    a_no_tempo = anchor(docs, G, "no tempo-aware handling anywhere")
    a_no_listenback = anchor(docs, G, "there is no whole-session listen-back seat")
    a_cannot_say = anchor(
        docs, G,
        "What it still cannot say: what is due, what was never recited, what was peeked; and the muraja'ah session shape does not exist.",
    )
    a_built_sessions = anchor(docs, G, "built across sessions (24 December)")
    a_tilawah = anchor(docs, G, "a tilawah model, not a muraja'ah model.")
    a_waqf = anchor(docs, G, "9,950 marks; 3,638 wasl junctions")
    a_stop = anchor(docs, G, "cannot detect the stop itself")
    a_madd = anchor(docs, TJ, "9,716 sites")
    a_tafkhim = anchor(docs, G, "26,257 sites")
    a_tamarbuta = anchor(docs, G, "1,709 mid-ayah positions")
    a_unmodelled = anchor(docs, G, "Unmodelled")
    a_ghunna = anchor(docs, G, "5,304")
    a_saktah = anchor(docs, G, "7 sites (4 obligatory)")
    a_carried = anchor(docs, G, "Carried, unused")
    a_qalqalah = anchor(docs, G, "3,837 sites; 68 charged (2.60× baseline)")
    a_qalqalah_removes = anchor(docs, G, "removes 59 of 2,115 corpus charges, zero added")
    a_record_names_model = anchor(docs, CL, "A record names its model.")
    a_download_small = anchor(docs, D, "download the small one (24 MB)")
    a_model_chosen = anchor(docs, D, "model naming the engine you chose")
    a_leave_screen = anchor(docs, D, "Leave the screen while it loads, and turn the network off for a moment.")
    a_ci_gate = anchor(docs, CI, "Measurement gate (model-free checks)")
    a_ci_skipped = anchor(docs, CI, "gated model report SKIPPED here")
    a_ci_alignment = anchor(docs, CI, "Alignment kernel (JVM)")
    a_ci_build = anchor(docs, CI, "Build debug APK")
    a_ci_identity = anchor(docs, CI, "Verify APK identity")

    # ---- KPIs ----
    week_labels = []
    for w in weeks:
        d = date.fromisoformat(w["week"])
        week_labels.append(f"{MONTHS[d.month - 1]} {d.day:02d}")
    cumulative_phone_words, running_words = [], 0
    for w in weeks:
        running_words += w["words"]
        cumulative_phone_words.append(running_words)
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
            "window": gate_window,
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
            "window": junit_window,
        },
        {
            "id": "phone_accuracy",
            "label": "Phone judged accuracy",
            "value": phone_acc,
            "format": "pct",
            "line": (
                f"{fmt_int(phone_tot['CORRECT'])} correct · {fmt_int(phone_tot['WRONG'])} wrong · "
                f"{pct_str(phone_tot['CORRECT'], phone_words)} correct-word share · "
                f"{fmt_int(phone_judged)} of {fmt_int(phone_words)} words judged"
            ),
            "color": "s3",
            "sparkline": {
                "xs": week_labels,
                "values": [w["acc"] for w in weeks],
            },
            "sparkFormat": "pct",
            "source": phone_src,
            "window": phone_window,
        },
        {
            "id": "phone_words",
            "label": "Phone words recorded",
            "value": phone_words,
            "format": "int",
            "line": (
                f"{n_sessions} sessions · {n_builds} builds · "
                f"{pct_str(phone_tot['CORRECT'], phone_words)} correct-word share"
            ),
            "color": "s2",
            "sparkline": {
                "xs": week_labels,
                "values": cumulative_phone_words,
            },
            "sparkFormat": "int",
            "source": phone_src,
            "window": phone_window,
        },
    ]

    # ---- section: progress since day one ----
    non_null_rates = [w["acc"] for w in weeks if w["acc"] is not None] + [w["correct_share"] for w in weeks if w["correct_share"] is not None]
    trend_y_min = nice_pct_floor(min(non_null_rates))
    trend_axis_label = f"{trend_y_min * 100:g}%"
    progress_line = {
        "id": "progress_trend",
        "type": "line",
        "span": 8,
        "title": "Weekly progress: judged accuracy & correct-word share",
        "subtitle": f"Monday-start weeks in local time · {len(weeks)} weeks · axis starts at {trend_axis_label}",
        "xs": [w["week"] for w in weeks],
        "format": "pct",
        "height": 220,
        "yMin": trend_y_min,
        "yTicks": 6,
        "series": [
            {"key": "accuracy", "label": "Judged accuracy", "color": "s1", "values": [w["acc"] for w in weeks]},
            {"key": "correct_share", "label": "Correct-word share", "color": "s3", "values": [w["correct_share"] for w in weeks]},
        ],
        "note": (
            "Judged accuracy = CORRECT / (CORRECT + WRONG); correct-word share = CORRECT / all words. "
            "UNKNOWN and SKIPPED stay in the all-word share and outside the accuracy denominator."
        ),
        "source": phone_src,
        "window": phone_window,
    }
    progress_latest = {
        "id": "progress_latest",
        "type": "share",
        "span": 4,
        "title": f"Latest build {latest_build['build']} — word states",
        "subtitle": f"{latest_build['sessions']} sessions · {fmt_int(latest_words)} words · {latest_build['first']} → {latest_build['last']}",
        "segments": [
            {"label": st, "value": latest_tot[st], "color": STATE_COLORS[st]}
            for st in STATES
        ],
        "total": latest_words,
        "format": "int",
        "note": (
            f"{fmt_int(latest_tot['CORRECT'])} correct · {fmt_int(latest_tot['WRONG'])} wrong · "
            f"{fmt_int(latest_tot['UNKNOWN'])} unknown · {fmt_int(latest_tot['SKIPPED'])} skipped · "
            f"judged accuracy {pct_str(latest_tot['CORRECT'], latest_judged)} · "
            f"correct-word share {pct_str(latest_tot['CORRECT'], latest_words)}. "
            f"Counters: moves {sum(s['moves'] for s in latest_rows)} · reversals {sum(s['reversals'] for s in latest_rows)} · "
            f"gateClosed {sum(s['gate_closed'] for s in latest_rows)} · frameErrors {sum(s['frame_errors'] for s in latest_rows)} · "
            f"advisories {sum(s['advisories'] for s in latest_rows)}; model {latest_model_text}."
        ),
        "source": phone_src,
        "window": f"{latest_build['first']} → {latest_build['last']} · build {latest_build['build']}",
    }
    week_rows = []
    for w in weeks:
        week_rows.append({
            "id": f"week_{w['week']}",
            "week": w["week"],
            "sessions": w["sessions"],
            "words": w["words"],
            "correct": w["correct"],
            "wrong": w["wrong"],
            "unknown": w["unknown"],
            "skipped": w["skipped"],
            "judged_acc": w["acc"],
            "prev_acc": w["prev_acc"],
            "correct_share": w["correct_share"],
        })
    progress_weeks = {
        "id": "progress_weeks",
        "type": "table",
        "span": 12,
        "title": "Week by week on the phone",
        "subtitle": "Monday-start weeks in local time · judged accuracy, correct-word share and word states",
        "columns": [
            {"key": "week", "label": "Week of", "type": "label"},
            {"key": "judged_acc", "label": "Judged acc", "type": "value", "format": "pct"},
            {"key": "acc_delta", "label": "Δ acc (pp)", "type": "delta", "valueKey": "judged_acc", "prevKey": "prev_acc", "mode": "pp", "digits": 1},
            {"key": "correct_share", "label": "Correct share", "type": "value", "format": "pct"},
            {"key": "sessions", "label": "Sessions", "type": "value", "format": "int"},
            {"key": "words", "label": "Words", "type": "value", "format": "int"},
            {"key": "wrong", "label": "Wrong", "type": "value", "format": "int"},
            {"key": "unknown", "label": "Unknown", "type": "value", "format": "int", "opt": True},
            {"key": "skipped", "label": "Skipped", "type": "value", "format": "int", "opt": True},
        ],
        "rows": week_rows,
        "defaultSort": {"key": "week", "dir": "asc"},
        "note": (
            "Judged accuracy = CORRECT / (CORRECT + WRONG); correct-word share = CORRECT / all words. "
            "The first week has no prior accuracy; Δ is percentage points vs the previous week. "
            "Narrow screens hide Unknown and Skipped; all states stay in Words."
        ),
        "source": phone_src,
        "window": phone_window,
    }
    weekly_words = [w["words"] for w in weeks]
    peak_words = max(weekly_words)
    peak_week = weeks[weekly_words.index(peak_words)]["week"]
    progress_volume = {
        "id": "progress_volume",
        "type": "line",
        "span": 6,
        "title": "Words recorded on the phone",
        "subtitle": f"Weekly vs cumulative · {len(weeks)} weeks · {fmt_int(phone_words)} words total",
        "xs": [w["week"] for w in weeks],
        "format": "int",
        "height": 200,
        "modes": [
            {
                "id": "weekly",
                "label": "Weekly",
                "series": [{"key": "words", "label": "Words", "color": "s2", "values": weekly_words}],
            },
            {
                "id": "cumulative",
                "label": "Cumulative",
                "series": [{"key": "words", "label": "Words", "color": "s2", "values": cumulative_phone_words}],
            },
        ],
        "note": (
            f"Peak week: {fmt_int(peak_words)} words (week of {peak_week}). "
            "Every pulled session is counted once by its local startedAt week."
        ),
        "source": phone_src,
        "window": phone_window,
    }
    gains_items = [
        (
            f"Span: {n_sessions} sessions from {sessions[0]['date']} to {sessions[-1]['date']} across "
            f"{n_builds} builds ({builds[0]['build']} → {builds[-1]['build']}); {fmt_int(phone_words)} words recorded."
        ),
        (
            f"First week ({first_week['week']}) → last week ({last_week['week']}): judged accuracy "
            f"{pct_str(first_week['correct'], first_week['judged'], 2)} → "
            f"{pct_str(last_week['correct'], last_week['judged'], 2)}; correct-word share "
            f"{pct_str(first_week['correct'], first_week['words'])} → "
            f"{pct_str(last_week['correct'], last_week['words'])}; WRONG "
            f"{fmt_int(first_week['wrong'])} → {fmt_int(last_week['wrong'])}."
        ),
        (
            f"Build {first_build['build']} ({first_build['sessions']} sessions, {fmt_int(first_build['words'])} words) → "
            f"build {latest_build['build']} ({latest_build['sessions']} sessions, {fmt_int(latest_build['words'])} words): "
            f"judged accuracy {pct_str(first_build['correct'], first_build['judged'], 2)} → "
            f"{pct_str(latest_build['correct'], latest_build['judged'], 2)}; correct-word share "
            f"{pct_str(first_build['correct'], first_build['words'])} → "
            f"{pct_str(latest_build['correct'], latest_build['words'])}; WRONG "
            f"{fmt_int(first_build['wrong'])} → {fmt_int(latest_build['wrong'])}."
            + (
                f" The latest sample is {latest_build['sessions']} sessions; the previous build "
                f"{prev_build['build']} had {prev_build['sessions']} sessions and {fmt_int(prev_build['wrong'])} WRONG."
                if prev_build else ""
            )
        ),
        (
            f"All phone records: {fmt_int(phone_tot['CORRECT'])} CORRECT · {fmt_int(phone_tot['UNKNOWN'])} UNKNOWN · "
            f"{fmt_int(phone_tot['SKIPPED'])} SKIPPED · {fmt_int(phone_tot['WRONG'])} WRONG; judged accuracy "
            f"{pct_str(phone_tot['CORRECT'], phone_judged, 2)} ({fmt_int(phone_tot['CORRECT'])}/{fmt_int(phone_judged)}); "
            f"correct-word share {pct_str(phone_tot['CORRECT'], phone_words, 2)} ({fmt_int(phone_tot['CORRECT'])}/{fmt_int(phone_words)})."
        ),
        (
            f"Record quality checks: {sess['frame_errors_total']} frameErrors and "
            f"{fmt_int(sess['advisories_total'])} advisories across {sess['advisories_sessions']} sessions; "
            f"{fmt_int(sess['wrong_with_kind'])}/{fmt_int(sess['wrong_rows'])} WRONG rows carry the kind split "
            f"(wsub/wmiss); {len(sess['zero_judged_ids'])} sessions have zero judged words "
            f"({len(sess['empty_ids'])} with empty emission logs)."
        ),
    ]
    progress_gains = {
        "id": "progress_gains",
        "type": "text",
        "span": 6,
        "title": "What changed since day one",
        "items": gains_items,
    }
    progress_section = {
        "id": "progress",
        "title": "Progress since day one",
        "subtitle": (
            f"All {n_sessions} pulled phone sessions across {n_builds} builds "
            f"({sessions[0]['date']} → {sessions[-1]['date']}); accuracy and correct-word share are defined separately."
        ),
        "blocks": [progress_line, progress_latest, progress_weeks, progress_volume, progress_gains],
    }

    # ---- section: readiness (alpha / beta) ----
    readiness_states = [
        {"key": "proven", "label": "Proven", "color": "s3", "blocking": False},
        {"key": "bounded", "label": "Bounded by design", "color": "s1", "blocking": False},
        {"key": "partial", "label": "Partial", "color": "s4", "blocking": True},
        {"key": "unverified", "label": "Unverified on device", "color": "s2", "blocking": True},
        {"key": "missing", "label": "Missing", "color": "s8", "blocking": True},
    ]
    state_defs = {st["key"]: st for st in readiness_states}
    readiness_rows = [
        {
            "id": "real_mistakes",
            "area": "Real mistakes & device handoff",
            "state": "partial",
            "evidence": (
                f"{fmt_int(sess['wrong_rows'])} WRONG rows across {n_sessions} phone sessions; all "
                f"{fmt_int(sess['wrong_with_kind'])} carry the kind-split fields (wsub/wmiss); "
                f"{fmt_int(sess['wrong_with_hd'])} of them also carry heard/right/confidence detail (hd/rt/dw); "
                f"frameErrors total {sess['frame_errors_total']}. "
                f"Docs: “{a_kind_clean} (zero violations across all pulled records)” and “{a_evidence_chain}” "
                "— record → read-back → desktop replay → report clip/kind line."
            ),
            "remaining": (
                "Phase 1 shared settlement is covered by model-free fixtures; the device handoff is still missing. "
                "Run three deliberate slips (wrong vowel, changed letter, omitted word) on the newest build and check "
                "hd/rt/dw, frameErrors=0 and the two Phase 1 handoff cases (67:16:2, 67:22:6)."
            ),
        },
        {
            "id": "device_verification",
            "area": "Device verification of recent fixes",
            "state": "unverified",
            "evidence": (
                f"Docs: “{a_fixed_code}”; “{a_sim_only}”; “{a_orig_phone_test}” and “{a_no_phone_406}” "
                f"Docs also keep the older unexplained accusation at {a_unexplained} "
                f"Pulled phone records reach {latest_build['build']} ({latest_build['sessions']} sessions, "
                f"{fmt_int(latest_build['words'])} words, {fmt_int(latest_build['wrong'])} WRONG)."
            ),
            "remaining": (
                "Run the device tests on the newest build: page bounce and two-surah walk, repeat-to-refresh, "
                "following the voice with a skipped and revisited ayah, two-listener slips, long-silence repair "
                "and the 4-second pause fix; inspect records for frameErrors=0 and the expected tags."
            ),
        },
        {
            "id": "memorisation_core",
            "area": "Memorisation & muraja'ah core",
            "state": "missing",
            "evidence": (
                f"Docs: “{a_absent}” for sabaq/sabqi/manzil rotation; “{a_peek}” is absent; “{a_no_tempo}”; "
                f"“{a_no_listenback}”. The revision queue exists, but “{a_cannot_say}” Consolidation is report-only "
                f"(“{a_built_sessions}”) and the session model is “{a_tilawah}”"
            ),
            "remaining": (
                "Build the memorisation session shape on the data already accumulated: in-session repetition and "
                "repetition tracking, peek accounting that never paints red, whole-session listen-back, and a revision "
                "plan that can say what is due / never recited / peeked; spaced repetition only after repetition exists to feed it."
            ),
        },
        {
            "id": "tajweed_limits",
            "area": "Tajweed & coverage limits",
            "state": "bounded",
            "evidence": (
                f"Measured in the tajweed register: waqf {a_waqf} (blame-removal only; “{a_stop}”); madd {a_madd} "
                f"free-choice; tafkhim/tarqiq {a_tafkhim} never judged; ta marbuta hub {a_tamarbuta} "
                f"({a_unmodelled}); ghunna {a_ghunna} never; saktah {a_saktah}, {a_carried}; qalqalah {a_qalqalah} "
                f"with the QALQALAH_FORM guard that “{a_qalqalah_removes}”."
            ),
            "remaining": (
                "Keep unmodelled classes out of WRONG verdicts and product promises; final-vowel and optional-final "
                "changes wait for a labelled device A/B test, and the refusals register stays enforced."
            ),
        },
        {
            "id": "setup_engines",
            "area": "Setup & alternate voice engine",
            "state": "unverified",
            "evidence": (
                f"Model choice is data and “{a_record_names_model}” Pulled records: a model is named on "
                + (", ".join(f"{k} ({v} sessions)" for k, v in sorted(sess["models"].items())) or "no session")
                + f" across builds {', '.join(model_builds) or '—'}; {sess['model_missing']} older sessions omit the field. "
                f"Docs require the small-engine path: “{a_download_small}”, “{a_model_chosen}” and "
                f"“{a_leave_screen}”"
            ),
            "remaining": (
                "Run DEVICE_TESTS §6 on the newest build and a clean install: download and switch to the small engine, "
                "interrupt and resume the download, confirm a session starts and its record names the chosen engine, "
                "then compare WRONG/UNKNOWN/workPollSec with the default engine."
            ),
        },
        {
            "id": "gate_ci",
            "area": "Gate, tests & CI foundation",
            "state": "proven",
            "evidence": (
                f"Fresh gate at HEAD {rev}: {gate['passed']}/{gate['total']} passed, {gate['skipped']} skipped, "
                f"{gate['failed']} failed ({gate['seconds']}s). Unit tests: {junit['passed']}/{junit['tests']} in "
                f"{junit['n_classes']} classes, {junit['failures']} failed, {junit['skipped']} skipped (BUILD SUCCESSFUL "
                f"in {test_wall}). Simulator harness: {len(harness['runs'])} modes × {harness['scenarios']} scenarios, "
                f"{total_harness_assertions} assertions, {harness_failed} failed, "
                f"{'all hold' if harness_all_hold else 'not all hold'}. CI runs “{a_ci_gate}”, “{a_ci_alignment}”, "
                f"“{a_ci_build}” and “{a_ci_identity}”."
            ),
            "remaining": (
                f"Keep the gate green. CI's measurement gate is model-free (“{a_ci_skipped}”), so run the full local "
                "gate or add a gated runner before claiming gated model checks from CI alone."
            ),
        },
    ]
    for row in readiness_rows:
        if row["state"] not in state_defs:
            raise ValueError(f"readiness row {row['id']} has unknown state {row['state']}")
    blocking_rows = [r for r in readiness_rows if state_defs[r["state"]]["blocking"]]
    nonblocking_rows = [r for r in readiness_rows if not state_defs[r["state"]]["blocking"]]
    blocking_count = len(blocking_rows)
    verdict = {
        "label": f"Not alpha-ready — {blocking_count} blocking item{'s' if blocking_count != 1 else ''}",
        "detail": (
            "Recognition is measured on the phone and the gate/CI foundation is proven; alpha/beta claims still wait on "
            + "; ".join(f"{r['area']} ({state_defs[r['state']]['label']})" for r in blocking_rows)
            + ". Not blocking: "
            + "; ".join(f"{r['area']} ({state_defs[r['state']]['label']})" for r in nonblocking_rows)
            + "."
        ),
        "tone": "s8",
    }
    readiness_status = {
        "id": "readiness_status",
        "type": "status",
        "span": 12,
        "title": "Readiness — alpha / beta checklist",
        "subtitle": f"{len(readiness_rows)} areas assessed · {blocking_count} blocking · evidence from measured records, fresh logs and validated docs anchors",
        "verdict": verdict,
        "states": readiness_states,
        "rows": readiness_rows,
        "note": (
            "Blocking states stop alpha/beta readiness claims; Proven and Bounded by design do not. "
            "Every quoted phrase is checked against the normalized docs and CI workflow by collect.py; "
            "measured counts are recomputed from the pulled records and fresh test logs."
        ),
        "source": "docs/CORE_GAPS.md · docs/DEVICE_TESTS.md · docs/CORE_LOGIC.md · docs/TAJWEED_AND_MEMORISATION.md · .github/workflows/build.yml + fresh evidence",
        "window": f"phone {sessions[0]['date']} → {sessions[-1]['date']} · gate/tests {gate['date']} · HEAD {rev}",
    }
    readiness_section = {
        "id": "readiness",
        "title": "Readiness — alpha / beta",
        "subtitle": (
            f"{blocking_count} of {len(readiness_rows)} areas block alpha/beta claims; "
            "each row separates measured evidence from what remains. This is an evidence assessment, not a release promise."
        ),
        "blocks": [readiness_status],
    }

    # ---- section: recognition by build + complete history ----
    def states_share(block_id, title, subtitle, states, total, note, source, window):
        return {
            "id": block_id, "type": "share", "span": 6, "title": title, "subtitle": subtitle,
            "segments": [
                {"label": st, "value": states[st], "color": STATE_COLORS[st]}
                for st in STATES
            ],
            "total": total, "format": "int", "note": note, "source": source, "window": window,
        }

    phone_states = states_share(
        "phone_states",
        "All phone sessions — word states",
        f"{n_sessions} sessions · {n_builds} builds · {sessions[0]['date']} → {sessions[-1]['date']}",
        phone_tot, phone_words,
        (
            f"{fmt_int(phone_judged)} judged · {pct_str(phone_tot['CORRECT'], phone_judged)} judged accuracy · "
            f"{pct_str(phone_tot['CORRECT'], phone_words)} correct-word share."
        ),
        phone_src, phone_window,
    )
    sim_states = states_share(
        "sim_states",
        "Simulator replay — word states",
        f"{sess['sim_replayed']} replayed sessions · {len(sess['sim_omitted_ids'])} empty-emission records omitted",
        sim_tot, sim_words,
        (
            f"{fmt_int(sim_judged)} judged · {pct_str(sim_tot['CORRECT'], sim_judged)} judged accuracy · "
            f"{pct_str(sim_tot['CORRECT'], sim_words)} correct-word share. Separate instrument; never added to the phone."
        ),
        sim_src, sim_window,
    )

    build_rows = []
    for b in builds:
        bid = "build_" + re.sub(r"[^a-z0-9]+", "_", b["build"].lower()).strip("_")
        build_rows.append({
            "id": bid,
            "build": b["build"],
            "first": b["first"],
            "sessions": b["sessions"],
            "words": b["words"],
            "judged_acc": b["acc"],
            "correct_share": b["correct_share"],
            "wrong": b["wrong"],
            "unknown": b["unknown"],
            "skipped": b["skipped"],
        })
    build_table = {
        "id": "build_table",
        "type": "table",
        "span": 12,
        "title": "Phone recognition evidence by build",
        "subtitle": f"{len(builds)} builds ordered by first pulled session · complete history · judged accuracy and correct-word share",
        "columns": [
            {"key": "build", "label": "Build", "type": "label"},
            {"key": "first", "label": "First session", "type": "text", "opt": True},
            {"key": "sessions", "label": "Sessions", "type": "value", "format": "int"},
            {"key": "words", "label": "Words", "type": "value", "format": "int"},
            {"key": "judged_acc", "label": "Judged acc", "type": "value", "format": "pct"},
            {"key": "correct_share", "label": "Correct share", "type": "value", "format": "pct"},
            {"key": "wrong", "label": "Wrong", "type": "value", "format": "int", "opt": True},
            {"key": "unknown", "label": "Unknown", "type": "value", "format": "int", "opt": True},
            {"key": "skipped", "label": "Skipped", "type": "value", "format": "int", "opt": True},
        ],
        "rows": build_rows,
        "defaultSort": {"key": "first", "dir": "asc"},
        "note": (
            f"Judged accuracy = CORRECT / (CORRECT + WRONG); correct-word share = CORRECT / all words. "
            f"Sum of build rows equals all {fmt_int(phone_words)} phone words. {len(builds)} builds from "
            f"{builds[0]['build']} to {builds[-1]['build']}; narrow screens hide First session and state counts."
        ),
        "source": phone_src,
        "window": phone_window,
    }

    non_null_acc = [s["phone_acc"] for s in sessions if s["phone_acc"] is not None]
    non_null_acc += [s["sim_acc"] for s in sessions if s["sim_acc"] is not None]
    acc_y_min = nice_pct_floor(min(non_null_acc))
    acc_axis_label = f"{acc_y_min * 100:g}%"
    judged_phone = [s["phone"]["CORRECT"] + s["phone"]["WRONG"] for s in sessions]
    judged_sim = [
        (s["sim"]["CORRECT"] + s["sim"]["WRONG"]) if s["sim"] is not None else 0
        for s in sessions
    ]
    gap_i = max(range(n_sessions), key=lambda i: abs(judged_phone[i] - judged_sim[i]))
    gap_s = sessions[gap_i]
    accuracy_line = {
        "id": "accuracy_line",
        "type": "line",
        "span": 12,
        "title": "Judged-word accuracy per phone session",
        "subtitle": (
            f"{n_sessions} sessions in start order · phone record vs local replay · axis starts at {acc_axis_label} · "
            f"{len(sess['zero_judged_ids'])} zero-judged sessions appear as gaps"
        ),
        "xs": [s["axis"] for s in sessions],
        "format": "pct",
        "height": 220,
        "yMin": acc_y_min,
        "yTicks": 5,
        "series": [
            {"key": "phone", "label": "Phone record", "color": "s1", "values": [s["phone_acc"] for s in sessions]},
            {"key": "sim", "label": "Simulator replay", "color": "s2", "values": [s["sim_acc"] for s in sessions]},
        ],
        "note": (
            f"Phone and simulator are separate instruments with different judged sets; {sess['sim_replayed']} of "
            f"{n_sessions} sessions were replayed ({len(sess['sim_omitted_ids'])} empty-emission records omitted). "
            "Judged accuracy = CORRECT / (CORRECT + WRONG); a zero-judged session is a gap, not 0%."
        ),
        "source": f"{phone_src} + {sim_src}",
        "window": phone_window,
    }

    session_rows = []
    for s in sessions:
        c = s["phone"]["CORRECT"]
        session_rows.append({
            "id": s["id"],
            "session": s["label"],
            "date": s["date"],
            "phone_acc": s["phone_acc"],
            "sim_acc": s["sim_acc"],
            "correct_share": round(c / s["phone_words"], 6) if s["phone_words"] else None,
            "phone_words": s["phone_words"],
            "phone_wrong": s["phone"]["WRONG"],
            "phone_unknown": s["phone"]["UNKNOWN"],
            "phone_skipped": s["phone"]["SKIPPED"],
        })
    session_table = {
        "id": "session_table",
        "type": "table",
        "span": 12,
        "title": "All phone sessions — phone vs simulator replay",
        "subtitle": (
            f"{n_sessions} sessions · Δ = phone − simulator (pp) · "
            f"{len(sess['sim_omitted_ids'])} empty-emission records have no simulator row · narrow screens hide Date and state counts"
        ),
        "columns": [
            {"key": "session", "label": "Session", "type": "label"},
            {"key": "date", "label": "Date", "type": "text", "opt": True},
            {"key": "phone_acc", "label": "Phone acc", "type": "value", "format": "pct"},
            {"key": "sim_acc", "label": "Sim acc", "type": "value", "format": "pct"},
            {"key": "acc_delta", "label": "Δ acc (pp)", "type": "delta", "valueKey": "phone_acc", "prevKey": "sim_acc", "mode": "pp", "digits": 1},
            {"key": "correct_share", "label": "Correct share", "type": "value", "format": "pct"},
            {"key": "phone_words", "label": "Words", "type": "value", "format": "int"},
            {"key": "phone_wrong", "label": "Wrong", "type": "value", "format": "int", "opt": True},
            {"key": "phone_unknown", "label": "Unknown", "type": "value", "format": "int", "opt": True},
            {"key": "phone_skipped", "label": "Skipped", "type": "value", "format": "int", "opt": True},
        ],
        "rows": session_rows,
        "defaultSort": {"key": "date", "dir": "asc"},
        "note": (
            f"Δ compares two instruments over different judged sets ({fmt_int(phone_judged)} phone vs "
            f"{fmt_int(sim_judged)} simulator words in total); largest judged-count gap {gap_s['date']} "
            f"({gap_s['label']}): {fmt_int(judged_phone[gap_i])} phone vs {fmt_int(judged_sim[gap_i])} simulator words. "
            f"Simulator replay covers {sess['sim_replayed']} sessions and {fmt_int(sim_words)} words; the "
            f"{len(sess['sim_omitted_ids'])} empty-emission records are absent from its per-session rows and have 0 phone words. "
            f"{len(sess['zero_judged_ids'])} sessions have no judged words (accuracy shown as —)."
        ),
        "source": f"{phone_src} (phone) + {sim_src} (simulator)",
        "window": phone_window,
    }
    recognition_section = {
        "id": "recognition",
        "title": "Recognition evidence by phone build",
        "subtitle": (
            f"Complete pulled phone history: {n_sessions} sessions across {n_builds} builds, "
            f"{sessions[0]['date']} → {sessions[-1]['date']}. Phone record and local simulator replay stay separate."
        ),
        "blocks": [phone_states, sim_states, build_table, accuracy_line, session_table],
    }

    # ---- section: gate & tests ----
    skipped_checks = [c for c in gate["checks"] if c["status"] == "SKIP"]
    if gate["skipped"] and gate["skipped_all_gated"]:
        skip_paragraph = f"{gate['skipped']} checks skipped: gated model unavailable; skipped is not passed."
    elif gate["skipped"] == 0:
        skip_paragraph = f"No gate check was skipped in this run ({gate['passed']} PASS, {gate['failed']} FAIL, {gate['seconds']}s)."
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
        "window": gate_window,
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
        "window": gate_window,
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
        "window": junit_window,
    }
    sim_harness = {
        "id": "sim_harness",
        "type": "table",
        "span": 12,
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
        "source": f"sim harness log ({harness_modes})",
        "window": f"logged {harness['date']} · {len(harness['runs'])} modes",
    }
    gate_section = {
        "id": "gate",
        "title": "Gate & tests",
        "subtitle": "Measurement gate, unit tests and host-only simulator harness; skipped checks are not passes.",
        "blocks": [gate_outcomes, skipped_block, gate_domains, unit_classes, sim_harness],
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
    exclusion_rule = (
        "Excluded: /tmp/opencode/emulator-pull (older emulator aggregate with an incompatible folded schema); "
        "it is not in any total."
    )
    rec_builds = ", ".join(rec["builds"])
    method_scope = {
        "id": "method_scope", "type": "text", "span": 6, "title": "What was measured",
        "items": [
            f"Gate: {gate_src} at {rev}, run {gate['date']}; {gate['total']} checks on disk, outcomes and skipped-check reasons are in Gate & tests.",
            f"Unit tests: android/gradlew testDebugUnitTest at {rev}; JUnit XML dated {junit['date']}; Gradle build {test_wall}.",
            f"Recognition: {n_sessions} pulled phone records ({n_builds} builds, {sessions[0]['date']} → {sessions[-1]['date']}) and local simulator replay over {sess['sim_replayed']} non-empty sessions; phone tallies were cross-checked against the replay log's phone column for all {sess['sim_replayed']}, and simulator totals stay separate.",
            f"Simulator harness: {len(harness['runs'])} modes ({harness_modes}) logged {harness['date']}; host-only checks, separate from the session replay.",
            f"Committed records: {rec['n']} files under dashboard/records, builds {rec_builds} ({rec['first']} → {rec['last']}); {rec['same']}/{rec['n']} are JSON-identical to their pulled phone copies, used as a historical cross-check and not duplicated as a section.",
            f"Readiness: {len(readiness_rows)} rows built from validated anchors in docs/CORE_GAPS.md, docs/DEVICE_TESTS.md, docs/CORE_LOGIC.md, docs/TAJWEED_AND_MEMORISATION.md and .github/workflows/build.yml plus measured phone/test evidence.",
            f"Codebase: git log and git ls-tree at HEAD {rev}; committed tree only, untracked and working-tree edits excluded.",
        ],
    }
    method_rules = {
        "id": "method_rules", "type": "text", "span": 6, "title": "How to read & limits",
        "items": [
            "Judged-word accuracy = CORRECT / (CORRECT + WRONG); correct-word share = CORRECT / all words. UNKNOWN and SKIPPED stay outside the accuracy denominator and inside all-word shares.",
            "The phone and the simulator replay are separate instruments, shown side by side and never averaged; the simulator omits empty-emission records and its judged sets differ.",
            skip_rule,
            f"A zero-judged session renders as —, never 0% ({len(sess['zero_judged_ids'])} sessions; {len(sess['empty_ids'])} have empty emission logs).",
            "No previous comparable gate or unit-test run exists in this snapshot, so those KPIs carry no delta badge.",
            exclusion_rule,
            "Readiness status is an evidence assessment from docs and measured records, not a release promise; Bounded by design marks a measured limit that does not block alpha/beta if it stays out of verdicts.",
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
        "subtitle": (
            "From the first pulled phone session to build "
            f"{latest_build['build']}: measured recognition progress, device vs simulator evidence, "
            "test gates, and the remaining alpha/beta blockers. Every number is computed from a local file "
            "or a validated docs anchor; nothing is estimated."
        ),
        "meta": {
            "generatedAt": generated_at,
            "sourceRevision": rev,
            "window": (
                f"gate/tests {gate['date']} · phone {sessions[0]['date']} → {sessions[-1]['date']} "
                f"({n_sessions} sessions · {n_builds} builds) · committed records {rec['first']} → {rec['last']}"
            ),
            "footer": (
                "Snapshot only: measurement logs under /tmp/opencode and pulled phone records are local evidence and are "
                "not committed. Re-run metrics/iqra/collect.py with the evidence present, then "
                "node metrics/kit/build.mjs metrics/iqra/data.json, to refresh."
            ),
        },
        "kpis": kpis,
        "sections": [progress_section, readiness_section, recognition_section, gate_section, codebase_section, method_section],
    }
    facts = {
        "rev": rev,
        "gate": {k: gate[k] for k in ("total", "passed", "skipped", "failed", "seconds", "date")},
        "junit": {k: junit[k] for k in ("n_classes", "tests", "passed", "failures", "skipped", "time", "wall", "date")},
        "harness": {
            "runs": harness["runs"], "date": harness["date"], "scenarios": harness["scenarios"],
            "same_scenarios": harness["same_scenarios"],
            "total_assertions": total_harness_assertions, "failed": harness_failed, "all_hold": harness_all_hold,
        },
        "phone_tot": phone_tot, "sim_tot": sim_tot,
        "phone_words": phone_words, "sim_words": sim_words,
        "phone_judged": phone_judged, "sim_judged": sim_judged,
        "phone_acc": phone_acc, "sim_acc": sim_acc,
        "phone_correct_share": phone_share, "sim_correct_share": sim_share,
        "sessions": n_sessions, "builds": n_builds,
        "first_session": sessions[0]["date"], "last_session": sessions[-1]["date"],
        "empty_emission_ids": sess["empty_ids"],
        "sim_omitted_ids": sess["sim_omitted_ids"],
        "zero_judged_ids": sess["zero_judged_ids"],
        "advisories_total": sess["advisories_total"],
        "advisories_sessions": sess["advisories_sessions"],
        "frame_errors_total": sess["frame_errors_total"],
        "wrong_rows": sess["wrong_rows"],
        "wrong_with_kind": sess["wrong_with_kind"],
        "wrong_with_hd": sess["wrong_with_hd"],
        "models": sess["models"], "model_present": sess["model_present"], "model_missing": sess["model_missing"],
        "weeks": weeks,
        "builds": [{k: b[k] for k in ("build", "first", "last", "sessions", "words", "correct", "wrong", "unknown", "skipped", "judged", "acc", "correct_share")} for b in builds],
        "latest_build": {
            "build": latest_build["build"], "sessions": latest_build["sessions"],
            "words": latest_build["words"], "states": latest_tot, "judged": latest_judged,
            "acc": latest_acc, "correct_share": latest_share,
            "moves": sum(s["moves"] for s in latest_rows),
            "reversals": sum(s["reversals"] for s in latest_rows),
            "gate_closed": sum(s["gate_closed"] for s in latest_rows),
            "frame_errors": sum(s["frame_errors"] for s in latest_rows),
            "advisories": sum(s["advisories"] for s in latest_rows),
            "models": dict(latest_models),
        },
        "readiness": {
            "rows": [{k: r[k] for k in ("id", "area", "state")} for r in readiness_rows],
            "blocking_count": blocking_count,
            "verdict": verdict,
        },
        "records_check": rec,
        "code": {k: code[k] for k in ("commits", "counted_files", "total_lines", "first", "last", "days")},
    }
    return data, facts


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--gate-log", default="/tmp/opencode/metrics-gate.log")
    ap.add_argument("--junit-dir", default="/tmp/opencode/metrics-junit")
    ap.add_argument("--gradle-log", default="/tmp/opencode/metrics-gradle-test.log")
    ap.add_argument("--sessions", default="/tmp/opencode/iqra-phone-sessions")
    ap.add_argument("--sim-log", default="/tmp/opencode/sim-records-all-413.log")
    ap.add_argument("--sim-harness-log", default="/tmp/opencode/sim-current-checks.log")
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
        print("facts:", json.dumps(facts, indent=2, ensure_ascii=False), file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
