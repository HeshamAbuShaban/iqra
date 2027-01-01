"""The corpus: an ordered list of dhikr, each with its own citation.

Two rules, both borrowed from Iqra's discipline:

* **No text without a source.** Every segment carries the collection and the
  reference it came from. A dhikr with no citation cannot enter the corpus,
  because a tracker that miscounts a fabricated dhikr teaches the person
  something that is not in the Sunnah. (Iqra: "never fake data".)
* **One alphabet per corpus.** Segments may only be compared with sounds if
  they were written in the same unit inventory. Loading a corpus that mixes
  alphabets is a hard error (see spoken.py).

The order matters: adhkar of the morning and evening are said in a known
sequence, and the engine's whole job is to know how far along it the person
is.
"""
from __future__ import annotations

import json
from dataclasses import dataclass, field
from pathlib import Path

from .spoken import SpokenText, to_units

SOURCE_KINDS = ("quran", "hadith", "athar")


@dataclass(frozen=True)
class Source:
    """Where a dhikr comes from. ``reference`` is a promise, not decoration."""

    kind: str
    collection: str
    reference: str
    note: str = ""

    def __post_init__(self) -> None:
        if self.kind not in SOURCE_KINDS:
            raise ValueError(f"unknown source kind {self.kind!r}")
        if not self.collection.strip() or not self.reference.strip():
            raise ValueError("a source needs a collection and a reference")


@dataclass(frozen=True)
class Segment:
    """One dhikr: text, citation, how many times it is said."""

    id: str
    kind: str  # "dhikr" | "quran" | "dua"
    arabic: str
    source: Source
    repeat: int = 1
    spoken: SpokenText = field(init=False)
    units: tuple[str, ...] = field(init=False)

    def __post_init__(self) -> None:
        if not self.id.strip():
            raise ValueError("segment id must not be empty")
        if self.repeat < 1:
            raise ValueError(f"{self.id}: repeat must be >= 1")
        spoken = to_units(self.arabic)
        object.__setattr__(self, "spoken", spoken)
        object.__setattr__(self, "units", spoken.units)


@dataclass(frozen=True)
class Corpus:
    """Ordered dhikr sequence, e.g. أذكار الصباح."""

    id: str
    title: str
    segments: tuple[Segment, ...]

    def __post_init__(self) -> None:
        if not self.segments:
            raise ValueError("corpus is empty")
        ids = [s.id for s in self.segments]
        if len(set(ids)) != len(ids):
            raise ValueError("duplicate segment id in corpus")
        alphabet = self.segments[0].spoken.alphabet
        if any(s.spoken.alphabet != alphabet for s in self.segments):
            raise ValueError("corpus mixes alphabets; rebuild the table first")

    def __len__(self) -> int:
        return len(self.segments)

    @property
    def total_units(self) -> int:
        return sum(len(s.units) for s in self.segments)

    def at(self, index: int) -> Segment:
        return self.segments[index]

    def by_id(self, segment_id: str) -> Segment:
        for s in self.segments:
            if s.id == segment_id:
                return s
        raise KeyError(segment_id)


def load(path: str | Path) -> Corpus:
    """Read a corpus JSON file.

    Shape::

        {"id": "...", "title": "...", "segments": [
          {"id": "..", "kind": "dhikr", "arabic": "..", "repeat": 1,
           "source": {"kind": "hadith", "collection": "..", "reference": ".."}}
        ]}
    """
    raw = json.loads(Path(path).read_text(encoding="utf-8"))
    segments = tuple(
        Segment(
            id=item["id"],
            kind=item.get("kind", "dhikr"),
            arabic=item["arabic"],
            source=Source(**item["source"]),
            repeat=item.get("repeat", 1),
        )
        for item in raw["segments"]
    )
    return Corpus(id=raw["id"], title=raw["title"], segments=segments)
