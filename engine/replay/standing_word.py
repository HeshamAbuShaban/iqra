#!/usr/bin/env python3
"""
The standing word is where the voice is, and so is the lock.

The marker used to be pieced together. A verdict walk asked which word is the
first not yet correct; a timer asked which ayah had the newest sound; the lock
said which ayah to look in. None of them is a position, and each failed in its
own way on the phone: the highlight sat on the ayah behind the voice, stayed on
the last JUDGED word, and could not be moved back by a repeat.

The lock had the same blind spot. It asks how much of the NEXT ayah has been
heard, so once it was two ayat behind it could not answer: the sounds it needed
were spent. It stood there while the reciter went on, and nothing recited after
that was judged.

Both now ask the text. The last sounds heard are matched against the ayat around
the lock, and the place that explains them is where the voice is. What must hold,
run below over the real phoneme table:

  1. at every word of a passage, the last sounds find that word;
  2. they still find it when the recogniser gets one sound in ten wrong, and
     never move the marker far when they cannot;
  3. a phrase the passage repeats does not move the LOCK, because no place leads;
  4. a place that explains the sounds badly moves nothing;
  5. a repeated ayah counts a pass when, and only when, it was recited to its end
     - including an ayah of six sounds, and one repeated without a pause.

Run: python3 engine/replay/standing_word.py
"""

import json
import random
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
APP = HERE.parent.parent / "android" / "app" / "src" / "main"
VM = APP / "java/com/iqra/quran/ui/PracticeViewModel.kt"
MAPPER = APP / "java/com/iqra/quran/ml/PhonemeMapper.kt"
TABLE = APP / "assets/word_aligned_phonemes.json"


def constant(src, name):
    m = re.search(r"private const val %s = ([0-9.]+)f?" % name, src)
    return float(m.group(1)) if m else None


def function(src, sig):
    i = src.find(sig)
    return re.sub(r"//[^\n]*", "", src[i:src.find("\n    }\n", i)]) if i >= 0 else ""


def locate(tail, text):
    """UnitAligner.locate, line for line."""
    prev = [0] * (len(text) + 1)
    for i, q in enumerate(tail, 1):
        cur = [i] + [0] * len(text)
        for j, t in enumerate(text, 1):
            cur[j] = min(prev[j - 1] + (q != t), prev[j] + 1, cur[j - 1] + 1)
        prev = cur
    return prev


class Passage:
    def __init__(self, table, surah, first, last):
        self.units, self.where, self.into = [], [], []
        for a in range(first, last + 1):
            words = table["%d:%d" % (surah, a)]
            n = sum(len(w) for w in words)
            k = 0
            for i, w in enumerate(words):
                for u in w:
                    k += 1
                    self.units.append(u)
                    self.where.append((a, i))
                    self.into.append(k / n)

    def place(self, tail):
        """((ayah, word), into, identity, lead), as PhonemeMapper.locate."""
        cost = locate(tail, self.units)
        best = min(range(1, len(cost)), key=lambda j: cost[j])
        rival = min([len(tail)] + [cost[j] for j in range(1, len(cost))
                                   if abs(j - best) > len(tail) // 2])
        return (self.where[best - 1], self.into[best - 1],
                1 - cost[best] / len(tail), (rival - cost[best]) / len(tail))


def main() -> int:
    vm = VM.read_text(encoding="utf-8")
    mapper = MAPPER.read_text(encoding="utf-8")
    table = json.load(open(TABLE, encoding="utf-8"))
    bad = []

    k = {n: constant(vm, n) for n in (
        "STAND_TAIL", "STAND_MIN", "STAND_IDENTITY", "FOLLOW_TAIL", "FOLLOW_IDENTITY",
        "FOLLOW_LEAD", "FOLLOW_FRAMES", "REPEAT_LAST_WORD", "ADVANCE_COVERAGE")}
    missing = [n for n, v in k.items() if v is None]
    if missing:
        print("FAIL: constants gone:", missing)
        return 1
    stand, least = int(k["STAND_TAIL"]), int(k["STAND_MIN"])
    follow = int(k["FOLLOW_TAIL"])

    # 1 and 2. The marker, word by word, clean and with a sound in ten misheard.
    rng = random.Random(7)
    for noise in (0.0, 0.10):
        looked = near = far = 0
        for s, a, b in [(67, 1, 8), (78, 1, 16), (18, 1, 6), (112, 1, 4), (114, 1, 6), (2, 6, 12)]:
            p = Passage(table, s, a, b)
            order = {w: i for i, w in enumerate(dict.fromkeys(p.where))}
            heard = [rng.choice(p.units) if rng.random() < noise else u for u in p.units]
            for end in range(least, len(heard) + 1):
                where, _, identity, _ = p.place(heard[max(0, end - stand):end])
                if identity < k["STAND_IDENTITY"]:
                    continue
                off = abs(order[where] - order[p.where[end - 1]])
                looked += 1
                near += off <= 1
                far += off > 3
        print("note: with %d%% of sounds misheard the marker is within a word of the "
              "voice %.1f%% of the time, more than three away %.1f%%"
              % (noise * 100, 100 * near / looked, 100 * far / looked))
        if near / looked < 0.93 or far / looked > 0.04:
            bad.append("the marker does not follow the voice")

    # 3. The lock needs a lead. 55's refrain is one text in many places.
    p = Passage(table, 55, 13, 25)
    refrain = [i for i, w in enumerate(p.where) if w[0] == 18]
    _, _, identity, lead = p.place(p.units[refrain[0]:refrain[-1] + 1])
    if identity < k["FOLLOW_IDENTITY"] or lead >= k["FOLLOW_LEAD"]:
        bad.append("a refrain moves the lock: identity %.2f, lead %.2f" % (identity, lead))
    # ... and text that is NOT repeated does have one, or the lock could never move.
    p = Passage(table, 2, 6, 20)
    _, _, identity, lead = p.place(p.units[200:200 + follow])
    if identity < k["FOLLOW_IDENTITY"] or lead < k["FOLLOW_LEAD"]:
        bad.append("plain text does not lead: identity %.2f, lead %.2f" % (identity, lead))
    # 4. Another surah's sounds explain nothing here.
    other = Passage(table, 12, 4, 8).units
    worst = max(p.place(other[i:i + follow])[2] for i in range(0, 120, 8))
    if worst >= k["FOLLOW_IDENTITY"]:
        bad.append("unrelated recitation moves the lock: identity %.2f" % worst)

    # 5. Passes of a repeated ayah, a poll at a time, with no pause between them:
    #    the poll that ends one pass already holds the start of the next.
    def passes(surah, ayah, said, per_poll, keep_rest):
        words = table["%d:%d" % (surah, ayah)]
        units = [u for w in words for u in w]
        last = len(words[-1])
        count, since = 0, []
        stream = [u for part in said for u in units[:round(len(units) * part)]]
        for i in range(0, len(stream), per_poll):
            since += stream[i:i + per_poll]
            got, end, j = 0, 0, 0
            for n, u in enumerate(since, 1):
                if j < len(units) and u == units[j]:
                    got, end, j = got + 1, n, j + 1
            in_last = max(0, got - (len(units) - last))
            if got / len(units) >= k["ADVANCE_COVERAGE"] and in_last / last >= k["REPEAT_LAST_WORD"]:
                count, since = count + 1, since[end:] if keep_rest else []
        return count
    lost = 0
    for surah, ayah, said, want in [(112, 2, [1, 1, 1], 3), (112, 1, [1, 1], 2),
                                    (67, 2, [1, 1, 1], 3), (67, 2, [0.7], 0), (108, 1, [1] * 5, 5)]:
        for per_poll in (2, 3, 4, 5):
            got = passes(surah, ayah, said, per_poll, True)
            if got != want:
                bad.append("%d:%d recited %s in polls of %d counted %d passes, not %d"
                           % (surah, ayah, said, per_poll, got, want))
            lost += want - passes(surah, ayah, said, per_poll, False)
    if not lost:
        bad.append("dropping the start of the next pass costs nothing, so the model "
                   "of repeats tests nothing")

    # The Kotlin asks these questions, of these sounds, with these bars.
    paint = vm[vm.find("val spot = locateVoice("):]
    paint = re.sub(r"//[^\n]*", "", paint[:paint.find("_currentKey.value = currentKey")])
    for want, why in [
        (r"val spot = locateVoice\(STAND_TAIL, STAND_MIN, lockedAyah - 1, lockedAyah \+ 2\)",
         "the marker is not looked up around the lock"),
        (r"if \(spot != null && spot\.identity >= STAND_IDENTITY\)",
         "an unclear passage moves the marker"),
        (r"val currentKey = standingKey\s*\?: verseWords\[lockedAyah\]\?\.firstOrNull\(\)",
         "a pause loses the marker, or it starts on nothing"),
    ]:
        if not re.search(want, paint):
            bad.append(why)
    if "newMap[" in paint or "WordStatus" in paint:
        bad.append("the marker is read off the verdicts again; a missed word holds it back")
    code = re.sub(r"//[^\n]*", "", vm)
    gate = code[code.find("FOLLOW_TAIL, HERE_MIN"):]
    gate = gate[:gate.find("val backAyah = lockedAyah - 1")]
    for want, why in [
        (r"it\.identity >= FOLLOW_IDENTITY && it\.lead >= FOLLOW_LEAD",
         "the lock moves on a place that does not lead"),
        (r"val voice = place\?\.takeIf \{ heardHere\(\) >= FOLLOW_TAIL \* 3 / 4 \}",
         "the lock moves on a handful of sounds"),
        (r"if \(strayFrames >= FOLLOW_FRAMES\) followVoiceTo\(target\)",
         "one frame moves the lock"),
        (r"val stillHere = place != null && place\.ayah == lockedAyah\s*"
         r"if \(nextCov >= ADVANCE_COVERAGE && !stillHere\)",
         "the lock leaves an ayah that is still being recited"),
        (r"if \(!stillHere &&\s*nextCov < ADVANCE_COVERAGE &&[\s\S]{0,120}?PINNED_ESCAPE_MS",
         "the timer moves the lock off an ayah that is still being recited"),
    ]:
        if not re.search(want, gate):
            bad.append(why)
    if "lockedAyah == lockAtDecision && repeatAyah == null" not in code:
        bad.append("the lock follows the voice off an ayah the reader chose to repeat")
    hook = code[code.find("val rep = repeatAyah"):code.find("val newMap = judgeWindow(silent)")]
    if not re.search(r"hereCov >= ADVANCE_COVERAGE &&\s*PhonemeMapper\.judge\(obs, hereExp\)"
                     r"\.wordCoverage\.last\(\) >= REPEAT_LAST_WORD", hook):
        bad.append("a repeat pass is not ended by hearing the ayah's last word")
    if "sliceFrom = evidenceEnd(activeSurah, rep.second, sliceFrom)" not in hook \
            or "Stream()" in hook:
        bad.append("the next pass does not start where this one ended; whatever was "
                   "already said of it is lost")
    if "e.unitWord[unit]" not in function(mapper, "fun locate(tail: List<String>, surah"):
        bad.append("PhonemeMapper.locate does not name the word it found")
    # The position belongs to the passage: a new one starts without it.
    if "standingKey = null" not in function(vm, "private fun clearAyahAnchors()"):
        bad.append("a new passage inherits the last one's marker")

    if bad:
        for b in bad:
            print("FAIL:", b)
        return 1
    print("ok: the marker and the lock follow the voice, a refrain or a stranger's "
          "words move neither, and a short ayah's repeats are counted")
    return 0


if __name__ == "__main__":
    sys.exit(main())
