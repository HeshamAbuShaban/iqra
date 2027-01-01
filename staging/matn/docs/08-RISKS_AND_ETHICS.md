# Risks and ethics

## 1. The religious risk, which is the only one that can be fatal

**Attributing a wrong wording to the Prophet ﷺ is not a UX bug.** Three failure modes:

1. **Displaying an unverified text** as if it were the hadith. Mitigation: `verified_by` + `edition` are
   required; the gate refuses records without them; the UI shows the source on demand.
2. **Calling an authentic variant a mistake.** Mitigation: variant sets, and a rule that a difference
   must match *none* of the accepted variants before it can even be raised as a question.
3. **Calling a correct recitation a mistake** because the recogniser misheard. Mitigation: the 0.80
   heard-coverage guard inherited from Iqra, a second listener, and wording that says only what the
   engine knows: «لم أسمع هذا اللفظ بوضوح» — not «أخطأت».

**Standing rule:** the app never issues a verdict about a person. It reports what it heard and what it
could not hear. The teacher issues verdicts; the app is a notebook.

## 2. The authority risk

A student who trusts the app more than their sheikh is harmed by a *correct* app too. Therefore:

- Onboarding states plainly: this is not an ijaza, not a teacher, not a check on authenticity.
- No "completed" badge that implies ijaza. Progress is a private note.
- Session exports are designed to be handed to a teacher, not to replace the meeting.

## 3. Privacy

- Voice never leaves the device; no account; no sync.
- Recordings the student chooses to keep are local files, deletable in one action.
- A hadith session reveals religious practice and possibly location pattern: sensitive data, not telemetry.

## 4. Legal

- **Text redistribution** is the main exposure: [02](02-CORPUS_AND_LICENSING.md). Shipping a dataset with
  "no licence stated" is a risk, not a shortcut.
- **Translations** are separately licensed from the Arabic text.
- **Gradings** curated by a third party may be original compilation work.
- Model licences: verify each recogniser permits commercial, on-device redistribution before shipping
  (Iqra's downloadable models are MIT; gated models must stay user-supplied).

## 5. Technical risks and their triggers

| Risk | Trigger to watch | Response |
|---|---|---|
| Model out of domain on prose | E3 median recall < 0.8 | switch model or fine-tune before UI work |
| Retrieval ambiguity across variants | E2 top-5 < 80% | character n-grams + fuzzy, then a re-ranker |
| Whispered sessions fail | silent rate > 30% in that condition | dedicated collection + level normalisation; lower the claim |
| Long matn never latch | latch p95 > 3 s | shorter phrases in segmentation |
| Battery drain | > 8% per 20 min | smaller model, VAD gating, batch inference |
| Corpus drift after updates | a text changes under a saved session | version the corpus; sessions record the version |

## 6. What we will refuse to build

- A feature that scores a person's piety, consistency, or "quality of memorisation" as a number.
- Public leaderboards for hadith memorisation.
- Automatic "correction" that rewrites the student's wording to the standard text.
- Any claim of authenticity computed by the app.
- Any sanad grading.

## 7. The ethical test for every new feature

Ask, in order:

1. If the engine is wrong, does the student know it might be wrong?
2. Does the feature ever put words in the Prophet's ﷺ mouth without a citation on screen?
3. Does it substitute for a teacher, or prepare the student for one?
4. Would we be comfortable if the answer to (1) were "no" in front of a scholar?

Any "no" to 1 or 2, or "substitute" to 3, means the feature is cut — regardless of its metrics.
