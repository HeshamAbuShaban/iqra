"""Two noise models, because the first one made the engine look worse than a phone will.

`uniform` replaces a unit with any other unit of the alphabet. That is the harshest
possible model: with a 31-unit alphabet, 30 of every 31 errors are wildly wrong
sounds. A real recogniser's errors are not like that — they cluster on confusable
sounds (ص/س, ط/ت, ح/ه, ق/ك, ض/د, long/short vowels) and on deletions.

`structured` models that: substitutions come from a confusion set, most errors are
deletions, and a few are insertions. It is still synthetic, and it is still a
*claim* about a recogniser — but a claim whose failure mode is closer to reality.

Both models are reported side by side. Whichever makes the engine look better is
irrelevant; the point is to know which assumption the conclusion rests on.
"""
from __future__ import annotations

import random

#: Pairs that a phoneme recogniser actually confuses, in this alphabet.
CONFUSIONS: dict[str, tuple[str, ...]] = {
    "s": ("sˤ", "ʃ", "th"),
    "sˤ": ("s", "dˤ", "tˤ"),
    "t": ("tˤ", "th", "d"),
    "tˤ": ("t", "dˤ", "ðˤ"),
    "d": ("dˤ", "dh", "t"),
    "dˤ": ("d", "ðˤ", "tˤ"),
    "ðˤ": ("dˤ", "dh", "z"),
    "dh": ("z", "d", "ðˤ"),
    "ħ": ("h", "x", "ʕ"),
    "h": ("ħ", "a"),
    "x": ("ɣ", "ħ", "k"),
    "ɣ": ("x", "q"),
    "q": ("k", "ɣ"),
    "k": ("q", "x"),
    "ʕ": ("ʔ", "ħ", "a"),
    "ʔ": ("ʕ", "a", "i"),
    "b": ("m", "f"),
    "m": ("n", "b"),
    "n": ("m", "l"),
    "l": ("r", "n"),
    "r": ("l", "d"),
    "f": ("th", "b"),
    "z": ("dh", "s"),
    "ʃ": ("s", "dʒ"),
    "dʒ": ("ʃ", "j"),
    "w": ("u", "j"),
    "j": ("i", "w", "dʒ"),
    "a": ("i", "u", "ʔ"),
    "i": ("a", "u", "j"),
    "u": ("a", "i", "w"),
    "th": ("s", "t", "f"),
}


def uniform(units: list[str], rate: float, alphabet: list[str], rng: random.Random) -> list[str]:
    return [rng.choice(alphabet) if rng.random() < rate else u for u in units]


def structured(units: list[str], rate: float, alphabet: list[str], rng: random.Random) -> list[str]:
    """rate = share of units damaged; each damage is substit / delete / insert."""
    out: list[str] = []
    for u in units:
        if rng.random() >= rate:
            out.append(u)
            continue
        roll = rng.random()
        if roll < 0.55:  # near-miss substitution
            options = CONFUSIONS.get(u)
            out.append(rng.choice(options) if options else u)
        elif roll < 0.85:  # deletion: the unit was simply not emitted
            continue
        else:  # insertion: a spurious unit
            out.append(u)
            out.append(rng.choice(alphabet))
    return out


MODELS = {"uniform": uniform, "structured": structured}
