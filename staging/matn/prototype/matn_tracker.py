"""A prototype within a prototype: track a student through a matn collection.

The adhkar engine (`wird`) advances inside a bounded forward band over twenty
dhikr. A matn collection has hundreds to thousands of entries, so this prototype
adds the one stage that does not exist there — **retrieval first** — and keeps
everything else identical: compact contiguous alignment, a lock that needs
sustained evidence, and a watermark so accepted audio cannot count twice.

It is deliberately not a library: it is the smallest thing that can answer the
E3 question ("does the loop hold on hadith prose?") with a number.

Design notes that are choices, not accidents:

* **Every window retrieves afresh** (k=5), instead of trusting the previous
  position. In a collection this size, a single wrong lock would poison a whole
  session; retrieval is cheap and re-anchors.
* **`occurrence_id`, not "the hadith"**: E2 showed top-1 by text is ~100% while
  top-1 by occurrence is ~85%, because duplicates are real.
* **No accusation.** The tracker emits `heard`, `moved`, `unheard`. There is no
  `wrong`.
"""
from __future__ import annotations

import sys
from dataclasses import dataclass, field
from pathlib import Path

_HERE = Path(__file__).resolve()
for _up in (_HERE.parents[2], _HERE.parents[3]):  # matn/prototype -> staging -> repo
    if (_up / "wird" / "engine" / "aligner.py").exists():
        sys.path.insert(0, str(_up / "wird"))
        break
else:  # pragma: no cover
    raise RuntimeError("wird/ not found next to matn/")

from engine.aligner import best_span  # noqa: E402
from engine.lock import Decision, LockKernel, LockPolicy  # noqa: E402
from engine.retrieval import Index  # noqa: E402


@dataclass(frozen=True)
class Move:
    kind: str          # "moved" | "reheard"
    at_call: int
    doc_id: str
    score: float
    span: int


@dataclass
class MatnTracker:
    docs: dict[str, tuple[str, ...]]          # occurrence_id -> units
    policy: LockPolicy = field(default_factory=LockPolicy)
    k: int = 5
    window: int | None = None
    window_margin: int = 16

    position: str | None = None
    moved: list[Move] = field(default_factory=list)
    _buffer: list[str] = field(default_factory=list, repr=False)
    _buffer_start: int = 0
    _watermark: int = 0
    _calls: int = 0
    _kernels: dict[str, LockKernel] = field(default_factory=dict, repr=False)
    _index: Index | None = field(default=None, repr=False)

    def __post_init__(self) -> None:
        self.policy = self.policy.validated()
        if self.window is None:
            self.window = max(len(u) for u in self.docs.values()) + self.window_margin
        idx = Index()
        for doc_id, units in self.docs.items():
            idx.add(doc_id, list(units))
        idx.prune()
        self._index = idx

    def _kernel(self, doc_id: str) -> LockKernel:
        if doc_id not in self._kernels:
            self._kernels[doc_id] = LockKernel(self.policy)
        return self._kernels[doc_id]

    def feed(self, units: list[str]) -> list[Move]:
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
        if len(region) < self.policy.min_units:
            return []

        assert self._index is not None
        hits = self._index.search(region, k=self.k)
        best = None
        for hit in hits:
            units_ref = self.docs.get(hit.doc_id)
            if not units_ref:
                continue
            span = best_span(region, list(units_ref))
            if span.score < self.policy.hold_score:
                continue
            if best is None or span.score > best[1].score:
                best = (hit.doc_id, span)
        if best is None:
            # Nothing recognisable: hold. Silence is never a verdict.
            for kernel in self._kernels.values():
                kernel.observe(0.0, 0)
            return []

        doc_id, span = best
        decision = self._kernel(doc_id).observe(span.score, span.span)
        if decision is not Decision.COMPLETE:
            return []

        self._watermark = region_start + span.end
        moved = self.position != doc_id
        self.position = doc_id
        for other, kernel in self._kernels.items():
            if other != doc_id:
                kernel.reset(cooling=False)
        self._kernel(doc_id).reset(cooling=True)
        event = Move("moved" if moved else "reheard", self._calls, doc_id, span.score, span.span)
        self.moved.append(event)
        return [event]
