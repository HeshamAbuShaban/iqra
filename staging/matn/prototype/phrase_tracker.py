"""Phrase-level tracking: the fix the first E3 run asked for.

The first prototype waited for the *whole matn* to be heard at >= 0.85 recall
before it moved. On real data that produced a cliff: with one unit in five
misheard, whole-matn recall sits near 0.80 and the lock never fills — 5 of 12
matn tracked, and at 30% only one. That is not a tuning accident, it is the
wrong granularity: a 300-unit matn is not "heard or not heard", it is a sequence.

So this tracker keeps the same retrieval and the same watermark, and changes one
thing: the matn is cut into phrases, and the position advances **phrase by
phrase**, the way Iqra advances word by word. A matn is complete when its last
phrase is matched — not when every unit of it is.

Evidence rules are unchanged, on purpose:
  * a phrase counts as heard at recall >= 0.70 with a compact span;
  * a *switch* to another matn needs its first phrase at >= 0.85 for several
    consecutive windows, so a shared opening cannot move the position;
  * accepted audio ends at a watermark, so nothing counts twice.
"""
from __future__ import annotations

import sys
from dataclasses import dataclass, field
from pathlib import Path

_HERE = Path(__file__).resolve()
for _up in (_HERE.parents[2], _HERE.parents[3]):
    if (_up / "wird" / "engine" / "aligner.py").exists():
        sys.path.insert(0, str(_up / "wird"))
        break
else:  # pragma: no cover
    raise RuntimeError("wird/ not found next to matn/")

from engine.aligner import best_span, ref_to_query  # noqa: E402
from engine.retrieval import Index  # noqa: E402

PHRASE_UNITS = 12
#: How many phrases ahead the aligner looks. Aligning the whole remainder of a
#: 300-unit matn against a ~100-unit region both wastes time and mis-scores: the
#: region cannot contain it, so everything after the window is "deleted".
LOOKAHEAD_PHRASES = 4
PHRASE_RECALL = 0.70
SWITCH_RECALL = 0.85
SWITCH_STREAK = 3


@dataclass(frozen=True)
class Step:
    kind: str        # "phrase" | "moved"
    at_call: int
    doc_id: str
    phrase: int
    recall: float


@dataclass
class PhraseTracker:
    docs: dict[str, tuple[str, ...]]
    k: int = 3
    window: int | None = None

    position: str | None = None
    phrase: int = 0
    events: list[Step] = field(default_factory=list)

    _phrases: dict[str, list[tuple[str, ...]]] = field(default_factory=dict, repr=False)
    _buffer: list[str] = field(default_factory=list, repr=False)
    _buffer_start: int = 0
    _watermark: int = 0
    _calls: int = 0
    _switch: dict[str, int] = field(default_factory=dict, repr=False)
    _index: Index | None = field(default=None, repr=False)

    def __post_init__(self) -> None:
        for doc_id, units in self.docs.items():
            self._phrases[doc_id] = [
                tuple(units[i : i + PHRASE_UNITS]) for i in range(0, len(units), PHRASE_UNITS)
            ]
        self.window = self.window or max(len(u) for u in self.docs.values()) + 24
        idx = Index()
        for doc_id, units in self.docs.items():
            idx.add(doc_id, list(units))
        idx.prune()
        self._index = idx

    # ---- helpers -------------------------------------------------------
    def _remaining(self, doc_id: str, phrase: int) -> list[str]:
        window = self._phrases[doc_id][phrase : phrase + LOOKAHEAD_PHRASES]
        return [u for p in window for u in p]

    def _advance_phrases(self, doc_id: str, region: list[str]) -> int:
        """How many phrases, from the current one, are wholly matched in region."""
        ref = self._remaining(doc_id, self.phrase)
        if not ref:
            return 0
        mapping = ref_to_query(region, ref)
        matched = [m >= 0 for m in mapping]
        phrases = self._phrases[doc_id]
        idx = self.phrase
        # walk the mapping in step with the phrase lengths
        cursor = 0
        while idx < len(phrases):
            size = len(phrases[idx])
            chunk = matched[cursor : cursor + size]
            if len(chunk) < size or sum(chunk) / size < PHRASE_RECALL:
                break
            idx += 1
            cursor += size
        return idx - self.phrase

    # ---- the one method -------------------------------------------------
    def feed(self, units: list[str]) -> list[Step]:
        self._calls += 1
        if units:
            self._buffer.extend(units)
            excess = len(self._buffer) - self.window
            if excess > 0:
                del self._buffer[:excess]
                self._buffer_start += excess

        offset = max(0, self._watermark - self._buffer_start)
        region = self._buffer[offset:]
        region_start = self._buffer_start + offset
        if not region:
            return []

        out: list[Step] = []
        # 1. the matn we are on: advance phrase by phrase
        if self.position is not None:
            steps = self._advance_phrases(self.position, region)
            for _ in range(steps):
                self.phrase += 1
                span = best_span(region, list(self._phrases[self.position][self.phrase - 1]))
                self._watermark = max(self._watermark, region_start + span.end)
                out.append(
                    Step("phrase", self._calls, self.position, self.phrase - 1, span.recall)
                )
            if self.position and self.phrase >= len(self._phrases[self.position]):
                out.append(Step("moved", self._calls, self.position, self.phrase, 1.0))

        # 2. something else? only with a full first phrase, repeatedly
        assert self._index is not None
        hits = self._index.search(region, k=self.k)
        best = None
        for hit in hits:
            if hit.doc_id == self.position:
                continue
            first = self._phrases[hit.doc_id][0]
            span = best_span(region, list(first))
            if span.compact and span.recall >= SWITCH_RECALL:
                if best is None or span.recall > best[1].recall:
                    best = (hit.doc_id, span)
        for doc_id in list(self._switch):
            if best is None or doc_id != best[0]:
                self._switch[doc_id] = 0
        if best is not None:
            doc_id, span = best
            self._switch[doc_id] = self._switch.get(doc_id, 0) + 1
            if self._switch[doc_id] >= SWITCH_STREAK:
                self.position = doc_id
                self.phrase = 0
                self._watermark = max(self._watermark, region_start + span.end)
                self._switch.clear()
                out.append(Step("moved", self._calls, doc_id, 0, span.recall))
        return out
