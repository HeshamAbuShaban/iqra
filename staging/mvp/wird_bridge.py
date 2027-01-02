"""The adhkar session, driven by *text* instead of audio.

The blocker for a real adhkar MVP was that there is no Arabic recogniser in this
sandbox. It turns out the app does not need one to be useful: a phone's own
dictation (or typing, or pasting) already produces Arabic text, and Wird's job
starts exactly there — text → units → evidence → position and count.

So the input here is a string. Whatever produced it — the keyboard, the system
dictation, a model on the phone — the tracker sees the same thing, and that is
the whole point of the alphabet being a boundary (`docs/SPOKEN_TEXT.md`).

    bridge = Session()
    bridge.feed("الحمد لله وحده ...")   # what the person said
    bridge.pause()                       # they stopped talking
    bridge.state()                       # where they are, how many passes

`noise=` exists so the demo can show what a bad recogniser does; with the real
phone dictation it stays at zero.
"""

from __future__ import annotations

import random
import sys
from dataclasses import replace
from pathlib import Path

ROOT = Path(__file__).resolve().parent
WIRD = ROOT.parent / "wird"
sys.path.insert(0, str(WIRD))

from engine import corpus as corpus_mod  # noqa: E402
from engine.corpus import Corpus  # noqa: E402
from engine.spoken import to_units  # noqa: E402
from engine.tracker import EventKind, Tracker  # noqa: E402

CORPUS_PATH = WIRD / "data" / "corpus" / "morning.json"

EVENT_TEXT = {
    EventKind.COUNTED: "عدّ التكرار",
    EventKind.ADVANCED: "انتهى الذكر",
    EventKind.SKIPPED: "تجاوز (سُمع ذكر لاحق)",
    EventKind.FINISHED: "تمّ الورد",
}


def _alphabet(corpus: Corpus) -> list[str]:
    return sorted({u for segment in corpus.segments for u in segment.units})


class Session:
    def __init__(self, corpus_path: Path | None = None) -> None:
        loaded = corpus_mod.load(corpus_path or CORPUS_PATH)
        self.corpus = Corpus(
            id=loaded.id,
            title=loaded.title,
            segments=tuple(replace(s, repeat=max(1, s.repeat)) for s in loaded.segments),
        )
        self.total = len(self.corpus.segments)
        self.alphabet = _alphabet(self.corpus)
        self.reset()

    # -- control ------------------------------------------------------------
    def reset(self) -> dict:
        self.tracker = Tracker(self.corpus)
        self.log: list[dict] = []
        return self.state()

    def _corrupt(self, units: list[str], rate: float, rng: random.Random) -> list[str]:
        if rate <= 0:
            return units
        out: list[str] = []
        for unit in units:
            roll = rng.random()
            if roll < rate / 3:
                continue
            if roll < 2 * rate / 3:
                out.append(rng.choice(self.alphabet))
            else:
                out.append(unit)
        return out

    def feed(self, text: str, noise: float = 0.0) -> dict:
        """Push what was said. Returns the events that this changed."""
        try:
            units = list(to_units(text).units)
        except ValueError:
            return {"events": [], "note": "لا أصوات في النص", **self.state()}
        rng = random.Random(1234)
        units = self._corrupt(units, noise, rng)
        # Speech arrives in windows, not in one lump, and the lock needs three
        # consecutive windows of evidence before it counts anything (that rule is
        # the whole design). So the text is fed the way audio would be: in
        # chunks of a few units, both so the demo behaves like a session and so
        # one paste can legitimately complete one pass.
        step = max(6, len(units) // 3) if units else 6
        events = []
        for start in range(0, max(1, len(units)), step):
            events.extend(self.tracker.feed(units[start : start + step]))
        # Two quiet windows at the end, because a person stops talking after a
        # dhikr and because the lock wants three consecutive windows of evidence:
        # a single window that happens to hold the whole text is one window, not
        # a verdict (the rule that costs the engine its speed and buys its honesty).
        for _ in range(2):
            events.extend(self.tracker.feed([]))
        return {"events": self._record(events), **self.state()}

    def pause(self) -> dict:
        """They stopped talking. Twice, because one quiet window is never a verdict."""
        events = []
        for _ in range(2):
            events.extend(self.tracker.feed([]))
        return {"events": self._record(events), **self.state()}

    def jump_ahead(self) -> dict:
        """The demo's «قل الذكر التالي»: read the next dhikr until the jump matures.

        A jump needs `policy.consecutive` windows of evidence, exactly like a
        completion, so one paste is deliberately not enough. The button reads it
        up to four times, the way a person actually says it.
        """
        index = min(self.tracker.position + 1, self.total - 1)
        text = self.corpus.at(index).arabic
        collected: list[dict] = []
        state: dict = self.state()
        for _ in range(4):
            reply = self.feed(text)
            collected.extend(reply["events"])
            state = reply
            if collected:
                break
        return {**state, "events": collected}

    # -- reporting ----------------------------------------------------------
    def _record(self, events) -> list[dict]:
        out = []
        for event in events:
            entry = {
                "kind": event.kind.value,
                "label": EVENT_TEXT.get(event.kind, event.kind.value),
                "segment": event.segment_id,
                "repeat_index": event.repeat_index,
                "score": round(event.score, 3),
                "span": event.span_units,
                "window": event.window,
                "passed_over": list(event.passed_over),
            }
            self.log.append(entry)
            out.append(entry)
        return out

    def state(self) -> dict:
        segment = self.tracker.current
        return {
            "position": self.tracker.position,
            "total": self.total,
            "finished": self.tracker.done,
            "current": {
                "id": segment.id,
                "arabic": segment.arabic,
                "repeat": segment.repeat,
                "pass": self.tracker.repeat_index,
                "units": len(segment.units),
                "collection": segment.source.collection,
                "reference": segment.source.reference,
                "kind": getattr(segment.source, "kind", ""),
            },
            "next": (
                {
                    "id": self.corpus.at(self.tracker.position + 1).id,
                    "arabic": self.corpus.at(self.tracker.position + 1).arabic,
                }
                if self.tracker.position + 1 < self.total
                else None
            ),
            "log": self.log[-14:],
            "events_total": len(self.log),
        }
