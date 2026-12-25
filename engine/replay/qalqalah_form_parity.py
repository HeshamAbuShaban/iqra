#!/usr/bin/env python3
"""
A marked qalqalah answered by the same letter's plain form must not accuse.

The shipped table asserts the MARKED qalqalah unit (a letter carrying U+0687
TCHEHEH, e.g. `قڇ`/`بڇ`/`جڇ`/`دڇ`/`طڇ`). The phoneme recogniser often answers
with the SAME letter's plain vowelled form (`قَ`, `بَ`, ...). On the reference
corpus (tajweed_sites.py) that shape is 59 of 2,115 charges, zero added; the
uniform detail is in docs/TAJWEED_AND_MEMORISATION.md §8.2. The word is not
evidence of a mistake; it is the recogniser failing to hear the bounce inside
an otherwise-passing word.

Rule, same family shape as MADD_FREE: when a charged unit's expectation is a
MARKED qalqalah unit and the emission that answered it carries the same letter
body WITHOUT the mark, remove the blame, write an amber QALQALAH_FORM note,
never add blame. A different letter body still accuses.

What must hold, and what must not:

  1. a marked qalqalah answered by the same letter's plain form is flagged;
  2. a marked qalqalah answered with the same body and a different harakah is
     flagged (the body test strips trailing harakah/tanwin/sukun);
  3. a marked qalqalah answered by a DIFFERENT letter body is NOT flagged -
     a real error survives; a nearby substitution still accuses;
  4. an UNMARKED expectation is never flagged; a plain letter answered plainly
     is not this class;
  5. a marked qalqalah answered by a marked qalqalah is NOT flagged;
  6. a charge mid-word is caught, not only a first-unit charge;
  7. the Kotlin guard exists, reads the flag, is gated by a CONSUMED setting
     (qalqalahFormNeverAccuses / recNoQalqalahForm), demotes to UNKNOWN, emits
     QALQALAH_FORM, and never writes WRONG;
  8. `wrongAtQalqalahForm` is produced by `align`, unconditionally, from the
     same traceback, using the marked test (a mention is not a guard);
  9. `QALQALAH_FORM` is a real AdvisoryKind, never counted as a verdict.

Run: python3 engine/replay/qalqalah_form_parity.py
"""

import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import word_verdicts as wv  # noqa: E402

ROOT = HERE.parent.parent
UI = ROOT / "android/app/src/main/java/com/iqra/quran/ui"
KT = ROOT / "android/app/src/main/java/com/iqra/quran/ml/PhonemeMapper.kt"
ADVISORY = (UI / "Advisory.kt").read_text(encoding="utf-8")
VM = (UI / "PracticeViewModel.kt").read_text(encoding="utf-8")
PREFS = (UI / "ReaderPrefs.kt").read_text(encoding="utf-8")
SETTINGS = (UI / "SettingsScreen.kt").read_text(encoding="utf-8")

# The five tajweed qalqalah letters as marked units, as the table carries them.
QALQ = ["قڇ", "بڇ", "جڇ", "دڇ", "طڇ"]


def flag(query, ref, uw):
    matched, wrong, r2q, emit_word, hits, nwords = wv.align(query, ref, uw)
    return wv.wrong_at_qalqalah_form(ref, wrong, r2q, query, uw, nwords)


def main() -> int:
    bad = []

    # 1. marked qalqalah answered by same letter's plain form
    for marked in QALQ:
        plain = marked.replace(wv.QALQ_MARK, "") + "َ"
        if not flag([plain], [marked], [0])[0]:
            bad.append("marked qalqalah %r answered by plain %r was not flagged"
                       % (marked, plain))

    # 2. same body, different harakah
    if not flag(["قِ"], ["قڇ"], [0])[0]:
        bad.append("marked qalqalah answered by same body + different harakah "
                   "was not flagged; the body test must strip trailing marks")

    # 3. different letter body still accuses; nearby substitution not hidden
    if flag(["بَ"], ["قڇ"], [0])[0]:
        bad.append("a different letter body was flagged; a real error would be hidden")
    if flag(["طڇ"], ["قڇ"], [0])[0]:
        bad.append("a marked nearby substitution was flagged; a real error would be hidden")

    # 4. unmarked expectation never flagged
    if flag(["قَ"], ["قَ"], [0])[0]:
        bad.append("an unmarked expectation was flagged; nothing was charged")
    if flag(["قِ"], ["قَ"], [0])[0]:
        bad.append("an unmarked qalqalah letter with a vowel change was flagged; "
                   "not the marked-qalqalah class")

    # 5. marked answered by marked not flagged
    if flag(["قڇ"], ["قڇ"], [0])[0]:
        bad.append("a marked qalqalah answered by a marked qalqalah was flagged")

    # 6. a charge mid-word is caught, not only first-unit
    ref = ["كَ", "قڇ", "تَ"]
    q = ["كَ", "قَ", "تَ"]
    if not flag(q, ref, [0, 0, 0])[0]:
        bad.append("a marked-qalqalah charge after a matched opening was not caught; "
                   "the flag must scan every charged unit, not only the first")

    # 7. QALQALAH_FORM + another real substitution -> NOT flagged; hiding a
    #    real error is worse than a false accusation.
    ref = ["قڇ", "كَ"]
    q = ["قَ", "بَ"]
    if flag(q, ref, [0, 0])[0]:
        bad.append("a marked-qalqalah charge plus another real substitution was "
                   "flagged; removing blame would hide a real error")

    # no-data / no-evidence -> never flagged; no crash
    nwords = 1
    no_data_cases = [
        ([], [], [], []),                                  # empty query
        (["قَ"], [], [-1], []),                            # empty ref
        (["قَ"], ["قڇ"], [-1], []),                        # no answering emission -> unheard
        (["قَ"], ["قڇ"], [99], []),                        # qi out of range
        (["قَ"], ["قڇ"], [], []),                          # missing ref_to_query
        (["قَ"], ["قڇ"], [0], []),                         # wrong=[] 
    ]
    for query, ref, r2q, wrong in no_data_cases:
        got = wv.wrong_at_qalqalah_form(ref, wrong, r2q, query, [0] * len(ref), nwords)
        if got != [False] * nwords:
            bad.append("no-data case flagged QALQALAH_FORM: %r -> %r" % ((query, ref, r2q, wrong), got))
    # a marked qalqalah with no emission is not QALQALAH_FORM; no-data stays no verdict
    if wv.wrong_at_qalqalah_form(["قڇ"], [False], [-1], [], [0], 1) != [False]:
        bad.append("an unheard marked qalqalah was flagged; no emission is no form to intern")

    # qalqalah_body mirrors _body: strip one trailing tail, then one mark
    if wv.qalqalah_body("قڇَ") != ("ق", True):
        bad.append("qalqalah_body did not strip trailing harakah before the mark")
    if wv.qalqalah_body("قَ") != ("ق", False):
        bad.append("qalqalah_body did not strip trailing harakah on an unmarked unit")

    # ---- Kotlin parity ----
    kts = KT.read_text(encoding="utf-8")
    if 'QALQALAH_MARK = "\\u0687"' not in kts and 'QALQALAH_MARK = "\u0687"' not in kts:
        bad.append("PhonemeMapper no longer defines U+0687 QALQALAH_MARK")
    if "private fun isQalqalahFormSubstitution" not in kts:
        bad.append("PhonemeMapper no longer has isQalqalahFormSubstitution")
    if "val wrongAtQalqalahForm = BooleanArray(m)" not in kts:
        bad.append("PhonemeMapper no longer produces wrongAtQalqalahForm")
    if "qalqalahFormCount[owner]++" not in kts:
        bad.append("PhonemeMapper no longer counts QALQALAH_FORM charges per word")
    if "wrong[j] = true" not in kts or "wordSubstituted[wordOf[j]]++" not in kts:
        bad.append("wordSubstituted counting is no longer on the wrong[j] substitution "
                   "path; wordSubstituted==qalqalahFormCount would not mean no other error")
    if not re.search(
        r"wrongAtQalqalahForm\[owner\]\s*=\s*qalqalahFormCount\[owner\] > 0 && "
        r"wordSubstituted\[owner\] == qalqalahFormCount\[owner\](?!\s*(?:\|\||&&))",
        kts, re.S,
    ):
        bad.append("wrongAtQalqalahForm is not restricted to words whose EVERY "
                   "contradiction is QALQALAH_FORM; a real substitution could be hidden")
    if re.search(r"wrongAtQalqalahForm\[owner\][^;\n]*\|\|", kts):
        bad.append("wrongAtQalqalahForm safe accounting has a trailing ||; "
                   "a real substitution could be hidden")
    if not re.search(
        r"if \(isQalqalahFormSubstitution\(flat\[k\], emitted\[qi\]\)\) "
        r"qalqalahFormCount\[owner\]\+\+(?!\s*(?:\|\||&&))",
        kts,
    ):
        bad.append("the qalqalahFormCount assignment is not the unconditional "
                   "marked-qalqalah form; a guarded/disabled assignment would "
                   "leave the flag always false and the guard inert")
    if "false && isQalqalahFormSubstitution" in kts:
        bad.append("the qalqalahFormCount assignment is disabled with false &&; "
                   "a mention is not a guard")
    if "isQalqalahFormSubstitution(flat[k], emitted[qi])" not in kts:
        bad.append("wrongAtQalqalahForm is not computed from flat[k] + the answering emission")

    # Shared verdict guard: reads the flag, is preconditioned on WRONG, and
    # demotes to UNKNOWN without adding blame.  The session consumes the
    # setting and maps the returned reason to its advisory kind.
    if "al.wrongAtQalqalahForm.getOrElse(i) { false }" not in kts:
        bad.append("the shared verdict path does not read wrongAtQalqalahForm; the guard is not wired")
    if "if (status != WordStatus.WRONG) return Settled(status, null)" not in kts:
        bad.append("the QALQALAH_FORM guard is not preconditioned on WRONG")
    if VM.index("AdvisoryKind.QALQALAH_FORM") >= VM.index("wrongStreak[key] = streak"):
        bad.append("QALQALAH_FORM is not before the wrong streak")
    if VM.index("AdvisoryKind.QALQALAH_FORM") >= VM.index("archiveVerdict(key, s)"):
        bad.append("QALQALAH_FORM is not before archiveVerdict")
    if "ReaderPrefs.qalqalahFormNeverAccuses(getApplication())" not in VM:
        bad.append("the QALQALAH_FORM guard does not consume qalqalahFormNeverAccuses; "
                   "a toggle nothing reads is a false UI")
    if "PhonemeMapper.Guard.QALQALAH_FORM -> AdvisoryKind.QALQALAH_FORM" not in VM:
        bad.append("the guard does not emit AdvisoryKind.QALQALAH_FORM")
    m = re.search(r"al\.wrongAtQalqalahForm\.getOrElse\(i\)\s*\{\s*false\s*\}\s*\)\s*\{(.*?)\}",
                  kts, re.S)
    if m is None:
        bad.append("could not read the QALQALAH_FORM guard block")
    else:
        body = "\n".join(l.strip() for l in m.group(1).splitlines()
                         if not l.strip().startswith("//"))
        if "WordStatus.UNKNOWN" not in body:
            bad.append("the QALQALAH_FORM guard does not demote to UNKNOWN")
        if "Settled(WordStatus.WRONG" in body or "s = WordStatus.WRONG" in body:
            bad.append("the QALQALAH_FORM guard writes WRONG; it must only remove blame")
        if "Settled(WordStatus.SKIPPED" in body or "s = WordStatus.SKIPPED" in body:
            bad.append("the QALQALAH_FORM guard writes SKIPPED; it must demote to UNKNOWN, "
                       "and SKIPPED (no evidence) is not UNKNOWN (no verdict on contradicted audio)")
    if "else -> defend(WordStatus.WRONG, al, i, waqfStop, optionalFinal, qalqalahEnabled, unanchored)" not in kts:
        bad.append("the second listener bypasses the QALQALAH_FORM guard")

    # AdvisoryKind + consumed pref + settings row
    if "QALQALAH_FORM" not in ADVISORY:
        bad.append("AdvisoryKind.QALQALAH_FORM is not declared")
    if "R.string.advisory_qalqalah_form" not in ADVISORY:
        bad.append("QALQALAH_FORM has no localized label resource")
    if "WordStatus" in ADVISORY:
        bad.append("AdvisoryKind references WordStatus; an advisory is not a verdict")
    if 'getBoolean("recNoQalqalahForm", true)' not in PREFS:
        bad.append("recNoQalqalahForm is not read with default true in ReaderPrefs")
    if "setQalqalahFormNeverAccuses" not in PREFS:
        bad.append("no setter for recNoQalqalahForm")
    if "ReaderPrefs.qalqalahFormNeverAccuses(ctx)" not in SETTINGS:
        bad.append("Settings does not expose/consume the QALQALAH_FORM toggle")

    if bad:
        for b in bad:
            print("FAIL:", b)
        return 1
    print("ok: a marked qalqalah answered by its plain self cannot decide a "
          "verdict; a different body still accuses")
    return 0


if __name__ == "__main__":
    sys.exit(main())
