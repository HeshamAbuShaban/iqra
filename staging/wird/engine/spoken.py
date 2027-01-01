"""SpokenText — the dhikr, written in the sounds the recogniser emits.

Iqra's single most expensive lesson: the text table and the model did not
share an alphabet, so coverage was 0.00 on every attempt and months went
into tuning a pipeline that could never have worked. The fix was to stop
comparing *text* to *sounds* and to explode both into one unit inventory.

Here that lesson is a rule, not a comment: no dhikr reaches the aligner
except through ``to_units()``, and ``SpokenText`` carries the id of the
alphabet it was built with. Mixing alphabets is a hard error, not a subtle
accuracy drop.

The letter map in this file is a **demo alphabet** (see DEMO_ALPHABET_ID).
It is enough to run the whole pipeline, the tests, and the gate with no
model installed. It is NOT a tajweed model: it does not do idgham, ikhfa,
qalqalah or madd lengths. A shipping app swaps in the table built from the
real recogniser's output units; the rest of the engine does not change.
"""
from __future__ import annotations

import re
import unicodedata
from dataclasses import dataclass

#: Marker so nobody mistakes the demo for a calibrated table.
DEMO_ALPHABET_ID = "demo-ipa-lite-v0"

#: Harakat, tanwin, shadda, sukun, and the small Quranic marks.
_DIACRITICS = re.compile(
    "[\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06DC\u06DF-\u06E8\u06EA-\u06ED\u08D3-\u08E1\u08F0-\u08F2]"
)
#: Tatweel carries no sound; format characters (RLM, LRM, ZWJ, BOM, ۞ marks
#: used as separators) are invisible. Real corpus text is full of them: the
#: Bulugh al-Marām edition used for the E1 measurements had 2,103 U+200F in
#: 1,767 records, and every one of them used to raise.
_INVISIBLE = re.compile("[\u0640\u200C\u200D\uFEFF\u200E\u200F\u061C]")

_LETTER_UNITS = {
    "ا": "a", "أ": "a", "إ": "i", "آ": "aa", "ء": "ʔ", "ؤ": "ʔu", "ئ": "ʔi",
    "ب": "b", "ت": "t", "ث": "th", "ج": "dʒ", "ح": "ħ", "خ": "x",
    "د": "d", "ذ": "dh", "ر": "r", "ز": "z", "س": "s", "ش": "ʃ",
    "ص": "sˤ", "ض": "dˤ", "ط": "tˤ", "ظ": "ðˤ", "ع": "ʕ", "غ": "ɣ",
    "ف": "f", "ق": "q", "ك": "k", "ل": "l", "م": "m", "ن": "n",
    "ه": "h", "و": "w", "ي": "j", "ى": "a", "ة": "h", "ٱ": "a",
}
_LONG_VOWEL_SOURCES = {"ا", "آ", "و", "ي", "ى", "ٱ"}

#: Ligatures and honorifics that are *spoken*. ﷺ is a single code point that a
#: person reads aloud as five words; leaving it unmapped would either raise or
#: (worse) silently delete the ṣalāh from the middle of a dhikr. Found in the
#: MIT adhkar corpus: 3 occurrences, 0 in the hadith corpus.
_EXPANSIONS = {
    "\ufdfa": "صلى الله عليه وسلم",
    "\ufdfb": "جل جلاله",
    "\u0613": "رضي الله عنه",   "\u0611": "رحمه الله",
    "\u0612": "رضي الله عنهما", "\u0614": "عليه السلام",
}


@dataclass(frozen=True)
class SpokenText:
    """A dhikr exploded to units, tagged with the alphabet it was written in."""

    units: tuple[str, ...]
    alphabet: str = DEMO_ALPHABET_ID
    #: Punctuation and numerals that were dropped because they carry no sound.
    #: Reported rather than hidden: an importer that silently eats 10% of a text
    #: is the kind of thing this project exists to refuse.
    skipped_editorial: int = 0

    def __post_init__(self) -> None:
        if not self.units:
            raise ValueError("SpokenText cannot be empty")

    def __len__(self) -> int:
        return len(self.units)

    def matches_alphabet(self, other: "SpokenText") -> bool:
        return self.alphabet == other.alphabet


def normalize(text: str) -> str:
    """Strip what carries no sound, keep what does.

    Rules, all reversible in the sense that matters (two spellings of the
    same sound must give the same units):

    * tatweel and joiners are removed;
    * harakat / tanwin / shadda / sukun are removed here, because the demo
      alphabet encodes no vowel colour. A real table keeps them;
    * alef variants collapse to ``ا`` — forcing them apart caused the
      alphabet mismatch in Iqra in the first place.

    What this function deliberately does NOT do: ta marbuta. ``ة`` is ``h``
    when the reader continues and silence when they stop, and the engine
    cannot know which happened. Keeping it as ``h`` makes a stop read as a
    misread; that is a known, documented limitation, not an accident.
    """
    for lig, expansion in _EXPANSIONS.items():
        text = text.replace(lig, f" {expansion} ")
    text = "".join(ch for ch in text if unicodedata.category(ch) != "Cf")
    text = _INVISIBLE.sub("", text)
    text = _DIACRITICS.sub("", text)
    return re.sub("[أإآٱ]", "ا", text)


def _is_editorial(ch: str) -> bool:
    """Punctuation and numerals: present in every real text, silent when read.

    Letters of another script are NOT editorial — they mean the wrong corpus or
    the wrong encoding, and must raise. That distinction was learned the hard way
    in Iqra, where an unmapped character silently produced zero coverage.
    """
    cat = unicodedata.category(ch)
    # P* punctuation, Nd numerals, So/Sk decorative marks (۞ ۩ ۞ and friends).
    return cat.startswith("P") or cat in {"Nd", "So", "Sk", "Sc"}


def to_units(text: str, alphabet: str = DEMO_ALPHABET_ID) -> SpokenText:
    """Explode one dhikr into units of ``alphabet``.

    Doubling of long vowels is a crude stand-in for madd: ``ا`` after a vowel
    becomes a second vowel unit. The demo does this so a fixture that holds
    a vowel still differs from one that does not. A calibrated table emits
    whatever its model emits, which is the only thing the aligner can
    compare against.
    """
    if alphabet != DEMO_ALPHABET_ID:
        raise ValueError(
            f"no table for alphabet {alphabet!r}; a table must be built from the "
            "recogniser's own output units before any text is aligned against it"
        )
    units: list[str] = []
    skipped = 0
    for ch in normalize(text):
        unit = _LETTER_UNITS.get(ch)
        if unit is None:
            if ch.isspace():
                continue
            if _is_editorial(ch):
                skipped += 1
                continue
            raise ValueError(f"unmapped character {ch!r} in dhikr text")
        if ch in _LONG_VOWEL_SOURCES and units and units[-1] in {"a", "i", "u"}:
            units.append(unit)  # crude madd: vowel, then its lengthening
        else:
            units.append(unit)
    return SpokenText(tuple(units), alphabet, skipped)
