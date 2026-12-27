#!/usr/bin/env python3
"""Regression test for the dead-stream bug: only the first Recite ever worked.

ensureVoice() used to begin with `if (engineOn) return true`, and
engineOn was never cleared. stopRecite() releases the native stream, and
jumpToPage() calls stopRecite(), so from the second session onwards the app
reported itself ready for a stream that no longer existed: accept() failed
silently, the count of audio fed still climbed, and the lock sat on a correct anchor that
could never advance.

The assertions read the Kotlin source rather than restating it, so the fix
cannot be undone quietly, and then model the session lifecycle to show the
second session now gets a stream.

Run:  engine/.venv-replay/bin/python engine/replay/session_stream.py
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
VM = ROOT / "android/app/src/main/java/com/iqra/quran/ui/PracticeViewModel.kt"
SH = ROOT / "android/app/src/main/java/com/iqra/quran/ml/SherpaStream.kt"


class Recognizer:
    """Model of the global native recogniser/stream pair."""

    def __init__(self):
        self.recognizer_loaded = False
        self.stream = None
        self.accepted = 0
        self.released = 0
        self.fed_total = 0          # what the ViewModel believed it fed
        self.last_op_error = None

    def start_stream(self):
        if not self.recognizer_loaded:
            return False
        if self.stream is not None:
            self.released += 1     # startStream releases the old one
        self.stream = object()
        return True

    def close_stream(self):
        if self.stream is not None:
            self.released += 1     # closeStream must release, not just drop it
        self.stream = None

    def has_stream(self):
        return self.stream is not None

    def accept(self, samples):
        if self.stream is None:
            self.last_op_error = "accept: no live stream"
            return False
        self.accepted += samples
        return True


def check_sources(failures):
    vm = VM.read_text(encoding="utf-8")
    sh = SH.read_text(encoding="utf-8")

    # 1. The readiness guard must ask about a live stream, not just the flag.
    #    Non-greedy: hasStream() brings its own parentheses.
    #    `ensureVoice` answers with what went wrong, so "ready" is null.
    guard = re.search(r"if \(engineOn.*?\) return null", vm)
    if not guard:
        failures.append("could not find the ensureVoice() readiness guard")
    else:
        if "hasStream()" not in guard.group(0):
            failures.append(
                f"readiness guard {guard.group(0)!r} does not check for a live "
                "stream - the dead-stream bug returns"
            )
        if guard.group(0) == "if (engineOn) return null":
            failures.append("readiness guard is still the bare `if (engineOn)`")

    # 2. Nothing may clear the flag as a substitute for asking about the stream.
    #    (The declaration itself initialises it to false; that is not a clear.)
    for line in vm.splitlines():
        s = line.strip()
        if re.match(r"(private\s+)?(var|val)\s+engineOn\b", s):
            continue
        if re.search(r"\bengineOn\s*=\s*false\b", s):
            failures.append(
                f"engineOn is cleared by hand ({s!r}); readiness should be "
                "decided by hasStream(), not by a flag that can drift"
            )

    # 3. A released stream must actually release, or every session leaks one.
    close = re.search(r"fun closeStream\(\) \{(.*?)\n    \}", sh, re.S)
    if not close or "release()" not in close.group(1):
        failures.append("closeStream() does not release() the native stream")
    start = re.search(r"fun startStream\(\): Boolean \{(.*?)\n    \}", sh, re.S)
    if not start or "release()" not in start.group(1):
        failures.append("startStream() does not release() the stream it replaces")

    # 4. Only audio the recogniser really took counts as heard.
    if not re.search(r"fun accept\(samples: FloatArray\): Boolean", sh):
        failures.append("accept() does not report whether audio was accepted")
    if not re.search(r"var fedThisFrame = ear\.accept\(fresh\)[\s\S]{0,200}?if \(fedThisFrame\) \{\s*sessionFed \+= fresh\.size", vm) \
            or vm.count("sessionFed +=") != 1:
        failures.append("audio is counted as heard whether or not accept() took it")


def check_start_and_pause(failures):
    """A start that fails leaves nothing behind, and a pause ends with its session.

    The WAV, the header record and `sessionActive` are set before the engine or
    the microphone is known to work, so that a crash still leaves a file. Both
    failure paths used to `return` past them: an open WAV, an empty session in
    the history, a view-model that believed a recitation was running, and for the
    microphone not even a message. And nothing ever cleared a pause, so ending a
    session while paused made the next one deaf with the screen saying otherwise.
    """
    vm = VM.read_text(encoding="utf-8")

    def body(sig):
        i = vm.find(sig)
        if i < 0:
            failures.append(f"{sig} is gone")
            return ""
        depth = 0
        for k in range(vm.index("{", i), len(vm)):
            depth += {"{": 1, "}": -1}.get(vm[k], 0)
            if depth == 0:
                return vm[i:k + 1]
        return vm[i:]

    start = body("fun startRecite(")
    if not re.search(r"if \(problem != null\) \{[\s\S]{0,120}abandonStart\(gen, problem\)", start):
        failures.append("a voice engine that does not start leaves its session open")
    mic = re.search(r"recorder\.start\(\)[\s\S]{0,240}?catch \(e: Exception\) \{([\s\S]*?)\n                \}", start)
    if not mic or "abandonStart(gen, EngineHint.MIC_UNAVAILABLE)" not in mic.group(1):
        failures.append("a microphone that will not open leaves its session open "
                        "and says nothing")
    undo = body("private fun abandonStart(")
    for need, why in [("stopSessionTee()", "the WAV open"),
                      ("ear.closeStream()", "the decoder stream allocated"),
                      ("discardSessionFiles()", "an empty session in the history"),
                      ("sessionActive = false", "the view-model believing it is recording"),
                      ("_engineHint.value = hint", "the reader without a reason")]:
        if need not in undo:
            failures.append(f"an abandoned start leaves {why}")
    for sig in ("fun startRecite(", "fun stopRecite("):
        if "clearPause()" not in body(sig):
            failures.append(f"{sig}) does not end a pause; the next session is deaf")
    pause = body("private fun clearPause(")
    for need in ("listeningPaused = false", "recorder.setCapturePaused(false)"):
        if need not in pause:
            failures.append(f"clearPause does not restore `{need}`")

    # Select the actual recogniser on IO before the first header write. A
    # preference read is not proof that this object will decode the session.
    chosen = start.find("Voice.choose(app)")
    latched = start.find("sessionModelId = ear.id")
    header = start.find("flushSessionRecord(ended = false)")
    if not (0 <= chosen < latched < header):
        failures.append("the record header is not written after the actual recogniser is selected")
    if "sessionModelId = null" not in start:
        failures.append("a new session can inherit the previous session's model id")
    if "!sessionEngineReady(sessionModelId, ear.id, ear.hasStream())" not in start:
        failures.append("the session can reach the microphone without the latched live engine")

    # A stop can land after the readiness check and before sessionRan is set.
    # The transition must take stopRecite's monitor and recheck the generation.
    transition = body("val started = synchronized(this@PracticeViewModel)")
    if transition:
        set_ran = transition.find("sessionRan = true")
        recheck = transition.find("if (gen != sessionGen || !sessionActive) return@synchronized false")
        sets_ran = re.findall(r"^\s*sessionRan = true\s*$", start, re.M)
        if set_ran < 0 or len(sets_ran) != 1:
            failures.append("sessionRan is set outside the guarded start transition")
        if recheck < 0:
            failures.append("the start transition does not recheck cancellation under the monitor")
        elif set_ran >= 0 and recheck > set_ran:
            failures.append("the start sets sessionRan before rechecking cancellation")

    voice = body("private fun ensureVoice(")
    if "Voice.choose(app)" in voice:
        failures.append("ensureVoice selects a second engine after the record was latched")
    if "!sessionEngineMatches(sessionModelId, ear.id)" not in voice:
        failures.append("ensureVoice does not refuse an engine identity change")
    if "!sessionEngineReady(sessionModelId, ear.id, ear.hasStream())" not in voice:
        failures.append("ensureVoice can report ready without the latched live stream")
    if "PhonemeMapper.use(ear.text)" not in voice:
        failures.append("the text is not bound to the recogniser that listens; "
                        "a second VoiceModel.chosen(app) read can select different sounds")
    recogniser = (ROOT / "android/app/src/main/java/com/iqra/quran/ml/Recogniser.kt").read_text(encoding="utf-8")
    if "val text: SpokenText get() = model.text" not in recogniser:
        failures.append("a recogniser does not derive its expected text from its own model")


def simulate(failures):
    """The exact reported sequence, against the model."""
    r = Recognizer()
    r.recognizer_loaded = True
    zipformer_on = False

    def ensure_voice():
        # Mirrors the fixed guard: short-circuit only when a stream is live.
        nonlocal zipformer_on
        if zipformer_on and r.has_stream():
            return True
        ok = r.start_stream()          # createStream
        zipformer_on = ok
        return ok

    def run_frame(n):
        fed_this_frame = r.accept(n)   # accept() is the single source of truth
        if fed_this_frame:
            r.fed_total += n
        return fed_this_frame

    def session(label):
        if not ensure_voice():
            failures.append(f"{label}: ensureVoice() refused to start")
            return
        got = sum(1 for _ in range(4) if run_frame(4000))
        if got == 0:
            failures.append(
                f"{label}: 0 of 4 frames reached the recogniser "
                "(the dead-stream symptom)"
            )

    session("session 1 (fresh launch)")

    # The user taps Stop. This is what killed every later session.
    r.close_stream()
    session("session 2 (after Stop)")
    # A page swipe / "Go to page" goes through jumpToPage -> stopRecite.
    r.close_stream()
    session("session 3 (after swipe)")

    # Two stopRecite-equivalents, so exactly two streams must be released.
    # startStream() only releases when it replaces a live one, and after a
    # close there is nothing to replace - so two, not three.
    if r.released != 2:
        failures.append(
            f"expected 2 native stream releases, saw {r.released} - streams leak"
        )


def main() -> int:
    failures = []
    check_sources(failures)
    check_start_and_pause(failures)
    simulate(failures)

    if failures:
        print("FAIL")
        for f in failures:
            print(f"  - {f}")
        return 1
    print("PASS: every session gets a live stream, and the log cannot claim")
    print("      audio was fed when the recogniser took none")
    return 0


if __name__ == "__main__":
    sys.exit(main())
