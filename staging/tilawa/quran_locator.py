"""Find where a recitation is, in the whole Quran, from the sounds alone.

This is the "search, don't only verify" question applied to Iqra's own data:
Iqra's engine is given a page and checks the words on it. This module starts
from the opposite end — a stream of sounds and no idea where it came from — and
answers "which ayah, and where in it".

Everything it reads is real:

* `android/app/src/main/assets/word_aligned_phonemes.json` — 6,236 ayat, 311,886
  units, 220 distinct ones, the same table the app ships.
* `word_checker.tokens.txt` — the tokens Tilawa v5 emits, if a caller has a
  decoded stream to look up.

The pipeline is the one Iqra's own docs argue for (`docs/WORD_ALIGNMENT_4116.md`,
`engine/retrieval.py`): **retrieve wide and cheap, then verify narrow and exact.**

1. Unit 3-grams, IDF-weighted, over every ayah. One pass over the query.
2. The best few ayat are then aligned exactly against the query, so the answer
   is a traceback, not a similarity score.

No numpy, no model, no audio: it runs anywhere, which is what makes it testable.
"""

from __future__ import annotations

import json
import math
import re
import sys
from collections import Counter, defaultdict
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parent
ASSETS = Path(__file__).resolve().parents[2] / "android" / "app" / "src" / "main" / "assets"

# The tested kernel, borrowed rather than re-derived: `wird`'s exact aligner has
# its own gate checks (a hand-rolled copy in this file measured the wrong start
# position on 85% of mid-ayah queries — the bug that made this an import).
sys.path.insert(0, str(ROOT.parent / "wird"))
from engine.aligner import best_span, ref_to_query  # noqa: E402

GRAM = 3


def load_ayat(path: Path | None = None) -> list[tuple[str, list[str]]]:
    """Every ayah as one flat unit sequence, in mushaf order."""
    source = path or (ASSETS / "word_aligned_phonemes.json")
    raw = json.loads(source.read_text(encoding="utf-8"))
    ayat: list[tuple[str, list[str]]] = []
    for key, words in raw.items():
        units = [unit for word in words for unit in word]
        if units:
            ayat.append((key, units))
    return ayat


def _grams(units: list[str]) -> list[str]:
    return ["".join(units[i : i + GRAM]) for i in range(len(units) - GRAM + 1)]


@dataclass
class Hit:
    ayah: str
    score: float      # share of the *heard* stream this ayah explains, 0..1
    recall: float     # share of the *ayah* that was rendered, 0..1
    matched: int      # units matched
    units: int        # expected units in the ayah
    heard: int        # units heard
    start: int        # where in the ayah the heard pass begins
    span: int         # heard units consumed
    retrieval: int    # rank the cheap stage gave it, 1-based


class Locator:
    """Whole-Quran locator: retrieve with 3-grams, verify with exact alignment."""

    def __init__(self, ayat: list[tuple[str, list[str]]] | None = None) -> None:
        self.ayat = ayat if ayat is not None else load_ayat()
        self.keys = [key for key, _ in self.ayat]
        self.units = [units for _, units in self.ayat]
        postings: dict[str, list[int]] = defaultdict(list)
        for index, units in enumerate(self.units):
            for gram in set(_grams(units)):
                postings[gram].append(index)
        total = len(self.units)
        # A gram in every ayah says nothing; one in three ayat is a fingerprint.
        self.idf = {g: math.log(1 + total / len(docs)) for g, docs in postings.items()}
        self.postings = postings

    # -- stage 1: cheap, wide ------------------------------------------------
    def retrieve(self, query: list[str], k: int = 8) -> list[tuple[int, float]]:
        score: dict[int, float] = defaultdict(float)
        for gram in _grams(query):
            weight = self.idf.get(gram)
            if weight is None:
                continue
            for doc in self.postings[gram]:
                score[doc] += weight
        ranked = sorted(score.items(), key=lambda kv: (-kv[1], kv[0]))
        return ranked[:k]

    # -- stage 2: exact, narrow ---------------------------------------------
    @staticmethod
    def place_in_ref(query: list[str], ref: list[str], span) -> int:
        """Where in the *ayah* the heard pass begins.

        `BestSpan.start`/`.end` index the heard stream, not the text: they say
        which sounds were used, not which words were rendered. The caller asking
        "where am I?" needs the ref side, so the span is mapped back through the
        same traceback that produced it.
        """
        piece = query[span.start : span.end]
        if not piece:
            return 0
        mapped = [j for j, q in enumerate(ref_to_query(piece, ref)) if q >= 0]
        return mapped[0] if mapped else 0

    def locate(self, query: list[str], k: int = 8, exact: int = 4) -> list[Hit]:
        """Retrieve top-`k`, verify the best `exact`, return them best-first.

        Ranking is by **how much of what was heard this ayah explains**, not by
        how much of the ayah was heard. The two are different questions and only
        one of them is localisation: a 40-unit fragment of Āyat al-Kursī matches
        its ayah almost perfectly and covers 19% of it, and scoring by the
        second number sent the answer to a short unrelated ayah (measured: the
        worst failure mode of the first version). The ayah coverage is kept in
        `recall` because *that* is the verifier's number.

        A candidate also cannot beat `min(len(query), len(ref)) / len(query)`:
        exact, cheap, and it skips most of the work.
        """
        hits: list[Hit] = []
        best = 0.0
        for rank, (doc, _cheap) in enumerate(self.retrieve(query, k=k), start=1):
            if rank > exact:
                break
            ref = self.units[doc]
            if min(len(query), len(ref)) / len(query) <= best:
                continue  # cannot beat what we already have
            span = best_span(query, ref)
            explained = span.matched / max(1, len(query))
            best = max(best, explained)
            hits.append(
                Hit(
                    ayah=self.keys[doc],
                    score=round(explained, 4),
                    recall=round(span.matched / max(1, len(ref)), 4),
                    matched=span.matched,
                    units=len(ref),
                    heard=len(query),
                    start=self.place_in_ref(query, ref, span),
                    span=span.span,
                    retrieval=rank,
                )
            )
        hits.sort(key=lambda h: (-h.score, h.retrieval))
        return hits


def reference_order(key: str) -> tuple[int, int]:
    surah, ayah = key.split(":")
    return int(surah), int(ayah)


def clean(units: list[str]) -> list[str]:
    return [u for u in units if not re.fullmatch(r"[\u06DD-\u06ED\u064B-\u0652]", u)]
