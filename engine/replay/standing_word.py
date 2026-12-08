#!/usr/bin/env python3
"""
The standing word must follow the RECITER, not the clock and not the verdicts.

Three cursors were being confused in one value. The verdict walk asked "which
word has a terminal verdict and what is the first unjudged word after it"; the
timer asked "which word does the newest emission carry"; and the ahya boundary
asked "has the lock moved". None of them is a position. The consequences were
reported on device: the highlight sat on the ayah behind the voice while the
next ayah was being recited, it stayed on the last JUDGED word through a pause,
and a repeat could not move it back without a lock move to announce it.

The tracker (`heardWordOf` / `heardAtOf`) is a per-ayah position cursor. It is
written from the alignment's own `emitWord` - which expected word each emission
was actually charged to - and its time is stored in SESSION seconds so that a
stream reset cannot invert the comparison. The pointer then prefers the ayah
with the newest position evidence, and only falls back to `timedKey`, the
verdict walk and the last-word rest when there is no tracker data.

What must hold:

  1. the tracker is written from `emitWord`, not from verdicts;
  2. its timestamp is session-clock (`streamBaseSec + ...`), because stream
     timestamps restart at zero and would read as older after a reset;
  3. recency is measured on the STREAM clock (`fedTotal / 16000f`), because
     `audioSec` is the session clock and made every post-reset emission stale;
  4. the pointer ayah is the one with the newer position, and a fresh locked
     position outranks a stale next-ayah verdict;
  5. `timedKey` may only speak for the LOCKED ayah; it must not drag the
     pointer into a different ayah;
  6. the verdict walk and the last-word rest remain behind the tracker;
  7. tracker state is dropped with the anchors it indexes: session clear,
     surah change, retention prune and backward move.
  8. the repeat counter is credited per PASS - a lock move past the target, or
     the target's CURRENT slice reaching the lock's own coverage bar - never
     lock attendance, which is already true the moment the counter is armed.
     The session clock advances only over audio the old stream consumed, not
     over the tail it replays.

Run: python3 engine/replay/standing_word.py
"""

import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
VM = (HERE.parent.parent / "android" / "app" / "src" / "main" / "java" /
      "com" / "iqra" / "quran" / "ui" / "PracticeViewModel.kt")


def fn(src, name):
    m = re.search(r"private fun %s\(" % name, src)
    if not m:
        return ""
    depth = 0
    for i in range(m.start(), len(src)):
        if src[i] == "{":
            depth += 1
        elif src[i] == "}":
            depth -= 1
            if depth == 0:
                return src[m.start():i + 1]
    return ""


def choose(locked_at, ahead_at, ahead_verdict, last_move):
    """The pointer ayah, mirroring the Kotlin decision table."""
    # Freshness is its own guard. A backward move clears the next ayah's
    # position, so a newer timestamp there means the reciter really went on.
    ahead_tracker = (
        ahead_at is not None
        and (locked_at is None or ahead_at > locked_at)
    )
    locked_now = (
        locked_at is not None
        and (ahead_at is None or locked_at >= ahead_at)
    )
    # Verdicts alone still need a forward move: they say a word was judged,
    # not that the voice is there now.
    ahead_verdict = ahead_verdict and last_move >= 0
    ahead_evidence = (ahead_verdict or ahead_tracker) and not locked_now
    return "ahead" if ahead_evidence else "locked"


# The repeat counter is credited per PASS, not per poll. `startRepeat` anchors
# the lock to the target, so `locked >= target` was already true when the
# counter was armed and drained a repetition every poll. The other reading,
# `locked > target`, never fires for the reciter this feature exists for: they
# repeat the same ayah, so the lock never leaves it.
REPEAT_START_COVERAGE = 0.25
ADVANCE_COVERAGE = 0.60


def repeat_pass(lock, target, awaiting, coverage, obs_empty, at_end):
    """-> (pass_complete, awaiting_after). Mirrors the Kotlin repeat hook."""
    if lock < target:
        return False, awaiting
    if lock > target:
        return True, awaiting
    # On the target: the first slice after arming must fall back to near
    # silence before coverage can count, or the finished pass counts twice.
    if awaiting and (obs_empty or coverage <= REPEAT_START_COVERAGE):
        awaiting = False
    # Coverage alone is not the end. The newest emission must be charged to
    # the ayah's last word, or a 60%-through recitation is reset mid-pass and
    # its tail is fed into the next one.
    if not awaiting and at_end and coverage >= ADVANCE_COVERAGE:
        return True, awaiting
    return False, awaiting


def main() -> int:
    src = VM.read_text(encoding="utf-8")
    bad = []

    # 1. the tracker is written from the alignment's own word mapping.
    if "private val heardWordOf = HashMap<String, Int>()" not in src:
        bad.append("the per-ayah heard-word tracker is gone; the pointer has "
                   "no position cursor of its own")
    tracker = re.search(
        r"val hw = al\.emitWord\[lastRel\][\s\S]{0,900}?"
        r"heardWordOf\[\"\$activeSurah:\$a\"\] = hw", src)
    if not tracker:
        bad.append("the tracker is not written from `emitWord`; anything else "
                   "is a verdict or a clock, not where the voice is")

    # 2. session-clock timestamp. A stream clock restarts at zero; an old
    #    value then looks newer for the rest of the session.
    if not re.search(
        r"heardAtOf\[\"\$activeSurah:\$a\"\]\s*=\s*\n?\s*streamBaseSec \+ aTs\[lastRel\]",
        src,
    ):
        bad.append("the tracker stores STREAM time; after a reset the next "
                   "ayah's position reads as older and the marker stops "
                   "following the voice")

    # 3. recency against the stream clock, not the session clock.
    if not re.search(
        r"timedWord\(al\.emitWord, aTs, fedTotal / 16000f\)", src):
        bad.append("timedWord is given session time (`audioSec`) while the "
                   "timestamps are stream-relative; every post-reset emission "
                   "then fails the recency test and the pointer falls back to "
                   "the verdict walk")

    # 4. the decision table, executed. These are the four states that matter:
    #    reciting the locked ayah, moving on before the lock, a repeat whose
    #    stale next-ayah verdict must not win, and a real backward move.
    cases = [
        ((10.0, None, False, 1), "locked", "no evidence ahead"),
        ((10.0, 12.0, False, 1), "ahead", "voice is already in the next ayah"),
        ((12.0, 10.0, True, 1), "locked", "fresh locked position beats a stale "
                                          "next-ayah verdict"),
        ((12.0, 10.0, True, -1), "locked", "stale next-ayah evidence cannot be "
                                           "dragged forward after a repeat"),
        ((10.0, 12.0, False, -1), "ahead", "a real position in the next ayah "
                                           "outranks the backward move"),
        ((None, None, True, 1), "ahead", "legacy verdict evidence still works"),
        ((None, None, True, -1), "locked", "a verdict alone cannot cross a "
                                           "backward move"),
        ((None, 5.0, False, 1), "ahead", "tracker alone may carry the pointer"),
        ((10.0, 10.0, True, 1), "locked", "a tie belongs to the lock"),
    ]
    for args, want, why in cases:
        got = choose(*args)
        if got != want:
            bad.append("pointer decision wrong (%s): got %s" % (why, got))
    if not re.search(
        r"val aheadHasTracker = aheadHeardAt != null &&"
        r"[\s\S]{0,120}?aheadHeardAt > lockedHeardAt", src):
        bad.append("the Kotlin no longer expresses the tracker branch the "
                   "decision table tests")
    if not re.search(
        r"val lockedHeardNow = lockedHeardAt != null &&"
        r"[\s\S]{0,120}?lockedHeardAt >= aheadHeardAt", src):
        bad.append("the Kotlin no longer gives a fresh locked position "
                   "priority over stale next-ayah evidence")
    if not re.search(
        r"val aheadHasEvidence = \(aheadHasVerdict \|\| aheadHasTracker\) && "
        r"!lockedHeardNow", src):
        bad.append("the pointer-ayah gate is not the measured combination of "
                   "verdict evidence, tracker evidence and locked freshness")

    # 4b. the repeat counter is credited per pass.
    start = re.search(r"fun startRepeat\(.*?\n    \}", src, re.S)
    if not start or "repeatAwaitingPass = true" not in start.group(0):
        bad.append("startRepeat does not arm a new pass; coverage left over "
                   "from the pass before the anchor could complete it")
    if re.search(r"lockedAyah >= rep\.second && repeatLeftCount > 0", src):
        bad.append("the repeat counter still fires on lock ATTENDANCE "
                   "(`lockedAyah >= target`); startRepeat anchors the lock to "
                   "the target, so it drains without a recitation")
    if not re.search(
        r"val passedTarget = activeSurah == rep\.first && "
        r"lockedAyah > rep\.second", src):
        bad.append("a lock move past the target is not credited as a "
                   "completed repeat pass")
    if not re.search(
        r"val coveredTarget = reachedEnd && !repeatAwaitingPass", src):
        bad.append("the repeat pass is not latched; the coverage that finished "
                   "one pass completes the next without a recitation")
    if not re.search(
        r"val coveredTarget = [^\n]*\n\s*hereCov >= ADVANCE_COVERAGE", src):
        bad.append("a repeat pass is not measured on the target's CURRENT "
                   "slice at the lock's own coverage bar")
    if not re.search(
        r"val reachedEnd = onTarget && hereAl != null && hereExp != null &&\s*"
        r"hereAl\.emitWord\.lastOrNull \{ it >= 0 \} == hereExp\.wordCount - 1",
        src):
        bad.append("a pass can complete at 0.60 coverage mid-ayah; the reset "
                   "then cuts the last part of the pass into the next one")
    if not re.search(
        r"resetAudioPipeline\(\)\s*\n\s*repeatAwaitingPass = true", src):
        bad.append("the next repeat pass is not re-armed after the reset, so "
                   "one pass can count several times")
    cases = [
        ((1, 3, False, 0.90, False, True), (False, False), "lock is still behind"),
        ((3, 3, True, 0.90, False, True), (False, True),
         "stale coverage cannot complete the pass before the slice is quiet"),
        ((3, 3, True, 0.10, False, False), (False, False), "a quiet slice arms it"),
        ((3, 3, False, 0.59, False, True), (False, False), "below the lock's bar"),
        ((3, 3, False, 0.60, False, False), (False, False),
         "coverage without the last word is a pass still in progress"),
        ((3, 3, False, 0.60, False, True), (True, False), "the target was recited"),
        ((4, 3, True, 0.0, True, False), (True, True),
         "the lock moved past the target, which it only does on evidence"),
        ((3, 3, False, 0.30, True, False), (False, False),
         "an empty slice is not a completed pass"),
    ]
    for args, want, why in cases:
        got = repeat_pass(*args)
        if got != want:
            bad.append("repeat pass wrong (%s): got %s, want %s"
                       % (why, got, want))

    # 5. the tracker is preferred, and timedKey may only speak for the lock.
    if not re.search(
        r"var currentKey: String\? = heardWordOf\[\"\$activeSurah:\$pointerAyah\"\]",
        src,
    ):
        bad.append("the tracker is not consulted before the old timed pointer; "
                   "it cannot fix a marker it never drives")
    if not re.search(
        r"currentKey = if \(aheadHasEvidence\) null else timedKey", src):
        bad.append("timedKey is allowed to speak for an ayah other than the "
                   "locked one, so it can drag the marker across the boundary")

    # 6. the walks remain behind the tracker. A tracker that names a word must
    #    win; with none, the verdict walk still finds the word being recited.
    if not re.search(
        r"if \(currentKey == null\)\s*\{[\s\S]{0,4000}?currentKey = "
        r"verseWords\[pointerAyah\]", src):
        bad.append("no null fallback for the standing word; a finished ayah "
                   "removes the pointer exactly when it is needed")
    if not re.search(
        r"if \(st != WordStatus\.CORRECT && seen\)\s*\{[\s\S]{0,120}?currentKey",
        src,
    ):
        bad.append("the verdict walk is gone; a session with no tracker data "
                   "has no pointer at all")
    if (src.index("heardWordOf[\"$activeSurah:$pointerAyah\"]")
            > src.index("if (st != WordStatus.CORRECT && seen)")):
        bad.append("the tracker is consulted AFTER the verdict walk, so a "
                   "verdict can still overrule where the reciter stands")
    if "verseWords[pointerAyah]?.lastOrNull()" not in src:
        bad.append("the last-word rest is gone; a finished ayah has no "
                   "guaranteed resting word")

    # 7. state that indexes audio dies with the audio.
    clear = fn(src, "clearAyahAnchors")
    if not clear:
        bad.append("clearAyahAnchors is gone; anchors have no single owner")
    else:
        for token in ("ayahArrival.clear()", "ayahSpanEnd.clear()",
                      "ayahObsStart.clear()", "heardWordOf.clear()",
                      "heardAtOf.clear()"):
            if token not in clear:
                bad.append("clearAyahAnchors does not clear %s" % token)
    if fn(src, "clearEmissionLog").count("clearAyahAnchors()") != 1:
        bad.append("a new session does not clear the tracker with the log it "
                   "indexes")
    # Four call sites besides the helper definition: the session clear and the
    # three surah-change paths (intent follow, handoff, escape). A surah change
    # that keeps tracker times compares positions in two different ayat
    # sequences.
    calls = re.findall(r"(?<!fun )clearAyahAnchors\(\)", src)
    if len(calls) < 4:
        bad.append("a surah-change path does not clear the anchors; the new "
                   "surah inherits positions from the old one")
    pipeline = fn(src, "resetAudioPipeline")
    for token in ("heardWordOf.clear()", "heardAtOf.clear()"):
        if token not in pipeline:
            bad.append("a full pipeline reset keeps %s; the tracker's clock "
                       "restarts at zero, so every old position looks newer "
                       "and the marker stops following the voice" % token)
    prune = fn(src, "pruneAyahWindows")
    for token in ("heardWordOf.keys.removeAll", "heardAtOf.keys.removeAll"):
        if token not in prune:
            bad.append("the retention prune does not drop %s; the tracker "
                       "outlives the audio it describes" % token)
    back = fn(src, "pruneEvidenceFrom")
    for token in ("heardWordOf.keys.removeAll", "heardAtOf.keys.removeAll"):
        if token not in back:
            bad.append("a backward move does not drop %s; the old pass's "
                       "position survives into the new one" % token)

    # The arrival conversion the tracker rides on: the served window start,
    # not the arrival, is the origin of `emitWord`. The stream's symbol 0 is
    # not emissionBase, and the slice is per-stream.
    if not re.search(
        r"val streamLogBase = emissionBase \+ emissionLog\.size - res\.symbols\.size",
        src,
    ):
        bad.append("the timed-word conversion does not subtract the current "
                   "stream's absolute origin; the pointer drifts onto a "
                   "neighbouring word")
    if not re.search(r"val windowStart = ayahObsStart\[\"\$activeSurah:\$a\"\] \?: aFrom", src):
        bad.append("the timestamp slice does not start at the SERVED window; "
                   "emitWord indexes that window, so the pointer lands one "
                   "lead past the word it describes")
    if not re.search(
        r"val tOff = if \(windowStart != null\)\s*"
        r"\(windowStart - streamLogBase - sliceBase\) else -1", src):
        bad.append("the timed-word offset does not use the served start and "
                   "both clocks")
    if not re.search(
        r"val sliceBase = sliceStart\.coerceAtMost\(res\.symbols\.size\)", src):
        bad.append("the timed-word conversion uses the raw per-stream slice; "
                   "a reset can leave it past the stream and drop the pointer")
    # The session clock must advance over the audio the OLD stream consumed.
    # The tail is replayed into the new stream and counted in `fedTotal`
    # again, so adding the whole `fedTotal` to the base counted it twice per
    # lock move and every stored position inherited the skew.
    if not re.search(r"val fedBeforeMove = fedTotal", src):
        bad.append("the move does not keep the pre-move sample count; the "
                   "session clock cannot subtract the tail it replays")
    if not re.search(
        r"streamBaseSec \+= \(fedBeforeMove - refed\) / 16000f", src):
        bad.append("the stream base advances over the REPLAYED tail; the "
                   "session clock gains a tail of time on every lock move")
    if not re.search(r"fedTotal = refed", src):
        bad.append("the replayed tail is not placed back on the new stream's "
                   "clock, so the next move cannot tell what it consumed")

    if bad:
        for b in bad:
            print("FAIL:", b)
        return 1
    print("ok: the standing word follows the newest position evidence, a "
          "repeat moves it back, a pause holds it, and the verdict walk only "
          "speaks when the tracker cannot")
    return 0


if __name__ == "__main__":
    sys.exit(main())
