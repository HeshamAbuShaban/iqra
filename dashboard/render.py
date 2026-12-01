#!/usr/bin/env python3
"""
Draw the ledger.

Reads dashboard/data.json (written by collect.py) and writes:

  dashboard/index.html   the visual record
  docs/PROGRESS.md       the same record, readable on GitHub

The charts are server-rendered SVG: no chart library, no CDN, no build step.
The only JavaScript is the ground switch, a tooltip, and a fade that respects
prefers-reduced-motion.
"""
from __future__ import annotations

import html
import json
import math
from datetime import datetime, timedelta
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DASH = ROOT / "dashboard"
DATA = DASH / "data.json"

# Categorical colours for builds. Defined as CSS variables in dashboard.css so
# the parchment ground gets its own set rather than a washed-out inversion.
BUILD_COLOURS = [f"b{i}" for i in range(1, 9)]


def esc(s) -> str:
    return html.escape(str(s), quote=False)


def eattr(s) -> str:
    return html.escape(str(s), quote=True)


def n(v, dec: int = 0) -> str:
    if v is None:
        return "—"
    return f"{v:,.{dec}f}"


def pct(v) -> str:
    if v is None:
        return "—"
    return f"{v:.1f}%"


def short(iso_or_date: str | None) -> str:
    if not iso_or_date:
        return "—"
    try:
        d = datetime.fromisoformat(iso_or_date)
    except ValueError:
        try:
            d = datetime.fromisoformat(iso_or_date + "T00:00:00")
        except ValueError:
            return iso_or_date
    return d.strftime("%-d %b")


def long_date(iso_or_date: str | None) -> str:
    if not iso_or_date:
        return "—"
    try:
        d = datetime.fromisoformat(iso_or_date)
    except ValueError:
        try:
            d = datetime.fromisoformat(iso_or_date + "T00:00:00")
        except ValueError:
            return iso_or_date
    return d.strftime("%-d %B %Y")


def hours(seconds) -> str:
    if not seconds:
        return "—"
    s = int(seconds)
    h, m = divmod(s // 60, 60)
    return f"{h}h {m:02d}m" if h else f"{m}m"


# --------------------------------------------------------------------------
# SVG: a line chart with an optional ghost bar series
# --------------------------------------------------------------------------

def line_chart(
    series: list[dict],
    x_labels: list[str],
    *,
    width: int = 760,
    height: int = 250,
    y_min: float = 40,
    y_max: float = 100,
    y_ticks: tuple[float, ...] = (40, 60, 80, 100),
    bars: list[float | None] | None = None,
    bar_tips: list[str] | None = None,
    x_step: int = 1,
    y_fmt=lambda v: f"{v:.0f}",
    aria: str = "",
    last_labels: bool = True,
) -> str:
    left, right, top, bottom = 44, 18, 16, 30
    pw, ph = width - left - right, height - top - bottom
    n_pts = len(x_labels)

    def X(i: int) -> float:
        return left + (pw * (i / (n_pts - 1) if n_pts > 1 else 0.5))

    def Y(v: float) -> float:
        return top + (1 - (v - y_min) / (y_max - y_min)) * ph

    out = [
        f'<svg viewBox="0 0 {width} {height}" class="chart" role="img" '
        f'aria-label="{eattr(aria)}">',
        f"<title>{esc(aria)}</title>",
    ]

    if bars:
        mx = max((b for b in bars if b), default=0) or 1
        bw = max(2.0, pw / max(n_pts, 1) * 0.56)
        for i, b in enumerate(bars):
            if not b:
                continue
            h = (b / mx) * ph * 0.38
            tip = bar_tips[i] if bar_tips and i < len(bar_tips) else ""
            out.append(
                f'<rect x="{X(i) - bw / 2:.1f}" y="{top + ph - h:.1f}" '
                f'width="{bw:.1f}" height="{h:.1f}" rx="1" class="bar-ghost" '
                f'data-tip="{eattr(tip)}"/>'
            )

    for t in y_ticks:
        y = Y(t)
        out.append(
            f'<line x1="{left}" y1="{y:.1f}" x2="{left + pw}" y2="{y:.1f}" class="gridline"/>'
        )
        out.append(
            f'<text x="{left - 7}" y="{y + 3:.1f}" text-anchor="end" class="axis">'
            f"{y_fmt(t)}</text>"
        )

    for i, lab in enumerate(x_labels):
        if i % x_step and i != n_pts - 1:
            continue
        out.append(
            f'<text x="{X(i):.1f}" y="{height - 10}" text-anchor="middle" class="axis">'
            f"{esc(lab)}</text>"
        )

    for s in series:
        pts = [(i, v) for i, v in enumerate(s["points"]) if v is not None]
        if not pts:
            continue
        if s.get("area"):
            first, last = pts[0][0], pts[-1][0]
            d = [f"M{X(first):.1f},{top + ph:.1f}"]
            d += [f"L{X(i):.1f},{Y(v):.1f}" for i, v in pts]
            d.append(f"L{X(last):.1f},{top + ph:.1f} Z")
            out.append(
                f'<path d="{" ".join(d)}" class="series-area fill-{s["colour"]}"/>'
            )
        d = []
        started = False
        for i, v in enumerate(s["points"]):
            if v is None:
                started = False
                continue
            d.append(f'{"M" if not started else "L"}{X(i):.1f},{Y(v):.1f}')
            started = True
        out.append(
            f'<path d="{" ".join(d)}" class="series-line stroke-{s["colour"]} draw" '
            f'pathLength="1"/>'
        )
        for i, v in pts:
            tip = s["tips"][i] if i < len(s["tips"]) else ""
            out.append(
                f'<circle cx="{X(i):.1f}" cy="{Y(v):.1f}" r="3.2" '
                f'class="dot fill-{s["colour"]}"/>'
            )
            out.append(
                f'<circle cx="{X(i):.1f}" cy="{Y(v):.1f}" r="11" fill="transparent" '
                f'class="hit" data-tip="{eattr(tip)}"/>'
            )
        if last_labels:
            i, v = pts[-1]
            out.append(
                f'<text x="{X(i) + 7:.1f}" y="{Y(v) - 7:.1f}" class="point-label">'
                f"{y_fmt(v)}</text>"
            )

    out.append("</svg>")
    return "".join(out)


# --------------------------------------------------------------------------
# SVG: horizontal 100% bars (the verdict mix)
# --------------------------------------------------------------------------

def stacked_bars_h(rows: list[dict], keys: list[tuple[str, str, str]],
                   *, width: int = 430, label_w: int = 78, row_h: int = 27,
                   gap: int = 8) -> str:
    """rows: {label, sub, values: {key: number}}; keys: (key, label, css-colour)."""
    height = len(rows) * (row_h + gap) + 4
    bar_w = width - label_w - 2
    out = [
        f'<svg viewBox="0 0 {width} {height}" class="chart" role="img" '
        f'aria-label="Where the heard words went, by build">',
        "<title>Where the heard words went, by build</title>",
    ]
    for i, r in enumerate(rows):
        y = 3 + i * (row_h + gap)
        total = sum(r["values"].get(k, 0) for k, _, _ in keys)
        out.append(
            f'<text x="0" y="{y + 12}" class="axis t-ink">{esc(r["label"])}</text>'
        )
        out.append(
            f'<text x="0" y="{y + 22}" class="axis">{esc(r["sub"])}</text>'
        )
        out.append(
            f'<rect x="{label_w}" y="{y + 3}" width="{bar_w}" height="{row_h - 6}" '
            f'rx="2" class="bar-track"/>'
        )
        if not total:
            out.append(
                f'<text x="{label_w + 8}" y="{y + row_h / 2 + 3:.1f}" class="axis">'
                f"no words</text>"
            )
            continue
        x = label_w
        for key, label, _ in keys:
            v = r["values"].get(key, 0)
            if not v:
                continue
            w = bar_w * v / total
            tip = f'<b>{esc(r["label"])}</b> · {esc(label)}<br>{n(v)} words · {v / total * 100:.1f}%'
            out.append(
                f'<rect x="{x:.1f}" y="{y + 3}" width="{w:.1f}" height="{row_h - 6}" '
                f'class="seg fill-{key}" data-tip="{eattr(tip)}"/>'
            )
            if w >= 28:
                out.append(
                    f'<text x="{x + w / 2:.1f}" y="{y + row_h / 2 + 3:.1f}" '
                    f'text-anchor="middle" class="seg-label t-onaccent">'
                    f"{v / total * 100:.0f}</text>"
                )
            x += w
    out.append("</svg>")
    return "".join(out)


# --------------------------------------------------------------------------
# SVG: vertical stacked bars (commits per week)
# --------------------------------------------------------------------------

def stacked_bars_v(weeks: list[dict], keys: list[tuple[str, str]],
                   *, width: int = 760, height: int = 220, x_step: int = 2,
                   tags_by_week: dict[str, list[dict]] | None = None) -> str:
    left, right, top, bottom = 30, 10, 14, 32
    pw, ph = width - left - right, height - top - bottom
    n_pts = len(weeks)
    max_total = max((sum(w["areas"].get(k, 0) for k, _ in keys) for w in weeks), default=0) or 1

    def X(i: int) -> float:
        return left + pw * (i + 0.5) / max(n_pts, 1)

    out = [
        f'<svg viewBox="0 0 {width} {height}" class="chart" role="img" '
        f'aria-label="Commits per week, by surface">',
        "<title>Commits per week, by surface</title>",
    ]
    for t in range(0, 5):
        v = max_total * t / 4
        y = top + ph - ph * t / 4
        out.append(
            f'<line x1="{left}" y1="{y:.1f}" x2="{left + pw}" y2="{y:.1f}" class="gridline"/>'
        )
        out.append(
            f'<text x="{left - 7}" y="{y + 3:.1f}" text-anchor="end" class="axis">'
            f"{v:.0f}</text>"
        )

    for i, w in enumerate(weeks):
        total = sum(w["areas"].get(k, 0) for k, _ in keys)
        bw = max(4.0, pw / max(n_pts, 1) * 0.62)
        x = X(i) - bw / 2
        y = top + ph
        if total:
            for k, _ in keys:
                v = w["areas"].get(k, 0)
                if not v:
                    continue
                h = ph * v / max_total
                y -= h
                out.append(
                    f'<rect x="{x:.1f}" y="{y:.1f}" width="{bw:.1f}" height="{h:.1f}" '
                    f'class="seg fill-{k}"/>'
                )
        parts = [f'{v} {k}' for k, _ in keys if (v := w["areas"].get(k, 0))]
        tip = f'<b>Week of {short(w["week"])}</b><br>{total} commits'
        if parts:
            tip += "<br>" + " · ".join(parts)
        out.append(
            f'<rect x="{x:.1f}" y="{top}" width="{bw:.1f}" height="{ph}" '
            f'fill="transparent" class="hit" data-tip="{eattr(tip)}"/>'
        )
        if tags_by_week and tags_by_week.get(w["week"]):
            out.append(
                f'<circle cx="{X(i):.1f}" cy="{top - 5}" r="2" class="fill-gold"/>'
            )
        if i % x_step == 0 or i == n_pts - 1:
            out.append(
                f'<text x="{X(i):.1f}" y="{height - 10}" text-anchor="middle" '
                f'class="axis">{short(w["week"])}</text>'
            )

    out.append("</svg>")
    return "".join(out)


# --------------------------------------------------------------------------
# SVG: sessions over time, accuracy against the date
# --------------------------------------------------------------------------

def scatter_chart(sessions: list[dict], *, width: int = 760, height: int = 250,
                  overall: float | None = None) -> str:
    pts = [s for s in sessions if s.get("accuracy") is not None and s.get("at")]
    if len(pts) < 2:
        return (
            '<p class="note">Not enough sessions with a decided word to draw a '
            "trend yet. The table below carries every row.</p>"
        )
    left, right, top, bottom = 40, 16, 16, 30
    pw, ph = width - left - right, height - top - bottom
    t0, t1 = min(s["at"] for s in pts), max(s["at"] for s in pts)
    accs = [s["accuracy"] for s in pts]
    lo = max(0, int(min(accs) // 5 * 5) - 5)
    hi = 100
    if hi - lo < 10:
        lo = max(0, hi - 10)

    def X(t: int) -> float:
        return left + (pw * ((t - t0) / (t1 - t0) if t1 > t0 else 0.5))

    def Y(v: float) -> float:
        return top + (1 - (v - lo) / (hi - lo)) * ph

    builds = []
    for s in pts:
        if s["build"] not in builds:
            builds.append(s["build"])
    colour = {b: BUILD_COLOURS[i % len(BUILD_COLOURS)] for i, b in enumerate(builds)}

    out = [
        f'<svg viewBox="0 0 {width} {height}" class="chart" role="img" '
        f'aria-label="Session accuracy over time">',
        "<title>Session accuracy over time</title>",
    ]
    for t in range(0, 5):
        v = lo + (hi - lo) * t / 4
        y = Y(v)
        out.append(
            f'<line x1="{left}" y1="{y:.1f}" x2="{left + pw}" y2="{y:.1f}" class="gridline"/>'
        )
        out.append(
            f'<text x="{left - 7}" y="{y + 3:.1f}" text-anchor="end" class="axis">'
            f"{v:.0f}</text>"
        )

    if overall is not None and lo <= overall <= hi:
        y = Y(overall)
        out.append(
            f'<line x1="{left}" y1="{y:.1f}" x2="{left + pw}" y2="{y:.1f}" '
            f'class="gridline" stroke-dasharray="3 4" stroke="var(--gold)" opacity=".55"/>'
        )
        out.append(
            f'<text x="{left + pw - 2}" y="{y - 5:.1f}" text-anchor="end" class="axis-label">'
            f"mean {overall:.1f}%</text>"
        )

    # Five date labels across the span.
    for i in range(5):
        frac = i / 4
        t = t0 + (t1 - t0) * frac
        d = datetime.fromtimestamp(t / 1000)
        out.append(
            f'<text x="{left + pw * frac:.1f}" y="{height - 10}" text-anchor="middle" '
            f'class="axis">{d.strftime("%-d %b")}</text>'
        )

    for s in pts:
        r = 3.0 + min(7.0, math.sqrt(max(s["heard"], 1)) / 8.0)
        c = colour[s["build"]]
        tip = (
            f'<b>{esc(s["build"])}</b> · {short(s["date"])}<br>'
            f'{n(s["heard"])} heard · {n(s["correct"])} correct · {n(s["wrong"])} wrong<br>'
            f'accuracy {pct(s["accuracy"])} · coverage {pct(s["coverage"])}'
        )
        out.append(
            f'<circle cx="{X(s["at"]):.1f}" cy="{Y(s["accuracy"]):.1f}" r="{r:.1f}" '
            f'class="dot fill-{c}" opacity=".9"/>'
        )
        out.append(
            f'<circle cx="{X(s["at"]):.1f}" cy="{Y(s["accuracy"]):.1f}" r="{r + 7:.1f}" '
            f'fill="transparent" class="hit" data-tip="{eattr(tip)}"/>'
        )

    out.append("</svg>")
    return "".join(out)


# --------------------------------------------------------------------------
# HTML fragments
# --------------------------------------------------------------------------

def legend(items: list[tuple[str, str]], line: bool = False) -> str:
    out = ['<div class="legend">']
    for colour, label in items:
        cls = "swatch-line" if line else "swatch"
        out.append(
            f'<span><i class="{cls} fill-{colour}"></i>{esc(label)}</span>'
        )
    out.append("</div>")
    return "".join(out)


def verdict_ribbon(t: dict) -> str:
    total = t["heard"] or 0
    segs = [
        ("correct", t["correct"], "Correct"),
        ("wrong", t["wrong"], "Wrong"),
        ("skipped", t["skipped"], "Skipped"),
        ("unknown", t["unknown"], "Unheard"),
    ]
    if not total:
        return '<p class="note">No session records were found, so there is no verdict mix to draw.</p>'
    bar = "".join(
        f'<span class="v-{k}" style="width: {v / total * 100:.3f}%"></span>'
        for k, v, _ in segs if v
    )
    leg = "".join(
        f'<span><i class="swatch v-{k}"></i>{label} {n(v)}</span>'
        for k, v, label in segs
    )
    return (
        f'<div class="verdict-bar" role="img" aria-label="Verdict mix: '
        f'{n(t["correct"])} correct, {n(t["wrong"])} wrong, {n(t["skipped"])} skipped, '
        f'{n(t["unknown"])} unheard">{bar}</div>'
        f'<div class="verdict-legend">{leg}</div>'
    )


def composition(code: dict) -> str:
    order = ["Kotlin", "Python", "XML", "JavaScript", "TypeScript", "Shell", "Gradle", "Config"]
    rows = []
    for key in order:
        v = code["loc"].get(key)
        if not v:
            continue
        rows.append((key, v))
    if not rows:
        return '<p class="note">No source lines were counted.</p>'
    mx = max(v for _, v in rows)
    out = ['<div class="comp">']
    for label, v in rows:
        out.append(
            f'<div class="comp-row"><span class="lab">{esc(label)}</span>'
            f'<span class="comp-track"><span class="comp-fill" '
            f'style="width: {v / mx * 100:.1f}%"></span></span>'
            f'<span class="val">{n(v)}</span></div>'
        )
    out.append("</div>")
    return "".join(out)


def domain_bars(domains: list[dict]) -> str:
    mx = max((d["checks"] for d in domains), default=1)
    out = ['<div class="comp">']
    for d in domains:
        muts = f' · {d["mutants"]} mut' if d["mutants"] else ""
        out.append(
            f'<div class="comp-row"><span class="lab">{esc(d["label"])}</span>'
            f'<span class="comp-track"><span class="comp-fill fill-{d["key"]}" '
            f'style="width: {d["checks"] / mx * 100:.1f}%"></span></span>'
            f'<span class="val">{d["checks"]}{muts}</span></div>'
        )
    out.append("</div>")
    return "".join(out)


def build_table(builds: list[dict]) -> str:
    head = (
        "<tr><th>Build</th><th>Dates</th><th class='num'>Sessions</th>"
        "<th class='num'>Heard</th><th class='num'>Correct</th><th class='num'>Wrong</th>"
        "<th class='num'>Unheard</th><th class='num'>Accuracy</th>"
        "<th class='num'>Coverage</th><th class='num'>Pace</th></tr>"
    )
    rows = []
    for b in builds:
        dates = short(b["first"]) if b["first"] == b["last"] else (
            f'{short(b["first"])}–{short(b["last"])}'
        )
        rows.append(
            "<tr>"
            f'<td class="name">{esc(b["build"])}</td>'
            f'<td>{esc(dates)}</td>'
            f'<td class="num">{n(b["sessions"])}</td>'
            f'<td class="num">{n(b["heard"])}</td>'
            f'<td class="num">{n(b["correct"])}</td>'
            f'<td class="num">{n(b["wrong"])}</td>'
            f'<td class="num">{n(b["unknown"] + b["skipped"])}</td>'
            f'<td class="num">{pct(b["accuracy"])}</td>'
            f'<td class="num">{pct(b["coverage"])}</td>'
            f'<td class="num">{n(b["wpm"], 0)}</td>'
            "</tr>"
        )
    return f'<table class="table">{head}{"".join(rows)}</table>'


def check_table(checks: dict, gate: dict | None) -> str:
    head = (
        "<tr><th>Check</th><th>Surface</th><th>Needs</th>"
        "<th class='num'>Mutants</th><th>Last run</th></tr>"
    )
    rows = []
    for c in checks["items"]:
        status = (gate or {}).get("items", {}).get(c["name"], {}).get("status")
        badge = {
            "PASS": '<span class="badge pass">PASS</span>',
            "FAIL": '<span class="badge fail">FAIL</span>',
            "SKIP": '<span class="badge skip">SKIP</span>',
        }.get(status, '<span class="badge">not run</span>')
        muts = f'<span class="badge mut">{c["mutants"]}</span>' if c["mutants"] else "—"
        needs = "dumps" if c["needs"] == "dumps" else "model-free"
        rows.append(
            f'<tr data-tip="{eattr(c["about"])}">'
            f'<td class="name">{esc(c["name"])}</td>'
            f'<td>{esc(c["domain"].title())}</td>'
            f'<td>{needs}</td>'
            f'<td class="num">{muts}</td>'
            f'<td>{badge}</td>'
            "</tr>"
        )
    return f'<table class="table">{head}{"".join(rows)}</table>'


def timeline(tags: list[dict]) -> str:
    if not tags:
        return '<p class="note">No tagged builds yet.</p>'
    # The first tag plus the ten most recent, newest first.
    shown = tags[-11:]
    if tags and tags[0] not in shown:
        shown = [tags[0]] + shown
    seen = set()
    rows = []
    for t in reversed(shown):
        if t["tag"] in seen:
            continue
        seen.add(t["tag"])
        label = f'build {t["build"]}' if t["build"] else t["tag"]
        rows.append(
            "<li>"
            f'<span class="date">{short(t["date"])}</span>'
            '<span class="dot"></span>'
            "<span>"
            f'<span class="tag">{esc(label)}</span>'
            f'<span class="subject">{esc(t["subject"])}</span>'
            "</span>"
            "</li>"
        )
    return f'<ul class="timeline">{"".join(rows)}</ul>'


def fronts(items: list[dict]) -> str:
    if not items:
        return '<p class="note">No open fronts were found in the documents.</p>'
    out = ['<div class="fronts">']
    for f in items:
        href = "../docs/STATUS.md" if f["source"] == "STATUS.md" else "../docs/CORE_GAPS.md"
        out.append(
            '<div class="front">'
            f'<span class="src">{esc(f["source"].replace(".md", ""))}</span>'
            f'<span class="title"><a href="{href}">{esc(f["title"])}</a></span>'
            "</div>"
        )
    out.append("</div>")
    return "".join(out)


def docs_table(items: list[dict]) -> str:
    head = "<tr><th>Document</th><th class='num'>Words</th><th>Last touched</th></tr>"
    rows = []
    for d in items:
        rows.append(
            "<tr>"
            f'<td><a class="doc-link" href="../{eattr(d["path"])}">{esc(d["path"])}</a></td>'
            f'<td class="num">{n(d["words"])}</td>'
            f'<td>{short(d["date"])}</td>'
            "</tr>"
        )
    return f'<table class="table">{head}{"".join(rows)}</table>'


# --------------------------------------------------------------------------
# the page
# --------------------------------------------------------------------------

def render_html(d: dict) -> str:
    H, G, C, R, D = d["headline"], d["git"], d["checks"], d["records"], d["docs"]
    gate = d.get("gate")
    t = R["totals"]
    latest_tag = d.get("latest_build")
    head = d["source"]
    generated = long_date(d["generated_at"])
    first_day = long_date(G["first"]["iso"])

    # --- recognition charts ---
    builds = R["builds"]
    x_labels = [b["build"] for b in builds]
    acc_series = [
        {
            "colour": "accent",
            "label": "Accuracy",
            "points": [b["accuracy"] for b in builds],
            "tips": [
                f'<b>{esc(b["build"])}</b> · {b["sessions"]} sessions<br>'
                f'accuracy {pct(b["accuracy"])} · coverage {pct(b["coverage"])}'
                for b in builds
            ],
        },
        {
            "colour": "gold",
            "label": "Coverage",
            "points": [b["coverage"] for b in builds],
            "tips": [
                f'<b>{esc(b["build"])}</b> · {b["sessions"]} sessions<br>'
                f'coverage {pct(b["coverage"])} · unheard {n(b["unknown"] + b["skipped"])}'
                for b in builds
            ],
        },
    ]
    heard_bars = [b["heard"] for b in builds]
    bar_tips = [
        f'<b>{esc(b["build"])}</b><br>{n(b["heard"])} words heard · '
        f'{n(b["judged"])} decided'
        for b in builds
    ]
    acc_chart = line_chart(
        acc_series, x_labels, bars=heard_bars, bar_tips=bar_tips,
        y_min=40, y_max=100, y_ticks=(40, 60, 80, 100),
        y_fmt=lambda v: f"{v:.0f}%",
        aria="Accuracy and coverage by build, with words heard behind",
    )
    verdict_rows = [
        {
            "label": b["build"],
            "sub": f'{b["sessions"]} session{"s" if b["sessions"] != 1 else ""}',
            "values": {
                "correct": b["correct"], "wrong": b["wrong"],
                "skipped": b["skipped"], "unknown": b["unknown"],
            },
        }
        for b in builds
    ]
    verdict_chart = stacked_bars_h(
        verdict_rows,
        [("correct", "Correct", "accent"), ("wrong", "Wrong", "bad"),
         ("skipped", "Skipped", "skipped"), ("unknown", "Unheard", "unknown")],
        width=430,
    )

    # --- work charts ---
    weeks = G["weeks"]
    week_labels = [w["week"] for w in weeks]
    tags_by_week: dict[str, list[dict]] = {}
    for tag in d["tags"]:
        if tag.get("iso"):
            dt = datetime.fromisoformat(tag["iso"]).date()
            wk = (dt - timedelta(days=dt.weekday())).isoformat()
            tags_by_week.setdefault(wk, []).append(tag)
    commit_chart = stacked_bars_v(
        weeks,
        [("app", "App"), ("engine", "Engine"), ("docs", "Docs"),
         ("tooling", "Tooling"), ("other", "Other")],
        width=760, height=220, x_step=2, tags_by_week=tags_by_week,
    )

    # --- sessions ---
    session_scatter = scatter_chart(R["sessions"], width=760, height=240,
                                    overall=t["accuracy"])

    # --- gate numbers ---
    gate_pass = gate["pass"] if gate else None
    gate_fail = gate["fail"] if gate else None
    gate_skip = gate["skip"] if gate else None
    gate_stamp = (
        f'{long_date(gate["ran_at"])} · {gate["seconds"]:.0f} seconds'
        if gate and gate.get("seconds") else "not run in this checkout"
    )
    gate_badge = (
        '<span class="badge pass">green</span>' if gate and gate_fail == 0 and gate_skip == 0
        else '<span class="badge skip">stale or partial</span>' if gate else
        '<span class="badge">not run</span>'
    )

    # --- composition ---
    comp = composition(d["code"])
    domains = domain_bars(C["domains"])

    # --- front matter ---
    tag_subject = latest_tag["subject"] if latest_tag else ""
    tag_label = (
        f'build {latest_tag["build"]}' if latest_tag and latest_tag.get("build")
        else (latest_tag["tag"] if latest_tag else "—")
    )

    page = f"""<!doctype html>
<html lang="en" data-theme="night">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Iqra — the ledger</title>
<meta name="description" content="A measured record of Iqra's advance: recognition by build, the gate, the sessions, and the open fronts.">
<link rel="stylesheet" href="dashboard.css">
</head>
<body>
<a class="skip" href="#main">Skip to the record</a>
<div class="page">

  <header class="masthead">
    <div class="brand">
      <svg class="mark" viewBox="0 0 48 48" fill="none" aria-hidden="true">
        <path d="M24 3 29 19 45 24 29 29 24 45 19 29 3 24 19 19Z" stroke="currentColor" stroke-width="1.2"/>
        <circle cx="24" cy="24" r="5.5" stroke="currentColor" stroke-width="1.2"/>
        <path d="M24 8v4M24 36v4M8 24h4M36 24h4" stroke="currentColor" stroke-width="1.2"/>
      </svg>
      <div class="wordmark">Iqra<span>the ledger</span></div>
    </div>
    <div class="mast-meta">
      <span class="hide-sm">{esc(head["branch"])} @ {esc(head["commit_short"])}</span>
      <span class="dotsep hide-sm"></span>
      <span>{esc(generated)}</span>
      <button class="theme" id="theme" type="button" aria-label="Switch ground">Parchment</button>
    </div>
  </header>

  <main id="main">

    <section class="hero reveal">
      <div>
        <p class="kicker">A record of the app's advance</p>
        <h1>{G["days"]} days<br>of <em>listening.</em></h1>
        <p class="lede">
          From the first commit on {esc(first_day)} to the gate run this morning:
          <strong>{n(G["commits"])} commits</strong>, <strong>{n(len(d["tags"]))} tagged builds</strong>,
          and <strong>{n(t["heard"])} words</strong> of recitation heard on the phone.
          This is the record, not the pitch.
        </p>
        <div class="hero-stats">
          <div class="stat">
            <div class="num">{n(G["commits"])}</div>
            <div class="lbl">commits · {n(len(d["tags"]))} tagged builds</div>
          </div>
          <div class="stat">
            <div class="num"><b>{n(gate_pass)}</b>/{n(C["total"])}</div>
            <div class="lbl">gate checks passing · {n(gate_fail)} failed · {n(gate_skip)} skipped</div>
          </div>
          <div class="stat">
            <div class="num">{pct(t["accuracy"]).replace("%", "")}<span class="pct">%</span></div>
            <div class="lbl">of decided words correct · {n(t["judged"])} decided</div>
          </div>
          <div class="stat">
            <div class="num">{n(t["heard"])}</div>
            <div class="lbl">words heard · {n(t["sessions"])} pulled sessions</div>
          </div>
        </div>
      </div>

      <aside class="hero-aside">
        <p class="aside-kicker">The verdict ribbon</p>
        {verdict_ribbon(t)}
        <p class="note">A word the engine could not hear is not a mistake. It is counted as
          <strong>unheard</strong>, never as zero.</p>
        <div class="hero-mini">
          <div><span class="mini-num">{n(R["ayat_seen"])}</span><span class="mini-lbl">ayat seen</span></div>
          <div><span class="mini-num">{n(len(builds))}</span><span class="mini-lbl">builds with sessions</span></div>
          <div><span class="mini-num">{n(G["days"])}</span><span class="mini-lbl">days</span></div>
        </div>
      </aside>
    </section>

    <section class="section" id="recognition">
      <div class="section-head reveal">
        <div>
          <div class="section-no">01 — Recognition</div>
          <h2>What the engine heard</h2>
        </div>
        <p>Accuracy is correct ÷ decided. Coverage is correct ÷ everything heard.
          The gap between them is the engine declining to guess.</p>
      </div>
      <div class="grid-2">
        <div class="panel reveal">
          <h3>Accuracy and coverage, by build</h3>
          <p class="sub">Bars show words heard · {n(len(builds))} builds with pulled sessions</p>
          {acc_chart}
          {legend([("accent", "Accuracy"), ("gold", "Coverage")], line=True)}
          <p class="note">The y-axis starts at 40%, not zero: the story lives in the top half.
            A build with no decided word is drawn as a break, not as 0%.</p>
        </div>
        <div class="panel reveal">
          <h3>Where the words went</h3>
          <p class="sub">Every heard word, as a share of its build</p>
          {verdict_chart}
          {legend([("correct", "Correct"), ("wrong", "Wrong"),
                   ("skipped", "Skipped"), ("unknown", "Unheard")])}
          <p class="note">Unheard is the largest non-correct band in every build. It is the
            engine saying it did not have the evidence, not the reciter failing.</p>
        </div>
      </div>
    </section>

    <section class="section" id="work">
      <div class="section-head reveal">
        <div>
          <div class="section-no">02 — The work</div>
          <h2>How it got here</h2>
        </div>
        <p>Commits are classified by the files they touched, not by their subject line.
          The shape is the point.</p>
      </div>
      <div class="panel reveal">
        <h3>Commits per week, by surface</h3>
        <p class="sub">{n(len(weeks))} weeks · {n(G["commits"])} commits · the week of
          12 October carries 72</p>
        {commit_chart}
        {legend([("app", "App"), ("engine", "Engine"), ("docs", "Docs"),
                 ("tooling", "Tooling"), ("other", "Other")])}
        <p class="note">Gold ticks mark weeks with a tagged build. The quiet weeks are not
          missing data; they are weeks when the work was testing rather than committing.</p>
      </div>

      <div class="grid-2 equal" style="margin-top: 24px">
        <div class="panel reveal">
          <h3>The codebase now</h3>
          <p class="sub">Source lines, excluding assets and generated data</p>
          {comp}
          <p class="note">{n(d["code"]["loc"].get("Kotlin", 0))} lines of Kotlin and
            {n(d["code"]["loc"].get("Python", 0))} of Python. The app is Kotlin; the gate
            and the recognition harness are Python.</p>
        </div>
        <div class="panel reveal">
          <h3>The paper trail</h3>
          <p class="sub">{n(d["code"]["markdown"]["files"])} Markdown files</p>
          <div class="big-pair">
            <span class="n">{n(d["code"]["markdown"]["words"])}</span>
            <span class="l">words of documentation</span>
          </div>
          <p class="note">The docs are not a changelog. They are the measurements, the defects,
            and the lessons — the part that makes the numbers arguable.</p>
        </div>
      </div>
    </section>

    <section class="section" id="gate">
      <div class="section-head reveal">
        <div>
          <div class="section-no">03 — The gate</div>
          <h2>The proof</h2>
        </div>
        <p>A check that cannot fail is a comment with a PASS on it.
          Every check below is run by one command.</p>
      </div>

      <div class="gate-band reveal">
        <div class="gate-stat">
          <span class="gate-num">{n(C["total"])}</span>
          <span class="gate-lbl">checks in the gate</span>
        </div>
        <div class="gate-stat">
          <span class="gate-num">{n(C["model_free"])}</span>
          <span class="gate-lbl">run anywhere · no model</span>
        </div>
        <div class="gate-stat">
          <span class="gate-num">{n(C["dumps"])}</span>
          <span class="gate-lbl">need the gated dumps</span>
        </div>
        <div class="gate-stat">
          <span class="gate-num">{n(C["mutants"])}</span>
          <span class="gate-lbl">mutations across {n(C["with_mutants"])} checks</span>
        </div>
        <div class="gate-stat">
          <span class="gate-num good">{n(gate_fail)}</span>
          <span class="gate-lbl">failed · {n(gate_skip)} skipped</span>
        </div>
      </div>

      <div class="grid-2">
        <div class="panel reveal">
          <h3>Checks by surface</h3>
          <p class="sub">What each part of the app has to prove</p>
          {domains}
          <p class="note">Engine and reader carry the mutations because they hold the rules
            most likely to be broken by a plausible edit. The record and the text tables are
            checked structurally.</p>
        </div>
        <div class="panel reveal">
          <h3>The last run</h3>
          <p class="gate-result"><b>{n(gate_pass)}</b> passed · {n(gate_fail)} failed · {n(gate_skip)} skipped</p>
          <p class="sub">{esc(gate_stamp)}</p>
          <p class="note">Six checks need the gated model's token dumps. When those are absent
            they are reported SKIPPED, never as a silent pass — a skipped check that looks green
            is how a real defect survived a green build.</p>
          <p class="note">{gate_badge}</p>
        </div>
      </div>

      <details class="inventory reveal" open>
        <summary>The inventory <span>{n(C["total"])} checks</span></summary>
        <div class="scroll">{check_table(C, gate)}</div>
      </details>
    </section>

    <section class="section" id="hours">
      <div class="section-head reveal">
        <div>
          <div class="section-no">04 — The hours</div>
          <h2>On the phone</h2>
        </div>
        <p>{n(t["sessions"])} pulled sessions, deduplicated from {n(R["raw_files"])} record files.
          The app's own history is larger; nothing leaves the device.</p>
      </div>

      <div class="grid-2">
        <div class="panel reveal">
          <h3>Session accuracy over time</h3>
          <p class="sub">Each dot is one session · size is words heard · colour is build</p>
          {session_scatter}
          <p class="note">The mean line is {pct(t["accuracy"])}. A dot below it is a session
            the engine decided less accurately, not necessarily a worse recitation — the
            denominator moves with what was heard.</p>
        </div>
        <div class="panel reveal">
          <h3>The shape of the testing</h3>
          <p class="sub">Where the pulled records sit</p>
          <div class="big-pair">
            <span class="n">{n(t["sessions"])}</span>
            <span class="l">sessions · {hours(t["seconds"])} of recitation</span>
          </div>
          <div class="big-pair">
            <span class="n">{n(R["ayat_seen"])}</span>
            <span class="l">distinct ayat seen · {n(R["surahs_seen"])} surahs</span>
          </div>
          <div class="big-pair">
            <span class="n">{n(t["wpm"], 0)}</span>
            <span class="l">mean words per minute</span>
          </div>
          <p class="note">Pulled records are not the whole history. They are the sessions
            copied off the phone for analysis — enough to measure the engine, not enough to
            claim it has heard everything.</p>
        </div>
      </div>

      <div class="panel reveal" style="margin-top: 24px">
        <h3>Every build that was tested</h3>
        <p class="sub">Unheard includes SKIPPED and UNKNOWN · accuracy is correct ÷ decided</p>
        {build_table(builds)}
        <p class="note">A build with no words is shown as a row with a dash, not as a zero.
          The denominator is the words the engine actually heard.</p>
      </div>
    </section>

    <section class="section" id="record">
      <div class="section-head reveal">
        <div>
          <div class="section-no">05 — The record</div>
          <h2>Milestones and open fronts</h2>
        </div>
        <p>The tags are the builds that shipped. The open fronts are the documents' own
          words, not a summary.</p>
      </div>

      <div class="grid-2">
        <div class="panel reveal">
          <h3>Tagged builds</h3>
          <p class="sub">{n(len(d["tags"]))} tags · newest first · {esc(tag_label)} is the latest</p>
          {timeline(d["tags"])}
        </div>
        <div class="panel reveal">
          <h3>Still open</h3>
          <p class="sub">From STATUS.md and CORE_GAPS.md</p>
          {fronts(D["fronts"])}
          <p class="note">These are the documents' headings, not a re-ranking. The source
            link is the argument.</p>
        </div>
      </div>

      <div class="panel reveal" style="margin-top: 24px">
        <h3>The documents</h3>
        <p class="sub">The record behind the record</p>
        {docs_table(D["items"])}
      </div>
    </section>

  </main>

  <footer class="footer">
    <p>
      Generated {esc(generated)} from <code>{esc(head["branch"])}@{esc(head["commit_short"])}</code>.
      Session numbers come from {n(R["raw_files"])} pulled record files, deduplicated to
      {n(t["sessions"])} sessions by start time and build; the app's on-device history is larger
      and is not uploaded. Accuracy = correct ÷ (correct + wrong). Coverage = correct ÷
      (correct + wrong + skipped + unknown). No data is drawn as —, never 0%.
      Regenerate with <code>python3 dashboard/build.py</code>.
    </p>
    <p class="stamp">
      {esc(tag_label)}<br>
      {esc(generated)}
    </p>
  </footer>

</div>
<div id="tip" class="tip" hidden></div>
<script src="dashboard.js"></script>
</body>
</html>
"""
    return page


# --------------------------------------------------------------------------
# the GitHub-readable record
# --------------------------------------------------------------------------

def render_markdown(d: dict) -> str:
    H, G, C, R, D = d["headline"], d["git"], d["checks"], d["records"], d["docs"]
    gate = d.get("gate")
    t = R["totals"]
    generated = long_date(d["generated_at"])
    head = d["source"]

    lines = [
        "# The ledger — Iqra, measured",
        "",
        f"_Generated {generated} from `{head['branch']}@{head['commit_short']}`._",
        "",
        "The visual version is [`dashboard/index.html`](../dashboard/index.html).",
        "This page is the same numbers in a form GitHub can read.",
        "",
        "## The headline",
        "",
        "| | |",
        "|---|---:|",
        f"| Commits | {n(G['commits'])} |",
        f"| Tagged builds | {n(len(d['tags']))} |",
        f"| Days | {n(G['days'])} |",
        f"| Pulled sessions | {n(t['sessions'])} |",
        f"| Words heard | {n(t['heard'])} |",
        f"| Words decided (correct + wrong) | {n(t['judged'])} |",
        f"| Accuracy where decided | {pct(t['accuracy'])} |",
        f"| Coverage of everything heard | {pct(t['coverage'])} |",
        f"| Gate checks | {n(C['total'])} |",
        f"| Gate failures | {n(gate['fail']) if gate else '—'} |",
        f"| Mutations across checks | {n(C['mutants'])} |",
        f"| Kotlin lines | {n(d['code']['loc'].get('Kotlin', 0))} |",
        f"| Python lines | {n(d['code']['loc'].get('Python', 0))} |",
        f"| Documentation | {n(d['code']['markdown']['words'])} words in {n(d['code']['markdown']['files'])} files |",
        "",
        "Accuracy is correct ÷ (correct + wrong). Coverage is correct ÷ everything heard.",
        "A word the engine could not hear is counted as unheard, never as zero.",
        "",
        "## Recognition by build",
        "",
        "| Build | Sessions | Heard | Correct | Wrong | Unheard | Accuracy | Coverage | Pace |",
        "|---|---:|---:|---:|---:|---:|---:|---:|---:|",
    ]
    for b in R["builds"]:
        lines.append(
            f"| {b['build']} | {n(b['sessions'])} | {n(b['heard'])} | {n(b['correct'])} | "
            f"{n(b['wrong'])} | {n(b['unknown'] + b['skipped'])} | {pct(b['accuracy'])} | "
            f"{pct(b['coverage'])} | {n(b['wpm'], 0)} |"
        )
    lines += [
        "",
        "## The gate",
        "",
    ]
    if gate:
        lines += [
            f"{n(gate['pass'])} passed, {n(gate['fail'])} failed, {n(gate['skip'])} skipped "
            f"in {gate['seconds']:.0f}s on {long_date(gate['ran_at'])}.",
            "",
        ]
    else:
        lines += ["No gate log was present when this was generated.", ""]
    lines += [
        f"- {n(C['total'])} checks: {n(C['model_free'])} run anywhere, {n(C['dumps'])} need the gated dumps.",
        f"- {n(C['mutants'])} mutations across {n(C['with_mutants'])} checks.",
        "",
        "| Surface | Checks | Mutants |",
        "|---|---:|---:|",
    ]
    for dom in C["domains"]:
        lines.append(f"| {dom['label']} | {dom['checks']} | {dom['mutants']} |")
    lines += [
        "",
        "## Recent builds",
        "",
        "| Date | Build | Subject |",
        "|---|---|---|",
    ]
    for tag in reversed(d["tags"][-10:]):
        label = f"build {tag['build']}" if tag["build"] else tag["tag"]
        lines.append(f"| {short(tag['date'])} | {label} | {tag['subject']} |")
    lines += [
        "",
        "## Still open",
        "",
    ]
    for f in D["fronts"]:
        lines.append(f"- **{f['source']}** — {f['title']}")
    lines += [
        "",
        "## The documents",
        "",
        "| Document | Words | Last touched |",
        "|---|---:|---|",
    ]
    for doc in D["items"]:
        lines.append(f"| [`{doc['path']}`](../{doc['path']}) | {n(doc['words'])} | {short(doc['date'])} |")
    lines += [
        "",
        "---",
        "",
        "Session numbers come from the pulled record files, deduplicated by start time and",
        "build. The app's on-device history is larger and is not uploaded. The gate is run",
        "separately; this page records the last log beside the checkout.",
        "",
    ]
    return "\n".join(lines)


def main() -> int:
    d = json.loads(DATA.read_text(encoding="utf-8"))
    page = render_html(d)
    (DASH / "index.html").write_text(page, encoding="utf-8")
    (ROOT / "docs" / "PROGRESS.md").write_text(render_markdown(d), encoding="utf-8")
    print(f"wrote dashboard/index.html ({len(page):,} bytes)")
    print("wrote docs/PROGRESS.md")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
