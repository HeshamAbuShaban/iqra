#!/usr/bin/env python3
"""Does a WRONG word survive when it is decoded without its neighbours?

This is the first, offline half of the "repeat the suspicious word alone"
proposal. It uses audio already saved beside a session record; it does not add
an app feature, a verdict, or a user action. For every WRONG word in a record
it cuts the word's own audio from the session recording and compares three
conditions, all with the shipped streaming model:

  window  the whole ayah's audio, aligned against the whole ayah (in-context
          replay control)
  alone   the word's audio alone, aligned against the word's expected units
  lead    the word plus the preceding word's audio, aligned against the word
  alone-  alone with both cut edges moved -200 ms
  alone+  alone with both cut edges moved +200 ms

The word's audio span comes from a full-session decode of the recording and the
DP alignment of that decode to the scope's expected phonemes. It is not taken
from wall-clock poll stamps: `emMs` records when a poll saw a token, not when
the sound was spoken. If the word cannot be located, the row is refused, never
guessed or padded to the whole session.

What this can and cannot separate: if `window` is WRONG and `alone` is CORRECT,
the contradiction depends on the surrounding context or the window cut. If
`alone` is also WRONG, the model hears the contradiction on the word's own
audio, so surrounding words are not required. `lead` tests whether preceding
audio alone changes that. It cannot tell a real articulation error from a
microphone/recogniser failure, and a split result is not an acquittal. The two
edge-shift rows are a stability check: when they disagree, the instrument is
measuring the cut as much as the word.

Run (inside engine/.venv-replay):
  engine/.venv-replay/bin/python engine/replay/isolated_word.py \
      --session rec1.json=rec1.raw --session rec2.json=rec2.raw \
      [--out rows.json]

Refuses any record whose declared `audioSamples` does not equal the raw file's
sample count, any missing token/word table, and any word it cannot locate.
"""
import argparse
import json
import os
import sys
from collections import Counter

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import word_verdicts as wv  # noqa: E402
from device_blame import app_key  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(HERE))
MODEL = os.path.join(ROOT, "engine", "shootout", "weights", "zipformer", "model.int8.onnx")
TOKENS = os.path.join(ROOT, "engine", "shootout", "weights", "zipformer", "tokens.txt")
WORD_TABLE = os.path.join(
    ROOT, "android", "app", "src", "main", "assets", "word_aligned_phonemes.json")

RATE = 16000
WORD_PAD_BEFORE = 0.25
WORD_PAD_AFTER = 0.25
EDGE_SHIFT = 0.20
LEAD_CAP = 1.20
SILENCE_BEFORE = 0.40
SILENCE_AFTER = 0.80


class Decoder:
    def __init__(self):
        import sherpa_onnx
        for p in (MODEL, TOKENS):
            if not os.path.isfile(p):
                raise SystemExit("missing model artifact: %s" % p)
        self.sherpa = sherpa_onnx
        self.rec = sherpa_onnx.OnlineRecognizer.from_zipformer2_ctc(
            tokens=TOKENS,
            model=MODEL,
            num_threads=max(1, min(4, (os.cpu_count() or 2) // 2)),
            decoding_method="greedy_search",
            enable_endpoint_detection=False,
        )

    def _drain(self, stream):
        while self.rec.is_ready(stream):
            self.rec.decode_stream(stream)
        return list(self.rec.tokens(stream)), list(self.rec.timestamps(stream))

    def full(self, samples):
        stream = self.rec.create_stream()
        stream.accept_waveform(RATE, samples)
        stream.accept_waveform(RATE, np.zeros(int(0.5 * RATE), dtype=np.float32))
        return self._drain(stream)

    def clip(self, samples):
        stream = self.rec.create_stream()
        if SILENCE_BEFORE > 0:
            stream.accept_waveform(
                RATE, np.zeros(int(SILENCE_BEFORE * RATE), dtype=np.float32))
        stream.accept_waveform(RATE, samples)
        if SILENCE_AFTER > 0:
            stream.accept_waveform(
                RATE, np.zeros(int(SILENCE_AFTER * RATE), dtype=np.float32))
        return self._drain(stream)


def align_and_status(tokens, ref_raw, unit_word, target_index=None):
    """Run the shipped DP/canonicalisation and return word statuses.

    When `target_index` is given, returns that word's status and coverage;
    otherwise returns the whole status list.
    """
    q = [app_key(t) for t in tokens]
    ref = [app_key(u) for u in ref_raw]
    matched, wrong, r2q, _emit, _hits, nwords = wv.align(q, ref, unit_word)
    statuses = wv.statuses_from(matched, wrong, ref_raw, unit_word, nwords)
    if target_index is None:
        return statuses, matched, wrong, r2q, nwords
    units = [k for k, o in enumerate(unit_word) if o == target_index]
    if not units:
        return None, 0.0, matched, wrong, r2q
    cov = sum(1 for k in units if matched[k]) / len(units)
    return statuses.get(target_index), cov, matched, wrong, r2q


def build_reference(table, surahs_max_ayah):
    """All words of the recorded surahs, in order, with global word ownership."""
    words = []   # (surah, ayah, local_wi, raw_units)
    for surah, max_ayah in sorted(surahs_max_ayah.items()):
        for a in range(1, max_ayah + 1):
            ayah = table.get("%d:%d" % (surah, a))
            if not ayah:
                raise ValueError("word table has no %d:%d" % (surah, a))
            for wi, units in enumerate(ayah):
                words.append((surah, a, wi, units))
    ref_raw, unit_word = [], []
    for gi, (_s, _a, _wi, units) in enumerate(words):
        ref_raw.extend(units)
        unit_word.extend([gi] * len(units))
    return words, ref_raw, unit_word


def cut(raw, lo_sec, hi_sec):
    lo = max(0, int(lo_sec * RATE))
    hi = min(raw.size, int(hi_sec * RATE))
    return raw[lo:hi]


def probe_record(decoder, table, rec_path, raw_path, out_rows):
    rec = json.load(open(rec_path, encoding="utf-8"))
    if not os.path.isfile(raw_path):
        raise ValueError("audio file not found: %s" % raw_path)
    raw = np.fromfile(raw_path, dtype="<f4")
    declared = rec.get("audioSamples")
    if not declared or int(declared) != raw.size:
        raise ValueError(
            "audioSamples=%r does not match %d raw samples; refusing to guess"
            % (declared, raw.size))
    wrong_rows = [w for w in rec.get("words", []) if w.get("st") == "WRONG"]
    if not wrong_rows:
        return {"wrong": 0, "located": 0, "rows": 0}

    max_ayah = {}
    for w in rec.get("words", []):
        try:
            s, a, _i = (int(v) for v in w["key"].split(":"))
        except Exception:
            continue
        max_ayah[s] = max(max_ayah.get(s, 0), a)
    if not max_ayah:
        raise ValueError("record has no word keys to build a reference")
    words, ref_raw, unit_word = build_reference(table, max_ayah)

    toks, tss = decoder.full(raw)
    statuses, _m, _w, r2q, _nw = align_and_status(toks, ref_raw, unit_word)
    word_by_key = {}
    for gi, (s, a, wi, _u) in enumerate(words):
        word_by_key["%d:%d:%d" % (s, a, wi + 1)] = gi

    # Query-token bounds per expected ayah, from this full-session alignment.
    ayah_q = {}
    for gi, (s, a, _wi, _u) in enumerate(words):
        qis = [r2q[k] for k, owner in enumerate(unit_word)
               if owner == gi and r2q[k] >= 0]
        if not qis:
            continue
        lo, hi = ayah_q.get((s, a), (min(qis), max(qis)))
        ayah_q[(s, a)] = (min(lo, min(qis)), max(hi, max(qis)))

    # Query indices per word from the full alignment, for cut boundaries.
    word_q = {}
    for gi in range(len(words)):
        qis = [r2q[k] for k, owner in enumerate(unit_word)
               if owner == gi and r2q[k] >= 0]
        if qis:
            word_q[gi] = (min(qis), max(qis))

    rows = []
    for w in wrong_rows:
        key = w["key"]
        gi = word_by_key.get(key)
        if gi is None:
            rows.append({"key": key, "refused": "word not in reference table"})
            continue
        if gi not in word_q:
            rows.append({"key": key, "refused": "no query token aligned to word"})
            continue
        s, a, wi = words[gi][0], words[gi][1], words[gi][2]
        q0, q1 = word_q[gi]
        if q1 >= len(tss):
            rows.append({"key": key, "refused": "query boundary outside timestamps"})
            continue
        t0, t1 = float(tss[q0]), float(tss[q1])
        if t1 < t0:
            rows.append({"key": key, "refused": "non-monotonic token timestamps"})
            continue
        word_units = words[gi][3]

        # In-context control: whole ayah audio against whole ayah reference.
        ayah_bounds = ayah_q.get((s, a))
        if ayah_bounds is None:
            rows.append({"key": key, "refused": "ayah has no located audio span"})
            continue
        aq0, aq1 = ayah_bounds
        ayah_words = table.get("%d:%d" % (s, a))
        if not ayah_words:
            rows.append({"key": key, "refused": "ayah missing from word table"})
            continue
        ayah_raw = [u for wd in ayah_words for u in wd]
        ayah_uw = [j for j, wd in enumerate(ayah_words) for _ in wd]
        win_samples = cut(raw, float(tss[aq0]) - WORD_PAD_BEFORE,
                          float(tss[aq1]) + WORD_PAD_AFTER)
        win_toks, _ = decoder.clip(win_samples)
        window_st, _cov, *_ = align_and_status(
            win_toks, ayah_raw, ayah_uw, target_index=wi)

        def alone_at(lo, hi):
            clip = cut(raw, lo, hi)
            toks_c, _ = decoder.clip(clip)
            st, cov, *_ = align_and_status(
                toks_c, word_units, [0] * len(word_units), target_index=0)
            return st, round(float(cov), 3), len(clip) / RATE

        wlo, whi = t0 - WORD_PAD_BEFORE, t1 + WORD_PAD_AFTER
        alone_st, alone_cov, alone_sec = alone_at(wlo, whi)
        minus_st, minus_cov, _ = alone_at(wlo - EDGE_SHIFT, whi - EDGE_SHIFT)
        plus_st, plus_cov, _ = alone_at(wlo + EDGE_SHIFT, whi + EDGE_SHIFT)

        # Lead-in: preceding word's own located audio, capped at LEAD_CAP.
        prev_gi = gi - 1
        if (prev_gi in word_q and words[prev_gi][0] == s and words[prev_gi][1] == a):
            p0, _p1 = word_q[prev_gi]
            lead_lo = max(t0 - LEAD_CAP, float(tss[p0]) - WORD_PAD_BEFORE)
        else:
            lead_lo = max(0.0, t0 - WORD_PAD_BEFORE - LEAD_CAP)
        lead_samples = cut(raw, lead_lo, whi)
        lead_toks, _ = decoder.clip(lead_samples)
        lead_st, lead_cov, *_ = align_and_status(
            lead_toks, word_units, [0] * len(word_units), target_index=0)

        device = {k: w[k] for k in ("wu", "wsub", "wmiss", "wunits", "wt") if k in w}
        row = {
            "record": os.path.basename(rec_path),
            "key": key,
            "device": device,
            "full_context": statuses.get(gi),
            "window": window_st,
            "alone": alone_st,
            "alone_cov": alone_cov,
            "alone_minus": minus_st,
            "alone_plus": plus_st,
            "lead": lead_st,
            "stable": alone_st == minus_st == plus_st,
            "word_audio_sec": round(t1 - t0, 3),
            "cut_sec": round(alone_sec, 3),
        }
        rows.append(row)
        out_rows.append(row)
    return {"wrong": len(wrong_rows), "rows": rows}


def summarize(rows, out_rows):
    located = [r for r in out_rows]
    refused = [r for r in rows if "refused" in r]
    print("Rows refused: %d" % len(refused))
    for r in refused[:8]:
        print("  %-9s %s" % (r["key"], r["refused"]))
    if not located:
        return
    print("\nLocated WRONG words: %d" % len(located))
    print("  window (ayah control): %s" % dict(Counter(r["window"] for r in located)))
    print("  alone                : %s" % dict(Counter(r["alone"] for r in located)))
    print("  lead                 : %s" % dict(Counter(r["lead"] for r in located)))
    print("  alone stable under +/-200 ms edges: %d/%d (%.0f%%)"
          % (sum(1 for r in located if r["stable"]), len(located),
             100.0 * sum(1 for r in located if r["stable"]) / len(located)))
    matrix = Counter((r["window"], r["alone"]) for r in located)
    print("\n  window -> alone matrix:")
    for (a, b), n in sorted(matrix.items()):
        print("    %-8s -> %-8s %d" % (a, b, n))
    if refused:
        print("\n  Note: refused rows have no audio span; they are not counted above.")


def main():
    ap = argparse.ArgumentParser(description=__doc__,
                                 formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--session", action="append", required=True,
                    metavar="RECORD=RAW", help="session JSON and its raw f32le audio")
    ap.add_argument("--out", help="write located rows as JSON")
    args = ap.parse_args()

    table = json.load(open(WORD_TABLE, encoding="utf-8"))
    decoder = Decoder()
    out_rows, refused_rows = [], []
    for spec in args.session:
        if "=" not in spec:
            raise SystemExit("--session wants RECORD=RAW, got %r" % spec)
        rec_path, raw_path = spec.split("=", 1)
        try:
            result = probe_record(decoder, table, rec_path, raw_path, out_rows)
        except Exception as e:
            print("REFUSED %s: %s" % (os.path.basename(rec_path), e), file=sys.stderr)
            continue
        print("record %s: %d WRONG, %d rows"
              % (os.path.basename(rec_path), result["wrong"], len(result["rows"])))
        refused_rows.extend(r for r in result["rows"] if "refused" in r)
    all_rows = [r for r in out_rows] + refused_rows
    summarize(all_rows, out_rows)
    if args.out:
        with open(args.out, "w", encoding="utf-8") as f:
            json.dump({"rows": all_rows}, f, ensure_ascii=False, indent=2)
        print("\nwrote %s" % args.out)
    return 0


if __name__ == "__main__":
    sys.exit(main())
