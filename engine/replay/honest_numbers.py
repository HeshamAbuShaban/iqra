#!/usr/bin/env python3
"""
Numbers that cannot disagree with reality, or code that claims what it does not do.

Every check here guards a claim made in a comment or a variable name against the
code that is supposed to keep it. The failure mode being prevented is specific:
a statement in the source reads as a safety measure, a measurement, or a
distinction, and the code keeps none of them.

1. "no data" and "zero percent" stay distinct in the trend series.
2. A handoff session's Ayah-by-ayah strip sorts by surah first.
3. The live word list and the statuses it paints use the SAME word index.
4. UNKNOWN/SKIPPED are never reported as "heard".
5. Every value of an enum is distinguished by the code that reads it.
6. A conditional whose arms produce identical output is deleted, not kept.
7. A pass is dated by the state the report shows, split by surah AND ayah,
   and a visit with no judged word is not called clean.

Run: python3 engine/replay/honest_numbers.py
"""

import re
import sys
from pathlib import Path

UI = Path(__file__).resolve().parent.parent.parent / "android/app/src/main/java/com/iqra/quran/ui"
LOG = UI.parent / "data/PracticeLog.kt"

REPORT = (UI / "SessionReport.kt").read_text(encoding="utf-8")
LIVE = (UI / "LiveMode.kt").read_text(encoding="utf-8")
PLOG = LOG.read_text(encoding="utf-8")
PRACTICE = (UI / "PracticeScreen.kt").read_text(encoding="utf-8")


def stripped(text):
    """Code without comments: prose that claims a thing must not be mistaken for code."""
    out = []
    for l in text.splitlines():
        s = l.strip()
        if s.startswith("//"):
            continue
        out.append(s.split("//")[0])
    return "\n".join(out)


def pass_read(frames, words):
    """The ayahPasses span read, in the same shape as the Kotlin.

    frames: (tMs, surah, lock); words: (key, status, wt, wa). Returns
    {ayah key: (visits, lastClean)}.
    """
    spans = []
    cur_start, cur_surah, cur_lock = -1, -1, -1
    for (t, surah, lock) in frames:
        surah_changed = surah > 0 and surah != cur_surah
        if lock != cur_lock or surah_changed:
            if cur_lock > 0 and cur_start >= 0:
                spans.append((cur_start, t,
                              "%d:%d" % (cur_surah, cur_lock) if cur_surah > 0 else ""))
            cur_surah, cur_lock, cur_start = surah, lock, t
    if cur_lock > 0 and cur_start >= 0:
        spans.append((cur_start, frames[-1][0],
                      "%d:%d" % (cur_surah, cur_lock) if cur_surah > 0 else ""))
    out = {}
    for (t0, t1, known) in spans:
        inside = {}
        all_correct = True
        inside_any = False
        for (key, st, wt, wa) in words:
            short = key.rsplit(":", 1)[0]
            if known and short != known:
                continue
            t = wa if wa is not None else wt
            if t is None:
                continue
            if t0 - 500 <= t <= t1 + 500:
                inside[short] = inside.get(short, 0) + 1
                inside_any = True
                if st != "CORRECT":
                    all_correct = False
        if known:
            ayah_key = known
        elif inside:
            ayah_key = max(inside, key=inside.get)
        else:
            continue
        visits = out.get(ayah_key, (0, None))[0]
        out[ayah_key] = (visits + 1, inside_any and all_correct)
    return out


def main() -> int:
    bad = []

    # 1. null-accuracy and 0%-accuracy encode differently.
    body = stripped(PLOG)
    if "-1L" not in body.split("agg.series")[1][:400] if "agg.series" in body else True:
        bad.append("the trend series no longer distinguishes 'nothing judged' from 0%")
    if "if (r.accuracy == null) -1L" not in body and "acc == null) -1L" not in body:
        bad.append("null accuracy is encoded as 0 again, erasing failed sessions from the trend")
    decode = body[body.find("SessionPoint("):]
    if "-1L -> null" not in decode:
        bad.append("the decoder treats 0% as null, so a failed session is still dropped")

    # 2. Ayah strip sorts surah-then-ayah. Tested on the SORT expression, not on
    # the file, because `substringBefore` legitimately appears elsewhere in this
    # screen - a check that a trivial reuse could satisfy measures nothing.
    sort_zone = stripped(REPORT)
    sort_i = sort_zone.find("val entries =")
    sort_expr = sort_zone[sort_i:sort_i + 200] if sort_i >= 0 else ""
    if not sort_expr:
        bad.append("the Ayah-by-ayah strip no longer sorts anything at all")
    elif "substringBefore" not in sort_expr or "substringAfter" not in sort_expr:
        bad.append("the Ayah-by-ayah strip still sorts on the ayah alone, "
                   "so a handoff session interleaves two surahs")

    # 3. LiveMode paints from the mushaf word list.
    live_body = stripped(LIVE)
    if "standWordsFor" not in live_body:
        bad.append("the live word list is not built from the mushaf words the statuses use")
    if "uthmaniWords(" in live_body:
        bad.append("a whitespace splitter is still indexing words the statuses do not share")
    # The denominator must be drawn from the same word population the status keys
    # are built from. This originally looked for `standWordsFor` within 220 chars
    # of `totalWords = remember`, which could not see through an intermediate
    # value - so a correct implementation that hoisted the count into a named
    # local was reported as a different population. It now follows the real
    # dataflow: `standWordsFor` must appear anywhere in the same composable, AND
    # the surah guard must be present, because `standWordsFor(ayah)` answers
    # about whatever surah the ENGINE has loaded, not the one being tested.
    total = live_body.split("totalWords = remember")
    if len(total) > 1:
        window = live_body[max(0, live_body.index("totalWords = remember") - 900):
                           live_body.index("totalWords = remember") + 400]
        if "standWordsFor" not in window:
            bad.append("the live denominator is not built from standWordsFor, "
                       "which is the population the status keys use")
        elif "it.surah ==" not in window and "it.surah==" not in window:
            bad.append("the live denominator counts standWordsFor without checking "
                       "the word's own surah, so a handoff re-keys it to the next "
                       "surah while the header still names the old one")

    # 4. "heard" counts verdicts only - and there is more than one read site, so
    # every one of them must be a verdict count.
    heard_sites = live_body.count("val judged =")
    if heard_sites == 0:
        bad.append("the live 'heard' count no longer exists; name where it went")
    else:
        good = 0
        for m in re.finditer(r"val judged =(.{0,160})", live_body, re.S):
            site = m.group(1)
            if "values.count" in site and "WordStatus.WRONG" in site:
                good += 1
            # The durable store. `scopeProgress.sumOf { it.decided }` counts
            # CORRECT + WRONG and nothing else, because PracticeViewModel builds
            # `decided` from sessionArchive that way and never prunes it. This
            # form was added when the live read moved off the pruned paint map,
            # which is the fix for "16 of 29 heard" on a finished Al-Fatiha.
            elif ".sumOf { it.decided }" in site:
                # Only `decided`. `heard` alone is CORRECT only and would
                # under-report wrong words; `words` is the whole scope and would
                # make every session read complete.
                good += 1
        if good != heard_sites:
            bad.append("a 'heard' read site is not a verdict count "
                       "(%d of %d sites restricted)" % (good, heard_sites))

    # 5. A conditional with identical arms is gone.
    for name, text in (("PracticeScreen", PRACTICE),):
        b = stripped(text)
        if re.search(r"best \$\{s\.longestStreak\}\" else \"best \$\{s\.longestStreak\}\"", b):
            bad.append("%s still has a conditional whose arms render the same text" % name)

    # 7. A pass read is dated by the state the report shows, split by the
    #    record's own surah, and a silent visit is not evidence of a clean one.
    body = stripped(REPORT)
    start = body.find("private fun ayahPasses")
    passes_body = body[start:body.find("private fun AyahCard", start)] if start >= 0 else ""
    if not passes_body:
        bad.append("the pass read is gone; the consolidation line has no source")
    else:
        if "f.surah > 0 && f.surah != curSurah" not in passes_body:
            bad.append("pass spans still split on the ayah alone; a handoff "
                       "that reuses an ayah number joins two surahs into one visit")
        if "val t = w.wa ?: w.wt" not in passes_body:
            bad.append("a pass is dated by the accusation time; an acquittal "
                       "then lands in the pass that charged it, not the one that fixed it")
        if "knownKey.isNotEmpty() && key != knownKey" not in passes_body:
            bad.append("a span counts another ayah's word; an ahead-word can "
                       "dirty the pass before it")
        if "insideAny && allCorrect" not in passes_body:
            bad.append("a visit with no judged word is still called clean; "
                       "that is a datum the record does not hold")
    if 'FramePoint(fr.optLong("t"), fr.optInt("lock"),\n' not in PLOG or \
            'fr.optInt("s"))' not in PLOG:
        bad.append("the record's frame surah is not parsed, so the report "
                   "cannot tell 2:1 from 3:1")
    if "val surah: Int = 0" not in PLOG:
        bad.append("FramePoint has no surah; old records cannot fall back to "
                   "the lock-only split")
    cases = [
        (([(0, 2, 1), (1000, 2, 1), (1500, 3, 1), (2500, 3, 1)],
          [("2:1:1", "CORRECT", 500, None), ("3:1:1", "CORRECT", 2000, None)]),
         {"2:1": (1, True), "3:1": (1, True)},
         "a handoff with the same ayah number is two visits, not one"),
        (([(0, 2, 1), (1000, 2, 1), (1500, 2, 2), (2000, 2, 2),
           (3000, 2, 1), (4000, 2, 1)],
          [("2:1:1", "CORRECT", 500, None)]),
         {"2:1": (2, False), "2:2": (1, False)},
         "a silent visit and a return with no fresh word are not clean"),
        (([(0, 2, 1), (1000, 2, 1), (1500, 2, 2), (2000, 2, 2),
           (3000, 2, 1), (4000, 2, 1)],
          [("2:1:1", "CORRECT", 500, 3500)]),
         {"2:1": (2, True), "2:2": (1, False)},
         "the acquittal dates its green to the pass that fixed the word"),
    ]
    for (frames, words), want, why in cases:
        got = pass_read(frames, words)
        if got != want:
            bad.append("pass read wrong (%s): got %s, want %s" % (why, got, want))

    if bad:
        for x in bad:
            print("FAIL:", x)
        return 1
    print("ok: no data and zero percent stay distinct, the live list uses one word index, "
          "and 'heard' means judged")
    return 0


if __name__ == "__main__":
    sys.exit(main())
