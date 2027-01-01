"""The lock: when does a dhikr count as *done*, with nobody pressing Next?

This is the piece the whole idea turns on. Iqra could afford to be patient:
a wrong word is a learning moment, and the reader can tap. Here there is no
tap. The engine moves on by itself, so a false advance is the only failure
that matters — it silently eats the dhikr the person was about to say, and
the count of the session becomes a lie.

Two rules, both learned the hard way in Iqra:

1. **One good frame is not evidence.** A single high score is usually the
   recogniser's tail from the *previous* dhikr. So completion needs N
   consecutive windows at or above ``advance_score``.
2. **Never accuse, never regress.** Below ``hold_score`` the engine says
   nothing at all. It does not skip back, mark a dhikr missed, or tell the
   person they are wrong: it waits. Adhkar are said quietly, in a bus,
   half-remembered; a tracker that scolds gets deleted.

The kernel is pure and testable: evidence in, decision out. It knows nothing
of positions or repetitions — tracker.py owns those.
"""
from __future__ import annotations

from dataclasses import dataclass
from enum import Enum


class Decision(Enum):
    """What one window of hearing means for the current dhikr."""

    NONE = "none"          # nothing recognisable; stay, say nothing
    PROGRESS = "progress"  # recognisable but not finished yet
    COMPLETE = "complete"  # sustained evidence: this dhikr is finished


@dataclass(frozen=True)
class LockPolicy:
    """Thresholds. Every number here is a claim that needs measuring.

    Defaults are deliberately conservative (hard to advance, easy to stay):
    a tracker that lags by one dhikr is annoying, one that skips is useless.
    """

    #: Score at or above which a window counts as "this dhikr, said properly".
    advance_score: float = 0.85

    #: Score below which nothing is claimed at all.
    hold_score: float = 0.50

    #: How many consecutive windows must clear advance_score.
    consecutive: int = 3

    #: Windows after a completion during which nothing may complete. Kept at one
    #: because the watermark already refuses audio that was accepted: measured on
    #: the real morning corpus, a cooldown of two cost a whole pass of a short
    #: dhikr (3 passes counted where 4 were said), and a lost count is the worst
    #: failure this engine has.
    cooldown_windows: int = 1

    #: A dhikr heard in fewer units than this cannot complete: the shorter the
    #: text, the easier noise matches it.
    min_units: int = 6

    def validated(self) -> "LockPolicy":
        if not 0.0 <= self.hold_score <= self.advance_score <= 1.0:
            raise ValueError("need 0 <= hold <= advance <= 1")
        if self.consecutive < 2:
            raise ValueError("one window is never enough (Iqra lesson)")
        if self.cooldown_windows < 1:
            raise ValueError("cooldown 0 lets a tail complete the next dhikr")
        return self


class LockKernel:
    """Evidence accumulator for exactly one dhikr in one recitation pass."""

    def __init__(self, policy: LockPolicy):
        self.policy = policy.validated()
        self._streak = 0
        self._cooldown = 0
        self.observed_windows = 0
        self.best_score = 0.0

    @property
    def streak(self) -> int:
        return self._streak

    def observe(self, score: float, units: int) -> Decision:
        self.observed_windows += 1
        self.best_score = max(self.best_score, score)

        if self._cooldown > 0:
            # The previous dhikr has just been counted. Anything heard now may
            # still be its last words travelling through the window.
            self._cooldown -= 1
            self._streak = 0
            return Decision.NONE

        if score < self.policy.hold_score:
            self._streak = 0
            return Decision.NONE

        if score < self.policy.advance_score or units < self.policy.min_units:
            return Decision.PROGRESS

        self._streak += 1
        if self._streak >= self.policy.consecutive:
            self._streak = 0
            self._cooldown = self.policy.cooldown_windows
            return Decision.COMPLETE
        return Decision.PROGRESS

    def reset(self, cooling: bool = True) -> None:
        """Forget the streak. ``cooling`` keeps the tail guard after a pass."""
        self._streak = 0
        self._cooldown = self.policy.cooldown_windows if cooling else 0
