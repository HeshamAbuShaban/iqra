<h1 align="center">Iqra · اقرأ</h1>

<p align="center">On-device Qur'an recitation practice: it follows your recitation through the 604-page Madinah mushaf and shows you what it heard, word by word.</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/licence-MIT-2BB6A0?style=flat-square" alt="MIT licence"></a>
  <img src="https://img.shields.io/badge/platform-Android_8.0%2B-0F1A1A?style=flat-square" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/mushaf-Madinah_604_pages-D9B36B?style=flat-square" alt="604-page Madinah mushaf">
  <a href="https://github.com/HeshamAbuShaban/iqra/actions/workflows/build.yml"><img src="https://github.com/HeshamAbuShaban/iqra/actions/workflows/build.yml/badge.svg" alt="CI"></a>
  <img src="https://img.shields.io/badge/gate-48_checks-2BB6A0?style=flat-square" alt="48-check recognition gate">
</p>

<p align="center">
  <img src="docs/img/icon.png" width="120" alt="The Iqra icon: a mushaf page whose lines resolve into a recitation wave, gold on near-black">
</p>

<p align="center"><a href="#بالعربية">العربية</a> · <a href="#how-it-works">How it works</a> · <a href="#building">Build</a> · <a href="#testing-and-the-measurement-gate">Testing</a> · <a href="#contributing">Contribute</a></p>

---

## Overview

Learning to recite from memory is one of the most demanding things a person can do. For most of that journey the only feedback is a teacher - which is exactly what it should be, and also a scarce, unevenly available, expensive thing.

Iqra does not replace the teacher. It is a **second pair of eyes for the hours you practise alone**: you recite, it follows, and afterwards you can see where you drifted - the word you skipped, the word that came out wrong, the verse you lost your place in and had to find again. It does not tell you that your recitation is correct. It shows you what it heard so you can compare that against what you meant.

Two properties make that honest:

- **Everything runs on the device.** No account, no subscription, no network at runtime, nothing uploaded. Session logs and, when kept, session audio live in the app's private storage and are deleted with the session. The REC marker in the recite bar shows when audio is being kept.
- **It is free and stays free.** Nothing is metered, gated, or waiting on a subscription.

> Iqra is not affiliated with Tarteel. Its behaviour and data shapes were studied to build something independent and private - see [docs/REVERSE_ENGINEERING.md](docs/REVERSE_ENGINEERING.md) and [NOTICE](NOTICE).

## Capabilities

| | |
|---|---|
| **Mushaf navigation** | All 604 pages of the standard Madinah mushaf, verse by verse. The lock moves with your recitation. |
| **Word-level judging** | A word is marked correct or wrong only when the evidence exists. A word the engine could not hear stays **unheard** - never counted against you. Where a wrong word's charge begins is recorded as a fraction of its own sounds. |
| **Evidence, kept** | Each session records every word's verdict and decision moment, the sounds the model heard, and (optionally) the session audio. Any wrong word can replay the audio before its verdict; a mistake map plots the session on the recording's timeline. |
| **Memorisation mode** | Hide verses: nothing is painted over words you have not reached - no position, no recite bar, no highlight. Only your own verdicts open a mask, and a coverage strip still shows progress. |
| **Finding your place** | Jump by surah, ayah, or page - whichever you touch drives the other two - with a preview before you go. |
| **A live engine lens** | One toggle reveals the loaded acoustic model, the gate state, per-verse coverage against thresholds, and every verdict as it lands. |
| **Localised interface** | Arabic and English today, built so a new language is a set of strings, not a code change. The recite screen renders numbers and captions correctly for right-to-left reading. |

<p align="center">
  <img src="docs/img/report_ar.png" width="270" alt="The session report in Arabic: the accuracy ring, the note that the engine did not hear 70 words, and the session audio with its mistake-map ticks">
  &nbsp;&nbsp;
  <img src="docs/img/log_ar.png" width="270" alt="The recitation log in Arabic: a wrong word with where the charge began, what was heard beside what was expected, and the play button for the audio before the verdict">
</p>
<p align="center"><sub>Real sessions as the app showed them: the report that did not hear 70 words says so, and a wrong word's charge names where it began.</sub></p>

## What it will not do

- **It is not a judge of your recitation.** Tajweed, meaning, and correctness in the sense a teacher means it are not what this measures. It compares what it heard against the written text.
- **It cannot hear a word the acoustic model has never learned.** A near-silent word in training reads as unrecognised, and the honest output is "I did not hear this", not a confident error.
- **It is not a substitute for a teacher.** It is a practice partner for the hours between lessons.

## How it works

<p align="center">
  <img src="docs/img/pipeline.svg" width="720" alt="The pipeline: microphone, VAD gate, streaming acoustic model, heard phoneme symbols compared against per-word expected units, DP alignment, per-word verdicts, and the on-device session record">
</p>

Comparing the model's **phoneme units** against the table's **word strings** can never match - the coverage of every candidate is identically `0.00`. Roughly ten rounds of threshold tuning were spent on that constant before the cause was found; see [docs/RECOGNITION_ROOT_CAUSE.md](docs/RECOGNITION_ROOT_CAUSE.md).

Three rules keep verdicts honest, and each one earned its place:

- A word only partly covered, with nothing contradicted, is **unheard** - not wrong. Calling it wrong once painted the neighbour of a skipped word red, because a global alignment absorbs a deletion as substitutions around it.
- A word-final consonant cannot decide a verdict. Saying the case vowel and pausing on the last letter are the same word.
- Stopping at a marked pause, a legal madd length, and a few other legal readings are never accusations. Every one of these rules only ever *removes* blame - that is the shape of a safe rule here.

The full pipeline is documented in [docs/CORE_LOGIC.md](docs/CORE_LOGIC.md).

## Project status

Iqra is an Android application (Kotlin, Jetpack Compose) with a custom recognition-policy layer over a streaming acoustic model, plus a Python replay harness that measures the policy without a device.

- **Device support:** Android 8.0+, minSdk 26; the project targets API 36.
- **Recognition evidence:** across the Al-Dosari corpus (114 surahs, 6,236 ayat, 26 hours of audio), **113/114 surahs complete**. The holdout, surah 94, stops at 7 of 8 ayat on audio that runs 3.3 s per verse against a corpus median of 10.9 - a verse the recording does not appear to contain. It is reported rather than tuned away: no threshold creates evidence that is not in the audio.
- **Still honestly unmeasured:** deliberate mispronunciation under controlled conditions; ambiguous repeated words (e.g. الرحمٰن الرحيم in 1:3 and 1:4) priced on device; far-field audio and multiple reciters.

### On what these marks mean

The subject is the Book of Allah and a person's standing with it, so this is said plainly: the marks this app paints are one instrument's reading of one microphone's audio - nothing more. A red word is not proof that you sinned, and a green page is not a certificate that you recited well. The engine has been wrong before, its weak places are documented in this repository, and its rules exist to *remove* accusations rather than add them. What the app claims is narrower: here is what was heard, here is the recording - hear it and judge for yourself, and take it to a teacher when it matters. If anything in this README reads as more than that, the README is wrong.

## Building

Requirements: **JDK 17+**, the **Android SDK** (platform 36, build-tools 35), and `bash`.

```bash
cd android
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The debug build uses a committed debug keystore so successive builds install over one another; release signing is unaffected. `scripts/fetch_assets.sh` populates the text tables in `android/app/src/main/assets`. Page images and the glyph database are not bundled - they are staged to `.iqra-stage/` for copying to the phone.

Every push to `main` builds and publishes a debug APK from CI. Releases are generated from the commit count: the versionCode, the build number in the tag, and the record's build tag are the same number, so a build on the phone can always be traced to a commit. Only the current release is kept on the Releases page; older builds are pruned automatically and remain recoverable from git history.

### Data on the device

Heavy data is not in the APK. It lives in a shared folder so the app stays small and updates stay cheap.

```
/sdcard/Iqra/
  manifest.json               name → sha256 → bytes
  pages/001.png … 604.png     standard Madinah mushaf, 1024 × 1656
  ayahinfo_1024.db            88,246 per-word glyph boxes
  model.int8.onnx             acoustic model   (gated upstream)
  tokens.txt                  model unit inventory
  ordered_quran_phonemes.json canonical phoneme table
  silero_vad.onnx             voice activity detector
```

On first run a **Data setup** screen lists every file with its size and integrity, and offers to download what is missing from the original sources. The acoustic model is gated by its authors and cannot be fetched automatically; that one file is yours to copy in (USB or a file manager), once.

Copying the folder with `adb push` will not work: Android creates those directories root-owned with no traversal permission, so the app is denied access. Use a file manager or a USB cable.

## Testing and the measurement gate

Recognition is only trustworthy if it is measured. The policy is a faithful Python port that replays real audio through the real recogniser, with no device and no download. The matching kernel is pure Kotlin with no Android imports, which is what lets CI execute it rather than merely compile it.

The gate is the single source of evidence:

```bash
engine/.venv-replay/bin/python engine/replay/run_checks.py
```

- **48 checks** today. The model-free subset runs in CI in seconds; the full local run (with corpus dumps) takes about two minutes.
- Every check must be shown able to fail before its result is believed - a check that has never gone red is decoration. New checks are fault-injected as a matter of course: break the thing they guard, watch them go red, revert.
- A number is never reported without naming its producer, and harness results are never quoted as device results.

Score a whole-Qur'an corpus from existing token dumps, without re-recognition:

```bash
engine/.venv-replay/bin/python engine/replay/run_corpus.py --source dosari --rescore
```

To add your own voice to the evidence, recite on the phone, then open the session report - every wrong word carries the audio of its moment and what the model heard. `scripts/collect_clips.py` pulls recordings off the device and scores them; [engine/audio/hesitate/README.md](engine/audio/hesitate/README.md) explains what to record.

## Repository layout

```
android/          the app (Kotlin, Jetpack Compose)
engine/           recognition policy, replay harness, corpus tools, tests
  replay/         run_checks.py - the gate - and its checks
docs/             architecture, method, measurement, and status documents
reference/        the quran_android checkout used for mushaf/page geometry
scripts/          asset fetching and device clip collection
dashboard/        local progress dashboard
```

## Documentation

| Read | What it gives you |
|---|---|
| [docs/CORE_LOGIC.md](docs/CORE_LOGIC.md) | The pipeline in plain language: detect, decode, judge, move, paint, record |
| [docs/MAINTAINING.md](docs/MAINTAINING.md) | How to change the app and prove the change: the gate, writing a check, adding a tajweed rule |
| [docs/STATUS.md](docs/STATUS.md) | Where the project stands, including measured negative results |
| [docs/LESSONS.md](docs/LESSONS.md) | The engineering lessons that would each have saved weeks |
| [docs/DEFECTS_AND_METHOD.md](docs/DEFECTS_AND_METHOD.md) | Every defect, the instruments built to find them, and the traps that cost the most time |
| [docs/TAJWEED_AND_MEMORISATION.md](docs/TAJWEED_AND_MEMORISATION.md) | What the engine can and cannot judge, with site counts |
| [docs/TODO.md](docs/TODO.md) | The live backlog, with measured negatives marked |
| [AGENTS.md](AGENTS.md) | The standing rules of this tree |

## Contributing

This is a tool built for Muslims first, and many of its contributors will be Muslims who program. The code is yours to read, change, and build on, and the project's discipline is written down so you never have to reverse-engineer why it is shaped the way it is.

One rule governs everything:

> **A verdict is an accusation.** Painting a word red tells someone they recited the Book of Allah wrongly. Never let a false accusation ship, and never let a non-verdict be drawn as one. A wrong verdict is worse than no verdict.

Adding a rule to the engine has one safe shape: **a rule that only removes blame is safe by construction.** The waqf, optional-final and qalqalah-form guards are that family.

Before your first commit, read [docs/CORE_LOGIC.md](docs/CORE_LOGIC.md) and [docs/MAINTAINING.md](docs/MAINTAINING.md), and run the gate.

## Licence

App code is MIT - see [LICENSE](LICENSE) and [NOTICE](NOTICE). Page images and glyph data originate from the quran_android Madinah data set; see [reference/README.md](reference/README.md).

## بالعربية

اقرأ تطبيق لتسميع القرآن الكريم ومراجعة الحفظ، يعمل كاملاً على الهاتف بلا حساب ولا شبكة: يستمع إلى تلاوتك ويتابعك صفحةً صفحة وآيةً آية، ويعرض ما سمعه كلمةً كلمة حتى تقارنه بما قصدت.

الواجهة بالعربية والإنجليزية اليوم، وإضافة لغة جديدة لا تحتاج تغييراً في الشيفرة - فقط ملفات نصوص. والقاعدة الحاكمة هنا واحدة: **الحُكم على كلمة بالخطأ أمانة**، فلا تُعرض كلمة بالخطأ إلا بالدليل، وما لم يُسمَع لا يُحسب على القارئ.

التطبيق مجاني وحرّ، وبيانات الجلسات - والصوت إن احتُفظ به - تبقى في ذاكرة الهاتف الخاصة وتُحذف مع الجلسة. لا يُرفع شيء إلى أي خادم.
