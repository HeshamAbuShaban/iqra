#!/usr/bin/env python3
"""
Twin: a policy change must not ADD a WRONG word to a device session.

The corpus sweeps answer "does this rule help on studio recitation". They
cannot answer the question that matters before a verdict rule ships: on the
words a real session actually judged, does the change accuse anything the
shipped rule did not? This tool builds that comparison from the session
records' own evidence.

For every word with a first-terminal time (`wt`), it rebuilds the window the
app could have judged at that instant and re-runs the shipped alignment and
status rule. The same window and the same traceback then feed a candidate
rule; the diff is per word:

    new WRONG       baseline did not accuse, candidate does   <- the hard gate
    removed WRONG   baseline accused, candidate does not
    other changed   e.g. UNKNOWN -> CORRECT; reported, not gated

Why the RAW window, not the span-trimmed one. `arrivals` and `spans` in the
record are the session's FINAL values, and `ayahSpanEnd` is a value that only
moves forward. At the verdict instant the span end was often unknown or
shorter; trimming the replay window to the final value removes audio the app
actually judged. Measured over the records in `dashboard/records` (392 recorded
WRONG words, the same shipped guards on both sides): the trimmed window
reproduces 184, the raw window reproduces 327. The raw window is a superset -
the right edge is still clamped to the emissions that had arrived by `wt`
(`emMs`), so no future audio is used.

The baseline includes the shipped advisory guards (waqf junction, optional
final, free-choice madd, qalqalah form, unanchored window) at their default
ON state. A guard that demotes WRONG to UNKNOWN is part of the policy under
test, not an optional extra.

Build drift is real and is printed. The records in this tree are build #336;
the madd guard landed at #339 and the qalqalah guard at #340, so the phone
could not have applied either. A recorded WRONG that the shipped baseline now
demotes is a build difference, not a replay error. The gate is still
candidate-vs-baseline on the SAME replay policy, which is what a new rule will
ship against.

Honest limits, printed with the result:
  - the replay uses the app's key canon and the Python mirror of its DP, not
    the Kotlin itself; `dp_equivalence` pins the traceback;
  - a word whose ayah has no retained arrival, or a record without `wt`/`emMs`,
    is REFUSED, never guessed;
  - the record's own status is evidence of what the phone saw, but the gate is
    candidate-vs-baseline on the same replay window. The reproduction rate is
    reported so a baseline that has drifted from the phone is visible.

Run:
  engine/.venv-replay/bin/python engine/replay/twin.py
  engine/.venv-replay/bin/python engine/replay/twin.py --policy idgham_final
"""

import argparse
import bisect
import json
import re
import sys
from collections import Counter
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import word_verdicts as wv  # noqa: E402

ROOT = HERE.parents[1]
TABLE = ROOT / "android/app/src/main/assets/word_aligned_phonemes.json"
MUSHAF = ROOT / "android/app/src/main/assets/mushaf.json"
RECORDS = ROOT / "dashboard/records"

# Same marks and strip as Mushaf.kt: the mushaf appends the verse number to the
# last word of each ayah.
WAQF_MARKS = set("ۖۗۚۘۙۛۜ")
OPTIONAL_MARKS = set("ۭ۟ۢۖۗۘۙۚۛۜ")
VERSE_NUMBER = re.compile(r"[\s﻿]*[٠-٩١-٩]+$")


def strip_verse(raw):
    return VERSE_NUMBER.sub("", raw)


def app_key(u):
    """The key the phone's DP costs against (PhonemeMapper.canonicalId).

    `_canon` is the madd half; the app also applies the final-vowel id to EVERY
    unit, which is the documented divergence from the harness rule.
    """
    c = wv._canon(u)
    if c != u:
        return c
    f = wv.final_vowel_id(u)
    return f if f is not None else u


def load_junctions():
    """(waqf junction keys, optional-final keys) as the app builds them."""
    pages = json.load(open(MUSHAF, encoding="utf-8"))
    flat = []
    for page in pages:
        for line in page["lines"]:
            if line.get("type") != "text":
                continue
            for w in line.get("words") or []:
                s, a, i = (int(v) for v in w["location"].split(":"))
                flat.append((s, a, i, strip_verse(w["word"])))
    optional = {(s, a, i) for s, a, i, t in flat
                if any(c in OPTIONAL_MARKS for c in t)}
    junction = set()
    for k in range(len(flat) - 1):
        s, a, i, t = flat[k]
        n = flat[k + 1]
        if t and t[-1] in WAQF_MARKS and n[0] == s and n[1] == a:
            junction.add(n[:3])
    return junction, optional


def raw_window(o, s, a, wt):
    """The emission window at the verdict instant, or None with a reason.

    Raw (untrimmed) left edge: see the module docstring for the measurement.
    The 480-symbol cap and the `wt` clamp are the app's own bounds.
    """
    base = int(o.get("emissionBase", 0))
    arr = o.get("arrivals") or {}
    total = len(o.get("emissions") or [])
    here = arr.get("%d:%d" % (s, a))
    before = arr.get("%d:%d" % (s, a - 1))
    after = arr.get("%d:%d" % (s, a + 1))
    if here is None:
        return None, None, "no arrival in the retained log"
    lo = max(before if before is not None else here, base)
    hi = min(after if after is not None else base + total, base + total)
    lo = max(lo, hi - 480)
    emms = o.get("emMs")
    if not emms:
        return None, None, "no emission times (`emMs`): the verdict instant is unknown"
    if wt is None:
        return None, None, "no verdict time (`wt`)"
    hi = min(hi, base + bisect.bisect_right(emms, wt))
    if hi <= lo:
        return None, None, "the verdict time precedes the judged window"
    return lo, hi, None


def first_terminal(w):
    """The record's first terminal status: WRONG if the row was acquitted."""
    if w.get("st") == "WRONG" or "wa" in w:
        return "WRONG"
    return w.get("st")


def word_flags(wrong, unit_word, nwords):
    first = [False] * nwords
    last = [False] * nwords
    seen = [False] * nwords
    for k, owner in enumerate(unit_word):
        if owner < 0 or owner >= nwords:
            continue
        if not seen[owner]:
            seen[owner] = True
            first[owner] = wrong[k]
        last[owner] = wrong[k]
    return first, last


def nasal_body(u):
    """The consonant body of a heard unit if it is only meem/nun material.

    `۾۾۾` is the phonemizer's idgham/iqlab material and the model often emits
    the underlying nasal instead. The app's key may already have wrapped a bare
    final consonant as `<fin-م>`; unwrap that first. Trailing harakat and
    superscript marks are not part of the body; a body mixing in another letter
    is not this class.
    """
    body = u
    if body.startswith("<fin-") and body.endswith(">"):
        body = body[len("<fin-"):-1]
    while body and (body[-1] in "َُِّْٰـ" or "\u06e0" <= body[-1] <= "\u06ed"):
        body = body[:-1]
    if not body:
        return False
    return all(c in "من" for c in body)


def statuses(o, s, a, matched, wrong, r2q, emit_word, ref_raw, query_raw,
             unit_word, nwords, junction, optional, policy):
    """Per-word status under the shipped guards, then the candidate hook.

    `ref_raw` and `query_raw` are the table's units and the emitted symbols
    before the DP's canonical keys. The madd and qalqalah guards inspect those
    forms - `isMaddUnit` in Kotlin reads the table's `وووَ`/`اا` spellings, and
    the canonical `<madd-waw>` key would hide them.
    """
    matched = list(matched)
    wrong = list(wrong)

    if policy == "idgham_final":
        # One-sided and word-final only: the table asserts `۾۾۾` for the join
        # into the next word; when the model does not merge, it emits the
        # underlying meem/nun. Nothing else is acquitted.
        for wi in range(nwords):
            inds = [k for k, owner in enumerate(unit_word) if owner == wi]
            if not inds:
                continue
            last = inds[-1]
            if not wrong[last]:
                continue
            if not ref_raw[last].startswith("۾") and ref_raw[last] != "۾۾۾":
                continue
            q = r2q[last]
            if q is None or q < 0 or q >= len(query_raw):
                continue
            if nasal_body(query_raw[q]):
                wrong[last] = False
                matched[last] = True

    st = wv.statuses_from(matched, wrong, ref_raw, unit_word, nwords, emit_word)
    first, lastflag = word_flags(wrong, unit_word, nwords)
    madd = wv.wrong_at_madd(ref_raw, wrong, unit_word, nwords)
    qal = wv.wrong_at_qalqalah_form(ref_raw, wrong, r2q, query_raw,
                                    unit_word, nwords)
    arr = o.get("arrivals") or {}

    for wi in range(nwords):
        if st.get(wi) != "WRONG":
            continue
        key = (s, a, wi + 1)
        # The app's order. Each guard only removes blame.
        if key in junction and first[wi]:
            st[wi] = "UNKNOWN"
        if st[wi] == "WRONG" and key in optional and lastflag[wi]:
            st[wi] = "UNKNOWN"
        if st[wi] == "WRONG" and madd[wi]:
            st[wi] = "UNKNOWN"
        if st[wi] == "WRONG" and qal[wi]:
            st[wi] = "UNKNOWN"
        if st[wi] == "WRONG" and arr.get("%d:%d" % (s, a - 1)) is None:
            st[wi] = "UNKNOWN"
    return st


def build_cases(records, table, junction, optional, policy):
    """[(record, key, record_first, baseline, candidate, why_refused)]."""
    cases = []
    refused = Counter()
    records = [p for p in records if p.is_file()]
    for path in records:
        try:
            o = json.load(open(path, encoding="utf-8"))
        except Exception as e:
            refused["unreadable record: %s" % e] += 1
            continue
        ems = o.get("emissions") or []
        if not ems:
            refused["no emission stream"] += 1
            continue
        base = int(o.get("emissionBase", 0))
        for w in o.get("words") or []:
            first = first_terminal(w)
            if first not in ("CORRECT", "WRONG"):
                continue
            try:
                s, a, i = (int(v) for v in w["key"].split(":"))
            except Exception:
                refused["malformed word key"] += 1
                continue
            wl = table.get("%d:%d" % (s, a))
            if not wl or not (1 <= i <= len(wl)):
                refused["no word table entry"] += 1
                continue
            lo, hi, why = raw_window(o, s, a, w.get("wt"))
            if why:
                refused[why] += 1
                continue
            span = ems[lo - base:hi - base]
            if not span:
                refused["empty window"] += 1
                continue
            flat = [u for wd in wl for u in wd]
            unit_word = [j for j, wd in enumerate(wl) for _ in wd]
            query = [app_key(e) for e in span]
            ref = [app_key(u) for u in flat]
            matched, wrong, r2q, emit_word, _hits, nwords = wv.align(
                query, ref, unit_word)
            base_st = statuses(
                o, s, a, matched, wrong, r2q, emit_word, flat, span,
                unit_word, nwords, junction, optional, "shipped")
            cand_st = statuses(
                o, s, a, matched, wrong, r2q, emit_word, flat, span,
                unit_word, nwords, junction, optional, policy)
            cases.append((path.name, w["key"], first, base_st[i - 1],
                          cand_st[i - 1]))
    return records, cases, refused


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--policy", default="shipped",
                    choices=("shipped", "idgham_final"))
    ap.add_argument("--record", action="append", default=[])
    ap.add_argument("--records", default=str(RECORDS))
    args = ap.parse_args()

    table = json.load(open(TABLE, encoding="utf-8"))
    junction, optional = load_junctions()
    if args.record:
        records = [Path(p) for p in args.record]
    else:
        records = sorted(Path(args.records).glob("*.json"))
    paths, cases, refused = build_cases(
        records, table, junction, optional, args.policy)
    if not cases:
        print("REFUSED: no reconstructable word verdicts in %d record(s)."
              % len(paths))
        for why, n in refused.most_common():
            print("  %4d  %s" % (n, why))
        return 1

    matrix = Counter((b, c) for _r, _k, _rec, b, c in cases)
    rec = Counter()
    for _r, _k, recorded, b, _c in cases:
        rec[(recorded, b)] += 1
    new_wrong = [(r, k, b, c) for r, k, _rec, b, c in cases
                 if c == "WRONG" and b != "WRONG"]
    removed = [(r, k, b) for r, k, _rec, b, c in cases
               if b == "WRONG" and c != "WRONG"]
    changed = [(r, k, b, c) for r, k, _rec, b, c in cases if b != c]

    n = len(cases)
    recorded_wrong = sum(v for (want, _got), v in rec.items() if want == "WRONG")
    reproduced_wrong = sum(v for (want, got), v in rec.items()
                           if want == "WRONG" and got == "WRONG")
    recorded_correct = sum(v for (want, _got), v in rec.items()
                           if want == "CORRECT")
    reproduced_correct = sum(v for (want, got), v in rec.items()
                             if want == "CORRECT" and got == "CORRECT")

    builds = Counter()
    for path in paths:
        try:
            builds[str(json.load(open(path, encoding="utf-8")).get("build"))] += 1
        except Exception:
            builds["unreadable"] += 1
    print("Twin: %d records, %d reconstructable word verdicts, %d refused"
          % (len(paths), n, sum(refused.values())))
    print("record builds: %s"
          % ", ".join("%s x%d" % (b, c) for b, c in sorted(builds.items())))
    for why, count in refused.most_common():
        print("  refused %4d  %s" % (count, why))
    print("baseline vs the phone: WRONG %d/%d (%.1f%%), CORRECT %d/%d (%.1f%%)"
          % (reproduced_wrong, recorded_wrong,
             100.0 * reproduced_wrong / recorded_wrong if recorded_wrong else 0.0,
             reproduced_correct, recorded_correct,
             100.0 * reproduced_correct / recorded_correct if recorded_correct else 0.0))
    print("  (phone comparison is not same-build when a record predates a "
          "shipped guard; the gate below is same-policy)")
    print("policy matrix (baseline -> candidate): %s"
          % ", ".join("%s/%s=%d" % (a, b, c)
                      for (a, b), c in sorted(matrix.items())))
    print("policy %s: %d changed, %d new WRONG, %d WRONG removed"
          % (args.policy, len(changed), len(new_wrong), len(removed)))
    for r, k, b, c in new_wrong[:20]:
        print("  NEW WRONG  %-9s %s -> %s  (%s)" % (k, b, c, r))
    for r, k, b in removed[:20]:
        print("  removed    %-9s %s -> not WRONG  (%s)" % (k, b, r))
    if args.policy == "shipped":
        print("shipped is the baseline; nothing to gate")
        return 0
    if new_wrong:
        print("FAIL: the candidate accuses %d word(s) the shipped policy did "
              "not" % len(new_wrong))
        return 1
    print("PASS: zero new WRONG against the shipped baseline")
    return 0


if __name__ == "__main__":
    sys.exit(main())
