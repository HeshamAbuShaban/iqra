"""Import An-Nawawi's forty from the raw `fawazahmed0/hadith-api` export.

The raw file is not in this repository (45 KB of published text that belongs to
everyone, not to us). This script is the reproducible step between the download
and `data/nawawi40.json`, so anyone can rebuild the corpus and diff it.

    curl -O https://raw.githubusercontent.com/fawazahmed0/hadith-api/1/database/originals/ara-nawawi.txt
    python3 scripts/import_nawawi.py ara-nawawi.txt

The raw format is one `number|text` record per line, fully vocalised, with the
isnad written out. We keep `text` verbatim and add nothing: the sanad/matn split
is derived later, at load time, by `matn_bridge._split_matn`, because a wrong
split should be a visible runtime decision, not a silent fact baked into a file.

Provenance and licence: `data/ATTRIBUTION.md`. Licence: Unlicense (public domain).
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent / "data" / "nawawi40.json"
SOURCE = "github:fawazahmed0/hadith-api database/originals/ara-nawawi.txt"
LICENCE = "Unlicense"
FETCHED = "2027-01-02"


def parse(raw: str) -> list[dict]:
    records: list[dict] = []
    for line in raw.splitlines():
        line = line.strip()
        if not line or "|" not in line:
            continue
        number, _, text = line.partition("|")
        number = number.strip()
        text = " ".join(text.split())
        if not number.isdigit() or not text:
            continue
        records.append(
            {"id": f"nawawi-{int(number)}", "number": int(number), "text": text}
        )
    records.sort(key=lambda r: r["number"])
    return records


def main(argv: list[str]) -> int:
    if len(argv) != 2:
        print(__doc__)
        return 2
    raw = Path(argv[1]).read_text(encoding="utf-8")
    records = parse(raw)
    if not records:
        print("no records parsed — wrong file?", file=sys.stderr)
        return 1
    payload = {
        "title": "الأربعون النووية",
        "source": SOURCE,
        "licence": LICENCE,
        "fetched": FETCHED,
        "count": len(records),
        "records": records,
    }
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(
        json.dumps(payload, ensure_ascii=False, indent=1) + "\n", encoding="utf-8"
    )
    print(f"wrote {OUT} — {len(records)} records, {OUT.stat().st_size} bytes")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
