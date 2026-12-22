#!/usr/bin/env python3
"""The ayat a lock move passes over are settled, not abandoned.

Measured 17 October on the user's mid-page walk: the lock went 107:1 -> 3 in one
poll, the short 107:2 was never the locked ayah, and its four words retired
UNKNOWN in a session the reciter completed. Each passed-over ayah is therefore
re-judged against its own window, and a word is credited only when it came
through whole. The catch-up can turn an UNKNOWN green; it cannot invent a red.

The first version stamped every passed-over ayah with the same arrival, the end
of the log. That gave the first one everybody's audio and the others none, and
where the reciter had really skipped, it cut the opening off the ayah they had
moved to. Now each ayah that was recited takes its own audio in turn, and one
that was not takes none.

`settle` below is that rule. It runs on stretches of the real phoneme table, with
ayat left out, and must put every recited ayah inside its own window.

Run: python3 engine/replay/jump_rejudge_parity.py
"""

import json
import os
import re
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
VM = os.path.join(ROOT, "android/app/src/main/java/com/iqra/quran/ui/PracticeViewModel.kt")
TABLE = os.path.join(ROOT, "android/app/src/main/assets/word_aligned_phonemes.json")


def function(src, sig):
    i = src.find(sig)
    if i < 0:
        return ""
    return re.sub(r"//[^\n]*", "", src[i:src.find("\n    }\n", i)])


def heard(units, audio):
    """(share of the units found in order and close together, where they end).

    A plain stand-in for the kernel's alignment, enough to tell a recited ayah
    from one that was not: UnitAlignerSeatTest executes the kernel itself."""
    best = (0.0, 0)
    for start in range(max(1, len(audio))):
        if start >= len(audio) or audio[start] != units[0]:
            continue
        n = 0
        while n < len(units) and start + n < len(audio) and audio[start + n] == units[n]:
            n += 1
        if n / len(units) > best[0]:
            best = (n / len(units), start + n)
    return best


def settle(ayat, audio, bar, shared):
    """Window start of each ayah, by the shipped rule or by one shared stamp."""
    at = 0
    out = []
    for units in ayat:
        out.append(len(audio) if shared else at)
        share, end = heard(units, audio[at:])
        if share >= bar:
            at += end
    return out


def main():
    vm = open(VM, encoding="utf-8").read()
    failures = []

    follow = function(vm, "private fun followVoiceTo(target: Int)")
    order = [follow.find(x) for x in ("stampPassedAyat(from, target)",
                                      'advanceLockTo(target, measureSpeed = false, kind = "jump")',
                                      "rejudgeJumpedAyat(from, target)")]
    if min(order) < 0 or order != sorted(order):
        failures.append("a jump does not stamp the ayat it passes, move, and then "
                        "re-judge them, in that order")

    stamp = function(vm, "private fun stampPassedAyat(from: Int, to: Int)")
    if 'ayahArrival["$activeSurah:$a"] = at' not in stamp:
        failures.append("a passed-over ayah is never stamped; ayahObs refuses an "
                        "ayah that was never visited, so the catch-up is dead code")
    if "if (al.coverage >= PASSED_AYAH_HEARD)" not in stamp or "at +=" not in stamp:
        failures.append("the passed-over ayat share one stamp again")
    if "sliceFrom = at" not in stamp:
        failures.append("the lock's evidence does not continue after the last ayah "
                        "that was heard; the target loses its opening")

    judge = function(vm, "private fun rejudgeJumpedAyat(from: Int, to: Int)")
    if "val heard = ayahObs(activeSurah, a) ?: continue" not in judge:
        failures.append("the catch-up no longer reads the ayah's own window")
    if "PhonemeMapper.judge(heard, pw)" not in judge:
        failures.append("the catch-up does not read the verdict alignment")
    if "if (al.statuses.getOrNull(i) != WordStatus.CORRECT) continue" not in judge:
        failures.append("the all-of-word promotion bar is gone")
    for banned in ("WordStatus.WRONG", "WordStatus.SKIPPED", "addAdvisory"):
        if banned in judge:
            failures.append("the catch-up contains %s - it must be CORRECT-only" % banned)

    bar = re.search(r"private const val PASSED_AYAH_HEARD = ([0-9.]+)f", vm)
    table = json.load(open(TABLE, encoding="utf-8"))
    units = lambda s, a: [u for w in table["%d:%d" % (s, a)] for u in w]
    good = bad_shared = 0
    for s, first, last, skipped in [(67, 5, 9, ()), (67, 5, 9, (7,)), (18, 65, 70, (66, 67)),
                                    (107, 1, 5, ()), (78, 6, 11, (8,))]:
        ayat = [units(s, a) for a in range(first, last + 1)]
        audio, where = [], []
        for a, u in zip(range(first, last + 1), ayat):
            where.append(len(audio) if a not in skipped else None)
            if a not in skipped:
                audio += u
        for shared in (False, True):
            starts = settle(ayat, audio, float(bar.group(1)) if bar else 0.5, shared)
            lost = sum(1 for w, st in zip(where, starts) if w is not None and st > w)
            if shared:
                bad_shared += lost
            elif lost:
                failures.append("%d ayat of %d:%d-%d lose their opening" % (lost, s, first, last))
            else:
                good += 1
    if not bad_shared:
        failures.append("one shared stamp lost nothing, so the model tests nothing")

    for line in failures:
        print("FAIL jump_rejudge_parity - " + line)
    if not failures:
        print("ok: each passed-over ayah is judged on its own audio (%d passages; one "
              "shared stamp cuts %d openings)" % (good, bad_shared))
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
