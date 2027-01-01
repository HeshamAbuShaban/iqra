# Corpus and sources

## What is in the repository

`data/morning_sample.json` — **five** adhkar chosen to exercise the engine (a Qur'anic passage, a
three-times dhikr, a hundred-times dhikr, a short tasbih, a long du'a). The file declares
`"SYNTHETIC TEST SAMPLE"` in its own text, and the gate fails if that word disappears.

Every entry carries:

```json
"source": {"kind": "hadith", "collection": "صحيح مسلم",
           "reference": "كتاب الذكر والدعاء",
           "note": "يُثبَّت رقم الحديث من طبعة معتمدة قبل النشر"}
```

Three entries carry that note on purpose. **A reference without a verified number is not a
reference**, and pretending otherwise is the failure mode this repository exists to avoid.

## The two independent problems

### 1. Text accuracy (religious, non-negotiable)

- Every dhikr traced to a named edition: collection, book, hadith number, and who checked it. A
  `verified_by` field and a `checked_at` date, not a vibe.
- Vocalisation must match the edition: units derive from letters+vowels, so a wrong vowel is a wrong
  unit sequence, which is a wrong text.
- Repetition counts (٣×، ٧×، ١٠٠×) are part of the content, not app convention.
- Variant wordings exist («أعوذ بكلمات الله التامّات» with/without «من شر ما خلق»). Pick one, record it,
  and never silently "fix" a recitation that follows another authentic wording.

### 2. Licensing (legal, unresolved — a blocker, not a formality)

- **«حصن المسلم»** is a modern compilation (Sa'id b. Ali b. Wahf al-Qahtani, 1409 AH). Being a
  compilation of Qur'an and hadith does **not** make the compilation public domain: selection,
  arrangement and translation carry their own rights. Libraries that host it state the author's
  permission for **personal preview/download only**, with further use requiring his permission — so
  shipping it inside an app needs written permission, not an attribution line.
- **Qur'anic text** is public domain in substance; a specific **digital edition** (encoding, diacritic
  markup) is usually licensed.
- **Hadith text** is public domain; a specific **digitisation** may not be.

**Recommended path:** compile in-house from public-domain hadith digitizations, verify against printed
editions with a named reviewer, and publish the corpus with an explicit licence you have the right to
grant. Do not scrape a popular app's adhkar list, and do not assume "it is only du'a".

**Until then:** ship user-supplied or public-domain adhkar only, and keep the sample at five entries.

## Corpus format

- **Order is data.** Morning/evening/night order belongs to the corpus, not the UI.
- **Ids are stable strings**, not indices: position changes, ids do not.
- **One alphabet per corpus**; a mixed corpus fails to load.
- **Repeat is a number**, and `repeat_index` is exposed so the UI can show «٣ / ٧».
- **Different corpora are different files** (morning, evening, sleep, after prayer), loaded one at a
  time. A session belongs to one corpus; the tracker is not asked to guess which book you opened.

## Review checklist before adding a dhikr

1. Text matches a printed edition letter for letter, including tashkeel.
2. Reference names collection + book + number, seen in that edition.
3. The count (if any) is stated in the source.
4. The chosen wording variant is written in `note`.
5. `python3 engine/replay/run_checks.py` still passes (it fails on a missing citation).
