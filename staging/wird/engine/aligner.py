"""Unit alignment kernel — a pure port of the shape of Iqra's UnitAligner.

Iqra's root-cause lesson (docs/RECOGNITION_ROOT_CAUSE.md): the model emits
phoneme *units* while the text table holds *words*. Comparing the two
directly scores coverage 0.00 forever, no matter how well the person reads.
Both sides must be exploded into the same unit inventory first, and only
then aligned.

This module is that kernel for adhkar. Expected dhikr text and heard
emissions are both lists of unit strings. Every verdict downstream derives
from one traceback, so two verdicts can never disagree about the same sound.

Nothing here knows about audio, Android, or a specific model. That is the
point: it runs in CI (see replay/run_checks.py) and in the app, unchanged.
"""
from __future__ import annotations

from collections import Counter
from dataclasses import dataclass

SUB, DEL, INS = 0, 1, 2


def ref_to_query(qry: list[str], ref: list[str]) -> list[int]:
    """Align heard units (qry) against expected units (ref).

    Returns ``ref_to_query[j]`` = index in ``qry`` that ``ref[j]`` was
    matched to, or ``-1`` when ``ref[j]`` was not heard at all.

    Tie-break order is substitution, then deletion, then insertion. This is
    load-bearing: it is copied from Iqra's UnitAligner.kt, where reordering
    it silently changed every verdict on the corpus. Do not "clean it up".
    """
    n, m = len(qry), len(ref)
    out = [-1] * m
    if m == 0 or n == 0:
        return out

    prev = list(range(m + 1))
    cur = [0] * (m + 1)
    directions = [[0] * (m + 1) for _ in range(n + 1)]

    for i in range(1, n + 1):
        cur[0] = i
        qi = qry[i - 1]
        for j in range(1, m + 1):
            sub = prev[j - 1] + (0 if qi == ref[j - 1] else 1)
            dele = prev[j] + 1
            ins = cur[j - 1] + 1
            best, d = sub, SUB
            if dele < best:
                best, d = dele, DEL
            if ins < best:
                best, d = ins, INS
            cur[j] = best
            directions[i][j] = d
        prev, cur = cur, prev

    i, j = n, m
    while i > 0 and j > 0:
        d = directions[i][j]
        if d == SUB:
            out[j - 1] = i - 1
            i -= 1
            j -= 1
        elif d == DEL:
            i -= 1
        else:
            j -= 1
    return out


def coverage(qry: list[str], ref: list[str]) -> float:
    """Fraction of expected units heard *correctly*. 0.0 .. 1.0.

    A unit that was heard but substituted does not count: the word was
    attempted, the sound was not right. Iqra separates these two facts
    ("heard" vs "correct") and only the second may ever accuse.
    """
    if not ref:
        return 0.0
    r2q = ref_to_query(qry, ref)
    matched = sum(1 for j, qi in enumerate(r2q) if qi >= 0 and qry[qi] == ref[j])
    return matched / len(ref)


def heard_coverage(qry: list[str], ref: list[str]) -> float:
    """Fraction of expected units that were *attempted*, right or wrong.

    Iqra's WRONG_MIN_HEARD_COVERAGE = 0.80 guard: a word cannot be
    pronounced wrongly on the part of it nobody heard.
    """
    if not ref:
        return 0.0
    r2q = ref_to_query(qry, ref)
    return sum(1 for qi in r2q if qi >= 0) / len(ref)


@dataclass(frozen=True)
class BestSpan:
    """Where (and how well) one dhikr was heard inside a window.

    Three separate facts, because conflating them is what makes a tracker
    lie: how many expected units matched, how many units the span occupied,
    and where it sat. ``score`` is a convenience for the lock, not a truth.
    """

    matched: int
    units: int
    span: int
    start: int
    end: int

    def __bool__(self) -> bool:
        return self.matched > 0

    @property
    def recall(self) -> float:
        """Fraction of the dhikr's units heard correctly. 0..1."""
        return self.matched / self.units if self.units else 0.0

    @property
    def max_span(self) -> int:
        """Longest span still considered a reading of *this* dhikr."""
        return max(self.units + 2, round(1.4 * self.units))

    @property
    def compact(self) -> bool:
        return self.span <= self.max_span

    @property
    def score(self) -> float:
        """Recall, discounted when the units were scattered rather than read.

        A clean read has ``span == units`` and scores exactly ``recall``. The
        same units found spread over three times their length are not a
        reading of this dhikr, and are discounted towards zero.
        """
        if self.compact:
            return self.recall
        return self.recall * (self.max_span / self.span)


def recall_bound(qry: list[str], ref: list[str], qry_counts: Counter | None = None) -> float:
    """Upper bound on the recall any contiguous span of ``qry`` can reach.

    A span is a subsequence of ``qry``, so the units it can match are at most
    the multiset intersection of ``qry`` and ``ref``. Cheap: one pass, no DP.
    Used to skip alignments that provably cannot matter (see ``best_span``).
    """
    if not ref:
        return 0.0
    counts = qry_counts if qry_counts is not None else Counter(qry)
    shared = 0
    for unit, wanted in Counter(ref).items():
        shared += min(wanted, counts.get(unit, 0))
    return shared / len(ref)


def best_span(
    qry: list[str],
    ref: list[str],
    need: float = 0.0,
    qry_counts: Counter | None = None,
) -> BestSpan:
    """Bound the search: with ``need`` above zero, return an empty span when
    ``recall_bound`` proves the window cannot reach it.

    ``score`` never exceeds ``recall`` (see ``BestSpan.score``), so a window whose
    bound is below ``need`` cannot produce a span at or above it. Callers pass the
    threshold they will compare against (``hold_score``, ``resync_score``), which
    makes the shortcut exact where it is used — and it is what keeps a 10%-error
    session from spending minutes aligning windows that cannot match anything.
    """
    """Best *contiguous* run of heard units that renders ``ref``.

    Iqra's second root-cause lesson: coverage measured over a wide window is
    not evidence of *that* passage. A skipped dhikr still scores 1.00 because
    its units are scattered across its neighbours. So the units that produce
    the score must be contiguous inside the heard stream: a person reading
    dhikr A cannot be credited for dhikr B using sounds from behind it.

    Free unit consumption before the span and after it (the stream goes on),
    but no free gaps inside it.

    Complexity O(n * m * m) over the window, so call it on a sliding window,
    not on the whole session (see tracker.py; window must be longer than the
    longest dhikr).
    """
    if not ref or not qry:
        return BestSpan(0, len(ref), 0, 0, 0)
    if need > 0.0 and recall_bound(qry, ref, qry_counts) < need:
        return BestSpan(0, len(ref), 0, 0, 0)

    n, m = len(qry), len(ref)
    neg = float("-inf")
    max_span = min(n, max(m + 2, round(1.4 * m)))
    best = BestSpan(0, m, 0, 0, 0)

    for start in range(n):
        prev = [0.0] + [neg] * m  # nothing heard yet: only deletions, no credit
        for i in range(start, min(n, start + max_span)):
            cur = [0.0] + [neg] * m  # leading units may be insertions, no credit
            qi = qry[i]
            for j in range(1, m + 1):
                v = neg
                if prev[j - 1] != neg:
                    v = prev[j - 1] + (1 if qi == ref[j - 1] else 0)
                if prev[j] > v:
                    v = prev[j]  # heard unit consumed without matching
                if cur[j - 1] > v:
                    v = cur[j - 1]  # expected unit not reached yet
                cur[j] = v
            prev = cur
            matched = int(cur[m]) if cur[m] != neg else 0
            if matched <= 0:
                continue
            cand = BestSpan(matched, m, i - start + 1, start, i + 1)
            if cand.score > best.score:
                best = cand
                if best.recall == 1.0:
                    return best
    return best
