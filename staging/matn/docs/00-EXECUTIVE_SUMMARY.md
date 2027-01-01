# Executive summary — the verdict, per scope

Five scopes hide inside "an app for memorising hadith". They have different verdicts, and conflating
them is how projects die: someone builds the hardest one, discovers it needs research, and concludes
the idea was bad.

| # | Scope | Verdict | Why |
|---|---|---|---|
| 1 | **Track a student through a short matn collection** (الأربعون النووية ٤٢، عمدة الأحكام ~٤٥٠): knows the position, advances without tapping, shows what was not heard | **GO** | Small, ordered, citable corpus; the alignment kernel already exists and is gated; the failure mode is cheap (wrong position, fixed by a glance) |
| 2 | **Same, for the medium mutun** (بلوغ المرام ~١٤٠٠، رياض الصالحين ~١٩٠٠) | **GO, conditionally** | Needs a retrieval step (you cannot search 1,400 matn every window) and real recording measurements before any accuracy claim |
| 3 | **"Which hadith am I reciting?" — retrieval by voice over the Six Books** | **GO — and it may be the real product** | A pure search problem over text; the acoustic model need not be perfect; useful on day one even at 70% top-5 |
| 4 | **Full grading over the Kutub al-Sittah, word by word, with verdicts** | **CONDITIONAL — measure first** | Large, repetitive across chains and narrations; the accusation risk is religious, not merely UX. Requires the precision study in [06](06-EXPERIMENTS.md) |
| 5 | **Sanad (isnad) memorisation** | **NO-GO for now** | Hundreds of names per book, chains repeated with variants, low measured demand, no acoustic advantage — and errors land on the honour of narrators |

## The three findings that shape the plan

### 1. The corpus is not the Qur'an: repetitions, variants, no single "correct" wording
Bukhari's numbered entries (~7,252 on sunnah.com) include many chains for the same matn; the Six Books
total ≈ 29,000 numbered entries but far fewer distinct matn. The same matn appears with different
wordings (رواية بالمعنى), split across chapters, with a sanad whose names repeat across the whole book.
**Consequence:** the data model must store *text + sanad + variant + grading + edition*, not a string.
An engine that assumes one canonical string per hadith will manufacture false "mistakes". See [02](02-CORPUS_AND_LICENSING.md).

### 2. Adhkar-scale tracking does not scale by adding more dhikr
The sibling engine searches a bounded forward band because adhkar are 5–30 items. For 1,400 matn that
fails: one lucky match jumps across the book. The missing piece is **retrieval first** — a coarse
candidate search (unit 3-gram inverted index over the matn table, top-k), then exact alignment inside
the candidates. That is a new module, not a parameter. See [04](04-ENGINE_AND_ARCHITECTURE.md).

### 3. The dangerous verdict is not "wrong word" — it is "you changed the Prophet's words"
Iqra's discipline applies with doubled force: a verdict may only ever *remove* blame, the 0.80
heard-coverage guard applies, and a difference may be shown only as «لفظ مختلف محتمل» with the audio
evidence, never as a red error. A difference between two authentic narrations is not a mistake at all.
See [08](08-RISKS_AND_ETHICS.md).

## The cheapest decisive step

Two days, no model training, no app: the four experiments in [06](06-EXPERIMENTS.md). They answer
(a) can the corpus be made clean and citable, (b) does voice retrieval work well enough, (c) does the
existing alignment kernel hold on hadith prose, (d) how precise can an accusation be. If E1 and E2 pass,
the project is worth 8–12 weeks of engineering. If E3 fails on recall, no amount of UI rescues it — and
that is exactly the sentence we want to be able to say early.

## What this study does *not* claim

- No accuracy number: nothing recorded, no model run on hadith audio.
- No product decision: recommendations are conditional on measurements that do not exist yet.
- No religious authority: the app helps a student notice; the sheikh and the ijaza remain the
  institution. A tool that pretends otherwise is harmful even when it is accurate.
