#!/usr/bin/env python3
"""A word turns red when two listeners heard a mistake in it, and not otherwise.

The recogniser follows the recitation; a second model hears a doubtful word again on its
own (`ml/SecondListener.kt`). What it is asked, and what is done with the answer, is
measured with real recitation by `engine/sim/run.sh listen`. This check holds the parts
of the session those numbers rest on, which nothing else would miss until somebody was
accused:

  1. the recogniser hears everything that is said, in one piece and once. The app used
     to begin a new stream when the lock moved and after every pause of four seconds,
     and to drop what the microphone had brought in meanwhile: a fifth of a second out
     of the first word after a breath, which was then called a mistake;
  2. the audio kept for the second listener is the audio the first one took, and every
     sound knows where in it it began, whatever happens to the stream or the log;
  3. a red needs the reciter to be known to be in that ayah, sounds that no other word
     was made of, and to be heard again by the recogniser itself;
  4. a session is changed by one thread at a time. The screen ends it, moves it and
     reads it while the loop is judging, and the final record was lost to that: 19 times
     in 1,500 endings that fell into a poll.

Every assertion is shown able to fail, by planting the fault it is there for.

Run: python3 engine/replay/two_witnesses.py
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
VM = (ROOT / "android/app/src/main/java/com/iqra/quran/ui/PracticeViewModel.kt").read_text(encoding="utf-8")
PM = (ROOT / "android/app/src/main/java/com/iqra/quran/ml/PhonemeMapper.kt").read_text(encoding="utf-8")

# What the screen may call while a session runs, and what it changes or reads there.
FROM_THE_SCREEN = [
    "startRecite", "stopRecite", "anchorToVerse", "startRepeat", "cancelRepeat",
    "jumpToPage", "onUserPageTurn", "flushSessionRecord", "ayahAlignmentFor",
]


def code(src):
    src = re.sub(r"/\*.*?\*/", "", src, flags=re.S)
    return "\n".join(line.split("//")[0] for line in src.splitlines())


def body(src, name):
    m = re.search(r"fun %s\(.*?\n    \}\n" % name, src, re.S)
    return m.group(0) if m else ""


def check(src, mapper_src=PM):
    bad = []

    def need(cond, why):
        if not cond:
            bad.append(why)

    v = code(src)
    p = code(mapper_src)

    # 1. everything once, and in one piece
    need("recorder.reset()" not in v,
         "audio the microphone has brought in is thrown away in the middle of a session")
    need(v.count("ear.resetStream()") == 1 and "ear.resetStream()" in body(v, "freshStream"),
         "the stream is reset somewhere else than in freshStream")
    need(v.count("freshStream()") == 3
         and re.search(r"runZipformerFrame\(FloatArray\(0\), silent = true\)\s*if \(streamConsumed >= STREAM_LONG\) freshStream\(\)", v)
         and re.search(r"appendEmissions\(res\)\s*if \(streamConsumed >= STREAM_TOO_LONG\) freshStream\(\)", v),
         "a new stream begins while somebody speaks: the word it begins in is heard wrongly")
    need(re.search(r"if \(speaking\) \{[^}]*unanswered \+= fresh\.size", v) and v.count("unanswered +=") == 1
         and v.count("revive()") == 3 and "if (unanswered >= DEAF_AFTER) revive()" in v,
         "a recogniser is taken for broken because the reader paused")
    need(re.search(r"val broken = !ear\.hasStream\(\) \|\| ear\.undecoded >= DEAF_AFTER / 2\s*if \(broken\) \{", body(v, "revive")),
         "a recogniser that listens is started again because what it hears is no recitation")

    # 2. the audio and the positions
    need(re.search(r"var fedThisFrame = ear\.accept\(fresh\)\s*if \(!fedThisFrame && fresh\.isNotEmpty\(\)\) \{[^}]*\}\s*"
                   r"if \(fedThisFrame\) \{[^}]*witness\.remember\(fresh\)", v),
         "the second listener is not given exactly the audio the recogniser took")
    append = body(v, "appendEmissions")
    for one in ("emissionLog", "emissionMs", "emissionWord", "emissionAt"):
        need(f"{one}.add(" in append, f"{one} is not filled with the log: every sound after that has another's")
        need(f"{one}.subList(0, drop).clear()" in append, f"{one} is not trimmed with the log")
        need(f"{one}.clear()" in body(v, "clearEmissionLog"), f"{one} is not cleared with the log")
    for m in re.finditer(r"ear\.(resetStream|startStream)\(\)", v):
        need("streamBegins(" in v[m.end():m.end() + 260],
             f"a stream begins at ear.{m.group(1)}() and the sounds in it keep the old one's clock")
    need(re.search(r"streamOrigin = witness\.heardTo - ear\.undecoded\s*streamConsumed = 0", body(v, "streamBegins")),
         "a new stream begins with what the old one had not decoded; leave that out and every word is cut half a second late")

    # 3. what a red needs
    second = body(v, "secondOpinion")
    need(re.search(r"if \(a > lockedAyah && opinion\.answer == Witness\.Answer\.WRONG\)", second),
         "a red is given in an ayah the reciter may not have reached")
    need("place.sounds.any(::taken)" in second and "emissionWord[from + n]" in second,
         "a sound that settled one word can accuse another")
    need("claim(key, a, i, al)" in v, "no word ever claims its sounds")
    # Settlement lives beside the alignment, not in two copies of the session's
    # guard blocks.  The session chooses which listener answered; the mapper
    # applies the same value and guard rules to either path.
    settled = body(p, "settleSecond")
    need(re.search(r"Witness\.Answer\.WAIT, Witness\.Answer\.UNSURE -> Settled\(WordStatus\.UNKNOWN, null\)", settled),
         "an answer that is no answer decides a word")
    need("HEARD_ENOUGH" in settled and "al.wordCoverage.getOrElse(i)" in settled,
         "a word of which nothing was heard can be called right")
    need(re.search(r"val settled = if \(opinion != null\) \{\s*PhonemeMapper\.settleSecond\(", v)
         and re.search(r"\} else \{\s*heardAlone\(", v),
         "the verdict no longer comes from both listeners, or from the first alone when there is no second")
    need("al.statuses.getOrElse(i) { WordStatus.SKIPPED } != WordStatus.WRONG" in settled
         and "Guard.NO_CHARGE" in settled,
         "the second listener can originate a charge the first alignment did not carry")
    need("else -> defend(WordStatus.WRONG, al, i, waqfStop, optionalFinal, qalqalahEnabled, unanchored)" in settled,
         "the second listener bypasses the shared guards")
    window = body(v, "judgeWindow")
    need("var s = settled.status" in window
         and "if (s == WordStatus.WRONG && a != lockedAyah) s = WordStatus.SKIPPED" in window
         and "if (a == lockedAyah && s == WordStatus.WRONG)" in window,
         "the lock and persistence streak no longer apply to both listeners")
    need(window.find("advisoryFor(key, settled.guard)") >= 0
         and window.find("advisoryFor(key, settled.guard)") < window.find("wrongStreak[key] = streak"),
         "a guard's advisory is published after the wrong streak")

    need(re.search(r"if \(opinion == null && s == WordStatus\.WRONG && witness\.present\) s = WordStatus\.UNKNOWN", v),
         "the recogniser alone can turn a word red though a second listener is there")

    need("Witness(again = { ear.hear(it) })" in v,
         "a word can turn red on what the recogniser heard once: most of what it mishears it hears rightly the second time")

    # 4. one thread at a time
    poll = re.search(r"@Synchronized\s+private fun poll\(gen: Int, [^)]*\) \{\s*if \(gen != sessionGen\) return", v)
    need(poll, "a poll does not hold the session's lock, or goes on in a session that has ended")
    need(not re.search(r"suspend fun runZipformerFrame", v) and "withContext" not in body(v, "runZipformerFrame"),
         "a frame suspends while it holds the lock")
    for name in FROM_THE_SCREEN:
        need(re.search(r"@Synchronized\s+fun %s\(" % name, v),
             f"{name}() changes or reads a session from the screen's thread without its lock")
    need(re.search(r"hearTheRest\(\)\s*stopSessionTee\(\)", body(v, "stopRecite")),
         "ending right after the last word loses it: the recogniser still holds the last half second")
    return bad


failures = check(VM)
if failures:
    print("FAIL two_witnesses")
    for f in failures:
        print("   -", f)
    sys.exit(1)

MUTANTS = {
    "the audio is kept whether or not it was taken":
        lambda s: s.replace("                witness.remember(fresh)\n", "", 1),
    "positions are not trimmed": lambda s: s.replace("            emissionAt.subList(0, drop).clear()\n", "", 1),
    "claims are not trimmed": lambda s: s.replace("            emissionWord.subList(0, drop).clear()\n", "", 1),
    "positions survive the log": lambda s: s.replace("        emissionAt.clear()\n", "", 1),
    "a new stream keeps the old clock": lambda s: s.replace("        ear.resetStream()\n        streamBegins()\n", "        ear.resetStream()\n", 1),
    "the undecoded audio is forgotten": lambda s: s.replace("witness.heardTo - ear.undecoded", "witness.heardTo", 1),
    "the microphone is emptied": lambda s: s.replace("    private fun freshStream() {\n", "    private fun freshStream() {\n        recorder.reset()\n", 1),
    "a lock move resets the stream": lambda s: s.replace("        sliceFrom = heardTo\n    }\n", "        sliceFrom = heardTo\n        freshStream()\n    }\n"),
    "a stream is changed in the middle of a word": lambda s: s.replace("if (streamConsumed >= STREAM_TOO_LONG) freshStream()", "if (streamConsumed >= STREAM_LONG) freshStream()", 1),
    "a pause counts as deafness": lambda s: s.replace("            gateClosedFrames++\n", "            gateClosedFrames++\n            unanswered += fresh.size\n", 1),
    "a recogniser that listens is started again": lambda s: s.replace("        if (broken) {\n", "        if (true) {\n", 1),
    "red ahead of the lock": lambda s: s.replace("if (a > lockedAyah && opinion", "if (a > lockedAyah + 1 && opinion", 1),
    "borrowed sounds accuse": lambda s: s.replace("        if (place.sounds.any(::taken)) return null\n", "", 1),
    "the second listener is not asked": lambda s: s.replace("val settled = if (opinion != null) {", "val settled = if (false) {", 1),
    "one accuses where two could be asked":
        lambda s: s.replace("                if (opinion == null && s == WordStatus.WRONG && witness.present) s = WordStatus.UNKNOWN\n", "", 1),
    "the lock no longer gates a charge": lambda s: s.replace(
        "if (s == WordStatus.WRONG && a != lockedAyah) s = WordStatus.SKIPPED",
        "if (false) s = WordStatus.SKIPPED", 1),
    "the streak no longer latches": lambda s: s.replace(
        "if (a == lockedAyah && s == WordStatus.WRONG) {", "if (false) {", 1),
    "the guard advisory is lost": lambda s: s.replace(
        "                advisoryFor(key, settled.guard)\n", "", 1),
    "nobody hears it again": lambda s: s.replace("Witness(again = { ear.hear(it) })", "Witness(again = { listOf() })", 1),
    "a poll goes on after the end": lambda s: s.replace("        if (gen != sessionGen) return\n        // Everything", "        // Everything", 1),
    "a poll without the lock": lambda s: s.replace("    @Synchronized\n    private fun poll(", "    private fun poll(", 1),
    "ending without the lock": lambda s: s.replace("    @Synchronized\n    fun stopRecite(", "    fun stopRecite(", 1),
    "the last word is lost": lambda s: s.replace("        if (sessionRan && _recording.value) hearTheRest()\n", "", 1),
}
# These faults are in the mapper, so they are planted in PM rather than in the
# session.  The same check must reject them; otherwise the new shared API would
# have source assertions that cannot fail.
PM_MUTANTS = {
    "unsure is wrong": lambda s: s.replace(
        "Witness.Answer.WAIT, Witness.Answer.UNSURE -> Settled(WordStatus.UNKNOWN, null)",
        "Witness.Answer.WAIT, Witness.Answer.UNSURE -> Settled(WordStatus.WRONG, null)", 1),
    "the second listener can originate a charge": lambda s: s.replace(
        "al.statuses.getOrElse(i) { WordStatus.SKIPPED } != WordStatus.WRONG", "false", 1),
    "the second listener bypasses the guards": lambda s: s.replace(
        "else -> defend(WordStatus.WRONG, al, i, waqfStop, optionalFinal, qalqalahEnabled, unanchored)",
        "else -> Settled(WordStatus.WRONG, null)", 1),
}
survived = []
for label, mutate in MUTANTS.items():
    mutated = mutate(VM)
    if mutated == VM:
        survived.append(f"{label}: mutation changed nothing")
    elif not check(mutated):
        survived.append(f"{label}: SURVIVED")
for label, mutate in PM_MUTANTS.items():
    mutated = mutate(PM)
    if mutated == PM:
        survived.append(f"{label}: mutation changed nothing")
    elif not check(VM, mutated):
        survived.append(f"{label}: SURVIVED")
if survived:
    print("FAIL two_witnesses (assertions that cannot fail)")
    for s in survived:
        print("   -", s)
    sys.exit(1)
print(f"PASS two_witnesses: a red needs both listeners and a certain place; "
      f"{len(MUTANTS) + len(PM_MUTANTS)} planted faults are all caught")
