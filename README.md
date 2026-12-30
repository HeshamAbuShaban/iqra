# Iqra

**On-device Qur'an recitation practice.** Iqra follows your recitation through the 604-page Madinah mushaf and shows you what it heard, word by word, so you can see where you drifted while practising alone.

Android 8.0+ · 604-page Madinah mushaf · MIT licence · [CI](https://github.com/HeshamAbuShaban/iqra/actions/workflows/build.yml) · [53-check measurement gate](#quality-the-measurement-gate)

> A verdict is an accusation. Painting a word red tells someone they recited the Book of Allah wrongly. Never let a false accusation ship, and never let a non-verdict be drawn as one.

---

**Contents** · [Why](#why) · [Features](#features) · [Limits](#what-it-will-not-do) · [How it works](#how-it-works) · [Quick start](#quick-start) · [Layout](#project-layout) · [Quality](#quality-the-measurement-gate) · [CI & releases](#cicd-and-releases) · [Docs](#documentation) · [Contributing](#contributing) · [Licence](#licence-and-attribution)

## Why

Learning to recite from memory is one of the most demanding things a person can do: the text is in your head, every word must come out in order and rhythm, and for most of the journey the only feedback is a teacher - which is exactly what it should be, and also scarce, unevenly available, and expensive.

Iqra does not replace the teacher. It is a **second pair of eyes for the hours you practise alone**. You recite, it follows, and afterwards you can inspect where you drifted: the word you skipped, the word that came out wrong, the verse you lost and had to find again. It never claims your recitation is correct; it shows you what it heard so you can compare that against what you meant.

## Features

| | |
|---|---|
| **Mushaf navigation** | All 604 pages of the standard Madinah mushaf, verse by verse. The reading lock moves with your recitation. |
| **Word-level judging** | A word is marked correct or wrong only when the evidence exists. A word the engine could not hear stays **unheard** - a non-verdict that never counts against you. Where a wrong word's charge begins is recorded as a fraction of its own sounds. |
| **Evidence, kept** | Each session records every word's verdict and decision moment, the sounds the model heard, and optionally the session audio. Any wrong word can replay the audio before its verdict; a mistake map plots the session on the recording's timeline. Everything stays in private app storage and dies with the session. |
| **Memorisation mode** | Hide verses: nothing is painted over words you have not reached - no position, no recite bar, no highlight. Only your own verdicts open a mask, and a coverage strip still shows progress. |
| **Finding your place** | Jump by surah, ayah, or page - whichever you touch drives the other two - with a preview before you go. Saved ayahs and pages resume at exactly the place they name. |
| **Live engine lens** | One toggle shows the loaded acoustic model, the gate state, per-verse coverage against thresholds, and every verdict as it lands. |
| **Localised interface** | Arabic and English today, built so a new language is a set of strings, not a code change. Right-to-left layout is handled per screen, not bolted on. |
| **Private by construction** | No account, no subscription, no network at runtime, no uploads. |

## What it will not do

- **It is not a judge of your recitation.** Tajweed, meaning, and correctness in the sense a teacher means it are not what it measures. It compares what it heard against the written text.
- **It cannot hear a word the acoustic model has never learned.** A near-silent word in training reads as unrecognised, and the honest output is "I did not hear this", not a confident error.
- **It is not a substitute for a teacher.** It is a practice partner for the hours between lessons.

The marks are one instrument's reading of one microphone's audio - nothing more. A red word is not proof of sin and a green page is not a certificate. The engine has been wrong before, its weak places are documented here, and its rules exist to *remove* accusations rather than add them. Take it to a teacher when it matters.

## How it works

<img src="docs/img/pipeline.svg" alt="Recognition pipeline: microphone and VAD gate feed a streaming Zipformer acoustic model; its phoneme stream is aligned word by word against expected phoneme units from the mushaf word table by DP alignment, producing per-word correct, wrong and unheard verdicts in an on-device session record">

The model emits **phoneme units**; the mushaf table holds **word strings**. Comparing them directly can never match - every candidate's coverage is identically `0.00` - and roughly ten rounds of threshold tuning were spent on that constant before the cause was found ([docs/RECOGNITION_ROOT_CAUSE.md](docs/RECOGNITION_ROOT_CAUSE.md)).

Three rules keep the verdicts honest, and each earned its place:

- A word only partly covered, with nothing contradicted, is **unheard** - not wrong. Calling it wrong once painted the neighbour of a skipped word red, because a global alignment absorbs a deletion as substitutions around it.
- A word-final consonant cannot decide a verdict. Saying the case vowel and pausing on the last letter are the same word.
- Stopping at a marked pause, a legal madd length, and a few other legal readings are never accusations. Every one of these rules only ever *removes* blame - the shape of a safe rule.

The full pipeline is in [docs/CORE_LOGIC.md](docs/CORE_LOGIC.md).

## Quick start

### Requirements

- **JDK 17+**
- **Android SDK**: platform 36, build-tools 35
- `bash` for the asset scripts

### Build and install

```bash
cd android
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The debug build uses a committed debug keystore so successive builds install over one another. Release signing is unaffected.

### First run and the data folder

The APK is small on purpose. Heavy data lives in a shared folder on the phone:

```
/sdcard/Iqra/
  pages/001.png … 604.png     standard Madinah mushaf, 1024 × 1656
  ayahinfo_1024.db            88,246 per-word glyph boxes
  silero_vad.onnx             voice activity detector
  model.int8.onnx             listening engine   (gated upstream)
  tokens.txt                  its unit inventory
  tilawa-v3-*.onnx            listening engines the app can download instead (MIT)
```

The **Data setup** screen lists every file with its size and downloads what it can. The app listens with one engine at a time, chosen in **Settings**. Its first engine, by Quran-Lab, is gated by its authors and cannot be fetched automatically - copy it in once by USB or a file manager. The two Tilawa engines (25 and 68 MB) are free to share, and the app downloads them itself. `adb push` of the folder will not work: Android creates those directories root-owned without traversal permission. Use the file manager or a USB connection.

`scripts/fetch_assets.sh` populates the text tables in `android/app/src/main/assets`. Page images and the glyph database are staged to `.iqra-stage/` for copying to the phone.

## Project layout

```
android/          the app (Kotlin, Jetpack Compose)
engine/           recognition policy, replay harness, corpus tools, tests
  replay/         run_checks.py - the gate - and its checks
docs/             architecture, method, measurement and status documents
reference/        the quran_android checkout used for mushaf/page geometry
scripts/          asset fetching and device clip collection
dashboard/        local progress dashboard
```

## Quality: the measurement gate

Recognition is only trustworthy if it is measured. The policy is a faithful Python port that replays real audio through the real recogniser, with no device and no download. The matching kernel is pure Kotlin with no Android imports, which is what lets CI **execute** it rather than only compile it.

```bash
engine/.venv-replay/bin/python engine/replay/run_checks.py
```

- **53 checks** today. The model-free subset runs in CI in seconds; the full local run with corpus dumps takes about two minutes.
- **Every check must be shown able to fail before its result is believed.** New checks are fault-injected: break the thing they guard, watch them go red, revert.
- Checks that need the gated model report **SKIPPED**, loudly. A skipped check is not a pass.
- A number is never reported without naming its producer, and harness results are never quoted as device results.

Score a whole-Qur'an corpus from existing token dumps without re-recognition:

```bash
engine/.venv-replay/bin/python engine/replay/run_corpus.py --source dosari --rescore
```

Measured status: across the Al-Dosari corpus (114 surahs, 6,236 ayat, 26 hours), **113/114 surahs complete**. The holdout, surah 94, stops at 7 of 8 ayat on audio that runs 3.3 s per verse against a corpus median of 10.9 - a verse the recording does not appear to contain. It is reported, not tuned away: no threshold creates evidence that is not in the audio.

Still honestly unmeasured: deliberate mispronunciation under controlled conditions; ambiguous repeated words (e.g. الرحمٰن الرحيم in 1:3 and 1:4) priced on device; far-field audio and multiple reciters.

## CI/CD and releases

The [`CI`](.github/workflows/build.yml) workflow runs on every push to `main`, on pull requests, and on demand:

1. fetch text assets, with the gated model and page images skipped;
2. run the model-free measurement gate;
3. run the alignment kernel's JVM tests;
4. build the debug APK;
5. verify the APK identity (versionCode = commit count with a shipped floor, versionName = Gradle's);
6. upload the APK as a workflow artifact;
7. on `main` only: publish a GitHub Release with generated release notes, then prune every older release.

The build number is the commit count, floored at the highest build already shipped: `versionCode`, the release tag (`v<versionName>-build<N>`), and the build tag inside a session record are the same number, so an APK on a phone can always be traced back to a commit. The floor exists because rewriting history (a squash or rebase) makes the raw count go *down* while the APK on a phone stays where it was, and Android refuses an install that is older — the 430 → 425 downgrade. Above the floor the count is the identity; below it, the install is never older than what is already on any device. Only the current release is kept on the Releases page; every older build remains in git history. A re-run for the same commit updates the existing release instead of failing.

## Documentation

| Read | What it gives you |
|---|---|
| [docs/CORE_LOGIC.md](docs/CORE_LOGIC.md) | The pipeline in plain language: detect, decode, judge, move, paint, record |
| [docs/MAINTAINING.md](docs/MAINTAINING.md) | How to change the app and prove it: the gate, writing a check, adding a tajweed rule |
| [docs/STATUS.md](docs/STATUS.md) | Where the project stands, including measured negative results |
| [docs/LESSONS.md](docs/LESSONS.md) | Engineering lessons that would each have saved weeks |
| [docs/DEFECTS_AND_METHOD.md](docs/DEFECTS_AND_METHOD.md) | Every defect, the instruments built to find them, the traps that cost most |
| [docs/TAJWEED_AND_MEMORISATION.md](docs/TAJWEED_AND_MEMORISATION.md) | What the engine can and cannot judge, with site counts |
| [docs/TODO.md](docs/TODO.md) | The live backlog, measured negatives marked |
| [AGENTS.md](AGENTS.md) | The standing rules of this tree |

## Contributing

This is a tool built for Muslims first, and many contributors will be Muslims who program. The code is yours to read, change, and build on, and the project's discipline is written down so you never have to reverse-engineer why it is shaped this way.

Before your first commit, read [docs/CORE_LOGIC.md](docs/CORE_LOGIC.md) and [docs/MAINTAINING.md](docs/MAINTAINING.md), and run the gate. Adding a recognition rule has one safe shape: **a rule that only removes blame is safe by construction.** The waqf, optional-final and qalqalah-form guards are that family.

## Licence and attribution

App code is MIT - see [LICENSE](LICENSE) and [NOTICE](NOTICE). Page images and glyph data originate from the quran_android Madinah data set; see [reference/README.md](reference/README.md). Iqra is not affiliated with Tarteel; behaviour and data shapes were studied to build something independent and private ([docs/REVERSE_ENGINEERING.md](docs/REVERSE_ENGINEERING.md)).
