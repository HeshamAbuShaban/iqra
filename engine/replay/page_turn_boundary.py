#!/usr/bin/env python3
"""
A page turn arms the next surah only on the page that OPENS it.

`onUserPageTurn` is scenario 3: swiping onto the next surah says "I am moving
on", and after a few idle seconds the lock follows. The test for it has been
wrong twice, in opposite directions.

First it asked whether the page held ANY later surah. 51 of the 604 pages carry
two surahs - 106 holds 4:176 and 5:1 - so a reciter finishing surah 4 swiped
onto a page that CONTINUES it and the app armed 5:1.

Then it asked whether the page held NO word of the current surah. That is true
of every page of every other surah, including the ones behind: a reciter in
surah 3 who turned back to look at surah 2 armed surah 4, and the idle follow
carried the lock there.

The rule has to name the page it means: the one carrying the next surah's first
ayah, and nothing of this one. All three rules are run below over the real
layout, from every surah to every page.

Run: python3 engine/replay/page_turn_boundary.py
"""

import json
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
VM = HERE.parent.parent / "android" / "app" / "src" / "main" / "java" / "com" / "iqra" / "quran" / "ui" / "PracticeViewModel.kt"
MUSHAF = HERE.parent.parent / "android" / "app" / "src" / "main" / "assets" / "mushaf.json"


def layout():
    """page number -> the (surah, verse) pairs printed on it."""
    pages = {}
    for page in json.load(open(MUSHAF, encoding="utf-8")):
        ayat = set()
        for line in page["lines"]:
            if line.get("type") != "text":
                continue
            for w in line["words"]:
                s, v = w["location"].split(":")[:2]
                ayat.add((int(s), int(v)))
        if ayat:
            pages[page["page"]] = ayat
    return pages


def later_surah(ayat, current):
    return any(s > current for s, _ in ayat)


def not_this_surah(ayat, current):
    return all(s != current for s, _ in ayat)


def opens_the_next(ayat, current):
    return not_this_surah(ayat, current) and (current + 1, 1) in ayat


def false_arms(rule, pages):
    """Turns that arm the next surah on a page that does not open it."""
    wrong = []
    for current in range(1, 114):
        for page, ayat in pages.items():
            here = any(s == current for s, _ in ayat)
            opens = (current + 1, 1) in ayat and not here
            if rule(ayat, current) and not opens:
                wrong.append((current, page))
    return wrong


def main() -> int:
    src = VM.read_text(encoding="utf-8")
    bad = []

    fn = src[src.find("fun onUserPageTurn("):]
    fn = fn[:fn.find("\n    }\n")]
    if not re.search(
        r"val opensNewSurah = currentSurah !in surahsOnPage &&\s*"
        r"wordsOnPage\.any \{ it\.surah == currentSurah \+ 1 && it\.verse == 1 \}", fn):
        bad.append("onUserPageTurn does not require the page to open the next "
                   "surah and to hold nothing of the current one")
    code = re.sub(r"//[^\n]*", "", fn)
    if not re.search(r"if \(opensNewSurah[^{]*\{\s*intentHandoffAyah = activeSurah \+ 1", code):
        bad.append("the intent is not armed from that test")

    pages = layout()
    for name, rule in [("holds a later surah", later_surah),
                       ("holds nothing of this surah", not_this_surah)]:
        wrong = false_arms(rule, pages)
        print("note: '%s' arms wrongly on %d of %d turns (first: in surah %d, page %d)"
              % (name, len(wrong), 113 * len(pages), *wrong[0]) if wrong else
              "note: '%s' never arms wrongly" % name)
        if not wrong:
            bad.append("the rule '%s' measured as safe, so this check guards "
                       "nothing against it" % name)
    wrong = false_arms(opens_the_next, pages)
    if wrong:
        bad.append("the shipped rule arms on a page that does not open the next "
                   "surah: %s" % wrong[:3])
    # And it must still work: every surah whose successor opens on a page of its
    # own has to be able to arm it.
    reachable = sum(1 for s in range(1, 114)
                    if any(opens_the_next(a, s) for a in pages.values()))
    alone = sum(1 for s in range(1, 114)
                if any((s + 1, 1) in a and all(x != s for x, _ in a) for a in pages.values()))
    if reachable != alone or reachable == 0:
        bad.append("the shipped rule reaches %d next surahs of %d" % (reachable, alone))

    if bad:
        for b in bad:
            print("FAIL:", b)
        return 1
    print("ok: only the page that opens the next surah arms it (%d surahs)" % reachable)
    return 0


if __name__ == "__main__":
    sys.exit(main())
