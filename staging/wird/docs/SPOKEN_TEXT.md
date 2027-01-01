# SpokenText: the alphabet is the project

Iqra's root-cause document ends with a sentence worth more than its model: **the text and the
recogniser did not share an alphabet, so coverage was 0.00 on every attempt** — and months of tuning
went into a pipeline that could never have worked. The fix was not a better model; it was forcing both
sides through one unit inventory.

Here that is a type, not a comment:

```python
@dataclass(frozen=True)
class SpokenText:
    units: tuple[str, ...]
    alphabet: str = DEMO_ALPHABET_ID
```

- Nothing reaches the aligner except through `to_units()`.
- Every `SpokenText` carries the id of the table that produced it.
- `Tracker.feed()` raises if the heard window and the corpus disagree; `Corpus` refuses to load a mix.
  There is no "slightly wrong alphabet" path.

## What the demo table is, and is not

`demo-ipa-lite-v0` is a letter map with four transformations:

| Step | What happens | Why |
|---|---|---|
| `normalize` | drop tatweel and joiners | no sound |
| `normalize` | drop harakat / tanwin / shadda / sukun | the demo encodes no vowel colour |
| `normalize` | `أ إ آ ٱ` → `ا` | alef variants are one sound class; splitting them is how Iqra lost coverage |
| `to_units` | crude vowel doubling | so a held vowel differs from a short one |

It does **not** model idgham, ikhfa, iqlab, qalqalah, madd lengths, or a stopped vs continuing ta
marbuta (`ة`). `ة` is kept as `h`, so a reader who stops on it reads as a substitution — a known,
documented gap; fixing it needs the real table, not a patch here.

## What a real corpus taught the alphabet (2027-01-01)

Running the table over 10,982 real hadith records broke it three times, and the fixes are now checks
in the gate:

| what the corpus contained | what happened before | rule now |
|---|---|---|
| U+200F / U+200E / U+061C marks (2,103 of them in 1,767 records) | `ValueError` on an invisible character | all Unicode `Cf` characters are stripped |
| commas, brackets, dashes, `۞` ornaments | `ValueError` on punctuation | punctuation and decorative symbols are silent, and **counted** in `skipped_editorial` |
| numerals (٣ / 3) | `ValueError` | silent and counted: they are editorial, not recited |
| Latin letters, Greek | silently wrong words (the Iqra failure) | still a hard error — another script means the wrong corpus |

The principle this preserves: *editorial* characters may be dropped, *foreign letters* may not. The
first is the shape of real text; the second is the bug that cost Iqra months.

## Building the real table

1. **Pick the recogniser and pin its output unit set.** Iqra ships a phoneme-emitting streaming
   Zipformer via sherpa-onnx, with the unit list as data (220 units in its alignment table). The unit
   inventory is the contract; everything else is downstream.
2. **Emit the table from the model, not from a textbook.** If the table says `ħ` and the model says
   `ح`, the table is wrong and coverage is zero — invisible in the code.
3. **Explode every dhikr at build time** and store text + units. Runtime compares units; the person
   reads text.
4. **Measure before tuning.** Report coverage of a *correct* recitation against its own text. Below 0.9,
   stop: the table is wrong and thresholds cannot rescue it.

## The domain problem nobody should skip

Iqra's model was trained on **Qur'an recitation**. Adhkar are du'a and hadith prose: different rhythm,
different vocabulary, no tajweed cadence, often whispered. A Qur'an-trained phoneme model may transfer
better than an MSA acoustic model (both careful, slow, classical), or may not. **That is an open
measurement, not an opinion** — Phase 1 in [ROADMAP.md](ROADMAP.md), and the gate keeps it as a SKIP.

If it transfers poorly, the ladder is: general Arabic CTC model → fine-tune on adhkar audio → if still
poor, reduce the claim (track the *position* of a dhikr, not its every word). The interface does not
change at any rung: `Recogniser.hear(audio) -> list[str]`.
