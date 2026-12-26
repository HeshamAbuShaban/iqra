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
| `listen tilawa-v3-lite 0.15 87=<folder>` | What does it say of a real voice, through the real speech model? See below. |

A poll that threw is counted in the session record as `frameErrors`. Any of them fails
the run, whatever was asked.

## What the numbers are worth

`records` uses real sounds and has no labels. A verdict that changes is changed, not
proven right.

`score` and `chain` know what was said, because they said it. The recognizer's
mistakes are drawn from how often each sound was misheard in the device records. They
are drawn one at a time, and real ones come in runs. So these runs have more words
with exactly one wrong sound than life has, and those are the words the app accuses.
Compare two builds with them. Do not quote them as what a reader will see.

In those three there is no speech model and no microphone. The stand-in for sherpa
follows `online-stream.cc`: the chunk and required audio come from the selected
`VoiceModel` metadata, and a reset keeps the audio it has not decoded. For a model with
separate letter/vowel tokens, the fake uses the same plain-unit/token inverse as the
app's decoder; `SpokenTextTest` contains a round-trip check over the shipped word forms.
Say **simulated** when you write down a number from them.

Choose the model for `check`, `score` and `chain` with, for example,
`SIM_OPTS="-Dsim.model=tilawa-v3-lite"`. `records` instead selects the model named by
each record (an empty model on an old record means Quran-Lab); an unknown model id is an
error, not a silent replay as Quran-Lab. `listen` remains the path for real audio and the
real recognizer.

## Real voices: `listen`

`listen` plays recordings into the app's microphone. The recognizer, the speech detector
and the word checker are the real ones: `ear.py` runs them with the same `sherpa-onnx` as
the phone. So nobody has to recite to know what a change does.

Recordings of the Quran hold no mistakes, and a judge that never says "wrong" would pass
on them. So `listen` changes the *text* instead: 0.15 gives 15% of the words another
letter, another vowel, a long vowel for a short one, one letter more, or another word. The
reciter then makes mistakes against that text, at places we know. The table that comes out
has a row for the words said right and one for each kind of mistake. With 0 nothing is
changed.

```
# once: sherpa-onnx, and the model as Tilawa publishes it, made ready as the app does it
pip install sherpa-onnx==1.13.8 numpy soundfile imageio-ffmpeg
engine/sim/run.sh pack tilawa-v3-lite tilawa-v3-lite-c16-l256-int8-1.onnx ~/voice
cp silero_vad.onnx ~/voice/

export SIM_PYTHON=$(which python3) SIM_MODELS=~/voice
export SIM_OPTS="-Dsim.pause=700 -Dsim.room=0.001"
engine/sim/run.sh listen tilawa-v3-lite 0.15 87=~/recitation/Hudhaify 93=~/recitation/Hudhaify
engine/sim/run.sh listen tilawa-v3-lite 0 83:1-3=my-recording.ogg
```

A folder holds one file for each ayah, `087001.mp3` and on, as everyayah.com names them.
A file is one recording of the ayat named before it. Your own voice is as good as any.
`sim.pause` puts that many milliseconds between two ayat, and `sim.room` is the loudness
of the room, because a published recording has neither.
`-Dsim.dump=<file>` keeps every session record, one on each line.

What such a number is worth: the voice, the model and the app's code are real, the
microphone and the phone's speed are not, and the mistakes are in the text. A reader who
slips also slows down, stops or goes back, and none of that is here. Published recitations
were part of Tilawa's own training, so expect less from a voice it does not know.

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
