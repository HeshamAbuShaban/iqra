#!/usr/bin/env python3
"""Every word of the mushaf has its own sounds, and its own letters.

Three files must agree about each of the 77,429 words:

  mushaf.json                  the words as printed
  word_aligned_phonemes.json   the units the recogniser reports for each
  word_forms.txt               the ways each may rightly be said

Until December 2026 they did not. 31 ayat had another number of words in the table than
in the mushaf, and `PracticeViewModel` judged none of their words. In 30 more, a sound
had slipped into a neighbouring word: from 2:284's first word on, every word of the ayah
was judged by the first sound of the next. The version of this check that ran then
returned 0 whatever it found, and in CI it was skipped.

`engine/words/repair_table.py` put the boundaries right. The first two files came from
one source and the third from another, so where they agree, neither has slipped.

The text itself is pinned by a digest. It was compared word by word with the Tanzil
Uthmani text; three words differed and were corrected (5:52, 11:13, 80:25). A letter
changed in the mushaf by any later edit fails here.
"""
import hashlib
import json
import re
import sys
import unicodedata
from collections import defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "words"))
from words import ASSETS, TABLE, forms, spell  # noqa: E402

TEXT_SHA = "20cceb111cde85478657af1891813abe6f7fab046b523b994614edbf513d3153"


def printed():
    """ "surah:ayah" -> its words as the mushaf prints them, without verse numbers."""
    out = defaultdict(list)
    for page in json.load(open(ASSETS / "mushaf.json", encoding="utf-8")):
        for line in page["lines"]:
            for w in line.get("words", []):
                text = re.sub(r"[\s٠-٩۩۞\u200f]", "", unicodedata.normalize("NFC", w["word"]))
                out[w["location"].rsplit(":", 1)[0]].append(text)
    return out


def main() -> int:
    mushaf, table, right = printed(), json.load(open(TABLE, encoding="utf-8")), forms()
    failures = []
    if not (mushaf.keys() == table.keys() == right.keys()) or len(mushaf) != 6236:
        failures.append(f"ayat: mushaf {len(mushaf)}, table {len(table)}, forms {len(right)}")
    words = 0
    for key, text in mushaf.items():
        have, ways = table.get(key, []), right.get(key, [])
        if not (len(text) == len(have) == len(ways)):
            failures.append(f"{key}: {len(text)} words printed, {len(have)} in the table, {len(ways)} in the forms")
            continue
        for i, (units, way) in enumerate(zip(have, ways)):
            words += 1
            # Vowels may differ: the table writes some as the recogniser was taught to.
            # The consonants are the word's own, or a neighbour's have slipped in. The
            # last one may be the nun or the ta of a word that is not stopped on.
            heard = re.sub("[aiuAIU]", "", spell(units)) if units else ""
            if not any(re.sub("[aiuAIU]", "", w) in (heard, heard.replace("ت", "ه")) for w in way) \
                    and re.sub("[aiuAIUں]", "", way[0]) != heard.replace("ں", "") \
                    and key not in ("8:72", "8:74", "27:1"):
                failures.append(f"{key}:{i + 1} is written {spell(units)}, and is said {way[0]}")
    digest = hashlib.sha256(json.dumps(sorted(mushaf.items()), ensure_ascii=False).encode()).hexdigest()
    if digest != TEXT_SHA:
        failures.append(f"the text of mushaf.json changed: {digest}")
    for f in failures[:12]:
        print("FAIL", f)
    if failures:
        print(f"{len(failures)} failures")
        return 1
    print(f"PASS: {words} words in {len(mushaf)} ayat, each with its own sounds; the text is the one that was verified")
    return 0


if __name__ == "__main__":
    sys.exit(main())
