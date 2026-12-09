#!/usr/bin/env python3
"""The conjunction waw at the two lengths the shipped table itself uses.

18:52 writes `وَجَعَلْنَا` and 18:32 writes `وووَجَعَلْنَا`; 2:4 writes
`وَللَذِينَ` and 6:114 writes `وووَللَذِينَ`. Both spellings are units of the
recogniser's own alphabet and the table asserts both for the same word, so
charging one against the other accuses a reciter who said the table's own word.

The equivalence is a POST-TRACEBACK upgrade, not a matcher rule. That
distinction is measured, not stylistic: letting the pair match inside the DP
removed the same corpus accusations but shifted the traceback, producing 5 new
WRONGs on the phone's own judged windows in words that contain no conjunction.
The upgrade may only turn a charge into a match, and only for a word whose:

  1. every charge is the FIRST unit of its word;
  2. every charge is `وَ` against `وووَ` (or the reverse);
  3. every unit was paired - nothing was left unheard.

Everything else stays exactly as the shipped matcher judged it. The 2-run
`ووَ` is not in the class: it is the geminate in `بِقُووَتِ`, `عَدُووَ` and
`تَطَووَعَ`, and equating it would hide a length error.

Run:  engine/.venv-replay/bin/python engine/replay/waw_conj_parity.py
"""
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import word_verdicts as wv

ROOT = HERE.parents[1]
KT = ROOT / "android/app/src/main/java/com/iqra/quran/ml/PhonemeMapper.kt"
TEST = (ROOT / "android/app/src/test/java/com/iqra/quran/ml/"
        "PhonemeMapperWawConjTest.kt")

TAIL = ["جَ", "عَ", "ل", "نَ"]


def judged(ref, heard):
    unit_word = [0] * len(ref)
    matched, wrong, _r2q, _emit, _hits, nwords = wv.align(heard, ref, unit_word)
    return wv.statuses_from(matched, wrong, ref, unit_word, nwords)[0], sum(wrong)


def main() -> int:
    bad = []

    # 1. Both directions of the table's own inconsistency become CORRECT,
    #    and the upgrade leaves no substituted unit behind.
    v, subs = judged(["وَ"] + TAIL, ["وووَ"] + TAIL)
    if v != "CORRECT" or subs != 0:
        bad.append("the 3-run conjunction against a 1-run expectation gave %s "
                   "with %d charges; the table writes both forms of the same "
                   "word" % (v, subs))
    v, subs = judged(["وووَ"] + TAIL, ["وَ"] + TAIL)
    if v != "CORRECT" or subs != 0:
        bad.append("the 1-run conjunction against a 3-run expectation gave %s "
                   "with %d charges" % (v, subs))

    # 2. The 2-run `ووَ` is NOT in the class. It is the geminate in
    #    `بِقُووَتِ`, `عَدُووَ` and `تَطَووَعَ`; a short conjunction heard as the
    #    geminate must stay a charge. (`وووَ` is in the madd class, so the
    #    matcher already equates it with `ووَ`; that is the older, separate
    #    madd rule, and this check does not disturb it.)
    if wv.waw_conj_equivalent("ووَ", "وَ"):
        bad.append("the 2-run geminate joined the conjunction class")
    v, subs = judged(["وَ"] + TAIL, ["ووَ"] + TAIL)
    if v != "WRONG" or subs != 1:
        bad.append("the short conjunction heard as the 2-run geminate gave %s "
                   "with %d charges; the post-pass must not upgrade it" % (v, subs))

    # 3. A different consonant is still an accusation.
    v, _ = judged(["وَ"] + TAIL, ["بَ"] + TAIL)
    if v != "WRONG":
        bad.append("a different consonant against the conjunction gave %s, "
                   "not WRONG" % v)

    # 4. One more charge means the upgrade does not apply. Ten units, two
    #    charges: coverage is 8/10, exactly the 0.80 floor, so the word is
    #    WRONG and the conjunction must not rescue it.
    ref = ["وَ", "جَ", "عَ", "لَ", "اا", "مَ", "نَ", "تُ", "هُ", "رَ"]
    heard = ["وووَ", "جَ", "بَ", "لَ", "اا", "مَ", "نَ", "تُ", "هُ", "رَ"]
    v, subs = judged(ref, heard)
    if v != "WRONG" or subs != 2:
        bad.append("a word with a conjunction charge AND another charged unit "
                   "gave %s with %d charges; the upgrade must not hide the "
                   "second charge" % (v, subs))

    # 5. The table's variants are word-initial. A medial `وَ` is a consonant,
    #    not the conjunction.
    ref = ["لَ", "وَ", "جَ", "عَ", "لَ", "اا", "مَ"]
    heard = ["لَ", "وووَ", "جَ", "عَ", "لَ", "اا", "مَ"]
    v, subs = judged(ref, heard)
    if v != "WRONG" or subs != 1:
        bad.append("a MEDIAL conjunction charge was upgraded; the class is "
                   "word-initial by construction")

    # 6. The 3-run form is still advisory: a contradiction on it can only
    #    demote to UNKNOWN, never turn the word red.
    v, _ = judged(["وووَ"] + TAIL, ["بَ"] + TAIL)
    if v != "UNKNOWN":
        bad.append("a contradiction on the 3-run conjunction gave %s; it must "
                   "demote to UNKNOWN and never accuse" % v)
    if not wv.is_advisory("وووَ"):
        bad.append("the 3-run conjunction left the advisory set")

    # 7. The matcher itself stays strict. If `unit_match` ever folds the pair
    #    back in, the traceback shifts again and this check is the only thing
    #    that would notice before the corpus does.
    if wv.unit_match("وَ", "وووَ"):
        bad.append("the DP matcher folds the conjunction lengths together; the "
                   "measured path shift would return")
    if not wv.madd_equivalent("وووَ", "وووُ"):
        bad.append("the 3-run form left the generic waw madd class")
    if wv._canon("وَ") == wv._canon("وووَ"):
        bad.append("the conjunction spellings intern to one id; the equivalence "
                   "is supposed to be post-traceback only")

    # 8. Kotlin must implement the same split: WAW_CONJ for the post-pass, not
    #    in canonicalId, and the upgrade called from align.
    src = KT.read_text(encoding="utf-8")
    m = re.search(r"private val WAW_CONJ = setOf\((.*?)\)", src, re.S)
    if not m:
        bad.append("PhonemeMapper has no WAW_CONJ set")
    else:
        forms = set(re.findall(r'"([^"]+)"', m.group(1)))
        if forms != {"وَ", "وووَ"}:
            bad.append("WAW_CONJ is %s, not the table's two conjunction "
                       "spellings" % sorted(forms))
    w = re.search(r"private val WAW_MADD = setOf\((.*?)\)", src, re.S)
    if not w or "وووَ" not in set(re.findall(r'"([^"]+)"', w.group(1))):
        bad.append("the 3-run conjunction left WAW_MADD, so isMaddUnit no "
                   "longer treats it as advisory")
    c = re.search(r"private fun canonicalId\(u: String\): String \{(.*?)\n\}",
                  src, re.S)
    if not c:
        bad.append("could not read canonicalId; if it was restructured, update "
                   "this check rather than deleting it")
    elif "WAW_CONJ" in c.group(1):
        bad.append("canonicalId consults WAW_CONJ; the pair would match inside "
                   "the DP and shift the traceback")
    if "isConjunctionPair(" not in src:
        bad.append("PhonemeMapper has no isConjunctionPair post-pass")
    if not re.search(r"!\s*isConjunctionPair\(\s*flat\[k\]\s*,\s*emitted\[qi\]\s*\)",
                     src):
        bad.append("the Kotlin post-pass does not test the heard unit against "
                   "the conjunction class; the class could be defined and never "
                   "used")
    if not re.search(r"if \(charges == 0 \|\| missing \|\| !eligible\) continue",
                     src):
        bad.append("the Kotlin post-pass is not guarded by charges/missing/"
                   "eligible; it could flip a word that still has another "
                   "charge")
    t = TEST.read_text(encoding="utf-8") if TEST.is_file() else ""
    for name in ("anotherChargeKeepsTheWordAccused",
                 "medialConjunctionDoesNotQualify",
                 "geminateDoesNotAnswerShortConjunction",
                 "longConjunctionStaysUngradeable"):
        if name not in t:
            bad.append("the CI test %s is missing; the Kotlin half of this rule "
                       "would be unpinned" % name)

    if bad:
        for b in bad:
            print("FAIL:", b)
        return 1
    print("ok: only a sole word-initial conjunction charge is upgraded; the "
          "geminate, a second charge, and a medial charge all still accuse")
    return 0


if __name__ == "__main__":
    sys.exit(main())
