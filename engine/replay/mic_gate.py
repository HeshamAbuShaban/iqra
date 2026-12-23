#!/usr/bin/env python3
"""
The view-model asks the speech gate about every poll, and does what it says.

What the gate decides is `SpeechGate.kt`, and `SpeechGateTest` runs it: a whisper under
the loudness floor passes when the detector hears speech, a missing detector is no
opinion and never silence, the last sounds before a pause are let through, and the soft
beginning of a word is handed over with the rest of it.

None of that helps if the view-model stops asking, asks with other audio, or feeds the
recogniser something else than the answer. That is wiring, and only this reads it.
"""
import re
import sys
from pathlib import Path

VM = Path("android/app/src/main/java/com/iqra/quran/ui/PracticeViewModel.kt").read_text(
    encoding="utf-8")

bad = []


def require(cond, msg):
    if not cond:
        bad.append(msg)


def code_only(src):
    """Strip comments. Describing the fix in prose must not satisfy a check."""
    return "\n".join(l.split("//")[0] for l in src.splitlines()
                     if not l.strip().startswith("//"))


def check(src):
    del bad[:]
    body = code_only(src)

    made = re.search(r"val gate = SpeechGate\(ear\.lookahead\) \{ (.+?) \}\n", body)
    require(made is not None,
            "a session no longer makes its own gate from the model's look-ahead: one "
            "session's loud room could gate the next one shut")
    if made is not None:
        require(made.group(1) == "if (vadReady) SherpaVad.feedAndDetect(it) else null",
                "a missing detector must be null, no opinion; read as silence it "
                "closes the gate for the whole session")
    require(re.search(r"gate\.calibrate\(floorProbe\)", body) is not None,
            "the gate no longer learns how loud this room is")
    require(re.search(r"val voice = gate\.pass\(fresh\)\s*if \(voice == null\) \{", body) is not None,
            "the gate is not asked about the audio read in this poll")
    shut = re.search(r"if \(voice == null\) \{(.*?)\n        \}", body, re.S)
    require(shut is not None and "return" in shut.group(1),
            "nothing stops the audio when the gate is closed")
    # Ending a session hands over the last unread poll as it is, if somebody was speaking.
    fed = body.replace('if (_gateReason.value == "decoding" && fresh.isNotEmpty()) runZipformerFrame(fresh)', "")
    require("runZipformerFrame(voice)" in fed and "runZipformerFrame(fresh)" not in fed,
            "the recogniser is fed the poll instead of what the gate let through: the "
            "soft beginning of a word is lost again")

    for field in ('\\"noiseFloor\\":', '\\"vad\\":'):
        require(field in body,
                f"the session record no longer carries {field.strip(chr(92))}: a "
                "session that heard nothing has to be diagnosable from evidence")

    # Resuming from pause must not hand the VAD back a blind history.
    pause = re.search(r"if \(listeningPaused\) \{(.*?)\n\s*\}", body, re.S)
    require(pause is not None, "the pause branch is gone")
    if pause is not None:
        require("feedAndDetect" in pause.group(1),
                "the pause branch stops feeding the VAD: a hole in its input is a "
                "wrong answer rather than a neutral one, and resuming would hand "
                "the detector a blind stretch")

    return list(bad)


failures = check(VM)
if failures:
    print("FAIL mic_gate")
    for f in failures:
        print("   -", f)
    sys.exit(1)

MUTANTS = {
    "an absent VAD reads as silence (engine goes deaf)":
        lambda s: s.replace("SherpaVad.feedAndDetect(it) else null", "SherpaVad.feedAndDetect(it) else false", 1),
    "the look-ahead of another model":
        lambda s: s.replace("SpeechGate(ear.lookahead)", "SpeechGate(9760)", 1),
    "the floor is never learnt":
        lambda s: s.replace("gate.calibrate(floorProbe)", "", 1),
    "a closed gate still feeds":
        lambda s: s.replace("        val voice = gate.pass(fresh)\n        if (voice == null) {",
                            "        val voice = gate.pass(fresh) ?: fresh\n        if (voice.isEmpty()) {", 1),
    "the beginning of a word is thrown away":
        lambda s: s.replace("runZipformerFrame(voice)", "runZipformerFrame(fresh)", 1),
    "the record stops carrying the VAD flag":
        lambda s: s.replace('.append(",\\"vad\\":").append(sessionVad)', '.append("")', 1),
    "pause stops feeding the VAD":
        lambda s: s.replace("if (vadReady) SherpaVad.feedAndDetect(fresh)\n", "", 1),
}

survived = []
for label, mutate in MUTANTS.items():
    mutated = mutate(VM)
    if mutated == VM:
        survived.append(f"{label}: mutation changed nothing")
    elif not check(mutated):
        survived.append(f"{label}: SURVIVED")

if survived:
    print("FAIL mic_gate (assertions that cannot fail)")
    for s in survived:
        print("   -", s)
    sys.exit(1)

print("PASS mic_gate")
