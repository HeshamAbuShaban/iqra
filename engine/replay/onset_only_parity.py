#!/usr/bin/env python3
"""
A lone word-onset contradiction must not accuse.

The user confirmed `67:15:9` (`مَنَاكِبِهَا`) was recited correctly. In three
of five #384 sessions the engine charged only its first unit - with three
different heard tokens (`اا`, `هَ`, `وَ`) - while the other six units matched
every time. On the #393 record a first-unit-only charge appears again and
`67:15:9` is UNKNOWN.

The rule: when a word's WRONG has exactly ONE substituted unit, that unit is
the word's first, and no unit of the word is missed, demote to UNKNOWN and
record ONSET_ONLY. Blame removed, never added. A contradiction later in the
word, a second substitution, or a missed unit still accuses. No setting: this
is a class the recogniser cannot represent, not a reciter preference.

What must hold, and what must not:

  1. a word whose only charge is its first unit is flagged;
  2. a single charge later in the word is NOT flagged;
  3. a first-unit charge plus a second substitution is NOT flagged;
  4. a first-unit charge plus a missed unit is NOT flagged;
  5. an unaffected word is not flagged;
  6. the Python mirror still sees the aligned 67:15:9 shape as WRONG before
     the demotion flag fires;
  7. the Kotlin guard reads wrongAtWordStart + wordSubstituted == 1 +
     wordMissed == 0, is unconditional, demotes to UNKNOWN, emits ONSET_ONLY,
     never writes WRONG, and sits before the wrong streak and archive;
  8. ONSET_ONLY is a real AdvisoryKind with strings in both languages and
     never counts as a verdict.

Run: python3 engine/replay/onset_only_parity.py
"""

import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import word_verdicts as wv  # noqa: E402

ROOT = HERE.parent.parent
UI = ROOT / "android/app/src/main/java/com/iqra/quran/ui"
ADVISORY = (UI / "Advisory.kt").read_text(encoding="utf-8")
VM = (UI / "PracticeViewModel.kt").read_text(encoding="utf-8")
STR_EN = (ROOT / "android/app/src/main/res/values/strings.xml").read_text(encoding="utf-8")
STR_AR = (ROOT / "android/app/src/main/res/values-ar/strings.xml").read_text(encoding="utf-8")


def flag(query, ref, unit_word):
    matched, wrong, r2q, _ew, _hits, nwords = wv.align(query, ref, unit_word)
    return (
        wv.wrong_only_at_onset(wrong, r2q, unit_word, nwords),
        wv.statuses_from(matched, wrong, ref, unit_word, nwords),
    )


def main() -> int:
    bad = []

    # 1. 67:15:9 shape: 7 units, first unit replaced, six match.
    ref = ["مَ", "نَ", "اا", "كِ", "بِ", "هَ", "اا"]
    uw = [0] * len(ref)
    f, st = flag(["وَ"] + ref[1:], ref, uw)
    if not f[0]:
        bad.append("a lone first-unit charge was not flagged for demotion")
    if st.get(0) != "WRONG":
        bad.append("the pre-guard alignment no longer calls the 67:15:9 shape "
                   "WRONG; this check is testing the wrong layer (%r)" % (st,))

    # 2. single charge later in the word: real error survives
    ref2 = ["كَ", "تَ", "بَ", "مَ", "نَ", "رَ"]
    f2, st2 = flag(["كَ", "تَ", "شَ", "مَ", "نَ", "رَ"], ref2, [0] * len(ref2))
    if f2[0]:
        bad.append("a single mid-word charge was flagged; a real error would be hidden")
    if st2.get(0) != "WRONG":
        bad.append("the mid-word single-charge case is no longer WRONG before the guard")

    # 3. first-unit charge plus a second substitution: NOT flagged
    wrong = [True, True, False, False, False, False, False]
    r2q = list(range(len(wrong)))
    f3 = wv.wrong_only_at_onset(wrong, r2q, [0] * len(wrong), 1)[0]
    if f3:
        bad.append("a first-unit charge plus a second substitution was flagged; "
                   "a real error would be hidden")

    # 4. first-unit charge plus a missed unit: NOT flagged
    wrong4 = [True, False, False, False]
    r2q4 = [0, -1, 2, 3]
    f4 = wv.wrong_only_at_onset(wrong4, r2q4, [0] * 4, 1)[0]
    if f4:
        bad.append("a first-unit charge plus a missed unit was flagged; "
                   "removing blame would hide the gap")

    # 5. unaffected word: not flagged
    if wv.wrong_only_at_onset([False] * 5, [0, 1, 2, 3, 4], [0] * 5, 1)[0]:
        bad.append("an unaffected word was flagged")

    # 6. Shared Kotlin guard wiring: exact condition, unconditional, demotes,
    #    and the session maps its reason to its own advisory kind.
    mapper = (ROOT / "android/app/src/main/java/com/iqra/quran/ml/PhonemeMapper.kt").read_text(encoding="utf-8")
    guard = re.search(
        r"if \(al\.wrongAtWordStart\.getOrElse\(i\) \{ false \} &&\s*"
        r"al\.wordSubstituted\.getOrElse\(i\) \{ 0 \} == 1 &&\s*"
        r"al\.wordMissed\.getOrElse\(i\) \{ 0 \} == 0\s*\) \{(.*?)\}",
        mapper, re.S)
    if guard is None:
        bad.append("PhonemeMapper.kt: the ONSET_ONLY guard is missing or "
                   "its condition changed; it must require wrongAtWordStart, "
                   "wordSubstituted == 1, and wordMissed == 0")
    else:
        body = "\n".join(l.strip() for l in guard.group(1).splitlines()
                         if not l.strip().startswith("//"))
        if "WordStatus.UNKNOWN" not in body:
            bad.append("the ONSET_ONLY guard does not demote to UNKNOWN")
        if "Settled(WordStatus.WRONG" in body or "s = WordStatus.WRONG" in body:
            bad.append("the ONSET_ONLY guard writes WRONG; it must only remove blame")
        if "Guard.ONSET_ONLY" not in body:
            bad.append("the ONSET_ONLY guard does not identify its own guard")
        if "ReaderPrefs" in mapper[guard.start():guard.end()]:
            bad.append("the ONSET_ONLY guard is behind a setting; it must be "
                       "unconditional because the class is unrepresentable")
    if "PhonemeMapper.Guard.ONSET_ONLY -> AdvisoryKind.ONSET_ONLY" not in VM:
        bad.append("the ONSET_ONLY guard does not emit its own advisory kind")
    if "else -> defend(WordStatus.WRONG, al, i, waqfStop, optionalFinal, qalqalahEnabled, unanchored)" not in mapper:
        bad.append("the second listener bypasses the ONSET_ONLY guard")
    if VM.find("AdvisoryKind.ONSET_ONLY") >= 0:
        if VM.index("AdvisoryKind.ONSET_ONLY") >= VM.index("wrongStreak[key] = streak"):
            bad.append("AdvisoryKind.ONSET_ONLY is not before the wrong streak")
        if VM.index("AdvisoryKind.ONSET_ONLY") >= VM.index("archiveVerdict(key, s)"):
            bad.append("AdvisoryKind.ONSET_ONLY is not before archiveVerdict")
    else:
        bad.append("PracticeViewModel.kt: AdvisoryKind.ONSET_ONLY is not called")
    if "ONSET_ONLY(" not in ADVISORY:
        bad.append("AdvisoryKind.ONSET_ONLY is missing from Advisory.kt")
    if 'name="advisory_onset_only"' not in STR_EN:
        bad.append("values/strings.xml has no advisory_onset_only")
    if 'name="advisory_onset_only"' not in STR_AR:
        bad.append("values-ar/strings.xml has no advisory_onset_only")
    if "WordStatus" in ADVISORY:
        bad.append("Advisory.kt names WordStatus; advisories are not verdicts")

    if bad:
        for b in bad:
            print("FAIL:", b)
        return 1
    print("ok: a lone word-onset contradiction is demoted to UNKNOWN + ONSET_ONLY; "
          "a later or additional contradiction still accuses")
    return 0


if __name__ == "__main__":
    sys.exit(main())
