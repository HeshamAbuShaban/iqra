# The engine, without a phone

This runs the app's own `PracticeViewModel` on a desktop computer. The view-model, the
matcher and the history are the files in `android/app/src/main`, with two words
changed as they are copied: whose clock, and whose threads. Everything they call on
Android has a stand-in in `fakes/`.

It answers questions the gate cannot, because the gate reads the source:

| Command | Question |
|---|---|
| `check` | Does a pause end with its session? Does a start that failed leave anything behind? Is a whole Al-Baqarah judged? Fails with exit code 1. |
| `score 140 1 2 67 18 9:60-100` | Of the words said right, said wrong and left out, what did the app say? At 140 ms per sound, with ordinary mistakes, two runs of each passage. |
| `chain 140 2 112+113+114 67` | Does it follow from surah to surah, and stay where a recitation ends? |
| `records ../../dashboard/records` | What would this build have said to the sounds the phone heard? |

## What the numbers are worth

`records` uses real sounds and has no labels. A verdict that changes is changed, not
proven right.

`score` and `chain` know what was said, because they said it. The recognizer's
mistakes are drawn from how often each sound was misheard in the device records. They
are drawn one at a time, and real ones come in runs. So these runs have more words
with exactly one wrong sound than life has, and those are the words the app accuses.
Compare two builds with them. Do not quote them as what a reader will see.

There is no speech model here, and no microphone. The stand-in for sherpa follows
`online-stream.cc`: the same chunk, the same look-ahead, and a reset that keeps the
audio it has not decoded.

Say **simulated** when you write down a number from here.

## Running it

You need a Kotlin compiler (2.2 or newer), a Java runtime (17 or newer), the platform
`android.jar`, and the app compiled once, because the engine reads its settings
classes.

```
export ANDROID_JAR=$ANDROID_HOME/platforms/android-36/android.jar
export APP_CLASSES=...   # the app's compiled classes, and R.jar
export LIBS=...          # kotlin-stdlib, kotlinx-coroutines and the androidx jars
engine/sim/run.sh check
```

It was written and run with `kotlinc` 2.2.0 and the jars named by hand. Taking
`APP_CLASSES` and `LIBS` from a Gradle build should work and has not been tried. It is
not part of the gate and CI does not run it.

`SIM_OPTS=-Dnovad=1` is a phone that has not fetched the speech detector.
`SIM_OPTS=-Dlog=1` prints the app's log.
