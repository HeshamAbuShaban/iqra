# Why hadith is harder than Qur'an (and by how much)

Iqra reached 113/114 surahs on a 26-hour corpus because the Qur'an is the friendliest possible target:
fixed text, strong rhyme, tajweed rhythm, and a vast body of recorded recitation to validate against.
Hadith has none of that. These are the differences that change the architecture.

## 1. Length and shape

| | Qur'an ayah | Hadith matn |
|---|---|---|
| Units per segment | 10–80 | 80–400 |
| Rhythm | end-rhymed, metrical | prose, variable, often list-like |
| Pauses | at verse ends | mid-phrase, breath-driven |
| Repetition inside the text | rare | common: «قال… قال… قال» |

Longer segments mean a longer lock window, and one window can no longer hold the target. Consequences:

- **Phrase-level tracking**: align a matn in pieces and advance the position inside it, as Iqra
  advances word by word.
- **Slower latch**: the "consecutive windows" guard costs more latency on long texts.

## 2. Similarity is not an edge case, it is the norm

- **Same matn, different sanad** → byte-identical matn across entries; only the chain differs.
- **Same matn, one word different** → «لا يؤمن أحدكم حتى يحب لأخيه ما يحب لنفسه» variants.
- **Long shared openings** → dozens of matn begin «عن النبي ﷺ قال» or «كان رسول الله ﷺ».
- **Chapter-adjacent reports on the same topic** → near-duplicate phrasing.

For tracking this is *good* (retrieval finds a family); for grading it is *fatal* (the engine cannot
decide which variant you intended). Design rule: **grade against the variant set the teacher assigned**,
never against "the hadith".

## 3. The acoustic model is out of domain

Iqra's recogniser is trained on **Qur'an recitation**: slow, tajweed-coloured, professional. A student
revising hadith:
- speaks faster, with modern MSA or dialect colouring;
- drops case endings (إعراب) — «قال رسول الله صلى الله عليه وسلم» becomes a stream with elided finals;
- whispers (in a mosque, at night, on a bus);
- says «صلعم» or swallows the ṣalawāt entirely;
- inserts fillers («يعني»، «قال»), restarts, self-corrects.

Truth: **unknown until measured.** Three candidate ladders, cheapest first:
1. Reuse a Qur'an-trained phoneme model (Iqra's, MIT-licensed variants exist) — free, fast to try.
2. A general Arabic CTC/Conformer model — likely better on prose.
3. Fine-tune on 5–10 hours of hadith recitation — the real answer if 1 and 2 fail.

Do not build the app before step 1 gives a coverage number. That is experiment E3.

## 4. Proper names and the sanad

Isnad names are the hardest tokens for any recogniser and the most ambiguous. For **matn tracking** the
sanad is a nuisance: students skip it, rush it, or start at «قال رسول الله ﷺ». So:

- The sanad must be **ignorable**, not required: an optional prefix region, like Iqra's "open start".
- Names are excellent **retrieval anchors** (rare units) and terrible **grading targets** (never accuse on
  a name).
- Same reason sanad memorisation is out of scope: [00](00-EXECUTIVE_SUMMARY.md) #5.

## 5. Noise floor: a person is not a recording studio

In order of difficulty:
1. Quiet room, phone on the table — easy.
2. Walking outdoors — wind, traffic, variable distance.
3. Mosque — reverberation, other reciters, children.
4. Whispered revision at night — the hard one, and exactly how adhkar and hadith are often revised.

Any accuracy number must name its condition. A 95% claim measured in condition 1 and shipped to
condition 3 is a lie with good intentions.

## 6. What this means for the promise

| Promise | Feasible? |
|---|---|
| "I know which matn you are in" | Yes, with retrieval + alignment, if E2 passes |
| "I know where inside the matn you are" | Yes, phrase-level, with the Iqra-style lock |
| "You skipped a phrase" | Yes *as a question* — «لم أسمع هذا الموضع» — never «أسقطت» |
| "You said it wrong" | Only with a second listener + variant set + 0.80 heard guard; opt-in mode |
| "Your sanad is wrong" | No. Not now, not with this model |
