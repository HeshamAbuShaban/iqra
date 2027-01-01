#!/usr/bin/env python3
"""Import an openly licensed adhkar dataset into a `wird` corpus.

This is the tool that turns a real corpus into something the tracker can read,
and it refuses to do the two things that would make the corpus untrustworthy:

* **it never invents a citation** — the source string travels with each dhikr,
  the collection is parsed out when it is named, and it says so plainly when it
  is not (`SOURCE_UNNAMED`);
* **it never silently drops a dhikr** — a text whose characters cannot be mapped
  to the alphabet is reported by id and the import fails loudly, because a corpus
  missing one dhikr is a corpus that miscounts a session.

Usage:
    python3 tools/import_adhkar.py \\
        --source ../Morning-And-Evening-Adhkar-DB/ar.json \\
        --repo https://github.com/Seen-Arabic/Morning-And-Evening-Adhkar-DB \\
        --out data/corpus/morning.json
"""
from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))

from engine.corpus import Corpus, Segment, Source  # noqa: E402
from engine.spoken import to_units  # noqa: E402

SOURCE_UNNAMED = "المصدر الأصلي (غير مسمّى في السجل)"

#: Collections that actually appear in adhkar citations, longest first so
#: «صحيح البخاري» wins over «البخاري».
COLLECTIONS = [
    "صحيح البخاري", "صحيح مسلم", "سنن أبي داود", "سنن الترمذي", "جامع الترمذي",
    "سنن النسائي", "سنن ابن ماجه", "مسند أحمد", "موطأ مالك", "المستدرك",
    "صحيح ابن حبان", "صحيح ابن خزيمة", "الترغيب والترهيب", "رياض الصالحين",
    "البخاري", "مسلم", "أبو داود", "الترمذي", "النسائي", "ابن ماجه", "أحمد",
    "الحاكم", "الطبراني", "البيهقي",
]


def parse_collection(raw: str) -> str:
    for name in COLLECTIONS:
        if name in raw:
            return name
    return SOURCE_UNNAMED


def parse_reference(raw: str) -> str:
    """A short, checkable reference: the first citation or number in the string."""
    numbers = re.findall(r"(?:رقم|حديث)\s*[:\s]*([0-9]{1,5})", raw)
    if numbers:
        return f"رقم {numbers[0]}"
    trimmed = raw.strip()
    return (trimmed[:160] + "…") if len(trimmed) > 160 else trimmed


def commit_of(repo_dir: Path) -> str:
    try:
        return subprocess.run(
            ["git", "-C", str(repo_dir), "rev-parse", "--short", "HEAD"],
            capture_output=True, text=True, check=True,
        ).stdout.strip()
    except Exception:  # noqa: BLE001
        return "unknown"


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--source", required=True)
    ap.add_argument("--repo", required=True)
    ap.add_argument("--licence", default="MIT")
    ap.add_argument("--out", default="data/corpus/morning.json")
    ap.add_argument("--id", default="adhkar-morning-evening")
    ap.add_argument("--title", default="أذكار الصباح والمساء")
    args = ap.parse_args()

    src = Path(args.source)
    raw_items = json.loads(src.read_text(encoding="utf-8"))
    raw_items.sort(key=lambda x: x.get("order", 0))

    segments = []
    failures = []
    for item in raw_items:
        text = (item.get("content") or "").strip()
        if not text:
            continue
        try:
            to_units(text)
        except ValueError as exc:
            failures.append((item.get("order"), str(exc), text[:60]))
            continue
        raw_source = (item.get("source") or "").strip()
        segments.append(
            Segment(
                id=f"dhikr-{item.get('order', len(segments) + 1):02d}",
                kind="dhikr",
                arabic=text,
                repeat=int(item.get("count") or 1),
                source=Source(
                    kind="hadith",
                    collection=parse_collection(raw_source),
                    reference=parse_reference(raw_source) or "غير مذكور",
                    note=raw_source[:600],
                ),
            )
        )

    if failures:
        print(f"FAILED: {len(failures)} dhikr could not be mapped to units:")
        for order, err, preview in failures:
            print(f"  #{order}: {err} :: {preview}")
        return 1

    corpus = Corpus(id=args.id, title=args.title, segments=tuple(segments))
    out = ROOT / args.out
    out.parent.mkdir(parents=True, exist_ok=True)
    payload = {
        "id": corpus.id,
        "title": corpus.title,
        "notice": (
            "Imported corpus. Text and citations come from the source named in "
            "ATTRIBUTION.md in this directory; the importer did not edit them. "
            "Every reference must still be checked against a printed edition by a "
            "named reviewer before a released app claims it."
        ),
        "segments": [
            {
                "id": s.id,
                "kind": s.kind,
                "arabic": s.arabic,
                "repeat": s.repeat,
                "source": {
                    "kind": s.source.kind,
                    "collection": s.source.collection,
                    "reference": s.source.reference,
                    "note": s.source.note,
                },
            }
            for s in corpus.segments
        ],
    }
    out.write_text(json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    counts = {}
    for s in corpus.segments:
        counts[s.repeat] = counts.get(s.repeat, 0) + 1
    named = sum(1 for s in corpus.segments if s.source.collection != SOURCE_UNNAMED)
    commit = commit_of(src.parent)

    attribution = f"""# Attribution — `{out.name}`

The dhikr texts, their counts and their citations in this corpus are **not** ours. They are
redistributed under the terms of the source below, with attribution, as that licence requires.

| field | value |
|---|---|
| source | {args.repo} |
| commit | `{commit}` |
| licence | {args.licence} |
| imported | {date.today().isoformat()} |
| tool | `tools/import_adhkar.py` |
| entries | {len(corpus.segments)} |
| total units | {corpus.total_units} |
| repetitions | {", ".join(f"{k}×: {v}" for k, v in sorted(counts.items()))} |
| citation parsed to a named collection | {named}/{len(corpus.segments)} |

The importer changed nothing in the text: it copied `content` verbatim, took `count` as the
repetition target, and carried the `source` string into the citation fields. Where the source
string did not name a collection, the corpus says so (`{SOURCE_UNNAMED}`) instead of guessing.

## What this corpus is *not*

- It is **not verified by a scholar**. The citations are the dataset's, and the original
  compilation's verification is not something this project can check.
- It is **not a licence to ship**: whoever ships it inherits the obligation to keep this
  attribution, and to satisfy themselves that the source's terms cover their use.
- It is **not complete**: it is the morning/evening set only.
"""
    (out.parent / "ATTRIBUTION.md").write_text(attribution, encoding="utf-8")

    print(f"wrote {out} — {len(corpus.segments)} adhkar, {corpus.total_units} units")
    print(f"wrote {out.parent/'ATTRIBUTION.md'}")
    print(f"repetitions: {counts}")
    print(f"citations naming a collection: {named}/{len(corpus.segments)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
