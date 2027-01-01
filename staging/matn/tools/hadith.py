"""Read hadith records from an open dataset and separate matn from sanad.

This is the E1 tool. It is deliberately a *heuristic with a measurement*, not a
pipeline that pretends to be right: every record it cannot split is counted and
reported, and a human sample review is part of the number (see e1_corpus.py).

Why the split matters: a tracker aligns what the student says against the matn.
The sanad is a chain of narrators that the student skips, rushes, or starts
after. If the matn still carries "حدثنا … عن … عن" the engine spends its evidence
on words nobody said.

Dataset provenance is the caller's problem: nothing here ships text.
"""
from __future__ import annotations

import json
import re
import sys
from dataclasses import dataclass, field
from pathlib import Path


def _wird_engine():
    """Import the sibling project's alphabet (the whole family's one rule)."""
    here = Path(__file__).resolve()
    for up in (here.parents[2], here.parents[3]):
        candidate = up / "wird"
        if (candidate / "engine" / "spoken.py").exists():
            sys.path.insert(0, str(candidate))
            from engine import spoken  # noqa: PLC0415

            return spoken
    raise RuntimeError(
        "wird/engine not found next to matn/ — clone them as siblings "
        "(see staging/handoff/README.md)."
    )


spoken = _wird_engine()

_DIACRITICS = re.compile(
    "[\u0610-\u061A\u064B-\u065F\u0670\u06D6-\u06DC\u06DF-\u06E8\u06EA-\u06ED\u08D3-\u08E1\u08F0-\u08F2]"
)
_TATWEEL = re.compile("[\u0640\u200C\u200D\uFEFF]")
_ARABIC_LETTER = re.compile("[\u0621-\u064A]")
_HARAKAT = re.compile("[\u064B-\u0652\u0670]")

SALAT = ["صلى الله عليه وسلم", "صلى الله عليه و سلم", "ﷺ", "صلي الله عليه وسلم"]
_MESSENGER = re.compile(r"(?:رسول\s+الله|النبي|نبي\s+الله)")
_OPENERS = "{\"“‘'««"
_CLOSERS = "}\"”’'»»"
_TAIL = re.compile(
    r"(?:رواه|أخرجه|اخرجه|متفق عليه|متفقٌ عليه|وفي رواية|وفى رواية|واللفظ|"
    r"صححه|حسنه|ضعفه|قال الحافظ|قال النووي)"
)


def strip_diacritics(text: str) -> str:
    return _TATWEEL.sub("", _DIACRITICS.sub("", text))


def normalize_letters(text: str) -> str:
    """Fold spelling variants so two copies of the same matn compare equal."""
    t = strip_diacritics(text)
    t = re.sub("[أإآٱ]", "ا", t)
    t = t.replace("ى", "ي").replace("ة", "ه")
    t = re.sub(r"[^\w\s]", " ", t)
    return re.sub(r"\s+", " ", t).strip()


def harakat_coverage(text: str) -> tuple[int, int]:
    """(letters, letters carrying a haraka) — the diacritics metric."""
    letters = len(_ARABIC_LETTER.findall(text))
    marked = sum(
        1
        for i, ch in enumerate(text[:-1])
        if _ARABIC_LETTER.match(ch) and _HARAKAT.match(text[i + 1])
    )
    return letters, marked


@dataclass
class Split:
    matn: str
    sanad: str
    method: str  # "quoted" | "marker" | "none"
    residue: int = 0  # narrator words left inside the matn (cheap quality proxy)


@dataclass
class Record:
    collection: str
    id_in_book: int
    chapter_id: int
    arabic: str
    split: Split
    units: tuple[str, ...] = field(default_factory=tuple)

    @property
    def ok(self) -> bool:
        return self.split.method != "none"


def _clean_span(text: str) -> str:
    t = text.strip(" :،.-–—\u00a0\t\n")
    for s in SALAT:
        t = t.replace(s, " ")
    t = re.sub(r"^\s*[:\-–—]+\s*", "", t)
    return re.sub(r"\s+", " ", t).strip()


_RESIDUE_WORDS = ("رضي الله عنه", "رحمه الله", "حدثنا", "أخبرنا", "عن أبيه", "متفق عليه")


def _residue(matn: str) -> int:
    plain = strip_diacritics(matn)
    return sum(plain.count(w) for w in _RESIDUE_WORDS)


def split_matn(arabic: str) -> Split:
    """Best-effort separation of the Prophet's words from the chain around them.

    Order of preference, each step more reliable than the next:

    1. **Quoted matn** — `{ … }`, `"…"`, `“…”`. These datasets mark the matn with
       quotes in Bulugh al-Maram, Riyad al-Salihin and the forties; when both ends
       are present the split is exact and needs no linguistics.
    2. **Messenger marker** — take the LAST `رسول الله`/`النبي`, cut after it, trim
       the salawat. Bukhari-style isnads put the Prophet's words after his name,
       so the last marker is the right one.
    3. **No split** — reported, never guessed.
    """
    text = arabic.strip()
    if not text:
        return Split("", "", "none")

    opens = [i for i in (text.find(ch) for ch in _OPENERS) if i != -1]
    if opens:
        start = min(opens) + 1
        tails = [i for i in (text.find(ch, start) for ch in _CLOSERS) if i != -1]
        if tails:
            end = min(tails)
            matn = _clean_span(text[start:end])
            sanad = _clean_span(text[: min(opens)])
            if len(matn) > 15:
                return Split(matn, sanad, "quoted", _residue(matn))

    stripped = strip_diacritics(text)
    last = None
    for m in _MESSENGER.finditer(stripped):
        last = m
    if last is not None:
        after = last.end()
        window = stripped[after : after + 60]
        skip = 0
        for s in SALAT:
            idx = window.find(strip_diacritics(s))
            if idx != -1:
                skip = max(skip, idx + len(strip_diacritics(s)))
        if skip == 0:
            colon = re.search(r"[:،]|قال|يقول", window)
            skip = colon.end() if colon else 0
        matn = text[after + skip :]
        tail = _TAIL.search(strip_diacritics(matn))
        if tail:
            matn = matn[: tail.start()]
        matn = _clean_span(matn)
        sanad = _clean_span(text[: last.start()])
        if len(matn) > 15:
            return Split(matn, sanad, "marker", _residue(matn))

    return Split("", "", "none")


def load_book(path: str | Path, collection: str) -> list[Record]:
    raw = json.loads(Path(path).read_text(encoding="utf-8"))
    out: list[Record] = []
    for h in raw["hadiths"]:
        arabic = h.get("arabic") or ""
        split = split_matn(arabic)
        rec = Record(
            collection=collection,
            id_in_book=h.get("idInBook", 0),
            chapter_id=h.get("chapterId", -1),
            arabic=arabic,
            split=split,
        )
        if split.matn:
            try:
                rec.units = spoken.to_units(split.matn).units
            except ValueError:
                rec.units = ()
        out.append(rec)
    return out


BOOKS = {
    "nawawi40": ("forties/nawawi40.json", "الأربعون النووية"),
    "bulugh_almaram": ("other_books/bulugh_almaram.json", "بلوغ المرام"),
    "riyad_assalihin": ("other_books/riyad_assalihin.json", "رياض الصالحين"),
    "bukhari": ("the_9_books/bukhari.json", "صحيح البخاري"),
}


def load(name: str, data_dir: str | Path) -> list[Record]:
    rel, collection = BOOKS[name]
    return load_book(Path(data_dir) / "db" / "by_book" / rel, collection)
