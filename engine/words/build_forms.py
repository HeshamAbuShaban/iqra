#!/usr/bin/env python3
"""Write `word_forms.txt`: every way each word of the mushaf may rightly be said.

    python3 engine/words/build_forms.py path/to/ref-v3.json

A word has one spelling and several right sounds. `رَحْمَةً` ends in "-tan" when the
reader goes on and in "-ah" when he stops; `ٱلَّذِينَ` loses its first sound when it is
joined to what came before. The phoneme table holds one of them.

The source is Tilawa's reference (MIT, github.com/yazinsai/tilawa,
packages/tilawa-core/assets/ref-v3.json), which was made from the Tanzil text and not
from our table. So it also serves to check the table: see `repair_table.py`.

The output has one line per ayah, an empty line between surahs, `|` between words and `/` between the forms
of a word. The words are the mushaf's: where `mushaf.json` prints two words as one,
their forms are joined. The first form is the word as said inside the ayah, or, for the
last word, as stopped on; that one is always followed by the word as joined to the next
ayah. Any form may also drop a final short vowel, and that is not written out.

One letter or vowel is one character. Long vowels are A I U, short ones a i u, and `ں`
is a nun hidden in the nose.
"""
import hashlib
import json
import sys
from collections import defaultdict
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[2] / "android/app/src/main/assets"
OUT = ASSETS / "word_forms.txt"
SOURCE_SHA = "9e9cdfa8e6cf394306b0980d9a0db33040aa187fbb1ad2c797271eaf555ed077"
SHORT = "aiu"


def mushaf_words():
    """(surah, ayah) -> the words as the mushaf prints them."""
    words = defaultdict(list)
    for page in json.load(open(ASSETS / "mushaf.json", encoding="utf-8")):
        for line in page["lines"]:
            for w in line.get("words", []):
                s, a, _ = map(int, w["location"].split(":"))
                words[s, a].append(w["word"])
    return words


def forms_of(ayah):
    """The forms of each word of one ayah, the usual one first."""
    said = ayah["p"].split("|")
    out = []
    for i, usual in enumerate(said):
        others = list(ayah["waqf"][i])                    # stopped on
        if i == 0 and ayah["w"][0].startswith("ٱ") and usual[0] == "ء":
            others.append(usual[2:])                      # joined to the ayah before
        forms = [usual]
        if i == len(said) - 1 and ayah["we"] != usual:
            forms.append(ayah["we"])                      # joined to the ayah after
        for f in others:
            # Left out: the usual form less its final short vowel, which any word may
            # drop, and the usual form with sounds added.
            if f not in forms and not f.startswith(usual) and not (usual[-1] in SHORT and f == usual[:-1]):
                forms.append(f)
        out.append(forms)
    return out


def printed_as_one(text):
    """True when the mushaf file holds two words in one place."""
    return len([w for w in text.split() if any("\u0621" <= c <= "\u064a" or c == "\u0671" for c in w)]) > 1


def main() -> int:
    raw = Path(sys.argv[1]).read_bytes()
    if hashlib.sha256(raw).hexdigest() != SOURCE_SHA:
        print("this is not the ref-v3.json the asset was made from; check it before going on")
        return 1
    mushaf = mushaf_words()
    lines = []
    for ayah in json.loads(raw)["ayahs"]:
        key = ayah["s"], ayah["a"]
        words = forms_of(ayah)
        printed = mushaf[key]
        # Four ayat print two words in one place: 2:181, 8:6, 13:37 and 37:130.
        for i, text in enumerate(printed):
            if len(words) > len(printed) and printed_as_one(text):
                first, second = words[i], words.pop(i + 1)
                words[i] = [first[0] + f for f in second]
        assert len(words) == len(printed), key
        if ayah["a"] == 1 and lines:
            lines.append("")
        lines.append("|".join("/".join(w) for w in words))
    OUT.write_text("\n".join(lines) + "\n", encoding="utf-8")
    lines = [l for l in lines if l]
    n = sum(len(l.split("|")) for l in lines)
    print(f"{OUT.name}: {len(lines)} ayat, {n} words, {sum(l.count('/') for l in lines)} further forms")
    return 0


if __name__ == "__main__":
    sys.exit(main())
