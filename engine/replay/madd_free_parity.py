#!/usr/bin/env python3
"""
A free-choice madd must not decide a verdict.

~19% of madd sites (9,706 of 51,395) are free choice: the register lists several
legal lengths and the shipped table asserts only the canonical one. The matcher
already interns the LENGTHS of one bearer (`اا` == `اااا`), so a held-4 against a
held-2 matches. What it does NOT do is stop a madd unit being charged when the
reciter chose a legal NON-elongated realisation the table does not assert.

Measured on the user's own #336 device records (surah 9, 17->18, 67; 18-22
November), 16 of 96 charged substitutions were a madd unit the table expected
against a real consonant the model heard - and every one became a WRONG verdict.
The user confirms those recitations were correct. A 4/5-correct word with one
madd charge tips to WRONG (ok >= total * 0.80), so the false accusation is a
single unit wide. Madd length must never produce a verdict.

The rule, the same shape as the optional-final guard: a word whose FIRST
contradiction is on a free-choice madd bearer is demoted to UNKNOWN with an
amber MADD_FREE note. Blame removed, never added.

What must hold, and what must not:

  1. a word charged on a madd unit is flagged (so the guard can demote it);
  2. a word charged on a real consonant is NOT flagged - a real error survives;
  3. the flag fires only on the FIRST contradiction, so a word that matches its
     opening and is charged on a madd mid-word is still caught;
  4. two DIFFERENT madd bearers are not interchangeable (a 'اا' is not a 'ۥۥ');
  5. the shipped matcher still interns madd lengths (the rule must not swallow
     the equivalence it sits beside);
  6. the Kotlin guard exists, is unconditional, demotes to UNKNOWN, and emits
     its own kind - a guard that logs and forgets to remove blame is decoration.

Run: python3 engine/replay/madd_free_parity.py
"""

import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import word_verdicts as wv  # noqa: E402

UI = HERE.parent.parent / "android/app/src/main/java/com/iqra/quran/ui"
KT = (HERE.parent.parent
      / "android/app/src/main/java/com/iqra/quran/ml/PhonemeMapper.kt")


def main() -> int:
    bad = []

    # 1. a madd charge is flagged
    #    expected: ... كِ  مَ  اا  نِ  , heard the madd slot as a real consonant
    ref = ["كَ", "تَ", "اا", "مَ"]
    wrong = [False, False, True, False]
    uw = [0, 0, 0, 0]
    flag = wv.wrong_at_madd(ref, wrong, uw, 1)
    if not flag[0]:
        bad.append("a word charged on a madd unit was not flagged for demotion")

    # 2. a real consonant charge is NOT flagged - a real error must survive
    ref2 = ["كَ", "تَ", "بَ", "مَ"]
    wrong2 = [False, True, False, False]
    flag2 = wv.wrong_at_madd(ref2, wrong2, [0, 0, 0, 0], 1)
    if flag2[0]:
        bad.append("a word charged on a real consonant was flagged; a real "
                   "error would be hidden")

    # 3. only the FIRST contradiction counts: opening matches, madd mid-word
    ref3 = ["كَ", "اا", "تَ", "مَ"]
    wrong3 = [False, True, False, False]
    uw3 = [0, 0, 0, 0]
    if not wv.wrong_at_madd(ref3, wrong3, uw3, 1)[0]:
        bad.append("a madd charge after a matched opening was not caught; the "
                   "flag must read the first contradiction, not the first unit")

    # 3b. first contradiction is a real consonant, a LATER unit is madd: the
    #     word is a real error and must NOT be flagged.
    ref3b = ["كَ", "تَ", "اا", "مَ"]
    wrong3b = [False, True, True, False]
    if wv.wrong_at_madd(ref3b, wrong3b, [0, 0, 0, 0], 1)[0]:
        bad.append("a word whose first contradiction is a real consonant was "
                   "flagged because a later unit is madd; the real error would "
                   "be hidden")

    # 4. different bearers are not interchangeable
    if wv.madd_equivalent("اا", "ۥۥ"):
        bad.append("alef-madd matched waw-madd; the bearers are class-distinct")
    if not wv.madd_equivalent("اا", "اااا"):
        bad.append("two lengths of alef-madd stopped matching")

    # 5. the shipped matcher still interns madd lengths (the Kotlin default)
    kts = KT.read_text(encoding="utf-8")
    if not re.search(r"maddEquivalenceMatching:\s*Boolean\s*=\s*true", kts):
        bad.append("the shipped default is not the tolerant one; the madd "
                   "equivalence would ship inert")

    # 6. the shared Kotlin guard: exists, unconditional, demotes, and the
    #    session maps its reason to its own advisory kind.
    vm = (UI / "PracticeViewModel.kt").read_text(encoding="utf-8")
    if "al.wrongAtMadd.getOrElse(i) { false }" not in kts:
        bad.append("the shared verdict path does not read wrongAtMadd; the guard is "
                   "not wired")
    if "AdvisoryKind.MADD_FREE" not in vm:
        bad.append("the madd guard does not emit AdvisoryKind.MADD_FREE")
    # The guard block must return UNKNOWN and never WRONG (demotes_to_unknown).
    m = re.search(r"al\.wrongAtMadd\.getOrElse\(i\)\s*\{\s*false\s*\}\s*\)\s*\{(.*?)\}",
                  kts, re.S)
    if m is None:
        bad.append("could not read the madd guard block")
    else:
        body = [l.strip() for l in m.group(1).splitlines()
                if not l.strip().startswith("//")]
        body = "\n".join(body)
        if "WordStatus.UNKNOWN" not in body:
            bad.append("the madd guard does not demote to UNKNOWN")
        if "Settled(WordStatus.WRONG" in body or "s = WordStatus.WRONG" in body:
            bad.append("the madd guard writes WRONG; it must only remove blame")
    if "PhonemeMapper.Guard.MADD_FREE -> AdvisoryKind.MADD_FREE" not in vm:
        bad.append("the madd guard reason is not mapped to its advisory")
    # wrongAtMadd must be produced by align, not guessed - and the assignment
    # must fire UNCONDITIONALLY. A `false && isMaddUnit(...)` still contains the
    # substring, so a bare `in` check is satisfied by a mention (rule 11: a
    # mention is not a guard). Pin the exact statement.
    if "isMaddUnit(flat[k])" not in kts:
        bad.append("PhonemeMapper no longer produces wrongAtMadd")
    if "for ((owner, k) in firstWrong) if (isMaddUnit(flat[k])) wrongAtMadd[owner] = true" not in kts:
        bad.append("the wrongAtMadd assignment is not the unconditional "
                   "first-contradiction form; a guarded or disabled assignment "
                   "would leave the flag always false and the guard inert")

    if bad:
        for b in bad:
            print("FAIL:", b)
        return 1
    print("ok: a free-choice madd cannot decide a verdict; a real consonant "
          "charge still accuses")
    return 0


if __name__ == "__main__":
    sys.exit(main())