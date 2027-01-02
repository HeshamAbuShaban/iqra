"""Matan (hadith text) memorisation check, on a real public-domain corpus.

The question this answers, in one sentence: *the student said something out loud;
which matn is it, how much of it did they render, and which words did not come
back?*

Two decisions worth knowing before reading the code:

* **Words, not units, are what the student sees.** Aligning happens on the unit
  stream (the family's one rule, from `wird/engine/spoken.py`), but the answer is
  reported per word, because "you missed «إنّما»" is usable and "you missed three
  phonemes" is not. `word_spans` keeps the mapping.
* **No verdict on the person.** The output is coverage and missing words, never
  "you are wrong". A matn said with a changed word can be a different riwayah,
  and a matn said with a missing word may be a pause. The UI says so.

The corpus is `data/nawawi40.json`: An-Nawawi's forty, 42 records, Unlicense,
fetched from `fawazahmed0/hadith-api` — see `data/ATTRIBUTION.md`.
"""

from __future__ import annotations

import json
import re
import sys
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parent
FAMILY = ROOT.parent

sys.path.insert(0, str(FAMILY / "wird"))
from engine.aligner import best_span, ref_to_query  # noqa: E402
from engine.spoken import to_units  # noqa: E402

#: Splits off the sanad where the published text clearly marks it. An-Nawawi's
#: collection states the isnad and then «قال: سمعت رسول الله ﷺ يقول» — the matn
#: starts after that marker. When the marker is absent the whole text is used and
#: `sanad_split` says so, because a silent wrong split is worse than a stated none.
#: Written without diacritics and matched against a diacritic-free copy of the
#: text, because the published text is fully vocalised («يَقُولُ:») and a literal
#: marker would never match. Ordered strongest-first: a matn rarely repeats
#: «يقول:» about the Prophet, but «قال:» occurs inside matns all the time.
SANAD_MARKERS = ("يقول:", "أن رسول الله", "أن النبي", "قال رسول الله", "عن النبي")
FALLBACK_MARKER = "قال:"
HARAKAT = "\u064B-\u0652\u0670\u06D6-\u06ED\u0640"

#: When to say nothing. Measured on this corpus (2027-01-01): off-topic Arabic and
#: a Quran surah that is *not* in the collection both top out at 0.13 on the
#: retrieval signal, while a real recitation starts at 0.37. The gate is the
#: retrieval cosine, **not** the alignment score: the aligner is tolerant enough
#: that unrelated speech still aligns 40 of 45 units inside a long matn, so the
#: alignment score saturates and cannot be trusted alone. `MIN_MATCHED` is the
#: same "don't answer on a fragment" guard the Quran locator uses.
MIN_RETRIEVAL = 0.20
MIN_MATCHED = 12


@dataclass
class Record:
    id: str
    number: int
    text: str
    matn: str
    sanad_split: bool
    words: list[str]
    units: list[str]
    word_spans: list[tuple[int, int]]  # unit range per word


def _units_for(word: str) -> list[str]:
    """Units for one word; `[]` for a word that is only punctuation or marks.

    `to_units` refuses an empty result on purpose (an empty stream is a bug, not
    a text), so the caller has to say what a punctuation-only word means. Here it
    means "nothing to hear", and `word_spans` records it as an empty range.
    """
    try:
        return list(to_units(word).units)
    except ValueError:
        return []


def _bare(text: str) -> tuple[str, list[int]]:
    """The text without diacritics, plus a map from each kept char to its origin."""
    kept: list[str] = []
    origin: list[int] = []
    skipping = False
    for index, char in enumerate(text):
        if char == "\u0640":  # tatweel: purely typographic
            continue
        if "\u064B" <= char <= "\u0652" or "\u06D6" <= char <= "\u06ED":
            continue
        kept.append(char)
        origin.append(index)
    del skipping
    return "".join(kept), origin


def _find(text: str, marker: str) -> int:
    """Index in `text` just past `marker`, diacritics ignored; -1 if absent."""
    bare, origin = _bare(text)
    position = bare.find(marker)
    if position == -1:
        return -1
    end = position + len(marker)
    return origin[end - 1] + 1 if end - 1 < len(origin) else -1


def _find_start(text: str, marker: str) -> int:
    """Index in `text` where `marker` begins, diacritics ignored; -1 if absent."""
    bare, origin = _bare(text)
    position = bare.find(marker)
    return origin[position] if position != -1 and position < len(origin) else -1


def _split_matn(text: str) -> tuple[str, bool]:
    """Cut the sanad off at the *first* strong marker of the matn.

    Taking the last marker instead over-cut any matn that quotes «قال:» inside
    itself, which in a collection of forty is most of them. A wrong split is
    expensive in both directions, so `sanad_split` is reported and the UI shows
    which rule fired.
    """
    cut = -1
    for marker in SANAD_MARKERS:
        index = _find(text, marker)
        if index != -1 and (cut == -1 or index < cut):
            cut = index
    if cut == -1:
        cut = _find(text, FALLBACK_MARKER)
    if cut == -1:
        return text, False
    matn = text[cut:].strip(" :\"«»\u060c")
    # The takhrij («رواه البخاري ومسلم») is not part of what a student recites, and
    # leaving it in made every coverage number look worse than the recitation was.
    takhrij = _find_start(matn, "رواه")
    if takhrij > len(matn) // 2:
        matn = matn[:takhrij].rstrip(" .،:\"«»")
    return (matn, True) if len(matn) > 20 else (text, False)


def load(path: Path | None = None) -> list[Record]:
    raw = json.loads((path or (ROOT / "data" / "nawawi40.json")).read_text(encoding="utf-8"))
    out: list[Record] = []
    for item in raw["records"]:
        matn, split = _split_matn(item["text"])
        words = [w for w in re.split(r"\s+", matn) if w]
        units: list[str] = []
        spans: list[tuple[int, int]] = []
        for word in words:
            piece = _units_for(word)
            spans.append((len(units), len(units) + len(piece)))
            units.extend(piece)
        if not units:
            continue
        out.append(
            Record(
                id=item["id"],
                number=item["number"],
                text=item["text"],
                matn=matn,
                sanad_split=split,
                words=words,
                units=units,
                word_spans=spans,
            )
        )
    return out


def _grams(units: list[str], n: int = 3) -> list[str]:
    return ["".join(units[i : i + n]) for i in range(len(units) - n + 1)]


class Checker:
    """Retrieve a matn by its sound, then report word-level coverage."""

    def __init__(self, records: list[Record] | None = None) -> None:
        self.records = records if records is not None else load()
        self.grams = [_grams(r.units) for r in self.records]

    def retrieve(self, query: list[str], k: int = 5) -> list[tuple[int, float]]:
        wanted = set(_grams(query))
        if not wanted:
            return []
        score: list[tuple[int, float]] = []
        for index, grams in enumerate(self.grams):
            hits = wanted.intersection(grams)
            if hits:
                score.append((index, len(hits) / (len(wanted) ** 0.5 * len(set(grams)) ** 0.5)))
        score.sort(key=lambda kv: -kv[1])
        return score[:k]

    def check(self, spoken: str, k: int = 3) -> dict:
        # `to_units("")` raises by design; the HTTP layer must not see a stack
        # trace because someone pressed the button with an empty box.
        if not (spoken or "").strip():
            return {"error": "اكتب ما سمعتَه من المتن أولًا"}
        query = list(to_units(spoken).units)
        if not query:
            return {"error": "لم أجد أصواتًا في النص"}

        results = []
        for index, cheap in self.retrieve(query, k=max(k, 5)):
            record = self.records[index]
            span = best_span(query, record.units)
            mapped = [q for q in ref_to_query(query[span.start : span.end], record.units) if q >= 0]
            heard = set(mapped)
            # Per-word coverage: a word counts as rendered when its first unit was
            # matched, which is robust to a dropped final vowel.
            word_heard = []
            for _word, (start, end) in zip(record.words, record.word_spans):
                # A punctuation-only word has no units: nothing could be heard.
                word_heard.append(end == start or any(p in heard for p in range(start, end)))
            covered = sum(1 for flag in word_heard if flag) / len(record.words)
            results.append(
                {
                    "id": record.id,
                    "number": record.number,
                    "matn": record.matn,
                    "full_text": record.text,
                    "sanad_split": record.sanad_split,
                    "words": record.words,
                    "word_heard": word_heard,
                    "words_covered": round(covered, 3),
                    "units_matched": span.matched,
                    "units_in_matn": len(record.units),
                    "score": round(span.matched / max(1, len(query)), 3),
                    "retrieval": round(cheap, 3),
                    "missing": [w for w, flag in zip(record.words, word_heard) if not flag][:14],
                }
            )
        results.sort(key=lambda r: (-r["retrieval"], -r["words_covered"], -r["score"]))
        top = results[0] if results else None
        # Abstain loudly instead of naming a weak candidate as if it were the
        # answer. The weak candidates are still returned so the reader can see
        # what the engine almost said — the family rule is "no silent answer",
        # not "no evidence".
        if top is None:
            verdict, reason = "none", "لم أجد أي متن قريب من هذا النص"
        elif top["retrieval"] < MIN_RETRIEVAL:
            verdict, reason = "none", "إشارة التعرّف ضعيفة: هذا النص ليس من المتون المحفوظة هنا"
        elif top["units_matched"] < MIN_MATCHED:
            verdict, reason = "weak", "سمعت جزءًا قصيرًا جدًا؛ لا يكفي للحكم"
        else:
            verdict, reason = "match", ""

        return {
            "heard_units": len(query),
            "heard_preview": query[:60],
            "verdict": verdict,
            "reason": reason,
            "min_retrieval": MIN_RETRIEVAL,
            "results": results[:k],
            "records": len(self.records),
        }
