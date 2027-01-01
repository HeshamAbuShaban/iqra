# Attribution — `morning.json`

The dhikr texts, their counts and their citations in this corpus are **not** ours. They are
redistributed under the terms of the source below, with attribution, as that licence requires.

| field | value |
|---|---|
| source | https://github.com/Seen-Arabic/Morning-And-Evening-Adhkar-DB |
| commit | `39d422f` |
| licence | MIT |
| imported | 2027-01-01 |
| tool | `tools/import_adhkar.py` |
| entries | 34 |
| total units | 3115 |
| repetitions | 1×: 18, 3×: 8, 4×: 2, 7×: 1, 10×: 2, 100×: 3 |
| citation parsed to a named collection | 33/34 |

The importer changed nothing in the text: it copied `content` verbatim, took `count` as the
repetition target, and carried the `source` string into the citation fields. Where the source
string did not name a collection, the corpus says so (`المصدر الأصلي (غير مسمّى في السجل)`) instead of guessing.

## What this corpus is *not*

- It is **not verified by a scholar**. The citations are the dataset's, and the original
  compilation's verification is not something this project can check.
- It is **not a licence to ship**: whoever ships it inherits the obligation to keep this
  attribution, and to satisfy themselves that the source's terms cover their use.
- It is **not complete**: it is the morning/evening set only.
