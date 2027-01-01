# Corpus and licensing — the part that decides everything

An engine can be rebuilt. A corpus that attributes words to the Prophet ﷺ wrongly cannot be un-shipped.

## What "the corpus" actually contains

One hadith is not one string. Minimum viable record:

```json
{
  "collection": "صحيح البخاري",
  "edition": "اسم الطبعة التي نُسخ عنها",
  "book": "كتاب بدء الوحي",
  "chapter": "باب كيف كان بدء الوحي",
  "number_in_book": 1,
  "number_global": 1,
  "matn": "…إنما الأعمال بالنيات…",
  "sanad": "…عن عمر بن الخطاب…",
  "variant_of": null,
  "grading": {"value": "صحيح", "by": "البخاري", "source": "…"},
  "verified_by": "اسم المراجع",
  "verified_at": "2027-01-01"
}
```

Required, not optional: `matn` (separate from `sanad`), `edition`, `verified_by`. Must be modelled rather
than flattened: `variant_of`, repetition across chains, and chapter position (a matn may appear in more
than one chapter).

## Numbers, and why they are not a simple count

Using sunnah.com's numbering (as reported by open datasets — verify per edition):

| Collection | Numbered entries |
|---|---|
| صحيح البخاري | ~7,252 |
| صحيح مسلم | ~3,087 (its numbering convention differs) |
| سنن أبي داود | ~5,274 |
| جامع الترمذي | ~3,956 |
| سنن النسائي | ~5,754 |
| سنن ابن ماجه | ~4,341 |

Total ≈ 29,000 entries, but many are **the same matn through different chains**; Muslim's numbering
repeats numbers across books; the total depends on the convention (with/without repetitions, mu'allaq
reports included or not).

**Consequence for the engine:** the tracking unit is the **matn occurrence the student is saying**, and
the same matn may legitimately appear twice. The data model needs a stable `occurrence_id`, not "the
hadith". Two identical neighbours are exactly the double-count risk the sibling engine handles with a
watermark.

## Digital sources, with what each is good for

| Source | What it gives | Licence (as documented) | Use |
|---|---|---|---|
| **sunnah.com API** | Arabic + English, book/chapter structure, gradings | API key required; terms restrict scraping/redistribution of translations | Reference for structure; do not scrape |
| **fawazahmed0/hadith-api** | Arabic, English, book divisions, gradings for the Six + Muwaṭṭaʾ + anthologies | The Unlicense (per third-party documentation — verify) | Best starting point for matn + structure |
| **AhmedBaset/hadith-json** (+ Hadith-JSON-Engine) | sunnah.com text, one book per file, chapters; Engine edition adds scholar gradings | No licence stated for the base dataset; Engine is MIT | Useful; **do not redistribute** the unlicensed base |
| **abdelrahmaan/Hadith-Data-Sets** | Nine books as CSV, **with and without diacritics** | No licence stated | The "with diacritics" variant is gold for unit generation; legal review needed |
| **Open-Hadith-Data** (Jaguar16) | 17–18 collections, SQLite/JSON/CSV, **isnad/matn split**, CC0 structured data, MIT code | CC0 for structured data; English from sunnah.com under their terms | The only source documenting a real matn/isnad split |
| **Shamela (المكتبة الشاملة)** exports | edition-grade text: hadith number, matn marked as the edition marks it, narrators linked to a narrator database | Shamela is an archive of editions; each book's rights differ | Best long-term path for a *verified* corpus |
| **TahqiqArchive / Isnad_Database** | how others solved the same imports and what they refused to redistribute | MIT code; source data its own | Read their `DATA_SOURCES.md` before writing your own importer |

Rule: **the engine may consume data we may not redistribute; the repository may not ship it.** Ship a
manifest + importer; keep the files out of Git.

## The three text problems nobody warns you about

1. **Diacritics (tashkeel).** Units derive from letters+vowels. A dataset without diacritics produces a
   different unit sequence than a printed edition, and a correct recitation reads as unheard. Datasets
   differ; build from the "with diacritics" files, then correct against the edition.
2. **Variant wordings (رواية بالمعنى).** «أعوذ بكلمات الله التامات» / «التامّات»; «من شر ما خلق» present or
   absent; Bukhari and Muslim can differ by a word. **This is not a student's mistake.** The engine
   must hold accepted variants per occurrence and align against all, taking the best.
3. **Split matn across chapters.** Long hadith are reported in pieces; the teacher assigns a section.
   The unit of tracking must be "what was assigned", not "what the database row says".

## Licensing summary (and the honest gaps)

- **Hadith text itself**: classical, public domain in substance.
- **A digitisation**: may carry rights. "No licence stated" means *all rights reserved by default* in
  most jurisdictions — the conservative reading, and the one to plan with.
- **English translations**: sunnah.com's are not free to redistribute; a translation you commission is
  yours.
- **Gradings**: factual attributions, but a curated compilation of them may be original work.
- **App-store review**: hadith apps are often asked to show sourcing; unverifiable text is a rejection
  risk, not just an ethical one.

**Recommended path:** prototype on CC0/Unlicense sources, record every field's provenance, and only
then invest in a verified corpus from Shamela-style edition exports with a named reviewer. Publish with
a licence you have the right to grant.

## Corpus size sanity check (for planning, not for promises)

| Scope | Matn | Units per matn (est.) | Total units |
|---|---|---|---|
| الأربعون النووية | ٤٢ | 80–250 | ~6,000 |
| عمدة الأحكام | ~٤٥٠ | 80–300 | ~80,000 |
| بلوغ المرام | ~١,٤٠٠ | 80–300 | ~250,000 |
| رياض الصالحين | ~١,٩٠٠ | 60–400 | ~350,000 |
| الكتب الستة (متون فقط) | ~10,000+ distinct | 80–400 | ~2,000,000+ |

Two million units is still small for a phone (a few MB of index). **Size is not the blocker; retrieval
ambiguity is.**
