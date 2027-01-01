"""Replay a synthetic adhkar session through the tracker and print the story.

    python3 -m engine.replay.demo

No model, no audio, no Android: this is the engine alone, so the ordering and
counting claims can be checked by eye before any UI exists.
"""
from __future__ import annotations

from pathlib import Path

from .. import corpus as corpus_mod
from ..fixtures import SYNTHETIC, chunks, session_stream, trim_repeats
from ..tracker import Tracker

ROOT = Path(__file__).resolve().parents[2]
DATA = ROOT / "data" / "morning_sample.json"


def run(noise: float = 0.01, seed: int = 7) -> tuple[Tracker, int]:
    loaded = corpus_mod.load(DATA)
    trimmed = trim_repeats(loaded, max_repeat=2)
    stream = session_stream(
        trimmed, seed=seed, substitutions=noise, drops=noise / 2, insertions=noise / 2
    )
    windows = chunks(stream, step=3)
    tracker = Tracker(trimmed)
    for w in windows:
        tracker.feed(w)
    return tracker, len(windows)


def main() -> int:
    tracker, windows = run()
    print(f"{SYNTHETIC} replay — {tracker.corpus.title}")
    print(f"{len(tracker.corpus)} adhkar, {tracker.corpus.total_units} units, {windows} windows\n")
    for row in tracker.record():
        tail = f" (passed over: {', '.join(row['passed_over'])})" if row["passed_over"] else ""
        rep = f" x{row['repeat_index']}" if row["event"] == "counted" else ""
        print(f"w{row['window']:>4}  {row['event']:<8} {row['segment']}{rep}  score={row['score']}{tail}")
    print(f"\nfinal position {tracker.position + 1}/{len(tracker.corpus)}, done={tracker.done}")
    return 0 if tracker.done else 1


if __name__ == "__main__":
    raise SystemExit(main())
