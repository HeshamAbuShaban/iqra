"""Retrieval: which text is this person reading, out of thousands?

The adhkar tracker does not need this module: it searches a bounded forward
band over twenty dhikr. A matn collection of 1,400+ entries cannot be searched
that way — one lucky match would jump across the book — so a cheap, wide,
*coarse* search has to come first, and exact alignment second.

Design choices, each with a measurement behind it (`matn/docs/measurements/`):

* **Unit 3-grams, not words.** The whole family compares units; a word-level
  index would need a segmenter and would still be wrong on the join between two
  words («رسول الله» is one acoustic run).
* **Inverted index, no vector search.** With ~2M units for six books, posting
  lists fit in memory on a phone and answer in milliseconds. An embedding model
  would add tens of MB and a runtime dependency for a problem that is already
  solved cheaply.
* **IDF weighting.** «قال» and «الله» appear everywhere; a query that shares only
  them must not rank anything highly. Rare units are what identify a text.
* **Deterministic ties.** Same query, same order, on every machine — otherwise a
  measurement cannot be reproduced (Iqra's replay rule).
"""
from __future__ import annotations

import math
from collections import Counter, defaultdict
from dataclasses import dataclass, field

NGRAM = 3


def _grams(units: list[str], n: int = NGRAM) -> list[str]:
    if len(units) < n:
        return [" ".join(units)] if units else []
    return [" ".join(units[i : i + n]) for i in range(len(units) - n + 1)]


@dataclass(frozen=True)
class Hit:
    doc_id: str
    score: float
    shared: int

    def __repr__(self) -> str:  # pragma: no cover - debugging aid
        return f"Hit({self.doc_id}, {self.score:.3f}, {self.shared})"


@dataclass
class Index:
    """Inverted index over unit n-grams of many short documents."""

    n: int = NGRAM
    #: Grams present in more than this fraction of documents are dropped before
    #: querying. They carry no identifying signal and their posting lists are the
    #: whole cost of a query: on the E2 corpus the 3-grams «q a l», «a l l» and
    #: «l l h» appear in 20-40% of matn. Measured effect at 0.2 on 8,984 matn:
    #: the top-1 *text* is identical in 100% of 120 queries, and 88% of top-5
    #: positions are unchanged — the slip is duplicate documents swapping places,
    #: which is why the tracker keys on an occurrence id. See
    #: matn/docs/measurements/E2-RETRIEVAL.md.
    max_df_ratio: float = 0.2
    _postings: dict[str, list[tuple[str, int]]] = field(default_factory=dict, repr=False)
    _doc_bytes: dict[str, int] = field(default_factory=dict, repr=False)
    _docs: int = 0

    def prune(self) -> int:
        """Drop the grams that every document shares. Returns how many went."""
        if self.max_df_ratio >= 1.0 or not self._docs:
            return 0
        limit = max(1, int(self._docs * self.max_df_ratio))
        dead = [g for g, posts in self._postings.items() if len(posts) > limit]
        for g in dead:
            del self._postings[g]
        return len(dead)

    # ---- build ---------------------------------------------------------
    def add(self, doc_id: str, units: list[str]) -> None:
        counts = Counter(_grams(units, self.n))
        for gram, tf in counts.items():
            self._postings.setdefault(gram, []).append((doc_id, tf))
        self._doc_bytes[doc_id] = len(units)
        self._docs += 1

    def __len__(self) -> int:
        return self._docs

    def __contains__(self, doc_id: str) -> bool:
        return doc_id in self._doc_bytes

    # ---- query ---------------------------------------------------------
    def search(self, units: list[str], k: int = 5) -> list[Hit]:
        """Top-k documents by IDF-weighted shared n-grams.

        Score is the mean IDF of the query's distinct n-grams that the document
        contains, times the fraction of the query explained. Multiplying matters:
        a document that contains only the two commonest grams of the query must
        not outrank one that contains most of it.
        """
        grams = _grams(units, self.n)
        if not grams or k <= 0:
            return []
        weight = {}
        for gram in set(grams):
            df = len(self._postings.get(gram, ()))
            weight[gram] = math.log1p((self._docs + 1) / (df + 1)) if df else 0.0
        total = sum(weight.values())
        if total <= 0:
            return []

        shared: dict[str, float] = defaultdict(float)
        seen: dict[str, int] = defaultdict(int)
        for gram in set(grams):
            for doc_id, _tf in self._postings.get(gram, ()):
                shared[doc_id] += weight[gram]
                seen[doc_id] += 1

        hits = [
            Hit(doc, shared[doc] / total * (seen[doc] / len(set(grams))), seen[doc])
            for doc in shared
        ]
        # Deterministic: score desc, then doc_id asc. No dict-order luck.
        hits.sort(key=lambda h: (-h.score, h.doc_id))
        return hits[:k]
