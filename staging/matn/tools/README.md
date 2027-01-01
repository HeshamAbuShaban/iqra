# tools/

The measurement harness. Nothing here ships in an app; all of it exists so a claim can be re-run.

| Tool | What it does | Output |
|---|---|---|
| `hadith.py` | loads a book from an open dataset, separates matn from sanad, explodes text to units through `wird`'s alphabet | — |
| `noise.py` | two synthetic corruption models: `uniform` and `structured` (near-miss + deletions) | — |
| `e1_corpus.py` | separation success, diacritics, citation completeness, duplication | `docs/measurements/E1-CORPUS.md` |
| `e2_retrieval.py` | builds the index over every usable matn, measures top-1/top-5 vs unit error | `E2-RETRIEVAL.md` |
| `e3_tracking.py` | full simulated session, whole-matn lock | `E3-TRACKING-<noise>.md` |
| `e3b_phrase.py` | same sessions, whole-matn vs phrase-level | `E3b-PHRASE-<noise>.md` |
| `summary.py` | injects the numbers into one page | `SUMMARY.md` |

```bash
git clone --depth 1 https://github.com/AhmedBaset/hadith-json /tmp/hadith-json
python3 tools/e1_corpus.py  --data-dir /tmp/hadith-json
python3 tools/e2_retrieval.py --data-dir /tmp/hadith-json     # ~70 s
python3 tools/e3_tracking.py  --data-dir /tmp/hadith-json --noise structured
python3 tools/e3b_phrase.py   --data-dir /tmp/hadith-json --noise structured
python3 tools/summary.py
```

Requirements: `matn/` and `wird/` as sibling directories (that is how the handoff ships them), and
nothing outside the Python standard library.

**Rules for editing this directory.** A number in a document must come from a script here, and the
script must print the dataset provenance into the document. If a hypothesis fails, the failing
number stays in the report — `E3b` exists because one did.
