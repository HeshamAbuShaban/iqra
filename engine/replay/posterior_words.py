#!/usr/bin/env python3
"""Read the recogniser's posterior where a verdict charged a word.

`ctc_frames.py` recovers per-frame posteriors from the shipped graph. This tool
points them at the verdict: it reproduces the corpus sweep's own window and DP
(`optional_final.local_window` + `word_verdicts.align`), locates the emission
the charged unit aligned to, and reports p(expected), p(heard), the expected
token's rank, and the word's own matched units as a control.

Why it exists: a false accusation and a real mispronunciation both reach the
verdict as a substitution. The posterior is the only instrument that can say
whether the model *considered* the expected unit or confidently heard another.
On the 13 residual corpus WRONGs it answered the second: 11 of the 12 onset
charges have p(expected) <= 1.3e-4 while the same word's matched units sit at
0.92-1.00. A real learner substitution has the same shape, so this is a
diagnostic, not a verdict separator. See docs/STATUS.md, 10 December.

The posterior files are made one surah at a time:

    for s in 078 079 080 081 082 083 089 098 107; do
      engine/.venv-replay/bin/python engine/replay/ctc_frames.py \\
        engine/corpus/raw/$s.raw --out /tmp/post/$s.npz --quiet
    done
    engine/.venv-replay/bin/python engine/replay/posterior_words.py \\
      78 79 80 81 82 83 89 98 107 --posterior-dir /tmp/post

Read-only: reads the dump and the npz, prints a table.
"""
import argparse
import json
import os
import sys

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import ctc_frames as cf  # noqa: E402
import optional_final as of  # noqa: E402
import word_verdicts as wv  # noqa: E402


def charges_for(table, surah):
    """Every charged expected unit of every WRONG word, with its emission."""
    dump = json.load(open(os.path.join(of.OUT, "%03d.json" % surah),
                          encoding="utf-8"))
    syms = [e["symbol"] for e in dump["emissions"]]
    n_ayat = of.n_ayat_of(table, surah)
    exp = wv.build_expected_word_aligned(table, surah, n_ayat)
    cursor = 0
    rows = []
    for a in range(1, n_ayat + 1):
        ref, unit_word, nwords = exp[a]
        cov, s, ln = of.local_window(syms, ref, cursor)
        if cov < 0.9 or s < 0:
            continue
        window = syms[s:s + ln]
        m0, w0, r2q, _e0, _h0, _n0 = wv.align(window, ref, unit_word)
        hit = [q for q in r2q if q >= 0]
        base = s
        if hit:
            lo, hi = min(hit), max(hit) + 1
            base = s + lo
            window = window[lo:hi]
            m0, w0, r2q, _e0, _h0, _n0 = wv.align(window, ref, unit_word)
            cursor = s + hi
        st = wv.statuses_from(m0, w0, ref, unit_word, nwords)
        for wi, status in st.items():
            if status != "WRONG":
                continue
            units = [k for k, owner in enumerate(unit_word) if owner == wi]
            for k in units:
                if not w0[k]:
                    continue
                q = r2q[k]
                heard = window[q] if 0 <= q < len(window) else None
                rows.append({
                    "surah": surah, "ayah": a, "word": wi + 1,
                    "unit": k - units[0], "units": len(units),
                    "expected": ref[k],
                    "heard": heard,
                    "emit_index": (base + q) if q >= 0 else None,
                    "matched_units": [
                        {"unit": kk - units[0], "expected": ref[kk],
                         "emit_index": base + r2q[kk]}
                        for kk in units if m0[kk] and r2q[kk] >= 0],
                })
    return rows


def token_runs(frame_ids, log_probs, blank):
    """(token id, first step, peak step) for each collapsed run.

    `frame_ids` must be the per-frame argmax, not the npz's `ids` (which is the
    collapsed stream and would be collapsed a second time here).
    """
    runs = []
    prev = -1
    start = 0
    for t, k in enumerate(frame_ids):
        k = int(k)
        if k != prev:
            if prev != -1 and prev != blank:
                seg = log_probs[start:t, prev]
                runs.append((prev, start, start + int(seg.argmax())))
            start = t
        prev = k
    if prev != -1 and prev != blank:
        seg = log_probs[start:len(frame_ids), prev]
        runs.append((prev, start, start + int(seg.argmax())))
    return runs


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("surahs", nargs="+", type=int)
    ap.add_argument("--posterior-dir", required=True,
                    help="directory of <surah>.npz built by ctc_frames.py")
    args = ap.parse_args()

    table = json.load(open(of.WORD_TABLE, encoding="utf-8"))
    id2sym, blank = cf.load_tokens()
    sym2id = {s: i for i, s in id2sym.items()}

    for surah in args.surahs:
        rows = charges_for(table, surah)
        if not rows:
            print("surah %d: no WRONG words" % surah)
            continue
        npz_path = os.path.join(args.posterior_dir, "%03d.npz" % surah)
        if not os.path.isfile(npz_path):
            print("surah %d: no posterior at %s" % (surah, npz_path))
            continue
        z = np.load(npz_path)
        log_probs = z["log_probs"]
        names = [str(s) for s in z["symbols"]]
        dump = json.load(open(os.path.join(of.OUT, "%03d.json" % surah),
                              encoding="utf-8"))
        dump_syms = [e["symbol"] for e in dump["emissions"]]
        same_stream = (len(names) == len(dump_syms)
                       and all(a == b for a, b in zip(names, dump_syms)))
        if not same_stream:
            print("surah %d: REFUSING - the posterior stream does not match the "
                  "dump (%d vs %d tokens)" % (surah, len(names), len(dump_syms)))
            continue
        runs = token_runs(log_probs.argmax(axis=1), log_probs, blank)
        if [id2sym[r[0]] for r in runs] != names:
            print("surah %d: REFUSING - rebuilt runs do not match the stream"
                  % surah)
            continue
        print("surah %d: token stream identical (%d tokens)" % (surah, len(names)))

        for c in rows:
            ei = c["emit_index"]
            if ei is None or ei >= len(runs):
                print("  %d:%d:%d u%d/%d %-4s  DELETED (no emitted token)"
                      % (surah, c["ayah"], c["word"], c["unit"] + 1,
                         c["units"], c["expected"]))
                continue
            tid, first, peak = runs[ei]
            lp = log_probs[peak]
            exp_id = sym2id.get(c["expected"])
            if exp_id is None:
                print("  %d:%d:%d %r is not in the model's alphabet"
                      % (surah, c["ayah"], c["word"], c["expected"]))
                continue
            heard_p = float(np.exp(lp[tid]))
            exp_p = float(np.exp(lp[exp_id]))
            log_gap = float(lp[exp_id] - lp[tid])
            rank = int((lp > lp[exp_id]).sum())
            lo = max(0, min(first, peak) - 4)
            hi = min(len(log_probs), max(first, peak) + 5)
            exp_best = float(np.exp(log_probs[lo:hi, exp_id].max()))
            ctl = []
            for m in c["matched_units"]:
                mid = sym2id.get(m["expected"])
                if mid is None or m["emit_index"] >= len(runs):
                    continue
                ctl.append(float(np.exp(log_probs[runs[m["emit_index"]][2], mid])))
            ctl_s = (" matched p=%s" % ",".join("%.2f" % x for x in sorted(ctl))
                     if ctl else "")
            print("  %d:%d:%d u%d/%d %-4s<-%-4s p(exp)=%.2e loggap=%+.1f "
                  "p(heard)=%.3f rank=%d best_near=%.2e%s"
                  % (surah, c["ayah"], c["word"], c["unit"] + 1, c["units"],
                     c["expected"], c["heard"], exp_p, log_gap, heard_p, rank,
                     exp_best, ctl_s))


if __name__ == "__main__":
    main()
