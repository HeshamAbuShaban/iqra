# Maintaining and upgrading this app

Read `docs/CORE_LOGIC.md` first. That file tells you what the app does at each
step. This file tells you how to change it, how to prove the change, and how to
put the app on a phone.

The words follow the same rule as `CORE_LOGIC.md`: short sentences, one idea in
each sentence, the active voice, and approved words. Some technical words do not
have a simple alternative. Those words stay.

---

## The one rule that never moves

> **A verdict is an accusation.**

Before you change anything, answer one question. Can this change make the app
blame a reciter for something that is legal? If the answer is yes, or if you
cannot tell, do not ship it. Ask a question first.

A wrong verdict is worse than no verdict. A reciter who sees one bad verdict will
not trust the good ones.

---

## How to change recognition code

1. Read `docs/CORE_LOGIC.md`. Find the step you will change: detect, decode,
   judge, move, paint, or record.
2. Make the change.
3. Run the gate. See "How to run the gate" below.
4. Put the APK on the phone.
5. Ask the user to recite. A device session record is the only evidence that
   the change works.
6. Update `docs/STATUS.md`, `docs/CORE_LOGIC.md`, and `docs/TODO.md`.
7. Commit. Then push.

Change the documents in the same commit as the code. A change to the code that
leaves the documents stale teaches the next person a lie.

---

## How to run the gate

```
python3 engine/replay/run_checks.py
```

The gate runs 53 checks. It takes about four minutes. All checks must pass.

To run one check:

```
python3 engine/replay/run_checks.py --only dead_code
```

Some checks need the gated audio model. Those checks report SKIP when the model
is absent, and they say so. A check that reports SKIP over an empty set is a lie.
Never treat a SKIP as a PASS.

---

## How to add a check

Every check must be shown able to fail. This is the whole rule.

1. Write the check.
2. Break the thing the check measures. Confirm the check goes red.
3. If the break did not turn it red, the check measures nothing. Delete it, or
   write it again.
4. Add the check to the `CHECKS` list in `engine/replay/run_checks.py`.

Two faults to avoid:

- **Do not check for a symbol.** Do not grep for a function name or a variable
  name. A name is not a behaviour. A check written against a name fails when the
  name is deleted and the behaviour is still correct. It also passes when the
  name survives and the behaviour is gone. `handoff_boundary.py` failed for
  exactly this reason. It grepped for a variable that was removed, and it went
  red on code that was still correct.
- **Do not let prose satisfy the check.** Strip comments before you look for a
  match. A comment that says "this is checked" is not the check.

Three checks exist here because of faults the first ones could not see:

| Fault | What happened | What it cost |
|---|---|---|
| A check parsed the wrong number from a two-number line | `word_verdicts` printed `"0 failed"` of its own while 64 cases failed | 64 failures reported as a pass, for weeks |
| A check grepped for a substring the script printed always | `lock_trace` tested `oscillations=0`, which its own script prints unconditionally | Disabling the lock's forward branch left it green |
| A check required four spaces of indentation | `dead_code` skipped every declaration in `MainActivity.kt` | 43 dead declarations invisible in one file |

Write the check against the behaviour. Break the behaviour. Watch it go red.

---

## How to put another recogniser in

The app hears through one interface, `ml/Recogniser.kt`: audio in, sounds out. The
lock, the verdicts and the screens do not know which model is behind it. The reader
chooses one in Settings. Do not delete an old model when you add a new one.

**A model that sherpa-onnx can stream needs no code.** Describe it in
`ml/VoiceModel.kt`, in the list `all`:

| Say | Why |
|---|---|
| `id` | Each session record names the model that heard it. Never use one id for two models. |
| `modelFile`, `tokensFile` | Where the app looks for them, in the shared folder or in its own |
| `reads`, `moves` | `T` and `decode_chunk_len` from the model's metadata. How long the gate stays open after the voice, and which audio a sound belongs to, come from them. |
| `text` | How the Quran is written in this model's sounds: a `SpokenText`. `PlainText` is letters and short or long vowels. `TaughtText` is the table that the first model was taught. |
| `separateVowels` | True when the model writes a letter and its vowel as two tokens |
| `source` | Address, size and SHA-256, when the licence lets the app fetch it. Without it the reader has to copy the files to the phone. |

**Another kind of model needs one class** that implements `Recogniser`, and a factory
installed at the session boundary—no lock, verdict, or screen branch:

```kotlin
Voice.install(RecogniserFactory { model -> MyRecogniser(model) })
```

The recogniser exposes its `VoiceModel`; its expected `text` and session record id must
come from that same model. `Voice.create(model, factory)` is the side-effect-free form
used by tests. Install between sessions, never while a stream is live.

**The second listener is a part of its own.** `ml/SecondListener.kt` gets a second or
two of audio and says how likely each sound is, moment by moment. It works with any
recogniser, because both sides are written in plain sounds. `ml/WordChecker.kt` is the
one that ships.

Settlement is shared in `ml/PhonemeMapper.kt`: `defend` applies the guards and
`settleSecond` applies the second listener's answer without letting it originate a
charge. `PracticeViewModel` supplies the session facts and then publishes the advisory,
charge capture, lock, and streak once for either path. Keep pure settlement cases in
`ml/SettleSecondTest.kt`; when moving these rules, retarget the model-free replay gates
rather than leaving assertions on deleted VM-side guard blocks.

Before anybody recites to a new model, put real recitation through it:

```
engine/sim/run.sh listen <id> 0.15 <surah>=<folder with SSSAAA.mp3> ...
```

That is this app's own engine, with the real model, and with 15% of the words changed in
the *text*. The reciter is right, so against that text he makes mistakes at places we
know. Read three numbers: words said right that turned red, words said right that were
called right, and changed words that were caught. See `engine/sim/README.md`.

A new model replaces the present one only by the rule in `engine/shootout/README.md`: it
flags mistakes more precisely, and it is as fast or faster.

---

## How to add a tajweed rule

The engine cannot judge some things. Do not force it. Add the rule in the right
shape.

The three shapes, in order of preference:

1. **A hard prohibition.** The rule says the app may not accuse on this
   difference at all. Use this when the difference is legal, no matter how common
   it is. Example: madd length, where 9,706 of 51,395 sites let you choose.
2. **A guard that removes blame.** The app stops accusing at a specific,
   measurable place. Use this when the difference is legal in one position only.
   Example: the first unit after a waqf mark, or the last unit of a word whose
   final letter need not be said.
3. **An advisory.** The app notes the difference and says nothing about blame.
   Use this when you cannot tell a legal difference from an error.

Never do this:

- Do not make a rule that can add blame. A rule that only removes blame is
  safe by construction. A rule that adds blame needs a measured threshold first.
- Do not write a rule you cannot measure. The sweep over 6,112 ayat of reference
  audio found that the optional-final guard removes **2%** of the reference
  reciter's false accusations. The same guard removed 5 of 16 in the user's four
  sessions. The small sample was enriched for that class. Measure on the corpus
  before you claim a fix.
- Do not leave a rule that cannot fire. A rule that looks like a safety measure
  and is dead code is worse than no rule.

---

## How to put the app on the phone

```
cd android
./gradlew :app:assembleDebug
adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

The recogniser needs its model and tokens, and the speech detector, under `/sdcard/Iqra`.
They are not bundled. The setup screen shows which are there. It offers the two engines
that may be downloaded, so a phone without the gated model can still listen.

Say "pushed" for git and "installed" for the phone. They are two different
facts. Conflating them has twice left the user believing a build was on the
device when it was not.

---

## How to know the app works

A green gate is not proof. A green gate proves the checks pass. Three kinds of
evidence, in order of weight:

| Evidence | What it proves | What it does not prove |
|---|---|---|
| A device session record | What the app did on the phone, with the user's voice | Nothing about a different voice or room |
| A corpus sweep over the reference reciter | That a class of defect exists | What the user saw. The harness fits its own window; the app uses a different one |
| A green gate | That the checks pass | That the app is correct |

When you report a number, say which of the three produced it, and say which
window it was measured in.

---

## Ownership

| Area | Owner |
|---|---|
| `PracticeViewModel.kt`, `PhonemeMapper.kt`, `MainActivity.kt`, `engine/replay/*`, `docs/*` | The recognition work described here |
| `data/PracticeLog.kt`, `ui/SettingsScreen.kt` | Another agent. Stage by path, and run `git status` before you commit |
| `ui/theme/*`, chart helpers, `HomeScreen.kt` | The styling surface. Dead-code deletion is allowed here after `dead_code.py` flags it |

The device is one thing. Install once, and ask for a session before you change
the app again.

---

## The open defects, in order

These are measured, not guessed. The numbers are in `docs/STATUS.md`.

| Defect | Size | Status |
|---|---|---|
| The first word of an ayah is accused falsely | 320 of 768 in the reference corpus, 42% | Three hypotheses measured and rejected. Cause unknown. |
| `noWindowWords` returns on long sessions | 2,501 words over 1,428 s | Open. Scales with session length and lock moves. |
| The gated long jump skips an ayah | 2 measured events | Replaced on 21 December by following the voice. Simulated; needs a device session. |
| Page turn at a surah end | code changed | Unconfirmed on a device |
| The standing-word pointer | can be null | Open |
| UI polish: text size, list order, RTL on live | reported | Deferred |

Do not close one of these without a measurement that names the cause. Do not
close two of them with one commit.

---

## If you only remember one thing

Break the thing, then look at the check. If it stays green, the check is
decoration.
