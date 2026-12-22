#!/usr/bin/env python3
"""
The engine hears one voice, and nobody else hears it.

One voice. The microphone picks up whatever the phone plays. Starting to recite
over the reference recitation had the engine follow the reciter on the recording
and credit the reader with his words; and nothing stopped a phone call, or another
app's audio, from being judged. So: starting stops the playback, playing pauses the
recitation, resuming pauses the playback, and losing the phone's audio, or the
screen, pauses the recitation. Playback in its turn stops for a call, and when the
headphones come out.

Nobody else. Settings says that nothing recited leaves the device. The default
Android backup sends the app's files to the reader's cloud account, and the session
recordings are among them. The sentence and the backup rules are checked together,
because either can be changed without the other. The same sentence once said the
app never uses the network, which streams its recitations.

Run: python3 engine/replay/one_voice_parity.py
"""

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

APP = Path(__file__).resolve().parents[2] / "android/app/src/main"
JAVA = APP / "java/com/iqra/quran"
VM = JAVA / "ui/PracticeViewModel.kt"
MAIN = JAVA / "ui/MainActivity.kt"
TURN = JAVA / "audio/AudioTurn.kt"
ANDROID = "{http://schemas.android.com/apk/res/android}"

FILES = {
    "vm": VM, "main": MAIN, "turn": TURN,
    "manifest": APP / "AndroidManifest.xml",
    "old": APP / "res/xml/backup_rules.xml",
    "new": APP / "res/xml/data_extraction_rules.xml",
    "en": APP / "res/values/strings_settings.xml",
    "ar": APP / "res/values-ar/strings_settings.xml",
}


def body(src, sig):
    """`sig`'s own block, without comments."""
    i = src.find(sig)
    if i < 0:
        return ""
    depth = 0
    for k in range(src.index("{", i), len(src)):
        depth += {"{": 1, "}": -1}.get(src[k], 0)
        if depth == 0:
            return re.sub(r"//[^\n]*", "", src[i:k + 1])
    return ""


def check(t):
    bad = []

    def need(ok, why):
        if not ok:
            bad.append(why)

    vm, main, turn = t["vm"], t["main"], t["turn"]
    start = body(vm, "fun startRecite(")
    need("stopPlayback()" in start and
         start.find("stopPlayback()") < start.find("recorder.start()"),
         "a recitation starts while the reference reciter is still sounding")
    play = body(vm, "fun togglePlaySurah(")
    need("if (_recording.value) setPaused(true)" in play,
         "the reference reciter plays into an open microphone")
    need("if (_recording.value) setPaused(true)" in body(vm, "fun togglePlayPause("),
         "resuming the reference reciter plays into an open microphone")
    pause = body(vm, "fun setPaused(")
    need(re.search(r"else \{\s*pausePlayback\(\)\s*recitingTurn\.take\(alone = true\)", pause),
         "resuming a recitation leaves the reference reciter playing")
    need(re.search(r"recitingTurn = [\w.]*AudioTurn\(app\) \{\s*if \(_recording\.value\) "
                   r"setPaused\(true\)", vm),
         "a phone call does not pause the recitation")
    need(re.search(r"playingTurn = [\w.]*AudioTurn\(app\) \{ pausePlayback\(\) \}", vm),
         "a phone call does not pause the reference reciter")
    need("recitingTurn.release()" in body(vm, "private fun clearPause("),
         "a session that ends keeps every other app silenced")
    need("playingTurn.release()" in body(vm, "fun stopPlayback("),
         "playback that ends keeps the phone's audio")
    need("setPaused(true)" in body(vm, "fun leftTheScreen(") and
         re.search(r"if \(!isChangingConfigurations\) vm\.leftTheScreen\(\)",
                   body(main, "override fun onStop(")),
         "the microphone stays open behind a screen the reader has left")
    for word in ("AUDIOFOCUS_LOSS ||", "AUDIOFOCUS_LOSS_TRANSIENT", "ACTION_AUDIO_BECOMING_NOISY"):
        need(word in re.sub(r"//[^\n]*", "", turn), "AudioTurn ignores " + word.rstrip(" |"))

    app = ET.fromstring(t["manifest"]).find("application")
    backed_up = app.get(ANDROID + "allowBackup") != "false"
    if backed_up:
        need(app.get(ANDROID + "fullBackupContent") == "@xml/backup_rules" and
             app.get(ANDROID + "dataExtractionRules") == "@xml/data_extraction_rules",
             "the app is backed up without rules, recordings included")
        for name, root in (("Android 11", ET.fromstring(t["old"])),
                           ("Android 12", ET.fromstring(t["new"]).find("cloud-backup"))):
            kept = [] if root is None else root.findall("include")
            # No <include> at all means "everything".
            need(kept and all(e.get("domain") == "sharedpref" for e in kept),
                 name + "'s cloud backup takes more than settings; what the reader "
                 "recited is in the app's files")
    note = lambda k: ET.fromstring(t[k]).find("string[@name='settings_privacy_note']").text
    need("no network" not in note("en").lower(),
         "the privacy note says the app never uses the network; it streams audio")
    need("cloud backup" in note("en") and "سحابية" in note("ar"),
         "the privacy note does not say the backup leaves recitations out")
    return bad


texts = {k: p.read_text(encoding="utf-8") for k, p in FILES.items()}
problems = check(texts)
if problems:
    print("FAIL one_voice_parity")
    for p in problems:
        print("   -", p)
    sys.exit(1)

MUTANTS = [
    ("vm", "reciting over the reference reciter", "        stopPlayback()\n        val pages", None),
    ("vm", "playing into the microphone", "        if (_recording.value) setPaused(true)\n        playingTurn", "        playingTurn"),
    ("vm", "a call is judged", "if (_recording.value) setPaused(true)\n    }\n", "Unit\n    }\n"),
    ("vm", "the turn is never given back", "    private fun clearPause() {\n        recitingTurn.release()", "    private fun clearPause() {"),
    ("main", "the screen is left with the microphone open", "if (!isChangingConfigurations) vm.leftTheScreen()", "Unit"),
    ("turn", "the headphones come out aloud", "AudioManager.ACTION_AUDIO_BECOMING_NOISY) onInterrupted", "AudioManager.ACTION_HEADSET_PLUG) onInterrupted"),
    ("manifest", "backup without rules", 'android:fullBackupContent="@xml/backup_rules"', ""),
    ("old", "recordings in the cloud backup", "</full-backup-content>", '<include domain="file" path="." /></full-backup-content>'),
    ("new", "recordings in the new cloud backup", "</cloud-backup>", '<include domain="file" path="sessions" /></cloud-backup>'),
    ("old", "an empty rule file, which backs up everything", '<include domain="sharedpref" path="." />', ""),
    ("en", "the note claims no network", "There is no account.", "There is no account and no network access."),
]
survived = []
for key, label, a, b in MUTANTS:
    if b is None:                                   # drop the stop from startRecite only
        i = texts[key].index("fun startRecite(")
        j = texts[key].index("stopPlayback()", i)
        mutated = texts[key][:j] + "Unit" + texts[key][j + len("stopPlayback()"):]
    else:
        mutated = texts[key].replace(a, b, 1)
    if key == "turn":
        mutated = mutated.replace("IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)", "IntentFilter()")
    if mutated == texts[key]:
        survived.append(label + ": the mutation changed nothing")
    elif not check({**texts, key: mutated}):
        survived.append(label)
if survived:
    print("FAIL one_voice_parity (assertions that cannot fail)")
    for s in survived:
        print("   -", s)
    sys.exit(1)
print("ok: one voice at a time, and none of it leaves the phone (%d faults caught)" % len(MUTANTS))
