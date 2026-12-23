"""What the word files say, and how the recogniser's units spell plain sounds."""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "android/app/src/main/assets"
TABLE = ASSETS / "word_aligned_phonemes.json"
FORMS = ASSETS / "word_forms.txt"

HARAKAT = {"َ": "a", "ُ": "u", "ِ": "i"}
LONG = {"a": "A", "u": "U", "i": "I"}


def plain(unit):
    """One unit of the current recogniser as plain sounds. A letter held or doubled is
    one letter; the marks for qalqalah, imala and a softened hamza are not sounds."""
    if unit[0] in "اـ":
        return "A"
    if unit[0] == "ۥ":
        return "U"
    if unit[0] == "ۦ":
        return "I"
    if unit == "ٲ":
        return "ءa"                 # 41:44, the second hamza, softened
    if unit[0] == "۾":
        return "م"
    out = last = ""
    for c in unit:
        if c in HARAKAT:
            out += HARAKAT[c]
        elif c not in "ڇ۪ۜ" and c != last:
            out += c
            last = c
    return out + ("a" if unit == "ر۪" else "")


def spell(units):
    """A word's units as one plain string: a vowel and its lengthening are one sound."""
    out = ""
    for u in units:
        p = plain(u)
        if p[0] in "AIU" and out and LONG.get(out[-1]) == p[0]:
            out = out[:-1]
        out += p
    return out


def forms():
    """ "surah:ayah" -> for each word, its forms, the usual one first."""
    return {f"{s}:{a}": [w.split("/") for w in line.split("|")]
            for s, surah in enumerate(FORMS.read_text(encoding="utf-8").split("\n\n"), 1)
            for a, line in enumerate(surah.strip().split("\n"), 1)}
