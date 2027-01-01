# Sources

Reading order if you pick this up cold: `00-EXECUTIVE_SUMMARY` → `02-CORPUS_AND_LICENSING` →
`06-EXPERIMENTS`.

## Primary engine references (this author's own work)

| Item | What it gives |
|---|---|
| [Iqra](https://github.com/HeshamAbuShaban/iqra) (MIT) | recognition pipeline, the lock, no-accusation verdict discipline, the 53-check gate, measurement-corpus lessons |
| Iqra `docs/RECOGNITION_ROOT_CAUSE.md` | the alphabet mismatch that made coverage 0.00 for months |
| Iqra `docs/LESSONS.md`, `TAJWEED_AND_MEMORISATION.md` | which verdicts may only *remove* blame (madd, waqf, qalqalah, final vowel) |
| [wird](https://github.com/HeshamAbuShaban/wird) (MIT) | the extracted kernel: alignment, compact span, lock with consecutive windows, watermark, repetition, bounded band |
| `wird/docs/LOCK_AND_ADVANCE.md` | why the engine must be easy to stay and hard to advance |

## Hadith data (verify licences before use — see [02](02-CORPUS_AND_LICENSING.md))

| Source | Notes |
|---|---|
| sunnah.com + [developers page](https://sunnah.com/developers) | API key required; offline dump "not available yet"; terms restrict scraping |
| [fawazahmed0/hadith-api](https://github.com/fawazahmed0/hadith-api) | Arabic/English, book divisions, gradings; documented as The Unlicense |
| [AhmedBaset/hadith-json](https://github.com/AhmedBaset/hadith-json) | sunnah.com text as JSON per book; base dataset states no licence; Hadith-JSON-Engine adds gradings (MIT) |
| [Jaguar16/open-hadith-data](https://github.com/Jaguar16/open-hadith-data) | 17–18 collections, SQLite/JSON/CSV, **isnad/matn split**, CC0 structured data, MIT code, English from sunnah.com under their terms |
| abdelrahmaan/Hadith-Data-Sets | nine books as CSV, **with and without diacritics**; no licence stated |
| [Salman-Naif/Isnad_Database](https://github.com/Salman-Naif/Isnad_Database) | documents how another team imported these datasets, what they refused to redistribute, and Shamela's narrator-linked matn |
| [icarnival868/TahqiqArchive](https://github.com/icarnival868/TahqiqArchive) | 12 collections, 65,838 reports; states its sources and licences explicitly |
| Shamela (المكتبة الشاملة) exports | edition-grade text with hadith numbers and matn marked as the edition marks it |

**Verification status:** every licence statement above is as documented by those projects at the time of
writing and must be re-checked before any redistribution. None of those files are included here.

## Prior art (Qur'an, not hadith)

Tarteel, Hifzy, Hifzan, Hifz AI, Hafiz — all Qur'an memorisation, several with live mistake detection. A
search for an equivalent hadith-memorisation tracker with speech recognition returned none; that is an
observation from a limited search, not a market study, and should be verified with users rather than
assumed as an opportunity.

## Concepts (not page citations)

- **المتن / الإسناد**: the Prophet's ﷺ words vs the chain. The split is the single most important data
  operation in this project.
- **الرواية بالمعنى**: transmission by meaning, producing legitimate wording variants.
- **الإجازة**: authorisation to transmit; the institution this app must not imitate.
- **التخريج**: locating a hadith in the collections — the scholarly analogue of the retrieval feature.

Any specific reference to a printed edition must be added by the human reviewer who checked it, with
their name and date. This project does not accept "it is well known".
