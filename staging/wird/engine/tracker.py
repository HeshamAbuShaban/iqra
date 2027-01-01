"""The tracker: follows a person through the adhkar without a Next button.

The request was one thing above all: *do not make me tap, do not make me
watch the screen*. So the tracker keeps one number — the position — and
moves it only on evidence. Everything here exists to answer "where is the
person now?" from what was heard.

Design, and why (Iqra's lessons applied)
----------------------------------------
1. **Units in, position out.** The caller pushes the units the recogniser
   emitted since the last call; the tracker owns a rolling buffer itself.
   Handing it ready-made windows looks simpler and is a trap: a long window
   keeps proving a dhikr for thirty seconds after it was said, and a repeated
   dhikr (٣ مرات، ١٠٠ مرة) gets counted from its own echo.
2. **A watermark, not a cooldown.** Evidence counts only if it ends *after*
   the last thing we accepted. The audio that finished dhikr 1 can never
   finish dhikr 2, and the first pass of "سبحان الله وبحمده" can never be
   counted as the second.
3. **A forward band, never the whole corpus.** The person moves forward
   through a known order. Looking a little ahead survives a skipped or
   inaudible dhikr; looking everywhere makes one lucky match jump three
   adhkar, which is the failure that makes the counting a lie.
4. **A jump is a claim, and claims need repetition.** Moving past a dhikr the
   person never said needs a complete, compact read of the next one for
   several consecutive windows *and* silence on the current one during them.
5. **Silence is not a verdict.** When nothing is recognised the tracker holds.
   It does not skip, does not mark missed, does not accuse (Iqra: a verdict
   must only ever remove blame).
"""
from __future__ import annotations

from dataclasses import dataclass, field
from enum import Enum

from .aligner import BestSpan, best_span
from .corpus import Corpus, Segment
from .lock import Decision, LockKernel, LockPolicy
from .spoken import SpokenText


class EventKind(Enum):
    COUNTED = "counted"    # one pass of a repeated dhikr finished
    ADVANCED = "advanced"  # position moved to the next dhikr
    SKIPPED = "skipped"    # moved past dhikr(s) with no evidence heard
    FINISHED = "finished"  # nothing left in the corpus


@dataclass(frozen=True)
class Event:
    kind: EventKind
    window: int
    segment_id: str
    position: int
    score: float
    span_units: int
    repeat_index: int = 1
    passed_over: tuple[str, ...] = ()

    def as_record(self) -> dict:
        """Evidence for the session log. Never a judgement of the person."""
        return {
            "event": self.kind.value,
            "window": self.window,
            "segment": self.segment_id,
            "position": self.position,
            "score": round(self.score, 4),
            "span_units": self.span_units,
            "repeat_index": self.repeat_index,
            "passed_over": list(self.passed_over),
        }


@dataclass
class Tracker:
    """Position, repetition count, and the evidence for both."""

    corpus: Corpus
    policy: LockPolicy = field(default_factory=LockPolicy)
    #: Units kept in the rolling buffer. None -> longest dhikr + margin.
    window: int | None = None
    #: How many dhikr ahead the engine may look for a skipped start.
    resync_band: int = 2
    #: Recall needed before a *jump* is even considered. Higher than a normal
    #: advance: skipping a dhikr is a claim, not a default.
    resync_score: float = 0.95
    #: How much better a later dhikr must explain the audio before it can be
    #: considered a jump. Without a margin, a short dhikr that happens to share
    #: units with the current one (both start «سبحان الله») resets the quiet
    #: counter exactly when the jump streak matures, and the jump never fires.
    jump_dominance: float = 0.15
    #: Margin added to the longest dhikr to size the buffer.
    window_margin: int = 8

    position: int = 0
    repeat_index: int = 1
    done: bool = False
    events: list[Event] = field(default_factory=list)

    _buffer: list[str] = field(default_factory=list, repr=False)
    _buffer_start: int = 0      # absolute stream index of _buffer[0]
    _heard: int = 0             # absolute units heard so far
    _watermark: int = 0         # evidence must end after this
    _calls: int = 0
    _quiet: int = 0             # consecutive calls with no evidence on current
    _jump_streak: dict[str, int] = field(default_factory=dict, repr=False)
    _kernels: dict[str, LockKernel] = field(default_factory=dict, repr=False)

    def __post_init__(self) -> None:
        self.policy = self.policy.validated()
        if self.resync_score < self.policy.advance_score:
            raise ValueError("resync must be at least as strict as advance")
        if not 0.0 < self.jump_dominance < 1.0:
            raise ValueError("jump dominance must be a sane margin")
        if self.window is None:
            self.window = max(len(s.units) for s in self.corpus.segments) + self.window_margin
        self._kernels[self.current.id] = LockKernel(self.policy)

    # ---- state ---------------------------------------------------------
    @property
    def current(self) -> Segment:
        return self.corpus.at(self.position)

    @property
    def progress(self) -> float:
        return self.position / len(self.corpus)

    def _kernel(self, segment: Segment) -> LockKernel:
        if segment.id not in self._kernels:
            self._kernels[segment.id] = LockKernel(self.policy)
        return self._kernels[segment.id]

    # ---- the one method the app calls ----------------------------------
    def feed(self, heard: SpokenText | list[str]) -> list[Event]:
        """Push the units heard since the previous call. Returns new events."""
        self._calls += 1
        if self.done:
            return []

        units = list(heard.units) if isinstance(heard, SpokenText) else list(heard)
        if isinstance(heard, SpokenText) and not heard.matches_alphabet(
            self.corpus.segments[0].spoken
        ):
            raise ValueError("heard units and corpus use different alphabets")
        if units:
            self._buffer.extend(units)
            self._heard += len(units)
            self._trim()
        return self._judge()

    def _trim(self) -> None:
        assert self.window is not None
        excess = len(self._buffer) - self.window
        if excess > 0:
            del self._buffer[:excess]
            self._buffer_start += excess

    def _region(self) -> tuple[list[str], int]:
        """Only audio after the watermark may produce new evidence."""
        offset = max(0, self._watermark - self._buffer_start)
        return self._buffer[offset:], self._buffer_start + offset

    def _judge(self) -> list[Event]:
        region, region_start = self._region()
        if not region:
            self._quiet += 1
            return []

        current_span = best_span(region, list(self.current.units))
        jump_to = self._best_jump(region)
        dominates = jump_to is not None and (
            jump_to[1].score >= current_span.score + self.jump_dominance
        )

        # "Quiet" means: nothing in this window looks like the dhikr we are on,
        # or something ahead explains it clearly better. A marginal match on the
        # current dhikr must not reset the counter, or a jump can never mature.
        if current_span.score < self.policy.hold_score or dominates:
            self._quiet += 1
        else:
            self._quiet = 0

        if dominates and self._quiet >= self.policy.consecutive:
            segment, span = jump_to
            if self._jump(segment, span, region_start):
                return self.events[-1:]

        # Offer this window's evidence to the dhikr being said now.
        decision = self._kernel(self.current).observe(current_span.score, current_span.span)
        if decision is not Decision.COMPLETE:
            return []
        return self._complete(current_span, region_start)

    def _best_jump(self, region: list[str]) -> tuple[Segment, BestSpan] | None:
        """A complete, compact read of a dhikr ahead — or None.

        Streaks are kept per candidate so a jump needs ``consecutive`` windows
        of it, exactly like a normal advance. A single window that happens to
        sound like two adhkar ahead is the recogniser, not a person.
        """
        best: tuple[Segment, BestSpan] | None = None
        seen: set[str] = set()
        last = min(len(self.corpus), self.position + 1 + self.resync_band)
        for index in range(self.position + 1, last):
            segment = self.corpus.at(index)
            span = best_span(region, list(segment.units))
            qualifies = span.compact and span.recall >= self.resync_score
            if qualifies:
                seen.add(segment.id)
                self._jump_streak[segment.id] = self._jump_streak.get(segment.id, 0) + 1
                if self._jump_streak[segment.id] >= self.policy.consecutive:
                    if best is None or span.score > best[1].score:
                        best = (segment, span)
            else:
                self._jump_streak[segment.id] = 0
        for key in list(self._jump_streak):
            if key not in seen:
                self._jump_streak[key] = 0
        return best

    def _jump(self, segment: Segment, span: BestSpan, region_start: int) -> bool:
        target = self.corpus.segments.index(segment)
        passed = tuple(s.id for s in self.corpus.segments[self.position : target])
        self.position = target
        self.repeat_index = 1
        self._watermark = region_start + span.end
        self._quiet = 0
        self._jump_streak.clear()
        self._kernel(segment).reset(cooling=False)
        self.events.append(
            Event(
                EventKind.SKIPPED,
                self._calls,
                segment.id,
                self.position,
                span.score,
                span.span,
                passed_over=passed,
            )
        )
        return True

    def _complete(self, span: BestSpan, region_start: int) -> list[Event]:
        segment = self.current
        self._watermark = region_start + span.end
        if self.repeat_index < segment.repeat:
            self.repeat_index += 1
            event = Event(
                EventKind.COUNTED,
                self._calls,
                segment.id,
                self.position,
                span.score,
                span.span,
                repeat_index=self.repeat_index,
            )
            self.events.append(event)
            return [event]

        event = Event(
            EventKind.ADVANCED,
            self._calls,
            segment.id,
            self.position,
            span.score,
            span.span,
            repeat_index=self.repeat_index,
        )
        self.events.append(event)
        self._advance()
        return self.events[-2:] if len(self.events) >= 2 else self.events[-1:]

    def _advance(self) -> None:
        self.position += 1
        self.repeat_index = 1
        if self.position >= len(self.corpus):
            self.position = len(self.corpus) - 1
            self.done = True
            self.events.append(
                Event(
                    EventKind.FINISHED,
                    self._calls,
                    self.corpus.segments[-1].id,
                    len(self.corpus) - 1,
                    1.0,
                    0,
                )
            )
            return
        # New dhikr starts with a fresh kernel: the previous one's tail is
        # still in the buffer, but the watermark already refuses it.
        self._kernels[self.current.id] = LockKernel(self.policy)
        self._kernels[self.current.id].reset(cooling=True)

    def record(self) -> list[dict]:
        """The session's evidence trail, one row per event."""
        return [e.as_record() for e in self.events]
