"""Synthetic hearing — so the gate can run with no model and no audio.

Everything this module produces is **labelled synthetic**. It exists to prove
the kernel's behaviour is the behaviour we claim (order, thresholds,
cooldowns), not to measure accuracy. Accuracy needs real recordings, and
Iqra's hardest lesson was that a repository which quietly substitutes
invented data for a missing corpus teaches the team the wrong thing for
months (docs/LIMITS.md).

The simulator models what a streamer emits, not how a person sounds: units in
order, with occasional substitutions, drops and insertions.
"""
from __future__ import annotations

import random
from dataclasses import replace

from .corpus import Corpus, Segment

SYNTHETIC = "SYNTHETIC"


def trim_repeats(corpus: Corpus, max_repeat: int = 2) -> Corpus:
    """Copy of the corpus with counts clipped, so replays stay short."""
    return Corpus(
        id=corpus.id + "-trimmed",
        title=corpus.title + " (repeats trimmed for replay)",
        segments=tuple(
            replace(s, repeat=min(s.repeat, max_repeat)) for s in corpus.segments
        ),
    )


def _corrupt(units, rng, substitutions, drops, insertions, alphabet):
    out: list[str] = []
    for u in units:
        if rng.random() < drops:
            continue
        out.append(rng.choice(sorted(alphabet)) if rng.random() < substitutions else u)
        if rng.random() < insertions:
            out.append(rng.choice(sorted(alphabet)))
    return out


def heard_pass(
    segment: Segment,
    rng: random.Random,
    *,
    substitutions: float = 0.0,
    drops: float = 0.0,
    insertions: float = 0.0,
    alphabet: set[str] | None = None,
) -> list[str]:
    """One spoken pass of one dhikr, optionally misheard."""
    units = list(segment.units)
    if not (substitutions or drops or insertions):
        return units
    return _corrupt(units, rng, substitutions, drops, insertions, alphabet or set(units))


def silent_pass(segment: Segment, rng: random.Random, length: int | None = None) -> list[str]:
    """Ambient sound: units drawn from the inventory, in no order."""
    alphabet = sorted(set(segment.units))
    n = length if length is not None else max(4, len(segment.units) // 2)
    return [rng.choice(alphabet) for _ in range(n)]


def session_stream(
    corpus: Corpus,
    *,
    seed: int = 7,
    substitutions: float = 0.02,
    drops: float = 0.01,
    insertions: float = 0.01,
    silence_between: int = 0,
    trailing: int = 12,
) -> list[str]:
    """The units a patient reciter would produce for the whole corpus.

    With the default low noise this is a *clean* read: enough to test ordering
    and counting. Raise the rates to watch the engine hold instead of
    advancing — that is the failure mode we prefer.
    """
    rng = random.Random(seed)
    alphabet = set(corpus.segments[0].units)
    stream: list[str] = []
    for segment in corpus.segments:
        for _ in range(segment.repeat):
            stream.extend(
                heard_pass(
                    segment,
                    rng,
                    substitutions=substitutions,
                    drops=drops,
                    insertions=insertions,
                    alphabet=alphabet,
                )
            )
            if silence_between:
                stream.extend(silent_pass(segment, rng, silence_between))
    if trailing:
        # A person stops, the room keeps breathing: the last dhikr needs a
        # little audio after it for its own tail to be judged in context.
        stream.extend(silent_pass(corpus.segments[-1], rng, trailing))
    return stream


def chunks(stream: list[str], step: int) -> list[list[str]]:
    """Cut a stream into the chunks an app would push between frames.

    The tracker keeps its own rolling buffer, so no overlap is needed here:
    ``step`` is how much new audio arrives per call.
    """
    if step < 1:
        raise ValueError("step must be >= 1")
    return [stream[i : i + step] for i in range(0, len(stream), step)]
