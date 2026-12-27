# Status, and what is left

Written after the session-record work. Everything below is measured, not
inferred; where a number is missing that is because it is not yet known, and it
says so.

## Where the app actually is

**The lock works.** Measured over 114 surahs, 6236 ayat, 26 hours of Al-Dosari
audio, plus eight live sessions on the phone:

| | sequential | complete |
|---|---|---|
| first whole-Quran run | 95/114 | 101/114 |
| after the tail-drain fix | 104/114 | **113/114** |
| after the pinned-lock escape | 104/114 | **113/114** |

One surah short (94, an 8-ayah surah that reaches 7/8 because the recording ends
one poll before the confirming frame — a replay limit, not a lock defect).

Across eight live sessions **not one word was marked WRONG or UNKNOWN** before
the evidence floor was added, and none after it either. On live Al-Baqarah the
trajectory was clean: `1:1 … 1:7 → 2:1@40s → 2:2 … 2:11`, 26 moves, 0 reversals.

**The lock was never the problem.** Every defect found in this project has been
in the shell around it — Compose state, page boundaries, word-status plumbing —
and none of them was reachable by a token corpus.

## Fixed, and verified

| what | where | evidence |
|---|---|---|
| Preview stuck on the previous surah | `MainActivity.kt:1371` | `ui_state_parity`, fault-injected |
| Surah-end page advance vs handoff deadlock | `PracticeViewModel.kt` handoff + page | `handoff_boundary`, both directions |
| Page flapping at a surah end | latch on `handoffPageShown` | symptom reported, cause measured |
| False WRONG colouring | `WRONG_MIN_HEARD = 0.80` | 1454 → 876 WRONG on 20 Al-Baqarah surahs |
| Conjunction waw accused at the table's other length | `PhonemeMapper.align` post-pass / `word_verdicts.align` | corpus 37 short surahs: WRONG 21→13, CORRECT 2,214→2,224; phone windows: 10 WRONG→CORRECT, 17 UNKNOWN→CORRECT, 0 new WRONG; `waw_conj_parity` |
| Recogniser confidence was unreadable | `engine/replay/ctc_frames.py` | exact token parity 44/44 on 112.raw and 67/67 on 103.raw; 1258/1260 symbols on a 212 s session, the 2 misses are near-ties; `ctc_parity` (measurement tool, not yet a verdict input) |
| 66% of the Quran silently uncoloured | word-aligned table, flat-identical units; the last 31 ayat on 23 December | `word_alignment_parity`, 6236/6236 |
| Stall invisible in every metric | `trailing_stall_sec`, `TraceResult.stuck` | surah 55's 99 s was scored "no stalls" |
| Handoff never executed by any test | `handoff_boundary.py` | `lock_trace.py:61` said so for months |
| Harness never drained the tail backlog | `simulate()` drain | 11 surahs repaired |
| Deadlock state had no exit | `pinned_escape.py` | 55:63 frozen → 55:78 complete |
| Session records lost on process death | timer flush, atomic rename | a killed session now leaves a file |
| Un-anchored head accused on foreign audio | demote to UNKNOWN + note, toggled | the circling experiment + the walk; `advisory_parity` |
| Reader washes synced across page-mates | scope carries the surah | the user's own observation; `paint_scope_parity` |
| Multi-surah page: lock rooted to standing scope | sibling escape (ported from `page_scope_escape.py`) | page-602 walk fires; 0 false escapes on 10 records |
| Sibling escape verified on device, both directions | the user's mid-page walk (record `s-1792255842167`) | `escape → s=107:1 coverage=0.88` at t=6.8s (the start mid-page) and `escape → s=106:1 coverage=1.00` at t=47.8s (the return). Zero false accusations in the whole session; 48 CORRECT / 4 UNKNOWN / 0 WRONG |
| Two faults in my own recorder | `sessionEvaluations`, post-teardown flush | found by reading a real record back |
| Verdicts revoked mid-ayah ("paint and unpaint") | retention chain final at every position, the locked ayah included | `archive_parity` retention model, fault-injected |
| Colour arriving in one batch at the lock move | `ayahObs` serves the ayah being recited next; red still waits for the lock | `evidence_window_parity`; the 93.4%-wide-window measurement |
| Colours wiped when the reciter stopped | the reader clears on the session epoch, not on an empty paint map | `session_epoch_parity`, fault-injected three ways |
| Pointer sitting on the locked ayah while the next was recited | the pointer ayah follows the next ayah's evidence (forward moves only) | `standing_word`, fault-injected five ways |
| Hide toggle reset on every visit | persisted in `ReaderPrefs` like night mode | source; no gate check (reader preference, not engine) |

## Open, ranked by what is actually hurting you

**0b. Jump-swallowed ayahs: FIXED in code, not yet seen on a device jump.**
`lock 1 → 3` fired on 107:1→107:2→107:3 in one poll (jump coverage 0.92 fit a
future ayah) and `107:2`'s four words were never the locked ayah again, so
they retired UNKNOWN - never accused, but also never judged, in a session the
reciter completed. The **jump catch-up** now stamps each passed-over ayah's
arrival and re-judges it against its own evidence window, promoting only words
whose every unit matched: it can turn UNKNOWN green, never invent red. Gated
by `jump_rejudge_parity.py` (five clauses, each fault-injected) and written
into CORE_LOGIC step 4. The walk's record is not in the repo, so how many of
`107:2`'s four words the catch-up promotes is not re-measured here. A jump of
more than one ayah still gives only the first skipped ayah a non-empty
window; the rest stay UNKNOWN, which is the truth the engine holds. The
walk's smaller artifacts, both recovered: after the escape-back the reader
stayed on the page ahead until the manual turn ("page turn within s=106:
navigation only"), and the first re-recited ayah advanced only via the pinned
escape (18.3 s motionless, nextCov 47% in the dead band) rather than the
normal chain.

**0. Ground truth on the WRONG verdicts — ask the user.**
The user's own sessions produced 16 WRONG verdicts across 699 decided words
(2.3%). All 16 are classified below, but 7 of them fall in classes that could be
either a real error or a table defect, and only the reciter can say which.
That one answer outranks everything else on this list.

**1. Page turn at a surah end — still not right.**
The lock is clean; the page is not. Evidence from the retest: handoff now takes
9–12 s instead of 42 s, and the lock trajectory has no oscillation at all, so what
remains is page behaviour. The cause of the *flapping* was a noisy coverage
threshold with no latch — fixed in `fd4d2e4e`. **Unverified on device.** If it
still misbehaves, the next thing to separate is the case you raised yourself:
continuing *within* a surah across a page break is a different problem from moving
to a *new* surah, and the first belongs to the swipe logic, not to handoff.

3 December: the fight was measured again in session `s-1796175601579-1-#349`.
The surah-end page latch turned to Al-Baqarah at t=43 s while 1:7 was still
being recited, and the next poll put it back after each of two swipes back. The
fix has three parts: the pre-turn coverage bar is 0.50 held for three frames
(was 0.25 on one frame), a user turn pins the page until engine material moves
past the pin ceiling, and a swipe back cancels an armed intent. The same record
showed every 1:7 word decided while its window coverage stayed at ~0.41, so
"finished" now also accepts terminal completion of the last ayah. Gate green;
**not verified on device.**

**2. Word-level judgement: SOLVED for 6205 of 6236 ayat (was 1220).**
The recognition phoneme table segments on phoneme-*phrase* boundaries — a waqf
mark or an idgham merges two Mushaf words into one entry — so its word count is
lost by the physics of connected recitation, and 4,116 of 6,236 ayat disagreed
with the Mushaf. Every one of those was silently uncoloured.

The fix is `android/app/src/main/assets/word_aligned_phonemes.json`, built by
`engine/replay/build_word_table.py` from `Quran-Lab/quran-tajweed-phonetics`
(ungated, same lab, `quran-lab-npl-1.2`): 522k atomic phones carrying
`word_index`, which is the Mushaf segmentation, plus their own lab's stated
bijection onto our 250-unit inventory (6,236 ayat aligned, 0 mismatches, 0
conflicts). No fuzzy alignment, no new phonemiser.

**The units are the old table's; only the boundaries are new.** The first build
used the tajweed units, which changed the flat unit sequence on 66 ayat. Scored
through the real DP on surah 56 that is 88/93 matched versus 90/94 — the model was
trained with `ة` as `تَ`+`اا` and emits exactly that, so the tajweed inventory's
single `ه` for it is phonetically tidier and empirically worse. Ownership was the
defect; the units were never in question. So the build takes boundaries from
tajweed and fills them with the old table's units, and asserts the written bytes
are flat-identical to `ordered_quran_phonemes.json`:

    flat sequence IDENTICAL to today's table: 6236 ayat
    flat sequence differing               : 0 ayat

`PhonemeMapper.align` runs its DP over the flat list and `unitWord` only assigns
ownership, and the lock reads coverage from that flat list (the word-count check
was only ever in the *painting* path). So recognition is **provably unchanged**:
no corpus re-run, no digest to re-derive. 31 surah-opening ayat, where the tajweed
text and the Mushaf segment the bismillah differently, stay UNKNOWN rather than
being guessed at.

**2b. Every word of every recited ayah was archived SKIPPED. FIXED.**
Your 302 s recitation of 2:59-2:76 on the device produced 365 SKIPPED, 24
UNKNOWN, **0 CORRECT, 0 WRONG** — and the lock tracked you correctly the whole
way, reaching 0.933 coverage on 2:60. So recognition was never the problem.

The cause was in the verdict-retention chain, not the recogniser. Behind the
lock, `align()` is asked to score a word against the **next** ayah's audio,
because the ring buffer no longer holds its units. So SKIPPED there means "the
evidence has moved on", not "the reciter skipped this". The chain read it as
unearned and hit a final `else` that called `sessionStatuses.remove(key)` —
deleting the CORRECT verdict that had been earned a moment earlier. The
retention window was therefore precisely the window in which it was not needed,
and it evaporated the instant it was. The comment directly above that code
describes this exact bug being fixed once before; the fix was defeated again by
the ordering of the `else`.

Terminal verdicts are now sticky behind the lock, first one wins, the same
contract the session archive already uses. Ahead-of-lock words are still
recomputed live. `archive_parity.py` guards it with a retention table and a
wiring assertion, both mutation-tested.

**2c. The evidence window was destroying every verdict. FIXED.**
Reading the session records off the phone: a 302 s recitation of 2:59-2:76 that
the lock followed correctly to **0.933 coverage** recorded **365 SKIPPED, 24
UNKNOWN, 0 CORRECT, 0 WRONG**, and `SKIPPED` painted `wrongColor` with a
strikethrough — so "no evidence" was drawn as "you got this wrong". That was the
red masking, and it was never a wrong verdict.

Words were judged against `obs`, the emission slice since the last lock move, and
that slice is rebased on **every** move. So the audio that would judge an ayah's
words was discarded the instant the lock left it, and behind-lock words were
re-aligned against the *next* ayah's speech.

Each ayah now gets its own window, and finding the right bounds took two attempts
worth recording:

| window | words reaching the CORRECT bar |
|---|---|
| `[arrival(N), arrival(N+1))` — the obvious one | **5.3%** |
| `[arrival(N-1), arrival(N+1))` — the correct one | **93.4%** |

The lock advances when the reciter is 60% through the *target*, so on arriving at
N you are already 60% of the way through it: **N's first 60% is still in the
previous slice.** The obvious window holds only N's tail, which is why the first
version was still 89.5% SKIPPED.

Measured with the shipped rule over 1,378 real words (Al-Dosari, 4 surahs):

    CORRECT 94.8%   WRONG 3.8%   UNKNOWN 1.2%   SKIPPED 0.2%

**The lock policy is unchanged**, so the 26 h corpus result still holds and no
re-run is owed. `evidence_window_parity.py` guards the window, the palette, the
handoff gate and the advance threshold; `word_window_yield.py` re-measures the
yield on demand (too slow for CI).

Also fixed here: `SKIPPED`/`UNKNOWN` no longer paint red at all; the handoff needs
the surah being *left* to be 85% complete for 3 frames (it fired at `coverage=0.63`
35 s into Al-Fatiha, which you then had to fight); and `judgedWords` now counts
CORRECT+WRONG instead of the archive size, which is what made accuracy read 0.0%
over a session nobody attempted.

**2d. My own fix made every word UNKNOWN. FIXED — and this is the second time.**
The 6,205-ayat table landed and the red went away. It went away because every
word became **UNKNOWN**, not because judging worked. Six sessions recorded
`0 CORRECT, 0 WRONG, 0 SKIPPED, 29–333 UNKNOWN` and the report showed no data.

`sherpa-onnx`'s `rec.getResult()` returns the tokens emitted **since the last
`reset()`**, and `resetAudioPipeline()` calls `resetStream()` on **every lock
move** — 19 times in one session, 29 in another. So `res.symbols` restarts near
zero about once per ayah, the arrival indices from the previous round pointed into
a list that had been discarded, every window computed `end <= from`, and empty
reads as UNKNOWN. That is also why Al-Baqarah never started: the handoff needs the
surah being *left* judged complete in its own window, and that window was
permanently empty.

The harness never caught it because it accumulated symbols forever and so never
simulated the reset at all — 94.8% offline, 0% on the phone.

Fixed with a **session-scoped emission log** (bounded at 4000, trimmed O(n) once,
base advanced with the trim) that arrivals index in absolute terms. One subtlety
cost a second round: `emissionBase + sliceStart` looks absolute but is not,
because `sliceStart` is per-stream and restarts near zero. The end of the log,
`emissionBase + emissionLog.size`, is the only true position. With the wrong form
measured, CORRECT collapses to **3.6%**; with the right form:

    CORRECT 94.8%   WRONG 3.8%   UNKNOWN 1.2%   SKIPPED 0.2%
    measured with stream resets ON, which is what the device does

`word_window_yield.py` now models the reset and **fails** if the yield collapses,
so this cannot be invisible again. `evidence_window_parity.py` grew to pin the
log's append/read/clear/trim, the absolute arrival form, and the null-vs-empty
distinction; `handoff_boundary.py` grew to pin the outgoing-surah gate. Between
them, 19 mutations were tried and 5 of the checks passed vacuously at first —
each was rewritten to assert structure rather than a substring.

Also this round: `judged` no longer counts SKIPPED (it made a session that tested
nothing report a large "words judged"); a stale `pendingAnchor` can no longer
block the next surah; the handoff can be armed by an explicit page turn, and only
by a user drag — not by the app's own scrolls. And `noWindowWords` is now in
every session record, so a collapsed window is visible in data rather than
invisible in the UI.

**2e. The gate could not fail. FIXED — and it hid two real defects.**
An audit (`docs/HARNESS_FIDELITY_AUDIT.md`, 22 findings) of where the Python
harness and the Kotlin app disagree found that three checks could not report
failure. Two mattered, and both had been green the whole time.

**The gate was decorative.** `lock_trace` was tested for the substring
`oscillations=0`, which the script prints unconditionally, and its own message
was the literal "28/28 ayat, 0 reversals". Proved by fault injection: with the
forward-advance branch disabled in `PracticeViewModel`, and again with the
harness's `advance_coverage` at 0.99 where nothing can advance, it still passed.
`word_verdicts` parsed only the *checked* count from a two-number line and
printed a literal "0 failed" of its own — so hardcoding the failure count to
zero left the suite green.

Both now assert on measured quantities: the final lock per clip against the
ayah it must reach, and both numbers of the cases line. Verified failing by
disabling the advance branch ("s001: ended at 1:1, expected 1:7").

**The check could not detect a wrong word.** Its substitution test replaced a
word in the emission with a neighbouring word from the same ayah — a near
neighbour, which the DP absorbs. It also counted a substitution "flagged"
whenever the verdict was WRONG **or SKIPPED**, with the failure branch
unreachable. So detection was structurally 0 and the gate reported it as a pass.

The mutation now substitutes a **distant** sound at each consonant, and the
detection ratio is reported and gated. That exposed a real mapper defect.

**A substituted word was recorded as SKIPPED.** Expected `ررَ ح مَ اا نِ` against
emitted `قرَ ك كَ با مِ` — every unit replaced with a distant sound — gives
`ok = 0, wrong = 5 of 5`. The rule tested `ok * 2 < total` before `bad > 0`, so
it returned SKIPPED: "not said". The reciter *did* say something, and it was not
that word. Anyone substituting through a word was recorded as having skipped it,
and the error was invisible.

Contradiction now takes precedence over bare coverage in both the Kotlin mapper
and the harness. Detection went from 0 to complete:

    SUBSTITUTION DETECTION: 81 flagged of 81 cases
    SKIP DETECTION:         81 clean of 81 cases
    314 word-verdict cases across 6 clips, 0 failed

An emission count per word was tried as a second signal and **removed** — fault
injection showed it changed no verdict, because the DP fills every expectation
slot whenever audio is available. Leaving it in would have been decoration of the
same kind.

This did not fix the missing colouring, which is still the emission log freezing
(`noWindowWords=11408`, `emptyWindows=922` in your session). But it means the next
attempt at that fix can be *verified*, which the previous three could not.

**2f. The emission log froze. FIXED, and proved from the user's own recording.**
The screen showed no colouring, no grey, nothing. Found and confirmed with the
device's own poll sequence rather than a model of it:

```
613 polls, 28 stream resets
BEFORE   202 symbols logged, 529 of 613 polls skipped (86%)
AFTER  1,660 symbols logged,   0 skipped
```

`emissionHighWater` was one global mark, but `getResult()` returns tokens **since
the last `reset()`** — so index 5 means "the 6th token of THIS stream", and a mark
that survives a reset compares indices from two streams, always against the
longer. The freeze began at the first reset following a poll that reached 26
symbols; from then on the log never grew, every ayah got a shorter window than
the last, and arrivals eventually ran past the end of the log entirely. That is
`noWindowWords=11408`, `emptyWindows=922`.

The high-water is now cleared on a stream reset, detected by the list being
shorter than the mark or the cursor going backwards. `emission_log_replay.py`
gates this over a committed fixture of the real recording — the check this whole
failure class had no coverage for, because every other check reads token dumps
and dumps contain no stream resets. That gap is why two fixes passed offline and
left the screen empty. Gate is now **17 checks**.

**3. 30.9% of audio time stalled** across the corpus. Mostly fixed (un-drained
backlog, dead-band freeze); what remains is the ~38% of ayat that take twice as
long to confirm. Not yet explained.

**4. Verse-accurate colouring after a verdict.** Known, untouched, parked.

## Discussed and deliberately not done

- **Character/haraka-level preview** — current expected word, and per-character or
  per-haraka correctness. This is the feature that makes the rest matter, and it
  is new surface, not a tweak. Blocked on (2): without a table-to-Mushaf word
  mapping there is no trustworthy word to attribute a character verdict to.
- **Session summary UI.** The records are written and `session_report.py` reads
  them; a browsable history screen is the other agent's.
- **Hesitation clips.** `scripts/collect_clips.sh` is the other agent's. Six real
  clips would let the WRONG floor be set from your voice instead of inferred.
- **32-bit ABI, liquid-glass redesign, icon, `.nomedia`, model downloader.** Parked
  at your request.

## How anything gets verified now

```
engine/.venv-replay/bin/python engine/replay/run_checks.py        # 42 checks, ~160 s
```

Thirty-three run anywhere in CI, in ~50 s. The seven that need the model
report SKIP loudly.

Every check in this repository asserts that a judgement is **correct**. For six
months none asserted that a judgement was **reached** — which is how 66% of the
Quran could vanish without a single test turning red. New checks should ask both.

## What moved last: advisories, waqf junctions, honest toggles

| what | where | evidence |
|---|---|---|
| Decorative toggles made real | `PracticeViewModel` calls `setMaddEquivalence`, `setHeardCoverageFloor`; `SessionReport` reads `diagnostics`; addAdvisory reads `advisoryAlarm`; cue reads `advisoryDisplay` | `pref_consumption.py`, 14 keys |
| Decorative-settings regression gate | `engine/replay/pref_consumption.py` | fault-injected: removing the waqf pref read turns it red |
| Advisory channel | `Advisory.kt`, `PracticeViewModel.addAdvisory` | `advisory_parity`, structural |
| Waqf junction downgrade | `PhonemeMapper.align` exposes `wrongAtWordStart`; `PracticeViewModel` consults `waqfJunctions()` + `waqfNeverAccuses` | `advisory_parity`, `dp_equivalence` |
| In-flow cue: amber wash, suppressed in hide mode | `MainActivity.resolveWordStyle`, `LineText`, `ExpectedWordsLine` | `advisory_parity` |
| Session record lists advisories by reason | `PracticeViewModel.flushSessionRecord`, `PracticeLog.AdvisoryNote` | — |
| `strictness`/`maddNeverAccuses`/`waqfNeverAccuses` no longer UI-only lies | — | `pref_consumption`, new gate |

Madd tolerance was verified on-device pre-fix via 16/18 ayah-final WRONGs
having aligned audio that a madd class cannot adjudicate anyway; the canonical
madd-ID tolerance shipped in `71a863a`. Its effect on the live verdict stream
is still pending a fresh user session.

## Measured on the user's own sessions, 8 July 2026

Pulled from `filesDir/sessions/`. Seven records, two of them substantive.

| session | length | lock | words evaluated | decided | CORRECT | WRONG | UNKNOWN | noWindow |
|---|---|---|---|---|---|---|---|---|
| Fatiha → 3:1 | 476 s | 28 moves | 366 | 286 | 275 | 11 | 78 | **0** |
| Al-Mulk 67 → 106 | 406 s | 105.6 wpm | 333 | (see below) | 322 | 5 | 6 | **0** |
| 108:1–3 | 28 s | 2 moves | 10 | 5 | 5 | 0 | 5 | 0 |
| 112:1–4 | 17 s | 3 moves | 15 | 14 | 14 | 0 | 1 | 0 |
| 111:1–5 | 30 s | 4 moves | 23 | 22 | 22 | 0 | 1 | 0 |

**The stream-log repair holds on device.** `noWindowWords=0` and
`emptyWindows=0` across every session, where the same counters read 11,408 and
922 before `686380e`. That was the defect that made a clean recitation look
silent.

**The madd tolerance did what it was built for.** 16 of the 18 WRONG verdicts
in the last pre-fix session sat on ayah-final words, where a madd length cannot
be adjudicated. In the new sessions only 3 of 11 sit on ayah-final words
(`1:6:3 ٱلْمُسْتَقِيمَ`, `2:18:6 يَرْجِعُونَ`, `2:24:13 لِلْكَـٰفِرِينَ`); the rest
are mid-ayah. Verified per word against the mushaf, not by eye.

### Two defects the sessions exposed

**1. Browsing destroyed the statistics of the recitation you had just done.**
The Al-Mulk record reports `moves=0, reversals=0, judgedWords=0, fedSess=0`
alongside `evaluatedWords=333` and 322 CORRECT — a body that contradicts itself,
for a session whose diagTail plainly shows `lock 14 → 15`, `lock 15 → 16`.

Cause: `endSession()` called `resetSessionCounters()`, and `endSession` also
runs for every page jump (`reason=preparing-cancelled`, `ran=no`, `durMs=0`).
The diagTail shows 19 such generations between the recitation and the final
flush (g15–g21: 78, 106, 3, 3, 3, 106, 106). Each one zeroed the counters of
the record still open — while `sessionArchive` and `sessionEvaluations`, absent
from that reset, survived. So the verdicts were intact and the headline numbers
were zero. Worst possible order of failure: the record still looks real.

Fixed by removing the reset from `endSession`; `startRecite` already clears
everything. Counters now live from one `startRecite` to the next.
Gate: `session_record_integrity.py`, fault-injected three ways.

**2. A frame-shaped advisory was accumulating like an event.** `LOW_EVIDENCE`
reported **1,455 occurrences across 85 words** in the 476 s session. It fires
once per frame a slightly ambiguous word is judged, so the tally measured how
long the microphone was open, not how many words were affected. Split into
`PER_EVENT` and `ONCE_PER_WORD`; the word count is now the honest figure.

### The residual WRONG words are identifiable, not mysterious

All 16 across the two substantive sessions, matched to the mushaf:

| class | n | example |
|---|---|---|
| ends in a letter not required to be sounded (۟ ۢ ۭ) | 5 | `تُفْسِدُوا۟`, `أَلِيمٌۢ`, `أَندَادًاۭا` |
| ayah-final (madd or end form) | 3 | `ٱلْمُسْتَقِيمَ` |
| `-هُمْ` / `-كُمْ` / `-تُمْ` endings | 4 | `أَصَـٰبِعَهُمْ`, `يَنصُرُكُمْ` |
| other mid-ayah | 4 | `وَقُودُهَا`, `وَإِنَّمَآ` |

The first class is the one the new `UNMODELLED_FINAL` guard removes: a word
whose text carries a high mark licensing an unsounded final letter cannot be
evidence of error, and 3,559 mushaf words end in `۟` alone. It only fires when
the substitution is on the word's **last** unit, so a garbled middle still
becomes a verdict.

**Honest caveat:** on the reference reciter's own surah-67 recording the one
WRONG word (`67:10:1 وَقَالُوا۟`) has its substitution *not* on the final unit,
so the guard does not catch it. The whole-corpus sweep has now run: it removes
**2%** of them, not most. See "The whole-corpus false-accusation sweep" below.



Deferred legal-realisation alternates (wasl/waqf acoustic forms). Full-madd
free-choice recognition (the engine never hears 2-vs-4 digits). The
standing-word pointer. Page-turn device validation. UI polish (type sizes, RTL
on Live, session list). See `docs/TODO.md`.

## Maintenance and upgrading

`docs/CORE_LOGIC.md` describes what the app does at each step, in plain English
built toward ASD-STE100 (short sentences, one idea per sentence, the active
voice, approved words). Any change to the alignment, the lock policy, the
verdict rule or the record format must update that file in the same commit.

Five new gate checks now hold the work in place, and each one has been shown to
fail by fault injection:

| Check | Stops |
|---|---|
| `dead_code.py` | A declaration or a FILE in the recognition surface that no file references. Removed 43 dead declarations and one unreachable screen. Known limit: it counts identifiers, not symbols, so a duplicate name shares another name's reference count. |
| `unused_imports.py` | An import that names a component that is not used — the residue of a deleted feature. Removed 126. Operator imports (`getValue`/`setValue`) are exempt because `by` delegates with no textual trace. |
| `honest_numbers.py` | "No data" and "zero percent" collapsing to the same value; the ayah strip sorting two surahs together; the live list painting a whitespace index; a `heard` count that includes words the engine could not hear. |
| `session_record_integrity.py` | A counter that a browse wipes; timing constants derived from the declared poll interval instead of the measured one; the handoff boundary returning to a page boundary. |
| `pref_consumption.py` | A switch that nothing reads. |

### Two defects in the checks themselves, found while writing this

1. `dead_code.py` required four spaces of indentation, so it silently skipped
   **every** declaration in `MainActivity.kt`, which declares at column 0. It
   reported dead items in `PracticeViewModel.kt` and passed over a whole file of
   them in `MainActivity.kt`. Fixed to `^[ \t]{0,4}`; the count it covers went
   from 832 to 972.
2. `handoff_boundary.py` grepped for a variable called `atScopeEnd` that I had
   just deleted. The check failed on a **name**, not a behaviour — the exact
   failure its own comment warns about. Rewritten to test the surah-boundary
   guard and re-fault-injected; restoring the page boundary turns it red again.

Both are recorded because "the check was written to catch this" is a claim that
has to be tested, not asserted.

### Deletions, with the reason each went

| What | Why |
|---|---|
| `ui/ProgressScreen.kt` (554 lines) | Unreachable: `Screen.Progress` has called `PracticeScreen` since `592b37f`, and nothing names anything it declares. It also duplicated the live screen and computed mastery with the wrong denominator. A screen nobody can reach still has to be right. |
| `ml/Levenshtein.kt` | Its only consumer was `ratio`, deleted earlier; after that `distance` had no caller either. |
| `IqraType` (9 styles) | 4 of 9 used. The other 5 nobody named. |
| `IqraMotion` (6 specs) | 1 of 6 used. |
| `Tokens.forVerdict` | Its doc claimed it unified verdict colour across `resolveWordStyle` and `LiveWord`. It was referenced by nothing, and both renderers still carried their own five literals. A comment that describes a state the code did not reach is worse than no comment. |
| `Charts.RankedBars`, `Charts.Sparkline`, `LiveMode.LiveStat`, `MainActivity.darkMushafScheme`, `MainActivity.ParchmentScaffold`, 5 shapes and 3 motion specs | Declared, referenced from nowhere. |
| `AssetPaths.privateRoot/engineDir`, `DataFetcher.Cancelled`, `QuranData.getSurah`, `Verse.WordResult`, `AudioRecorder.isRecording` | Dead helpers, including a cancellation exception that was never thrown. |
| `WordStatus.EXTRA` | Kept out of the deletion: it documents a state the aligner deliberately does not report. Removed from `CORE_LOGIC`'s state table instead, where it was being read as an available verdict. |

### Measured from the user's sessions, 9 October 2026


| What | Where | Evidence |
|---|---|---|
| Browsing wiped a recitation's statistics | `endSession` no longer resets counters | Al-Mulk: 322 CORRECT next to `judgedWords=0, moves=0` |
| Per-surah totals inflated on every re-fold | `PracticeLog.foldedSurahs` | 24 re-folds per ten-minute session |
| Null accuracy and 0% accuracy encoded the same | series encodes `-1` for null | a failed session dropped out of the trend |
| The live list painted a whitespace word index | `LiveMode` uses `vm.standWordsFor` | `بَعْدَ مَا` is one mushaf word |
| `AdvisoryDisplay.OFF` changed nothing | the report lists the setting | QUIET and OFF were byte-identical |
| `maddNeverAccuses`'s doc promised what the code did not keep | doc rewritten | turning it off DOES make length accusable |
| `consecutiveRetreats`, `noiseFloor`, cadence leaked between sessions | `resetSessionCounters` | a new session inherited a loud room's floor |
| Timing constants built on a 250 ms poll that runs at 563 ms | `pollSec` measured | wrong-latch and words-per-minute both wrong by 2.25x |
| The gated long jump skipped one ayah | **NOT fixed** | 18:65→18:67 and 18:91→18:93, `nextCov=0.50` |
| `noWindowWords` returned on a long session | **NOT fixed** | 2,501 words / 212 windows over 1,428 s |

### Measured from the user's sessions, 9 October 2026

| session | length | lock | evaluated | decided | CORRECT | WRONG | noWindow |
|---|---|---|---|---|---|---|---|
| Al-Isra 17 → Al-Kahf 18 | 1,428 s | 106 moves | 1,584 | 1,127 | 1,028 | 99 | **2,501** |
| Al-Mulk 67 → 105 | 302 s | 28 moves | 333 | 269 | 258 | 11 | 0 |
| Baqarah 2:141–158 | 268 s | 15 moves | 336 | 278 | 260 | 18 | 0 |
| Baqarah 2:157–177 | 383 s | 16 moves | 433 | 232 | 219 | 13 | 0 |
| Baqarah 2:176–3:1 | 168 s | 4 moves | 149 | 43 | 40 | 3 | 0 |
| Baqarah 2:182–187 | 654 s | 4 moves | 188 | 104 | 96 | 8 | 0 |
| Al-Kafirun 109 | 23 s | 5 moves | 26 | 22 | 22 | 0 | 0 |

## The whole-corpus false-accusation sweep: what it found

`engine/replay/optional_final.py` ran over all 114 reference-reciter dumps
(6,112 ayat judged of 6,236, 26 h of audio). The reference reciter is Al-Dosari,
so every WRONG verdict the harness finds is a false accusation:

| | |
|---|---|
| WRONG verdicts on a reciter who made none | **768** |
| the FIRST word of its ayah | **320 (42%)** |
| carrying a stop mark (`۟ ۢ ۭ ۖ`…) | 132 (17%) |
| wrong on the word's own final unit | 173 |
| removed by the optional-final guard | **14 (2%)** |

**The optional-final guard is not the fix I thought it was.** It removes 2% of
the corpus-wide false accusations, against 5 of 16 measured in the user's own
sessions — a small device sample that happened to be enriched for exactly that
class. On the corpus the guard is marginal. It is kept because it removes blame
and cannot add it, but it must not be presented as the answer.

**The dominant class is the FIRST word of an ayah, and I have not found the
cause.** Three hypotheses were measured and rejected, in
`engine/replay/window_lead.py`:

| Hypothesis | Measurement | Result |
|---|---|---|
| The window includes the previous ayah's tail and the first word loses to it. Trim the lead. | Surahs 18 + 3, trims 0–8. At trim 1, **every** first word collapses to SKIPPED (5 CORRECT remain). | **Rejected.** The overlap is load-bearing; removing it deletes the evidence. |
| Skip exactly the symbols the PREVIOUS ayah consumed, derived from its own alignment. | Same run. Median offset consumed **54 symbols** — the previous ayah's units align greedily across this window and eat all of it. | **Rejected.** Worst of the three: 0 CORRECT, 304 SKIPPED. |
| The first word's phonemes are a contiguous run inside the previous ayah's, so the window is genuinely ambiguous. | 329 first-word WRONG ayat. Overlap in 5% of them; the control group of clean ayat overlaps in **29%**. | **Rejected, and inverted.** |

So the number is real — 42% of the reference reciter's false accusations are on a
first word — and the window boundary is not why. The next candidates, in order,
are the emission side rather than the table: the Zipformer's rolling state
carries one ayah's tail into the next and drops or distorts the ayah's opening
phoneme; or `ayahArrival` is written one poll late, so the window's left edge is
quantised to a poll bucket and a fast reciter's first word falls outside it
entirely. Both are measured from the frames, not the table, and both need a
harness that reproduces the app's own window rather than the tight-fit window
the sweep used.

**That last point is a caveat on everything above.** `optional_final.py` and
`window_lead.py` score against a window that `local_window()` fits tightly to the
ayah. The app scores against `ayahObs`, whose window is three ayat wide and starts
at the previous ayah's arrival. `docs/HARNESS_FIDELITY_AUDIT.md` records 22 places
these two have already disagreed, so the 768 may be a different population from
the 99 WRONG verdicts the Al-Kahf session produced. Treat the count as evidence
that a class exists, not as a count of what the user saw.

## The device says something different, and it outranks the sweep

Same six device sessions, every WRONG verdict matched against the mushaf, the
app's own window (152 verdicts):

| Class | Device | Corpus |
|---|---|---|
| the FIRST word of its ayah | **15 (10%)** | **320 (42%)** |
| carries a stop mark (`۟ ۢ ۭ ۖ`) | 34 (22%) | 132 (17%) |
| ayah-final word | 11 (7%) | 173 (23%) |
| plain mid-ayah, no mark | **108 (71%)** | — |

**Two things follow, and both change what work happens next.**

1. **The harness's 42% first-word figure is an artefact.** The device blames the
   first word of an ayah 10% of the time. `docs/HARNESS_FIDELITY_AUDIT.md` already
   records 22 divergences; this is entry 23, and the largest. Do not chase the
   first-word class on the strength of a harness number.
2. **The dominant class is the plain mid-ayah word with no signature** - 71% of
   the device's accusations. It is not a mark, not the ayah's opening, not the
   ayah's final word, and not a pronoun ending. Nothing textual separates it
   from a correct word, and the corpus cannot be used to study it, because the
   corpus produces a different population.

Neither figure could say WHERE in a word the mismatch sits, and that is the one
question that separates a boundary artefact from a wrong phoneme. So `wu` was
added: each WRONG word in the session record now carries the fraction of its own
units at which the contradiction begins, 0..1000.

| Tool | What it does |
|---|---|
| `engine/replay/device_blame.py` | Reads `wu` from a session record and buckets it. |
| `engine/replay/device_blame_parity.py` | Holds the writer, the reader and the buckets honest (11 injections red; four added 20 October). |

Run it after the next device session:

```
adb -s 35d5637e shell run-as com.iqra.quran cat files/sessions/<file>.json > /tmp/x.json
python3 engine/replay/device_blame.py /tmp/x.json
```

**Until then this is the one number that matters:** the app cannot yet explain
71% of its own accusations, and it cannot say which of them are false. Every
session before this build records nothing, because the field did not exist.

## What the blame position settled, and what came out of it

The user's 10 October session carried the new instrumentation for the first time.
Its ten WRONG words were read with `device_blame.py`, and the answer was not the
one the corpus had led me to expect:

| | |
|---|---|
| blamed on the word's LAST unit | **9 of 10** |
| blamed on the first unit | 1 |
| carrying a silent-letter mark | 0 |

The nine are the plural masculine and pronoun endings — `ٱلضَّآلِّينَ`,
`يُنفِقُونَ`, `ٱلْمُفْلِحُونَ`, `بِمُؤْمِنِينَ`, `يَعْمَهُونَ`, `وَتَرَكَهُمْ`,
`يَرْجِعُونَ` — and **none** carries a mark, so the optional-final guard could
not see them.

The cause is in the table. `يُنفِقُونَ` is stored as `يُ ںںں فِ قُ ۥۥۥۥ ن`, so its
last unit is a bare `ن`. The model emits `نَ`, because a reciter says the
fatḥa, and those are **different tokens** in tokens.txt. **26,733 of the table's
77,481 words — 34.5% — end on a bare consonant with no i'rab vowel**, and the
reference reciter emits both forms in quantity (`نَ` 680 times, bare `ن` 450 in
Al-Baqarah), so neither can be discarded.

The fix interns every variant of one word-final consonant to one id, exactly as
the madd rule does, applied only at a word's last unit. It can remove blame and
never add it. The letter set is measured, not chosen: `ن ه م ر د ب ة ق ل ك س`
and the other carriers of the defect. Waw and ya are excluded — as semi-vowels
their vowels are their own sound, and relaxing them would hide a real error.
Gate: `final_vowel_parity.py`, five injections red.

**The 71% had a cause. It was not tajweed, and it was not the lock.**

## Page turn: what the record showed

The same session, from its own diag tail:

```
t=15981  lock 6 → 7                        (last ayah of Al-Fatiha)
t=15981  page turn onto s=true: intent handoff armed
t=15991  page turn onto s=true: intent handoff armed
t=16002  handoff → s=2:1 coverage=0.63 via=page-turn-intent
```

The reader turned the page and the lock took **21 seconds** to admit it, so for
21 s the screen showed Al-Baqarah while the highlighted ayah sat on a surah that
was no longer visible. Nothing was misjudged; the app simply did not follow the
reader.

The lock now follows the PAGE when the reciter goes quiet for 6 s with the
intent armed. Nothing is credited — the new ayah starts unjudged — so it cannot
accuse anyone. Gate: `advisory_parity` asserts the follow archives no verdict,
runs only in silence, and waits a real pause.

## Tap and long-press, after reading the reference

The reference reader's `AyahSelection` is a sealed state — `None`, `Ayah`,
`AyahRange` — and that is the "smart" part: the mode is explicit state, not a
guess from gesture length. This app now does the same: long-press selects,
long-press again extends a range, a tap collapses it, the chrome ends it, and
double-tap moves the lock.

The first implementation had the range anchored on `_selectedRange`, which the
previous press had just set to null — so **the branch that opens a range could
never be reached**, and long-press was a single-ayah selector wearing a range
selector's clothes. `selection_parity.py` now holds the state machine, and one
of its injections is exactly that bug.

## Hide mode, and the progress it never showed

Hide mode masked the words but showed nothing about how far the recitation had
come, so a memoriser could not see the progress they would have seen with the
words revealed — the "same relation of the unhidden one" that was asked for. A
compact strip now sits under the reader bar in hide mode: one cell per ayah of
the surah in scope, filled by the share of its words heard, with the locked ayah
marked. It is a bar and not a percentage, because a percentage there would read
as a score of the reciter, and it is not one.

## The magnifier

It opened a "go to page" box, which is a different job: a reader looking for a
word wants the word. The search engine was already written, normalised and
folding the alef variants — it simply was not reachable. The magnifier now lists
live matches and jumps to the ayah; "Go to page" moved into the same sheet so
the feature survives.

## Recited under noise, 15 October 2026 — and what it settled

Four sessions, recited through the app in a room with background noise, on the
build carrying every fix below.

| session | length | lock | moves | evaluated | decided | WRONG | noWindow | pollSec |
|---|---|---|---|---|---|---|---|---|
| 1 → 2:20 | 300 s | 2:20 | 25 | 269 | 193 | 10 | **0** | 0.556 |
| 1 → 1:7 | 55 s | 1:7 | 6 | 29 | 29 | 4 | **0** | 0.299 |
| 109 complete | 102 s | 6 | 4 | 26 | 20 | **0** | **0** | 0.310 |
| 112 complete | 52 s | 4 | 3 | 15 | 14 | **0** | **0** | 0.288 |

**What held.** Three surahs reached their final ayah, and two of the three
produced **zero** WRONG verdicts on noisy phone audio. `noWindowWords` is 0 in
every session including the 300 s one — the window repair holds in the
condition the app is actually used in.

**What did not, and it is the important one.** 14 WRONG verdicts, and 10 of
them (71%) are still blamed on the word's **last unit** — the same class the
final-vowel rule was written for. Every last unit is a bare `م`, `ن`, `هُ` or
`رَ`: letters inside `FINAL_VOWELLESS`, where `final_vowel_parity.py` proves the
rule fires, and the APK on the phone was built four hours after that fix shipped.

So the emission is **not** the bare/vowelled pair the rule covers. `wu` says
where in the word the blame lands and `wt` says when it was decided; neither says
*what was heard*, and nothing on the record could say either. Until it can, any
further change to the rule is a guess — and this project has already paid for
enough of those.

**The noise itself shows up in the cadence.** `pollSec` rose from 0.299 to
**0.556** under noise, so the rate at which audio reaches the model is a third
slower in the one condition the app exists for. Whether that is the VAD being
honest or the RMS/VAD path costing polls is not yet separated.

**The one change made:** the record now carries the emitted phoneme stream, the
absolute base its indices are against, and the per-ayah arrival that defines the
judged window. `device_blame.py` reconstructs the window and prints, per WRONG
word, the expected units beside what was actually emitted. That is the missing
half of the diagnosis — it is written, it is gated, and it has not yet been
exercised by a real session.

## The LiveTest bug that ended a test before it began

Reported by the user from real use: *"a bug that happened almost every time I
wanted to LiveTest screen, I feel that it comes after a successful session, which
makes the buggy one end fast on it, something to do with finalizing and loading."*

The mechanism, read off the code: `LiveMode.kt` ends a test when the scope's last
ayah reads `decided >= words`. The value it reads is `vm.scopeProgress` —
**ViewModel state, which outlives the screen.** Open Live straight after a
finished session and the screen composes against the *previous* session's
progress, where the final ayah already satisfies that test. The new test is
declared complete and the app navigates to the previous session's report.

Two faults, both fixed and both gated:

| fault | fix |
|---|---|
| the auto-finish's guard was asymmetric — its sibling path in the same function is gated on `everRecorded`, this one guarded only the `stopRecite` and left `finished = true` unconditional | the guard is now on the assignment's own path, and the effect keys on it |
| `scopeProgress` was only *rebuilt* at the next start, so a complete scope survived the teardown into the next screen | `clearScopeProgress()` runs from `resetSessionUi`, which every end path reaches |

Gate: `live_scope_inherit_parity.py`, four injections red. Two of those injections
were defects in the CHECK that had to be fixed first — it counted `everRecorded`
appearing anywhere in the block, including the key list, so deleting the guard
statement entirely left it green while the bug was fully restored. A mention is
not a guard.

**Verified against your four noise sessions** (19:39–19:49): three surahs
completed, two with zero WRONG verdicts, `noWindowWords=0` throughout. The
sessions themselves were healthy; the defect was entirely in the hand-off
between one session's end and the next screen's start.

## Where everything is

Answered directly: **no, the phases are not all done.** Phase 2a's first piece
shipped — the record now carries the emitted phonemes, the absolute base, and
the per-ayah arrival, and `device_blame.py` reconstructs the judged window. The
*desktop replay screen* and the *on-phone screen* are not built, the engine
comparison has not run, and the crowd handling is untouched. `docs/TODO.md`
carries them in order, and the noise sessions put one question at the top that
all of it depends on.

## The four noise sessions of 16 October — and a trap in my own tool

Four sessions, all carrying the new emission stream. The honest result is that
**the record cannot yet answer the question it was written to answer**, and the
reason is a defect in the record plus a defect in the tool that read it.

| session | length | decided | WRONG | noWindow | pollSec |
|---|---|---|---|---|---|
| 1 → 2:1 | 109 s | 19 | 2 | 0 | 0.323 |
| 2:1 → 2:12 | 240 s | 83 | 8 | 0 | 0.291 |
| 105 → 2:17 | 95 s | 21 | 4 | 0 | 0.289 |
| 2:1 → 2:25 | 233 s | 148 | 12 | 0 | 0.301 |

`noWindowWords` is 0 in every one, on a phone in a noisy room, over 677 seconds
of recitation. That part of the app is sound.

**The trap.** `device_blame.py` reported windows like `[0:1213]` — the entire
session — and used them to "explain" 10 of 26 false accusations. Those windows
were fabricated. The record's `arrivals` array is pruned to the lock's vicinity
while the session runs, so most ayat have no neighbour entry; the reader filled
each gap with a default, `ayah-1` → 0 and `ayah+1` → the end of the log. The
result looked exactly like data. It was 1,200 symbols of the wrong ayah.

The emission replay already taught this lesson in `686380e`: its fallback
defaulted to the total length, and it validated a rule that was never applied.

Two fixes, both gated:
1. the **record** now filters arrivals to the retained emission log, so an
   arrival pointing at symbols that no longer exist is not written;
2. the **tool** now returns "NOT RECONSTRUCTABLE" instead of inventing a span.

Gate: `device_blame_parity`, six injections red — including one that reinstates
the fabricated window.

**So the last-unit class is still unnamed.** 20 of 26 (77%) remain. What changed
is that the tool can no longer lie about it. To close it, the arrivals must
survive for the whole retained log rather than `lockedAyah ± 3`; that is a
one-line change to `pruneAyahWindows` and it is the top item in `docs/TODO.md`.

**And one unrelated bug visible in these records:** session three starts in
surah 105 and ends in **surah 2 at ayah 17**. Al-Fiil has five ayat. Whatever
carried the lock from 105 to 2 covered the wrap from 114 → 1 and most of
Al-Baqarah in four moves, which is not recitation.

## Why the record could not rebuild its own windows — fixed

The user's three sessions of 16 Oct still carried only 4 arrivals each. The
cause was a mismatch, not the pruner being aggressive on its own:
`emissionLog` retained 4,000 symbols while `ayahArrival` retained
`lockedAyah ± 3` — three ayat against over a hundred. Every ayah the user
recited early in a session therefore had no arrival when the record was written,
and the replay that read a WRONG word back filled each gap with a default and got
a window spanning the whole session.

**Fixed by making the two retentions agree**, not by making the fallback cleverer:
`RETENTION_AYAH_SPAN = 110`, which covers the 4,000-symbol log with margin.
`arrival_retention_parity.py` pins `span * 40 >= EMISSION_LOG_CAP`, requires the
pruner to derive *both* edges from the constant, and requires the reader to refuse
a window it cannot rebuild. Six injections red.

One of those injections exposed a bug in the check itself: it grepped for the
constant appearing anywhere in the file, so a pruner that had reverted to ±3
while the constant still existed passed. It now requires the constant twice
inside `pruneAyahWindows`.

**Verified on the phone:** build installed 02:58, gate 34/34, JVM tests pass.
**Not yet verified:** that a fresh session produces rebuildable windows, because
these three records predate it. That is the top item in `docs/TODO.md`.

## What the three sessions did confirm

665 seconds, 24 WRONG verdicts, `noWindowWords = 0` in every one, on a noisy
phone. Two sessions ended with the lock in surah 2 and one in surah 1 — no more
of the 105 → 2 wrap seen earlier, though that is three sessions and not a trend.

## A regression I caused, measured, and fixed properly

The user's report was blunt and correct: *"the core function is now weaker then
before!"*

The measurement, from their own sessions, over two builds:

| build | decided words | WRONG | UNKNOWN | correct-of-decided |
|---|---|---|---|---|
| before the window trim | 219 / 71 / 42 | 9 / 2 / 1 | 39 / 4 / 0 | 95.9% / 97.2% / 97.6% |
| with the window trim | 19 / 8 | 3 / 0 | 24 / 21 | 84.2% / 100% |

**A third of every decided verdict, gone.** The trim that was supposed to fix
ayat-boundary blame was starved windows instead.

The cause was arithmetic, not tajweed:

```
ayahSpanEnd[N] = ayahWindowStartOf(N) + lastHit + 1
ayahWindowStartOf(N) returned the ALREADY-TRIMMED start
```

So each stored end was measured from a window that had already lost the previous
ayah's tail, the next ayah was trimmed to it, and because a stored end only ever
moved forward the shortfall never recovered. Over 28 ayat the windows shrank
accumulatively.

The record proved it independently of the word counts: consecutive arrivals in a
healthy session land 36-82 symbols apart, and in the starved ones 15-36.

**Fixed with two bounds, both measured rather than chosen:**

1. `MIN_WINDOW_SYMBOLS = 32` - the trim may never leave a window shorter than an
   ayah's own audio. An ayah spans ~30-40 symbols, so 32 still leaves the DP a
   beginning to find.
2. `ayahWindowStartOf` returns the RAW window start, so a stored end denotes a
   real position in the audio and cannot ratchet.

Gate: `window_anchor_parity`, six injections red — floor removed, floor not
applied to the right edge, edge moving backward, origin re-trimming, `ayahObs`
bypassing the helper, constant undeclared.

**Not yet verified on device:** whether the bounded trim actually reduces the
boundary blame without cost. The floor at 32 of a ~36-82 symbol spacing means the
trim can now only take a few symbols, so the boundary fix is correspondingly
modest - which is the honest expectation, and a larger fix needs the measured
waqf mappings this project does not yet have.

**The lesson worth keeping:** the first version of this check asserted the trim
was correct, and it stayed green through the whole regression. A check that
passes while the thing it guards loses a third of its output is not a check. The
replacement asserts the two bounds that make the trim safe, and it fails if
either goes.

## The page-turn "corruption" was one line of the boundary test

The user described it as *"you'd see jumping unwanted... glitching in page
swiping... missbehaving lock on supposedly ayah."*

Cause, in `onUserPageTurn`:

```kotlin
val opensNewSurah = surahsOnPage.any { it > activeSurah }
```

A page counts as a surah change when it contains **any** later surah. But **51 of
the 604 pages hold two surahs**, and in reading order:

| page | holds |
|---|---|
| 106 | `4:176` **and** `5:1` |
| 221 | `10:107` and `11:1` |
| 235 | `11:118` and `12:1` |
| 293 | `17:105` and `18:1` |

So a reciter finishing surah 4 swipes forward onto page 106 — a page that
*continues* surah 4 — and the app arms the handoff and moves the lock to `5:1`,
skipping the rest of surah 4. **58 such false arms exist across the mushaf.**

Measured over a full forward and backward walk of Al-Baqarah: **zero** false
arms, because no mid-surah page ever holds a later surah. That is why the defect
looked like corruption rather than a rule — ordinary navigation was clean, and
the failure appeared only at surah boundaries, where it skipped ayat.

The fix: a page opens a new surah only when it holds **no** word of the surah
being recited.

```kotlin
val opensNewSurah = surahsOnPage.isNotEmpty() && currentSurah !in surahsOnPage
```

Gate: `page_turn_boundary.py`. It evaluates **both** rules over the real layout
and fails if the loose rule ever measures safe (which would mean it had nothing
left to guard) or if the narrow rule is inverted or treats an empty page as a
handoff. Three injections red.

**Still open, unchanged:** the three scenarios the user named — mid-surah
navigation, surah-end handoff, and swipe-onto-a-new-surah intent — have never
been walked on device end to end. The intent path itself now has the retention
fix and the LiveMode inheritance fix, and these two were real defects, but the
scenario test above is what proves them together.

## The standing word, confirmed null from the record and fixed

The user reported *"standingWord always null"*: the highlight disappears exactly
when an ayah is finished.

Confirmed from their own sessions before changing anything. Session
`s-1792114078210-102` ended with `103:3` fully decided - **9 words, 9 of them
CORRECT or WRONG**. The pointer's derivation walks past a verdict to the
following word, so an ayah with nothing left to walk to returns null:

| session | final ayah | words decided | pointer |
|---|---|---|---|
| 2:19 | 2:19 | 18 / 19 | held |
| 100:11 | 100:11 | 4 / 5 | held |
| **103:3** | 103:3 | **9 / 9** | **was null** |
| 2:2 | 2:2 | 3 / 7 | held |
| 1:7 | 1:7 | 4 / 9 | held |

The fix adds an explicit null-guard after the verdict walk: fall back to the
locked ayah's own **last** word - a real word of what is being recited, present
whenever `lockedAyah` is, and semantically the end of the ayah just completed.
Never the first word, which would jump the pointer backwards onto material
already judged.

Gate: `standing_word.py`, five injections red - fallback removed, first-word
instead of last, wrong-ayah scope, fallback hoisted above the walk (so the
pointer would always sit at the ayah end), and the verdict walk itself removed.
The ordering assertion exists because that last mutation would otherwise be
invisible: the fallback would still exist and still work, just in the wrong place.

## The last-unit class is a WINDOW problem, and it is proved

Your four sessions of 16 October, on the build with the retention fixed. The
retention fix held: 19 arrivals against 28 moves, 11 against 17, 3 against 3.

| session | decided | WRONG | correct | noWindow |
|---|---|---|---|---|
| 1 → 2:19 | 219 | 9 | 96% | **0** |
| 99 → 100 | 71 | 2 | 97% | **0** |
| 102 → 103 | 42 | 1 | 98% | **0** |
| 98 | 0 | 0 | — | 0 |

**And 11 of the 12 false accusations sit on an ayah BOUNDARY** — six on an
ayah's first word, five on its last. The two windows the record could rebuild
showed the cause outright:

- `100:8:1` expects `وَلِلَّهِ`; its window opens on a different ayah's text.
- `2:2:2` expects `بِالْكَافِرِينَ`; its window holds Al-Fatiha's.

The window starts at `arrival(N-1)` because the lock arrives mid-ayah and N's own
opening is still in the previous slice. That part is necessary — the 5.3% versus
93.4% measurement is real. The artefact is that the previous ayah's TAIL then sits
at the leading edge and is blamed for the next ayah's first word.

**Fixed by trimming that edge, not by moving it.** `ayahSpanEnd` records where
each ayah's speech actually ended, from the alignment's own `emitWord`, and
`ayahObs` starts the next ayah just past it. The trim is gated three ways: only a
recorded end, only forward, only strictly inside the window — so it can remove
blamed prefix and cannot invent blame.

Gate: `window_anchor_parity`, five injections red. Two of them exposed bugs in
the check itself — a non-greedy regex truncated `ayahObs`'s body and the check
passed on a fix it had never seen, and testing only one of the two functions
that read the map left a default position undetected. Both fixed.

**Not yet verified on device:** whether the trim actually reduces the boundary
blame. Three things are uncertain — the first frames after a reset may have no
recorded end and fall back to the old behaviour, which is safe but unchanged; and
a surah handoff crosses into a fresh `ayahSpanEnd`. One more session will say.

## Two long sessions, 16 October — repeats, backtracks, and what they settled

The user's two longest sessions on record, recited with background noise and
with repeats and backtracking deliberately included ("not ideal actual human
testing" — kept as the regression corpus for exactly that reason):

| session | length | moves | rev | evaluated | decided | correct | UNKNOWN | noWindow |
|---|---|---|---|---|---|---|---|---|
| surah 18, 110 moves | 3,419 s | 110 | 2 | 1,579 | 1,049 | **92.6%** | 490 (31%) | 3,889 |
| surah 35, 41 moves | 692 s | 41 | 0 | 775 | 499 | **94.8%** | 238 (31%) | 0 |

**On "weaker than before":** correct-of-decided is 1–3 points below the clean
5-minute baselines (95.9–97.6%), on sessions that are 10× longer, noisy, and
full of repeats and 20–50 s pauses per ayah. The 31% UNKNOWN is not a verdict
failure: all 490 lack a verdict timestamp, and the gate was closed 2,761 polls
(~25% silence — the user thinking/recalling, which is what memorization looks
like). Words the engine actually heard were judged at ~93%.

**The trim verdict is in.** First-word-of-ayah WRONG share: 22% pre-trim → 5%
and 0% with the floored trim. The boundary class it was built for collapsed;
the residual is mid-word (71–91%) with the charged emission named per word.

**Retreat, first real data.** 18:57 → 18:56 → 18:57 → 18:58: a single backtrack
and resume, tracked correctly (15 CORRECT / 3 UNKNOWN behind it), no
oscillation loop. The skip 18:21 → 18:23 fired at `jumpTo=23`, 0.93 coverage
with current and next both low — the user skipped 18:22 verbally and the lock
followed the audio; its 33 words correctly stayed UNKNOWN. The pinned escape
fired once after 21 s motionless. `MIN_RETREAT_GAP_MS=1500` and
`MAX_CONSECUTIVE_RETREATS=2` were never stressed (one retreat at a time), so
the constants stand unchanged and this observation is recorded instead of
tuned against.

**Retention widened to match.** `EMISSION_LOG_CAP` 4,000 → 12,000,
`RETENTION_AYAH_SPAN` 110 → 300: the 57-minute session's `noWindowWords=3889`
comes from the log rolling past audio in very long sessions, and the new cap
holds a full Al-Baqarah (286 ayat, ~8,600 symbols) with margin, at ~1 MB.

## The first-word guard: a trim that unseats the opening must not stand

The bounded trim fixed the ratchet but kept one failure: when the recorded span
end overshoots into the next ayah's opening, the trim removes audio the first
word needs, and that word is blamed for audio taken away from it. Measured on
the user's 16 October sessions as words blamed on the first unit while their
windows held another ayah's text.

The fix re-judges such a word against the untrimmed window — the validated wide
window the 93.4% measurement covers — and only when two things are both true:
word 0 has zero matched units, and the untrimmed window actually holds more
audio (so it never burns a DP per poll for ayat whose first word genuinely has
no audio yet). It can only restore audio, never remove it. The handoff keeps
the trimmed window; the lock policy does not move.

Gate: six new assertions in `window_anchor_parity.py`, six injections red —
including one that caught the check counting a comment mention as a guard, and
one `evidence_window_parity` update (val→var) that was itself fault-injected
before trusting.

## Device-confirmed, 17 October 08:57 — the circling experiment, and the guard it earned

The user recited three things on the spans build (installed 06:35): pieces of
surah 4, then Quraysh from the page start, then — deliberately, "the testful
part" — walked back into the middle of the page and recited surah 107 while
the lock still sat on 106:1.

**The circling case, decoded.** The record's log begins with surah 107's
audio: the reciter said 107:1–3 while the lock sat on 106:1. Because
`106:0` never arrives (ayah 1 has no previous ayah), 106:1's window opens at
the log start — forever — and `106:1:1` was blamed (wu=1000) against audio
that belongs to another surah. Every other word of the session is CORRECT
(15/16). The user then re-recited 106 to satisfy the lock, and 107 painted at
the second pass, with its arrival recorded at frame 249 — which also confirms
arrivals are lock events, not audio anchors.

**What shipped from it.** The un-anchored head demotion: an ayah with no
previous ayah's arrival has no anchor, so any WRONG from such
a window demotes to UNKNOWN with an `UNANCHORED_AUDIO` note (the walk's
own charge landed at wu=1000, so the first version's word-start
requirement was widened the same day), behind the
`unanchoredNeverAccuses` toggle (default on — the engine cannot prove the
audio is the reciter's). Blame removed, never added; gated in
`advisory_parity.py` and `pref_consumption.py`, fault-injected (guard removal
goes red). A straight session's genuinely mispronounced first ayah will now
show UNKNOWN + note instead of red — the honest cost, and the re-recitation
path fixes the record by judgement, not by the toggle.

**Spans confirmed on device.** All three records carry spans (14, 4, 5
entries) with the arrival-style retention filter. They immediately earned
their keep: `4:2:12` was blamed (wu=1000) while all 7 of its units match
inside its span-trimmed window — the charge was made in an earlier poll,
when `أَمْوَالَهُمْ` and `أَمْوَالَكُمْ` were both visible in the 4:2–4:3
stream and the window picked the wrong twin. A new named class
(duplicates-in-window from repeats), design not started.

**A writer artifact, found and fixed.** `unjudgeableKeys` printed `[""]` for
an empty set in all three records — quoted join inside always-open brackets.
The phantom "" ayah that every reader counted. Now a first-flag writer, like
the arrivals object.

**The surah-4 session's shape** (411 evaluated, 315 judged, 22 WRONG): 8
first-unit, 14 last-unit — the same classes the long 22:10 session showed,
now with every charge named through the app's own table (`device_blame.py`
reads `word_aligned_phonemes.json` since D23). `4:9:1` is the first-word
charge in it; its cause is named in the read-back, not guessed.

## Device-confirmed, 17 October 03:00 — the user's own test script

The user ran the planned sessions on the first-word-guard build (installed
20:22 the previous evening): Al-Adiyat complete, the LiveTest opened right
after it, then Al-Fatiha straight into Al-Baqarah 2:2, a deliberate backtrack
to 2:1, then 2:2 through 2:10 normally. Five records, all pulled and read back
through `device_blame.py` — which this same round stopped judging against the
stale shootout table (see the audit, D23).

**The first-word guard, confirmed.** First-word failure share: 12/110, 6/46,
14/82 across the three pre-guard long sessions on 16 October (13.4% pooled).
On the guard build: 0/11 and 0/11 (Adiyat, both runs), 0/17 (Fatiha→Baqarah),
and 2/31 in the 22:10 surah-2 session — where the read-back names both
individually: `2:9:1` charged `خَ` against a heard `قَ` (a real phoneme
confusion, the accusation stands), and `2:21:1` charged the leading `يَ` of
`يَٰٓأَيُّهَا` against `قَدِير`'s trailing `ر` at the ayah boundary — 4 of 5
units matched, so the guard's coverage-0 gate correctly did not fire; this is
the boundary-glide class reduced to one unit of a five-unit word, not a
starved opening.

**The LiveTest scope fix, confirmed.** The LiveTest session on surah 100
re-judged 35 words itself, each with its own `wt` — no inherited paint, no
"ends fast". The `s-0-0` stub (opened, jumped out, zero frames) is the
screen's no-recitation record and carries no accusation.

**The retreat budget, exercised for the first time.** `reversals: 2` on the
user's deliberate 2:2→2:1 backtrack; every re-crossed word re-judged CORRECT
or stayed honestly UNKNOWN. `2:1` stayed unjudgeable in the honest path: 2:2
was recited before it, so 2:1's window was inverted (before-arrival after
here-arrival) — the record says "no verdict" and accuses nobody.

**The handoff `2:2:2`, clean tonight.** All seven words of 2:2 CORRECT at one
poll; the old defect (expecting `الْكِتَٰبُ` over Fatiha's text) did not
reproduce. In the 22:10 session `2:2:2` *was* still blamed once (wu=1000),
but the reconstructed window matches all five of its units — the charge was
made in an earlier poll that this record cannot replay, which is the
retention design, not a new defect.

**Latency unchanged.** Verdict batches in the 2:1–2:10 run land 1.4–2.7s
apart at pollSec 0.333; the guard's fallback never had to fire beyond
2:5:1's honest UNKNOWN, so it cost no visible poll time.

**New named classes, small and honest:**
- Neighbour-gap UNKNOWN: `2:7:9,10`, `2:9:8`, `2:10:9` sat undecided between
  two judged neighbours — fast continuous tilawa consumes inter-word
  boundaries; UNKNOWN is the honest no-verdict state and accuses nobody.
- `2:5:8` (the run's single WRONG): expected `ل مُ ف لِ حُ ۥۥۥۥ ن`, heard
  `ل مُ ف` then divergence — one argumentable case in 113.
- `2:12:4` / `2:13:9` wu=0 in the 22:10 session: lam-meem assimilation and
  hamza elision in connected recitation — the window held the word's own
  audio; the engine's sensitivity, not a window artefact.

## Span ends now survive into the record

The read-back had one hole it could not close honestly: the record held the
raw window (via `arrivals`) but not the trim, so a charge made against a
window the app later shortened — `2:2:2` blamed then all five of its units
matching in the wide window — stayed "unrecoverable" with a shrug. The record
now carries `"spans"`, the same map `applySpanEndTrim` reads, and
`device_blame.py` applies the trim's exact two guards when rebuilding a
window. A `2:2:2`-shaped charge made after this build is replayable with no
shrug. Gated in `device_blame_parity.py` (writer, filter, reader — three
injections red), additively in `CORE_LOGIC.md`.

## Shipped, 18 October — the corpus harness measures the engine the phone runs

`optional_final.py` pointed at the stale phrase-cut table
(`ordered_quran_phonemes.json`): the 699/12 numbers it published for weeks
described an engine the phone does not run. It now loads
`word_aligned_phonemes.json` and refuses to run without it; the gate's
`word_rule_sweep.py` is ported the same way (163 word observations, was
154). `optional_marks_parity` green after both ports — the python mirror
agreed with the shipped table. Full corpus on the shipped table
(`python3 engine/replay/optional_final.py $(seq 1 114)`, 114 Al-Dosari
dumps, 6,135 of 6,236 ayat above the 0.9 gate): the reference reciter is
accused on **566 words**, the optional-final guard removes **28 (5%)**.
Of 69 final-unit charges, 41 have no licensed mark — the register requires
those letters sounded, so the guard stays out correctly; letters scatter
across 18 types (7×ب, 6×ه, no و/ي cluster), a thin, broad recogniser miss on
reference audio. The other 497 sit mid-word and stay verdicts. Full list
`/tmp/opencode/of_shipped_full.log`; the 699 list is superseded. The
preceding numbers masqueraded as measurements of what the phone does: none
of the guard rules were built against them.

Correction, 20 October: the 566 is the harness's number, not the phone's.
`optional_final.py` runs the harness rule, which is position-aware - the
final-vowel relaxation fires only at a word's last unit. The app's
`canonicalId` applies the same relaxation to EVERY unit (its own comment
said "only applied to the final unit"; the code has not been that for a long
time). Over the same 114 dumps and the same tight windows, **the rule the
phone ships accuses 489 words, not 566, and its optional-final guard removes
16, not 28** - 187 word statuses differ. So the corpus has been publishing a
number 77 accusations away from the app, and every corpus figure in this
repository inherits that gap. What the gap is worth: making the app
position-aware turns **81** words from CORRECT to WRONG (and 4 to UNKNOWN;
it can never turn a WRONG back to CORRECT, because the global rule's match
relation is a strict superset of the position-aware one). All 81 are false
accusations on the reference reciter, and all sit at coverage 0.80-0.89
(39 exactly at 0.80, 67 at or below 0.85): marginal charges just above the
threshold, not confident ones. The 32 that are purely a mid-word short vowel
are exactly the class position-awareness exists to catch, and the reference
reciter realises all 32 differently from the table - so the cost is
measured and the benefit is not. A labelled device A/B is the only thing
that can price it; until then the app keeps the conservative rule. The
smallest correct change is a two-id DP (plain ids for every unit, final ids
matched only when the reference unit is final, both query ids carried into
the DP); re-scoring the app's existing traceback instead is worse (601
accusations), and deleting `finalVowelId` from `canonicalId` alone makes the
rule inert. `final_vowel_parity` now pins the app's global collapse, so the
divergence cannot change without the check saying so.

Also shipped the same evening, all gated:
- **Jump catch-up** (`rejudgeJumpedAyat`): a jumped-past ayah is re-judged
  against its own window, arrival stamped at the slice end the engine
  actually knows about, CORRECT-only. The new `jump_rejudge_parity` check
  holds it (fault-injected twice, both red). 38 checks.
- **Diag story fence**: a record's `diagTail` is fenced at the previous
  session's end line — a surah-106 record had 24 of 41 diag rows from a
  surah-4 session.
- **`workPollSec`** (`notePollWork`): EMA of feeding-poll work with the
  250 ms cadence delay removed. pollSec includes the delay by construction,
  so "poll escalation under noise" separates: work vs cadence, on the next
  noise session on the new build.
- **Surah-4 record (22 WRONG)**: pre-guard build, 13 moves, 411 words
  judged — 14 charges at a word's last unit, 8 at its first, 0 mid-word;
  no advisories on wrongly-charged keys; window pools misaligned across
  ayat. The pinned escape fired after 39.5s motionless (96%/44%).

## Shipped, 18 October (late) — build identity, and a record only for sessions that ran

`versionCode` is now the git commit count — CI checks out the full history
and asserts the APK's versionCode equals `git rev-list --count HEAD` before
releasing, so the number is the same one everywhere — and
`versionName` is 0.2.0; Settings > About reads `BuildConfig` instead of a
literal "0.1.0", and the record's `build` tag is `#<versionCode>`. Every
install can now be named by the record it produced and by its own About
screen — before, every local build said `#1` and About said "0.1.0" for ever.

The surah-75/76 record (09:23 on 17 October — the walk missed in the first
batch of pulls) read back through `device_blame.py`: 243 words judged in
surah 76, 186 CORRECT, **15 WRONG — 11 last-unit, 4 first-unit, 0 mid-word**;
ten of the fifteen sit in four shared-window groups (one window deciding two
or three words: 76:11, 76:14, 76:17, 76:19) — the window-composition race
already named for surah 4. All fifteen reconstructed, no refusals,
`noWindowWords` 0: the widened retention holds and the last-unit class is a
named cause now, not a mystery. (The 76:11 pair was already in the docs; the
other groups are new; DECODER_STARVATION 1× on 76:1:1, advisories on no
WRONG key.)

The zero-identity file found beside the real records (`s-0-0-#1.json`,
`startedAt` 0, `surahStart` 0, empty rings, live `surahNow`/`lockNow`): the
end write in `stopRecite` ran unconditionally, and the write's own guards
cannot stop an `ended=true` write — so a page jump with no session running
flushed a corpse the session list counted as a session. The end write is now
conditional on `sessionRan`, and the start header moved after the counters,
ring and generation reset (it used to hold the previous session's tail under
the new session's name). New check `record_flush_guard.py`, all three clauses
fault-injected. The gate runs 39.

## Shipped, 18 October — the CI gate's red streak was one missing file

Runs 170-197 and 200-201 failed at step 8 ("Measurement gate"); 198-199 died
earlier, at the SDK step (fixed by `5829b8e`). Reproduced today in
`/tmp/ci-sim` — a `git archive` of the failing SHA plus CI's own fetch env
(`SKIP_MODEL=1 IQRA_SKIP_PAGES=1`): `device_blame_parity.py` runs
`device_blame.py` on a synthetic record, and the tool's emission re-align
called `word_verdicts.load_units()`, which reads the model's `tokens.txt` —
absent on CI by design. The tool crashed; the check failed. (The model-free
audit missed it because the read lives in a subprocess the check spawns, not
in the check itself.) `device_blame.py` now refuses the re-align when the
token table is absent, and says why; the emitted stream, expected units and
buckets still print, so the check keeps testing what it names. Sim before:
`1 failed, 7 skipped`. Sim after: `0 failed, 7 skipped`. CI run 202
(`abf2413`) is the first green run since 10 October — all 13 steps,
identity-verified, released as `v0.2.0-build236` (the same versionCode 236
installed on the phone).

## Shipped, 18 October (night) — the record times its emissions

`emMs` joins `emissions` in the record: one arrival time per retained symbol,
poll-granular (a poll's whole batch shares its clock reading — inventing
sub-poll spread would be invention), on the same clock as `wt`, trimmed and
cleared in lockstep with the log. That turns the 2.65s floor from a number
that could not be argued with into two separable numbers: `device_blame.py`
now prints the verdict lag (`wt` minus the arrival of the last symbol in the
judged window — engine time) and the feed cadence (median gap between
emission stamps — poll time), and refuses when the times are absent instead
of guessing. `device_blame_parity.py` grew six clauses for the writer
lockstep and the reader; all seven new paths fault-injected. Not yet read
back: it needs one device session on build 237+.

## Shipped, 18 October (night) — the no-mark final-unit class, read to its letters

The census's 41 unguarded final-unit charges, read against the corpus dumps
and the shipped table: 17 distinct ending letters (ب7 ه6 ا4 م3 ل3 ى3 ط2 ن2
ء2 ج2 + seven singles: ك د ض ر ف ظ ق). Three end in meem by bare form; two of those are
plain recogniser substitutions at the final unit (مَ→هِ on 2:136:10, مُ→بُ
on 4:94:24, both at window coverage ≥0.99) that no table rule reaches. The
third, 57:12:9 وَبِأَيْمَـٰنِهِم, is a genuine table defect: its final unit
is `۾۾۾`, the phonemizer's idgham/iqlab material for the join into the next
word's ب, absorbed into the word itself; the model emitted bare `م`, and
`۾۾۾` is matchable only by the exact token. 981 words end on such a run (91
surahs); the model emits `۾۾۾` 1,077 times corpus-wide, so the table and the
model mostly agree and the defect bites only where the model does not merge.
Candidate one-sided equivalence measured nowhere yet; deliberately not
applied (item 8's rule: a corpus rescore, not a weakening).
`optional_final.py`'s tag column also stops printing "mark but not final"
on words with no mark - the booleans were always right, only the tag lied.

## Shipped, 18 October — the ahead ayah's window is its own audio

The ahead-ayah serving shipped the same day had a defect reported on the
phone immediately: "words ahead flash to my current recitation, sometimes
they match the current, more often they don't", and green words blinking off
for a second. Both were structural.

The flash: `ayahObs` anchored the next ayah's window on the locked ayah's
arrival, so while the reciter was still inside that ayah the window's tail
was the CURRENT speech, and the trim's `hi - MIN_WINDOW_SYMBOLS` floor kept
the freshest symbols of it in the window no matter what. The next ayah's
words matched it, and because a verdict is final for the session, the
spurious colours stuck. The fix raises the ahead window's left edge to
`lockedSpeechEnd` - the end of the locked ayah's own matched speech, measured
from the SERVED window (a raw start is short by the trim) - and refuses until
that end is known and real audio exists past it. The untrimmed fallback is
gated to visited ayat, or the flash returns through it whenever the floor
unseats the ahead ayah's opening.

The blink: two `newMap` writes (the no-window path, the word-count-mismatch
path) wrote UNKNOWN directly and bypassed the retention rule, and the painter
prefers the live map over the reader's record - so a single degenerate poll
repainted a retained verdict as colourless. Both paths now keep a retained
terminal.

Gate: `ahead_window_parity` (new; the gate is 41 checks), six injections red
- floor removed, fallback gate removed, raw-start origin, both erasures
restored, stale-key refusal removed. Neighbours re-run green:
`window_anchor_parity`, `evidence_window_parity`, `paint_scope_parity`,
`arrival_retention_parity`, `session_epoch_parity`.

Honest caveat: `lockedSpeechEnd` is not in the record yet. No recorded charge
depends on it - blame only ever lands on the locked ayah - so the read-back
is unaffected; if an ahead window ever needs rebuilding, that gap has to be
named.

## Shipped, 18 October (evening) — the observer seat, and the latency split read

The observer (TODO 16) is on the phone: from a session report, "Watch it
again" replays the record's timed walk - the lock at every moment from the
frame ring, every verdict at its `wt`, lock moves at their frame times
(tagged advance / handoff / escape), and the emissions with their arrival
times (`emMs`) growing on the same clock, at real time or scrubbed. It
replays, it never re-judges. What the record cannot place, it says so:
advisories are counted and named untimed (the writer stores key, kind and
count only), and records written before `emMs` get the refusal instead of a
panel pretending silence. Committed 820a917; its first self-review - content
drawing under the top bar, and the strip needing a key because as-of-now
colours are not the report's final outcomes - fixed in 4dc644e. Verified on
the phone against a #238 record and against two pre-emMs writers.

The latency split, read from the #238 record of the session where the
reciter stopped (`device_blame.py`, which refuses rather than guesses):

- Verdict latency (`wt`) quartiles: 8.7 / 15.9 / 21.5 / 26.6 s. `wt` is
  time from session start, and the decisions are spread THROUGH the
  recitation (4.6 s, 5.0 s, 5.9 s...), which is the per-word serving the
  ahead rule asked for. The old "whole ayah colours in one batch at the
  end" was never the engine batching; it was the paint window, and the
  ahead fix is that fix.
- Verdict lag against the ayah's final window: median **-3.8 s** - the
  typical word is decided seconds BEFORE the last symbol of its own ayah's
  audio has arrived. Negative is the healthy sign; the tool now prints
  that reading instead of leaving the sign to superstition.
- Feed cadence (median gap between emission stamps): **565 ms**. With the
  poll at 250 ms, the per-word floor is the model's phoneme emission rate,
  not the poll. Halving the poll buys at most ~130 ms against a 565 ms
  model cadence, on a phone already hot from the recogniser - a measured
  negative. The cadence experiment the plan allowed is closed by
  measurement, not deferred.

Smaller polish, verified rather than assumed: the session list now carries
its denominator ("29 of 29 words", not "29 words"); the Live screen's Latin
strings are all bidi-isolated already (`ltr()`); a verse search result
already opens the reader anchored on the ayah; the reader's long-press
already opens the action sheet (practice from here / repeat / listen /
copy / bookmark). The stale TODO lines for those are corrected in place.

## Shipped, 18 October (night) — the silent seat says it is silent

The user reported "there isn't sound coming out from the replay". Two honest
gaps produced that reading; both are named now, neither invented over:

- The observer replays the record, and **a record stores no audio** — that
  seat was silent with nothing on screen saying so. Its limits panel now
  says it first: "A record stores no audio, so this seat replays the session
  silently: what the model heard is replayed as the text stream above, not
  as sound."
- The reader's reference-audio button (`togglePlaySurah`,
  `PracticeViewModel.kt`) swallowed every failure whole: a network or
  MediaPlayer error stopped a player that had never started, and the button
  kept showing "play" — indistinguishable from a missed tap. It now shows a
  spinner while the stream prepares (the header had no loading state at
  all), and a failure surfaces as a pill naming the media error (`what`/
  `extra`) or the exception class, dismissable and self-clearing after 8 s.
  The error listener returns `true` now, so the completion callback no
  longer fires over an error.

What this does not yet claim: whether the user's silence was the observer
seat (by design) or a real stream failure on the phone — the pill makes the
second case visible with its reason on the next attempt. Device check is
the next step, on the build that carries this.

## Shipped, 18 October (late) — the wrong word has a voice, and the last literals leave

A UI and design pass, engine untouched. The one new behaviour:

- **Vibrate on a wrong word.** A short buzz the first time a word's status
  becomes WRONG in a session — the channel that reaches a reciter whose eyes
  are on the page, not the screen. The rules that keep it from lying: strictly
  `WRONG` (UNKNOWN, SKIPPED and advisories are not accusations and must not be
  felt like one), one buzz per word per session (the seen set is keyed on
  `sessionEpoch`, so a new session re-arms it and a re-painted word cannot
  buzz twice), a 1.5 s cluster gap (five buzzes in two seconds reads as a
  fault), and nothing at all while no session records (the paint map retains
  the previous session's red, and stale red is not a new accusation). New
  `ui/Haptics.kt` (`WrongVerdictBuzz`, wired on the Live screen and the reader);
  toggle
  "Vibrate on a wrong word" in Settings, default on, consumed by the trigger
  (`pref_consumption` territory). `VIBRATE` was added to the manifest — it
  was absent, and Android refuses the call without it. The old per-word
  LongPress on WRONG is removed: it re-fired whenever the word re-entered
  composition, which is a defect the central trigger had to not inherit.
  Not yet device-verified; a phone check is owed before this is called good.

The pass proper, each item verified in code before and after:

- **The last colour literals.** `DataSetupScreen`'s green/red dots and both
  its button labels wore hardcoded colours over theme surfaces; they read
  from the scheme now, as do Settings' section labels, Home's accents (both
  surah kinds already meant primary/secondary), Live's scaffold ground and
  state captions, and the Charts end-marker. That last one punched its
  centre with `#070B0C` — the night theme's ground as a literal — so every
  other theme grew a foreign dot inside its own line's last point. It is a
  stroked ring now. A dead `amberColor` left in LiveMode is deleted.
- **DataSetup's failure branch could never fire**: the message was
  `runCatching { "" }.getOrElse { ... }` — a non-throwing call guarding the
  message. `fetchAll` throws, so its failure is captured and now says so.
  A write-only progress fraction (the fetcher only reports whole files) is
  deleted rather than left pretending to feed a determinate bar.
- **"Words to work on" printed the wrong word.** The lookup indexed a
  whitespace split of `textClean` with the mushaf word index; the two
  disagree from the first multi-word token (`بَعْدَ مَا` is one mushaf word).
  The text now comes from the mushaf table by key, and a word that cannot be
  resolved names its ayah instead of inventing text.
- **Hide mode** re-audited: the reveal law (only a word's own verdict may
  reveal it, `!hide` guards everywhere else) is intact and lives in
  MainActivity — untouched. The one honest gap was first-use: Choose now
  states the rule ("A word you get wrong is revealed and marked; every other
  word stays hidden"). Rejected: a preview of the next word (leaks the
  answer) and reveal-up-to-the-word (the reader is stricter, on purpose).
- **Tap targets**: Choose's mode chips (~40 dp) and its ± steppers (34 dp)
  now carry 48 dp targets; the drawn circles are unchanged.

Compile-only verification (`:app:compileDebugKotlin`); nothing here has been
on a device yet.

## Shipped, 19 October — the played surah keeps itself, and the bar is its transport

The reference audio was one hardcoded reciter (Husaree), streamed fresh on
every tap and thrown away. The user asked for the obvious better: save it,
choose who recites, and be able to control the file and the playing.

- **Reciter choice.** Ten reciters in `data/Reciters.kt`, slugs taken from
  quranicaudio.com's own `/api/qaris` and each verified with a range request
  (206) before being written down — guessing the slugs fails, as three rounds
  of 404s showed (`mishary_alafasy` is really `mishaari_raashid_al_3afaasee`).
  Default is Husaree, i.e. exactly the old behaviour until changed.
- **The file stays.** First play streams (same latency as before) while
  `AudioFetcher` saves the surah to `filesDir/audio/<reciter>/<NNN>.mp3`
  through a `.part` + rename, so a dropped connection cannot leave a truncated
  surah that would later play as a cut-off recording; a short read and a
  non-audio content type both fail the save and say so. Every replay after
  reads the file. Save failures surface in the bar ("not saved for offline
  replay (reason)") and in `diag.log`; they never stop playback.
- **The bar became a transport.** While audio is up, the bottom bar shows
  prev/next surah, pause/resume, a scrub slider with clock, a speed chip
  (0.75×–1.5×, persisted), and the save's live progress. It replaces the
  recite row on purpose: a mic session under the speaker would judge the
  reciter for what the speaker said. Polling now reports position/duration
  continuously, including while paused (it used to stop at pause).
- **"Downloaded audio" screen** (Settings → Reference audio → Manage): what is
  on disk with size and date, sorted by surah / reciter / newest / largest,
  play per row (seats that row's reciter first — the file and the reciter are
  the same choice), delete per row or wholesale, each behind a confirm.
- **Settings**: reciter picker, keep-a-copy toggle (default on), Wi-Fi-only
  save policy (default on; playback always streams), speed, auto-play next
  surah. `ACCESS_NETWORK_STATE` added — read-only, for the Wi-Fi policy.

Not yet device-verified; the phone check for this and for the 18 October
haptics pass is owed next.

## Shipped, 19 October (night) — the ayah is the handle: seek, and a second bookmark

The user asked for the ayat to be interactive: tap an ahead ayah and the
reference audio continues from it, each ayah bookmarkable from the same sheet
that holds the controls, and gestures that stay truthful.

- **Tap-to-seek while audio is up.** A single tap on an ayah seeks the
  reference audio there. The tap checks state in a fixed order — open
  selection collapses, then active audio seeks, else chrome toggles — so one
  gesture never carries two meanings. Long-press still selects/extends a
  range; double-tap still moves the recitation lock.
- **Timings from the reference app's own datasets.** quran_android's timing
  databases (through android.quran.com, served by files.quran.app) are used,
  but only where that app pairs the database with the exact mp3 we stream:
  Al-Husary (`husary`) and al-Minshawi (`minshawi_murattal`). For other
  reciters a tap says there are no timings rather than guess. Checked against
  the actual downloaded file: Husary sura 1's db entries (5664, 11837 …
  39117 ms) each fall inside an ffmpeg-measured silence (speech resumes 6500
  … 39764 ms), so a seek lands just ahead of the words, never inside them.
  Tapping ayah 1 follows the reference app's rule: the basmala key when the
  dataset has one, else the file start.
- **Ayah bookmarks.** `data/AyahBookmarks.kt` stores "surah:ayah" separately
  from page bookmarks; the ayah sheet toggles it with a live label, and Saved
  lists an "Ayahs" section (text snippet, tap opens the reader at that ayah).
  Section headers appear only when both bookmark kinds exist.
- **"Listen from this ayah"** replaces the sheet's "Listen from here", which
  started the surah from zero regardless of which ayah was selected.

Device-verified, 19 October night (build 248, device 35d5637e). The seek
resolves and lands: `diag.log` recorded `seek ayah s=1 a=5 → 26791ms (seeked)`
for a tap on playing audio, and the bar's clock read 0:29 seconds later (it
would have read ~0:05 had the seek not moved the player). The sheet's "Listen
from this ayah" from idle recorded `→ 26791ms (start then seek)` and began
playing. The sheet's bookmark toggle flipped its label live; Saved listed
"Ayahs" with the ayah's text; the row opened the reader with the ayah's first
  word highlighted; deleting from Saved returned the empty state. One honest
  gap: a reciter without a timing database (anything but Al-Husary and
  al-Minshawi) needed a check that the note appears; the emulator drew it on
  19 October morning (Alafasy, build 250) — no phone has yet.

## Fixed, 19 October (night) — a jump with no session ends nothing, and says nothing

Every jump - a reader open, a resume, a Go to page - logged

    g0 session end reason=preparing-cancelled via=jump ran=no ...

and the 18 October record `s-1792350751308-1-#243` carried the same line in its
own diagTail next to a real `session starts`. The line was read as a session;
it was not one, and no microphone opened.

- **The mechanism.** `jumpToPage` calls `stopRecite("jump")` unconditionally —
  a jump must cancel a session that is still preparing — but `stopRecite`
  emitted the preparing-cancelled summary whenever the recorder was not
  running, session or no session. And because `endSession` deliberately no
  longer resets counters (the 18 October browsing fix), the phantom, arriving
  after a real recitation, echoed THAT session's moves and lock beside
  `ran=no` — `moves=110 ... ran=no`, the contradictory shape that made the
  22:07/22:12 lines unreadable.
- **Not a mic event.** On the emulator (build 249, 19 October) a fresh
  install opening the reader produced exactly this pair and nothing else — no
  `session starts`, no mic calibration. All three `startRecite` call sites are
  user taps (reader mic, Home's "Recite from memory", the ayah sheet's
  "Practice from here"); no code path starts a session by itself.
- **What #243 was.** Its diagTail: the phantom + `jump → s=1:1 p=1` at
  22:07:24, 307 s of silence, then a real `g1 session starts p=1 → s=1:1` at
  22:12:31, `mic floor calibrated: 0.6138` (a very loud room), locks walking
  1→5→6→7 on ambient sound, 27 words evaluated / 12 judged, ended
  `reason=user stop` 39 s later. A Record surface was pressed at 22:12:31 and
  End at 22:13:10; who pressed them is not in the artifacts — only the user
  can say whether the phone was touched. What was never real is the phantom
  line in front of it.
- **The fix.** `stopRecite` captures `hadSession = sessionActive` before
  teardown, and emits the preparing-cancelled summary only when a session was
  actually preparing; a genuine preparing cancellation still logs, because
  that emission exists so a cancelled preparation is visible.
- **The guard is gated.** `session_record_integrity` now asserts the
  conditional on the emission's own path; fault-injected, the check goes red
  without the `if (hadSession)`. Full gate after the fix: 0 failed,
  0 skipped, 157 s.

## Verified and fixed, 19 October (morning) — the emulator pass: a buzz half the app never got

With the phone away, the UI checks ran on the emulator (api36, build 250). It
found one real wiring gap and put the night build's fixes on a device-side log.

- **The wrong-word buzz was composed only by the Live screen.** The reader
  records in place — the Recite button and the ayah sheet's "Practice from
  here" both start a session without leaving the mushaf — so a recitation
  begun in the reader never reached `WrongVerdictBuzz` and the "Vibrate on a
  wrong word" toggle was a lies display for exactly that path. `ReaderScreen`
  now composes it beside its other session effects. `pref_consumption` gained
  the matching assertion: the toggle's consumer is composed on every surface
  where a session can record, with comments stripped so prose cannot satisfy
  it; fault-injected, deleting the reader call turns it red naming
  `ReaderScreen`. Full gate after the fix: 0 failed, 0 skipped, 155 s.
- **The library header pluralised badly.** One saved surah showed "1 surahs"
  (and the delete-all title followed); it reads "1 surah" now.
- **The no-timings note draws.** With Alafasy seated, a tap on "Listen from
  this ayah" drew the full sentence naming Al-Husary and al-Minshawi, which
  closes the gap in the night entry on the emulator. The phone is still owed
  it, and the unsupported branch writes no `diag.log` line, so the pill is
  the whole record there.
- **A delete means the file is gone.** Deleting the one saved surah behind
  its confirm drained `files/audio` on disk (`find` empty) and the screen
  said "Nothing saved yet…". The save it removed was the earlier Alafasy
  play (`audio saved s=1 reciter=alafasy bytes=839808`).
- **The reader open logs only the jump.** `g1 jump → s=1:1 p=1`, no phantom
  pair — the night fix, seen on build 250's own log.

Still owed on a phone: the felt buzz (an emulator has no honest vibrator) and
anything needing the mic — the emulator's data setup is missing 4 of 6 files,
so no session runs there at all.

## Shipped and measured, 19 October (evening) — the phone's three sessions, REA, and a hide mode that tells no lies

The phone came back with three sessions recorded this morning on build #249.
They were pulled (`adb exec-out run-as … tar`, the phone's own data, nothing
entered git), and they are the freshest evidence this project has: 545 words
of a real voice, on the phone, on the build the user was actually using.

- **REA is the reverse-engineering tool the user meant, and it is now
  registered.** `rea-agents` 6.7.0 (npm), the "reverse-engineer-anything"
  skill, and an OpenCode MCP registration
  (`npx -y rea-agents@6.7.0 mcp`) written into
  `~/.config/opencode/opencode.jsonc` with a backup; `doctor` reports the
  registration aligned and the skill installed (v42, 207 tools). The MCP tools
  themselves come alive on the next opencode restart; the CLI works now and
  was used for the study below. REA's static-JS path refused Tarteel's
  bundle — it takes a directory or an `.asar`, and the bundle is not plain JS
  (see below) — so the bundle was disassembled with `hermes-dec` 0.1.8
  instead, into `re/hbc/listing.hasm` (182 MB, `re/` is gitignored).
- **Tarteel's client half of the recognition protocol is now written down**
  (`docs/REVERSE_ENGINEERING.md` §8, 259 lines, 135 evidence pointers into
  the disassembly): the `{event, data}` JSON envelope over
  `wss://voice-v2.tarteel.io`; the init config (auth token, target range,
  `isDiacritized`, `isMemorization`, `mistakeReportingTimeLag`,
  `shouldCollectAudio`…); 16 kHz / mono / 16-bit / 512-sample frames; the
  five-kind mistake taxonomy (wrong, missed, extra, **wrong tashkeel**,
  **peeked**); peeks recorded as mistakes and drawn in *no* colour; the
  hidden verses rule (memorisation mode, or any `TEST` experience);
  session audio living on the server behind a signed URL; FSRS-5.0 with a
  mistake-threshold-to-rubric map; and the "Preview Models" ⇄ "Detect
  mistakes" coupling. The cloud model, the server's thresholds and the
  native `MicStream` stay hidden, and the document says so.
- **Hide mode was leaking the words it exists to withhold.** Five paths
  printed a hidden word: the standing word (the word the reciter has *not*
  said yet) was painted blue, the play-head and already-played words were
  painted gold, the selected ayah was painted in the fallback renderer, the
  recite bar's expected-words line printed the standing ayah in full outside
  the page, and the live screen printed the focus ayah and never read the
  preference at all. A sixth leak was the amber outline on the active ayah,
  which traced the box of every hidden word. All six are closed: in hide
  mode only a word's own verdict opens a mask, and nothing else paints
  over it. New check `hide_mask_parity` (gate is 42 checks) proves it can
  fail — four injections, each red and each reverted: unmasking the standing
  word, restoring the recite bar's text, un-gating the live screen, and
  putting the outline back.
- **Three of the phone's WRONG verdicts are NOT unsupported — our own replay
  tool was.** `device_blame.py` builds a judged window from the record's
  *final* arrivals and spans, which is 123 symbols past the audio the app
  actually judged, and re-aligns it with a DP that costs substitutions by
  raw string equality instead of the app's interned canonical ids. Re-run
  with the app's own algorithm over the app's own window at the instant of
  each verdict, **18 of 18** recorded WRONG verdicts reproduce, with the
  same blame positions, and the final arrival and span maps reproduce
  exactly. The three "unsupported" words were the tool's window, not the
  app's. (Harness finding, device data.)
- **A real false-accusation channel is behind that, and its remedy was
  measured and rejected.** The first-word guard re-judges an ayah against
  the *untrimmed* window when the span-end trim leaves its opening word
  unmatched — and that window reaches back into the previous ayah's own
  audio. In Al-Imran the wide window for 3:118 was 136 symbols of which
  **80 (58.8%) were 3:117's audio**, 40 of them charged to 3:118's words
  0–9, and **4 of that session's 16 WRONG verdicts were pure borrow
  charges**. A whole-window borrow test was written and measured: it fired
  in **621 of 621** guard firings (the guard can only fire when the trim
  moved the edge, which is exactly when the wide window reaches back), so
  it turned the fallback off, removing 4–6 accusations and **costing 25
  sound CORRECT verdicts** across the three sessions. Rejected, and the
  comment that used to deny the fallback could invent an accusation now
  states the measurement. The next shape is the borrow test *per word*.
- **`wu` is binary, and the tool that buckets it mislabels it.** The
  app's `wrongStartFrac` divides by the units counted *up to* the charged
  unit, so `wu` is only ever 0 or 1000: 1000 means "the first contradiction
  is at the word's second or later unit", not "at the last unit", which is
  how `device_blame.py` prints it.
- **Al-Baqarah's first ayah can never be judged.** The lock started on
  2:1, and the record says why: `unjudgeableKeys: ["2:1"]` — the phoneme
  table has three words for 2:1 and the mushaf has one, so the ayah yields
  UNKNOWN, always.
- **The reader bounced in all three sessions.** Every record contains a
  page publish that reverses direction (66→65→66, 1→2→1, 3→2→3,
  4→3→4): the app published the reader forward, then pulled it back to the
  lock's page, then forward again. That is the page-turn fight the user
  has reported, visible in the device's own log.
- **The Al-Fatiha record opens with a foreign fence row.** Its first
  `diagTail` line is a previous session's end row — `ran=no durMs=0` — that
  carries *this* session's counters and is stamped 2 h 27 min earlier than
  the session's own frames.
- **One check could not fire on this data.** `page_scope_escape` reported
  "no escape" for all three records, and that is vacuous: each record's
  standing page holds exactly one surah, so there were no sibling columns
  to test. The sibling-escape question is still open, not answered.

Still open from this evening's work, in the order it should be done: the
borrow test per word (engine, needs the user in the loop); the
`device_blame` window fix (harness, ours to make honest); the harakat and
sukun precision work in the matcher; and the session sound capture into the
replay screen, with the recorder now on by default and an indicator, as the
user asked.

- **Hide mode, measured down to zero specks.** The mask now has three parts,
  each measured: the word's own box; the marks the glyph DB split off the
  word (96% of them overhang it by more than the 3px outset, the worst by
  42px, and the union of the two took the last 90px of mark ink off one
  page); and the ink **no glyph row describes at all** - read from the page's
  own pixels, capped at 256px so furniture is never swallowed, kept 10px from
  the word it belongs to and never within 4px of a word the app is showing
  as recited. On mushaf page 584 that took the last **17 specks (132px) off
  the page**, and a whole-page pixel diff shows **nothing else moved**: the
  31 ayah numbers keep their digits, the surah frame with its title is the
  identical 28,242px component, and the fold line and the page borders are
  unchanged. On page 4 the visible specks went 18 → 12 with the union alone,
  and the orphan rule takes the rest.
  Two limits, written down: the largest orphan sat exactly 10px below its own
  word body, so that margin has no slack on the direct path - it survives
  only because a neighbour's mask rectangle happens to grow over it - and
  the new check can see the rule's SHAPE but not its arithmetic, because a
  comparison neutered to `false &&` leaves every literal in place. The
  arithmetic is measured on the device instead; a green check here means
  "the rule is present", not "the rule is right".
- **Why Tarteel has no specks, and what that means here.** They do not use
  a page image: their mushaf is drawn as text (per-word rects, `hashToWord`,
  redaction bars over the hidden range), so their mask is exact by
  construction. We own the geometry only through a DB that does not box
  every stroke - 1,349px of ink on page 4 lies outside all 88,246 rows - so
  we take the missing geometry from the ink itself. Same outcome, different
  mechanism. The other option is the app's own text renderer (it exists, as
  the fallback path for a page with no bitmap), which would make masking
  exact by construction too, at the price of giving up the printed mushaf
  page: a product decision, not a bug fix.
- **`device_blame.py` was reading windows the app never saw.** It rebuilt the
  judged window from the record's FINAL `arrivals`/`spans` - which the session
  rewrites as it runs - so a word decided seconds earlier was replayed
  against **123 symbols of audio the app had not heard yet**, and its re-align
  costed by raw string equality while the phone costed through `canonicalId`.
  Both are fixed: the right edge is clamped at the verdict instant
  (`bisect(emMs, wt)`), and the re-align canonicalises through the app's key
  (madd, else the global final-vowel id). The verdict-lag figure keeps the
  final window on purpose - it measures how early a decision is, not what the
  app saw, and its negative sign is still the ahead rule working. Four new
  injections go red (clamp, app_key, `wu` label, and the re-align CALL SITE -
  the first test proved `app_key` worked while the tool still costed raw).
  The device re-measure is pending: the pulled records were wiped from /tmp
  and the phone is unplugged; re-pull next session.
- **Two pages of 604 keep specks on purpose.** They carry a basmala under a
  surah heading, and masking that would take a line of the Qur'an off the
  page.

## Shipped and measured, 24 October — the re-pull (18/18 blame positions, the borrow shape spreading) and `wu` made fractional (259)

The ten device records (four #249, one #254, five #258 — 1,096,970 B, every
size matching the phone's own listing) were pulled to `.iqra-records/258/`
and read with the fixed `device_blame.py` (verdict-instant window, app-key
costing) — the re-measure the 19 October entry owed after /tmp was wiped.

- **The morning trio reproduces.** 545 words, 18 WRONG (Al-Imran 16,
  Al-Baqarah 2, Al-Fatiha 0), the same blame positions, and the same two
  named Baqarah charges (2:9:8 `ںںں`↔`ن`, 2:16:8 `هُ`↔`وَ`). 13 of the 18
  charges name their pair inside the wt-clamped window; the 5 that cannot
  are the borrow shape, next item.
- **The borrow shape is bigger than 3:118.** All three 3:118 words print
  window[219:275]: 50 of its 56 symbols are 3:117's audio (3:118's own
  arrival is 269), so the charges the phone laid there cannot be evidenced
  by the word's own window — the documented "pure borrow charges", seen
  live. The same shape elsewhere: #249 surah 67 (67:9:4 and 67:19:7 with
  every expected unit "(no symbol)"; 67:28:14 is the strongest case yet —
  every unit MATCHED in the rebuilt window, yet the phone said WRONG),
  #258's 2:19:10, and 16 of the first 40 detailed WRONG words in the
  1,579-word surah-17 session. None of this is a new accusation against the
  app: the trimmed, clamped window is an honest bound, and the first-word
  guard's wide window is where those charges plausibly sit. It is the
  per-word borrow test's opening dataset.
- **Fresh #258, measured.** 111 WRONG across five records; the `wu`
  histogram is exactly {0: 40, 1000: 71} — binary to the very last record
  before the fix. Charges are heterogeneous single-unit mismatches, often
  vowel/gemination class (`ضضَ`↔`ضَ` halved gemination, `يييَ`↔`يَ`, `ءَ`↔`اا`,
  `ۥۥۥۥ`↔`ممممِ`); 2:21:11 had all five units charged. Verdict lag is
  negative throughout — the engine decides during the recitation — with the
  last values just touching +7/+32/+69 ms; feed cadence 311–567 ms. The
  tool's 40-word detail cap left 60 of the surah-17 session's 100 WRONG
  words unnamed; that is the cap, not an absence.
- **The page-publish bounce is alive on #258.** Every publishing record
  (4 of 5) reverses at least once; the surah-17 session reversed 8 times
  across 20 publishes (294→293→294 … 304→305→304, the last pair both scoped
  18:110, 1 s apart). The publish is carried by diagTail `page publish A →
  B` rows, not by any frame field — the four #249 patterns (66→65→66,
  1→2→1, 3→2→3, 4→3→4) were re-confirmed in the same pass.
- **The pathological fence row did not reproduce.** One #258 record
  (surah 112) opens with a foreign end row 57 s early, but it carries the
  PREVIOUS session's own counters — a stale fence, not the #249 variant
  that stamped this session's counters 2 h 27 min early (that one is still
  in the #249 pulls, re-confirmed). Measured negative, recorded as such.
- **`unjudgeableKeys` never regressed.** A top-level scan read `None` on all
  ten records; the field lives at `counters.unjudgeableKeys` and fires
  exactly when a session visits 2:1 — both such #258 sessions carry
  `["2:1"]` with an arrival but no words for it, the #249 shape.
- **A record with no end is a good record.** `s-1792489882625-1-#258.json`
  (`ended=false`) is complete ~3 s past its last frame: the periodic-flush
  guard wrote it where the 19 October failure mode once wiped one. Its 17
  UNKNOWN words are consistent with a session left without a final pass.

**Build 259 — `wu` made fractional.** `PhonemeMapper` divided the charge
position by the units counted up to the charged unit, so every `wu` was 0 or
1000. The denominator is now the word's FULL unit count: first unit 0, last
unit 1000, fractions between, stamped `"v":2`. Readers branch on the stamp —
`device_blame.py` names a v2 1000 "the last unit" and keeps the v1 reading
("second unit or later") for old records; SessionReport no longer renders a
v1 1000 as "the last letter" (the mislabel the 19 October pull caught) and
says instead that the record has no finer position; PracticeLog carries the
version on `Record.v`. `device_blame_parity` holds all of it: the v2 stamp,
the full-count denominator, the `0..k` denominator gone, the tool's version
branch and both report bands — each fault-injected red (stamp, denominator,
tool branch, report gate, bucket label) — plus a v2 synthetic record that
must land 333 in "early (20-40%)" and 1000 in "last unit" with no v1 caveat.
Gate 42/42 green; device verification jointly with the session-sound build.

## Shipped, 24 October (evening) — session sound: the record can now be heard (260)

The session's own audio is kept, on the device, beside its record: a WAV in
`filesDir/sessions/` mirroring the record's basename, mono 16 kHz 16-bit,
written continuously by a tee in `AudioRecorder.append` — outside the ring
lock (file I/O must not stall a recogniser poll), capturing what the ring
discards after 30 s. The record names it with a strictly-additive triple:
`audioFile`, `audioStartMs` (wall time of the WAV's FIRST sample — stamped at
the first write, not at open, because the mic starts after the session does),
and `audioSamples`. The WAV closes BEFORE the final flush, so the count in
the record equals the WAV's frames exactly; the replay player anchors sample
n at `audioStartMs` and offers "hear the 2.5 s before this verdict" on any
word with a `wt`. On by default with the capture gate; the recite bar's
Listening dot says REC while the tee is live. Lifecycle: prune deletes a
record's WAV with the record; a session-start sweep removes crash leftovers —
a WAV whose record never landed — and never touches a WAV whose record still
exists; a process death mid-session leaves a WAV whose header under-reports
while the record's count stays honest.

Privacy: the audio never leaves the device. The README's old "analysed in
memory and discarded" line is replaced with what the app now does, because a
claim like that must not survive the feature that changes it.

`session_wav_parity` (gate 43) holds the chain: the tee's lock discipline,
open-before-crash-flush / close-before-final-flush ordering, prune and sweep,
the first-write stamp, both header patches, the REC gating, the exporter's
carry-or-state-missing, and a `wav_check` that cross-reads a real WAV against
its record — self-tested against a one-frame disagreement, an unpatched
crash header, and a rate change, with seven source faults injected red (lock
order, flush order, prune, sweep guard, REC gate, header patch, exporter
silence). Desktop replay export copies the WAV beside the page and states a
missing one rather than showing a silent bar. Device verification is the
joint recitation, next.

## Measured on the device, 24 October — the joint recitation passed (three sessions on 260)

The user recited three sessions on build 260; all three pulled with their
WAVs (15–55 KB records, 1.6–5 MB audio; the phone's prune has since dropped
the oldest #249 files, which are safe in `.iqra-records/258/`).

- **`wu` is fractional on real recitation.** The surah-76 session's seven
  WRONG words carry [0, 166, 200, 400, 600, 800, 833] — six distinct
  fractions where v1 could only have said 0 or 1000; the surah-74 session
  carries [400, 1000, 1000]. `device_blame.py` reads v2 records with the
  exact buckets: "near the start", "middle", "late", "last unit" all appear,
  and no v1 caveat prints. The accusation can finally say where in the word
  it sits.
- **Every WAV agrees with its record.** `session_wav_parity --verify` passes
  on all three pairs: RIFF/fmt/data sizes patched, mono 16 kHz 16-bit, frame
  count equal to `audioSamples`, `audioStartMs` present.
- **The clock anchor is honest.** Audio starts 2.5 s, 2.6 s and 0.2 s into
  its session (the mic opens after the session does — the first-write stamp
  working), and every verdict's `wt` maps inside its WAV's duration
  (0.2–105.6 s of 49.5/106.6/154.9 s files).
- **The report can now be heard (261).** PracticeLog parses the audio triple;
  the report gains a "Session audio" card (play the whole recitation; states
  when a named file is gone rather than offering a dead button) and, on every
  WRONG row with a decision time, "hear it" — the 2.5 s before the verdict,
  the audio the judged window was built from. One MediaPlayer per screen;
  old records render exactly as before. Four more faults injected red
  (parser triple, clock anchor, WRONG-only gating, missing-file wording).
- **Back returns where you came from.** The report's back button hard-coded
  "progress": finishing a recitation and pressing back dropped the reciter
  into the history list. The report now records its origin (progress list or
  just-finished session) and returns there.
- **Hide mode stops re-pairing the page on every verdict tick (262).** The
  lag the user felt with hide on was not the pixel scan (that was already
  cached once per page + toggle) but the geometry: the ayah→boxes join, the
  word→box pairing and the words-by-ayah regrouping sat inside the
  verdict-keyed `draws` remember, so live recitation re-paired every box on
  the page several times a second, then scanned the page-wide orphan list
  once per word, then re-rasterized. Geometry is now cached per page
  (`wordsAndMasksByAyah`), each word's orphan ink is chosen once per page by
  maskRectOf's own near-test (`orphansByWord`), and `draws` rebuilds only
  verdict state. The revealed-word guard still runs live, so the output is
  byte-identical; `hide_mask_parity` passes unmodified. Measured by code
  reading, not by gfxinfo — the user's own next hide session is the
  instrument.

## Shipped overnight, 24/25 October — the review round, additive throughout (build 267)

The user's five asks, each additive (nothing wiped), each gated where a
gate could hold it:

- **The report as a testing surface.** Every wrong row with a decision time
  prints WHAT the model heard — the phoneme symbols the record's own
  emission stream carries in the 2.5 s before the verdict, the same window
  its "hear it" clip plays (PracticeLog now parses `emissions`/`emMs`). A
  "Where blame lands" card buckets the v2 `wu` fractions (first letter …
  last letter) — the view the binary writer made impossible, refused for v1
  records whose per-row labels stay the honest view. The log gains a
  "wrong only" filter, off by default.
- **Settings in the user's hands.** "Your data" now names its own rules:
  how many sessions are kept (the cap was invisible — the only way to learn
  it was to lose a session), whether each session's audio is kept at all
  (the capture pref existed with no UI), and the session audio actually on
  disk, named in MB. "Save only on Wi-Fi" shows only when a copy is being
  saved and says why it is inert otherwise — a control that does nothing is
  a lie about the app's state.
- **Reference recitation, specified before it sounds.** The reader's play
  button opens a sheet: reciter, start ayah (with per-ayah timings honestly
  named available or not), speed — and Stop when that surah is already
  playing. One-tap play survives in the ayah sheet and the library. The
  audio library splits its blended total by reciter — switching reciters
  used to strand the old reciter's files invisibly — and offers "delete
  other reciters" behind a confirm naming count and bytes.
- **Routing.** System back now mirrors each child screen's own back
  (report→origin, observer→report, library→settings, the rest→home)
  instead of leaving the app; and no exit may leave a hot microphone: back
  out of the reader or the live screen stops a running session first — the
  reader's own back button now follows the same rule, closing a latent
  silent-mic path.

Gate 43/43. Still open for the user's sessions to verify: the hide-lag fix
above (262) and these screens in the hand.


## Shipped, 25 October (later) — the sound dashboard (272), and where laya stands

- **The report's sound dashboard.** SessionAudioCard is now the control
  panel the report was missing: a tick strip plots every wrong verdict at
  its decision instant on the audio's own clock, tap or drag plays from
  there, with a live position readout; the card sits directly under the
  verdicts. The per-word heard line is set with care - label and symbols
  separated (mixed Latin/Arabic runs scramble bidi), symbols in the Quran
  face, RTL, readable. The desktop replay gains the same mistake map as a
  full-width verdict timeline: red ticks at decision times, gold caps on
  first-letter blames (the borrow shape), click to jump.
- **laya (convaiinnovations), studied for real.** Three checkpoints; the
  multilingual one is mmBERT-base, 322M, Arabic tagged, Apache-2.0, CPU
  inference ~200-460 ms - the first decision model that could eventually
  run on-device as an advisory layer. The official demo Space
  (convaiinnovations-laya-demo.hf.space, /gradio_api/call/run_playground,
  ~250 ms/call, token-free) runs the ENGLISH checkpoint, which its own
  README says collapses on non-Latin scripts; measuring against it would
  only re-document that. The measured path needs one decision:
  duplicate that Space with RL_AGENT_MODEL=convaiinnovations/laya-multilingual
  (their documented fix, free) and decision_referee.py gains a gradio
  adapter - or run laya-ts locally on onnxruntime-node with the
  multilingual weights (any `pip install laya` pulls torch; there is no
  torch-free pip path). A ~540 MB int8 community ONNX exists
  (yehor-oleksiuk/laya-multilingual-onnx). Local laya install was attempted
  and stopped: the dependency chain is the huge thing, not the model.
- **Word-table rebuild design study**: two agent attempts failed on
  network errors; deferred to next session's first move, with the
  builder's safety property already understood (units ship from the old
  table; only boundaries shift - the vowel change is the first change to
  UNITS and must be measured on the corpus before and after).


## Shipped, 25 October (night) — the dashboard meets the house standard (274)

The user held the first dashboard to the project's own bar and it failed:
Unicode glyphs for buttons, a bare slider, a canvas without semantics. A
design-system inventory (Panel/PanelTitle, the observer's playhead
transport, the reference bar's scrub-caching slider, Charts conventions,
AGENTS honesty rules, the rtl()/latin() discipline) is now the reference
for every widget that follows. Rebuilt in vocabulary: 48.dp IconButton
with PlayArrow/Pause in the single accent tint and real content
descriptions; a 15.sp Monospace clock; the mistake map on c.hairline with
wordBad ticks, gold caps on first-letter blames, and a playhead that
appears only while the whole session plays; the slider caches its drag;
per-row hear-it is a 36.dp IconButton. Gate 43/43.

The user's newest session (surah 67 on 272, 333 words, 10.9 MB WAV)
verifies end to end and feeds the datasets: 4 WRONG ([0, 0, 0, 1000]),
WAV parity pass, 3 of 3 reproduced charges sit 6+ symbols before their
ayah's arrival — the borrow projection now reads 18 dropped / 13 flipped
clean across 8 sessions, and the referee pilot holds 130 labelled cases.


## Measured overnight, 25/26 October — the word-table rebuild is refuted; the real fix is the app rule's scope

Open item 2 ("rebuild the word table with case vowels on finals") was put to
the measurement it had never had, with the builder's inputs re-fetched
(hash-pinned) and the build re-verified reproducible against the committed
asset (6,236 ayat, 0 differing keys):

- **The recitation source does not carry the written case vowels.** Per word,
  old-table final unit vs tajweed final unit: 77,124 of 77,481 identical,
  23 differ by exactly a trailing vowel, 334 differ otherwise. The written
  i'rab lives in mushaf orthography, whose phonemisation this project
  refused for measured cause (gemination, context-dependent madd lengths).
- **Table vowels would be matching-neutral anyway.** `final_vowel_id`
  interns bare and vowelled finals of the nineteen vowel-less consonants to
  one id, in both directions, in both the harness (position-aware) and the
  app — so expected-side vowels change no comparison the rule already
  forgives. Both forms are real: "a reciter who vowels the final letter and
  a reciter who pauses on it are saying the same word" (final_vowel_parity).
- **Two counts confused the docs, now named**: 26,733 = words whose final
  consonant is of the vowel-less CLASS (the rule's coverage, bare or
  vowelled); 13,448 = words stored with a literally bare final unit. Both
  true, different denominators.
- **The real precision win is the pair TODO item 9 already names**: the
  shipped Kotlin collapses short vowels on nineteen letters ANYWHERE in a
  word, while the harness's rule is position-aware — the app is more
  permissive than its own spec and can hide a real mid-word vowel error.
  Narrowing the app's collapse to word-final position (the table stays as
  is) is the measured-change candidate, gated on the 114-dump corpus
  before/after.

The item is rewritten as that narrowing; the rebuild is closed with its
negative result rather than half-built. The per-word borrow test remains
the next engine change, projected at 18 dropped charges / 13 flipped
accusations with a margin gate, implementation to be device-verified with
the user.


## Second measured negative, 26 Oct — the borrow test has nothing to do

"Go for it" on the borrow test began with re-examining the projection, and
the re-examination refuted it. The 18-charge projection measured charges
against ARRIVAL(N) — but arrival stamps LATE (the lock advances at 60%
coverage, so the ayah's own first words were spoken before its arrival; the
5.3%-red-wall measurement exists because of exactly that). Pre-arrival
audio is mostly the ayah's OWN early words. Re-projected against the
honest boundary — the PREVIOUS ayah's recorded span end, the same boundary
the span-end trim uses — across every pulled session: 221 charges, ZERO
borrowed. The trim already does the per-word job. An arrival-based rule
would have excused real first-word mistakes; it is not built, and the
negative is written down where the plan was. The remaining engine item is
the app rule's scope (nineteen-letter collapse anywhere → word-final
only), corpus-gated.

## Measured, 10 December — the posterior ceiling, and why confidence cannot decide

The 13 words the reference reciter is still accused on (37 short surahs, 555 of
564 ayat judged) are now read against the recogniser's own posterior.
`engine/replay/posterior_words.py` reproduces the sweep's window and DP, finds
the emission each charged unit aligned to, and reads p(expected), p(heard) and
the word's own matched units. The bridge is exact on all nine clips that hold
the 13: **809/809** tokens on `078.raw` (four minutes), and identical streams
on the other eight.

| word | unit | expected → heard | p(expected) | log gap | p(heard) | matched units |
|---|---|:--:|---:|---:|---:|---:|
| `78:10:1` | 1/5 | `وَ`→`اا` | 2.4e-6 | −12.9 | 0.968 | 0.74–0.99 |
| `78:23:1` | 1/6 | `لَ`→`بَ` | 1.8e-8 | −17.8 | 1.000 | 1.00 |
| `79:27:1` | 1/5 | `ءَ`→`اا` | 6.9e-9 | −18.8 | 1.000 | 1.00 |
| `79:38:1` | 4/5 | `ثَ`→`تَ` | 0.104 | −1.9 | 0.719 | 0.99–1.00 |
| `80:42:1` | 1/5 | `ءُ`→`ه` | 3.3e-9 | −19.5 | 1.000 | 0.94–1.00 |
| `81:16:1` | 1/6 | `ءَ`→`س` | 9.1e-10 | −20.8 | 1.000 | 1.00 |
| `82:11:1` | 1/5 | `كِ`→`ن` | 1.7e-8 | −17.9 | 1.000 | 0.95–1.00 |
| `83:2:1` | 1/5 | `ءَ`→`نَ` | 7.5e-6 | −11.7 | 0.935 | 1.00 |
| `83:11:1` | 1/5 | `ءَ`→`ن` | 1.3e-4 | −8.4 | 0.572 | 1.00 |
| `83:26:1` | 1/6 | `خِ`→`م` | 1.8e-9 | −20.1 | 1.000 | 0.99–1.00 |
| `89:27:1` | 1/6 | `يَ`→`دڇ` | 1.0e-11 | −25.3 | 1.000 | 0.92–0.99 |
| `98:5:9` | 5/5 | `ءَ`→`ءُ` | 0.222 | −1.2 | 0.767 | 0.99–1.00 |
| `107:5:1` | 1/5 | `ءَ`→`نَ` | 3.7e-5 | −10.2 | 0.989 | 1.00 |

The reading:

- **11 of the 13 are the ayah's first word, first unit, and the model gives
  the expected token almost no mass.** p(expected) is 1.3e-4 or less (log gap
  −8.4 to −25.3 nats) while the same word's other units sit at 0.74–1.00.
  Within ±4 steps (±160 ms) it stays below 1.3e-4 on 10 of the 11; `78:10`
  reaches 0.1245 nearby, the one borderline onset. On ten of eleven the token
  is effectively absent from the posterior, not lost by the path or window.
- The 12th is the same first word's **fourth** unit (`79:38`, `ثَ`→`تَ`):
  p(expected) 0.104, p(heard) 0.719, rank 2. A genuine near-miss.
- The 13th is a **mid-ayah word's last unit** (`98:5:9`, `ءَ`→`ءُ`):
  p(expected) 0.222, p(heard) 0.767, rank 2. A word-final vowel confusion, a
  different class.
- **A confidence threshold cannot separate a false accusation from a real
  error.** A learner who substitutes a phoneme can produce the same posterior
  shape: p(expected) ≈ 0, p(heard) ≈ 1. Demoting on low p(expected) demotes
  true errors with false ones. The two near-misses are the only cases a
  threshold could touch, and both have exactly the shape of a real vowel or
  consonant substitution. No threshold has shipped.

The device population is not the corpus population. All **400** device WRONGs
are one substitution (`wsub=1`, `wmiss=0`) on a 5–9 unit word; position is the
only field that varies:

| class | n |
|---|---:|
| first unit, ayah's first word | 27 |
| first unit, mid-ayah word | 104 |
| charge starts later in the word | 269 |

A boundary derived from the corpus would touch **27** of 400 (7%), not 131. A
whole-first-word boundary would touch **52** (13%), because 25 more first-word
charges sit later in the word. The 104 mid-ayah first-unit charges are outside
the corpus evidence; they stay accused.

The pause hypothesis is also dead. Of the 60 first-unit charges the record
reconstructs, **40 fall in the same 250 ms poll** as the previous emission
(median gap 0 ms; 7 at ≥500 ms), against 32 of 41 later charges. The onset is
not after silence. (The reconstruction covers 60 of 131 first-unit charges; the
rest do not re-align as charged under the harness DP, which is its own caveat.)

The honest rule is positional, not acoustic: a charge on the first unit of the
ayah's first word becomes `UNKNOWN`, never `CORRECT`. It removes 11 of 13
corpus false accusations and loses no `CORRECT` (it only turns a charge into a
non-verdict). It is **not shipped**: on the device it would demote 27 WRONGs,
and only labels can say how many were real. The whole-first-word version
removes 12 but demotes 52. The final-vowel case needs its own class; one word
is not enough to design it. On the device, only 2 of the 52 last-unit charges
that reconstruct (73 in the record) are vowel-only; 50 change the consonant,
so this is not yet a class to build on either.

`twin.py --policy idgham_final` stays unshipped, now for a measured reason. It
changes 8 words, all `UNKNOWN → CORRECT`. The merged token is not unobservable:
the corpus emits `۾۾۾` **1,077** times against **1,058** occurrences in the
shipped table. A bare nasal where the table asserts the merge is therefore
evidence that the merge was not heard. Acquitting it would tell a learner who
did not merge that they did. Held.

What this changes: on this evidence, confidence cannot raise the decided-word
count at zero false accusations. The next instrument is a declared-correct
device take, which prices the first-unit class, then either a narrow positional
boundary or none.

## What is open next
(Reconciled 31 October against the measured negatives above; the stale
entries are gone, not closed silently — each closed item's section is
still below.)


**1. The review/UX round — items (a)–(d) SHIPPED 24/25 October (build 267;
see "Shipped overnight, 24/25 October"). The remaining item is (e),
mistake-kind taxonomy phase 1:** MISSED/substitution are already separable
in the alignment DP's traceback (a ref unit aligned to a differing
emission is a substitution; a ref unit aligned to nothing was never said)
— write them additively, show them in the report before they ever touch
live judging. EXTRA (insertions) stays out of phase 1: the aligner
deliberately drops insertions from per-word attribution, and inventing an
attribution would be the fallback that "explains" wrong ayah audio.
**2. The app rule's scope (the narrowing), BLOCKED on a labelled device
A/B.** The word-table rebuild is closed by measurement above (the source
does not carry case vowels; table vowels are matching-neutral). The real
precision win is narrowing the app's nineteen-letter short-vowel collapse
to word-final position — measured 20 October (TODO item 17): position-aware
adds **81 accusations, all false on the reference reciter** at coverage
0.80–0.89, so the minimal correct change is a two-id DP and the decision
needs a labelled device A/B on the user's voice. Not shippable from the
harness alone.
**3. Engine comparison** on the noisy human corpus; swap only on loss, per
the shootout's own decision rule. A real external reference for the unit
inventory: Quran-Lab/mfa-quran-hafs's 67-symbol phone set with contextual
cross-word rules (idgham/ikhfa/iqlab) — studied, not adopted blindly.
**4. The referee pilot's model decision.** The pilot is built
(`engine/replay/decision_referee.py`, 126 labelled cases). The measured
path needs one decision that is the user's: duplicate the laya Space with
RL_AGENT_MODEL=convaiinnovations/laya-multilingual (their documented fix,
token-free), or run the ~540 MB int8 community ONNX locally. Both wait for
him; near-chance agreement on the 126 kills the category with a number.

(The study behind it, 24/25 October: the user pushed back, and the deeper
study justifies the category if not these four instances: the decide contract
(`state` + `question` + `options` → one prefill pass → calibrated
probability per option, no generation, no parsing) is exactly the right
primitive for second-guessing a charge — better than a chat LLM. The
blockers are precise, not vibes: kev-4b is explicitly English-only
(non-English out of scope), JEV and clef-flash are English-validated
(Qwen bases are multilingual underneath — unvalidated here), and the
discriminating symbols in our problem are Arabic unit glyphs; and this
machine (2 GB GPU, 15 GB RAM) hosts none of them (kev-4b wants 24 GB,
clef 18.8 GB BF16). `engine/replay/decision_referee.py` turns the
proposal into a measurable experiment: 126 cases extracted from the
pulled sessions (76 supported / 50 unsupported by our own re-align — the
ground truth any model must agree with), each formatted into the decide
contract with tajweed-rule option descriptions; `--endpoint --api
jev|clef` against any served model reports agreement. High agreement
unblocks two things: an offline referee that labels the residual class
(the borrow test and harakat weighting both need it), and — if the
category gains a multilingual member — a small on-device advisory layer
for the never-accuse rule family. Near-chance agreement on these 126
kills it with a number instead of an opinion.

## Ownership

Mine: `PracticeViewModel.kt`, `PhonemeMapper.kt`, `MainActivity.kt:1371`,
`filesDir/sessions/`, `engine/replay/*`.

Theirs: `data/PracticeLog.kt`, `ui/ProgressScreen.kt`, `ui/SettingsScreen.kt`, the
reader/summarise side, `scripts/`, `engine/audio/`.

One session record, one format. `PracticeLog` is being reworked into a reader over
the files written here.

Device installs are serialised — build once, install once.

## Two things worth remembering

The `unjudgeableAyahs` counter recorded frames, not ayat, which made 961 look
like a count of verses. It now records distinct keys, and the record carries them.

And a session record can overwrite its own results: a periodic flush fired after
teardown and rewrote a good final record with reset counters, which is how the
Al-Fatiha record came to hold 192 frames and report `moves=0`. An instrument that
can lose its own data fails silently and looks like data.
## The shell, 24–25 October — Arabic, and the lessons the pages taught

The engine was not touched this round; the shell around it was, and two of the
shell's defects turned out to matter to the engine's credibility on screen.

**The pages vanished, and it was a format string.** After the Arabic UI
landed, every mushaf page image silently fell back to the text renderer.
Root cause: `String.format("%03d.png", page)` under the `ar` locale formats
Arabic-Indic digits — `٠٠٣.png`, a filename matching no file. Fix:
`Locale.setDefault(Locale.Category.FORMAT, Locale.US)` at startup plus
explicit `Locale.US` pins in `AssetPaths`/`AudioStore` (page names, page URLs,
sha256 hex, mp3 cache keys). UI text keeps locale formatting; contracts keep
Latin. Lesson 14 in `docs/LESSONS.md`. The diagnostic that settled it after
two wrong theories (MIUI storage grant, night mode): the accessibility tree —
the fallback page carries text nodes, the bitmap carries none. Not a
screenshot, not `run-as` (which cannot see FUSE storage).

**Localization architecture.** ~370 user-facing strings moved into
`values/` + `values-ar/` across five domain files. Per-app language lives in
Settings → اللغة: on API 33+ it is the system's own `LocaleManager` store
(`adb shell cmd locale get-app-locales com.iqra.quran` reads it), below that
`attachBaseContext` wraps. Numbers a person reads resolve per locale (٦٠٤);
record data, TSV, replay tags stay Latin by construction. Enum labels
(theme, metric, strictness, advisories) are resource ids; the enum name
remains the wire identity. Gate checks that grepped moved prose now read the
resource files the code points at — each re-pointing fault-injected red
first (`device_blame_parity`, `session_wav_parity`, `latin_wrap_parity`).

**Reader: revert, then what was asked back.** The reader screen was reverted
byte-exact to its shipping state and the mushaf rendering is frozen. What the
owner then sanctioned back as the norm: the ayah long-press sheet in three
labelled sections with live-state bookmark rows (This ayah / This page,
Saved markers), and "Listen from this ayah" opening the reference-play sheet
pre-set to that ayah — the reciter is a choice before any internet is spent.
The play sheet also targets the surah actually on screen (the sheet used to
inherit the surah the reader OPENED with, diverging after a swipe).

**Resume now remembers the act.** Surah rows/grid/search opened every surah
at its first page — the clash that forced the magnifier detour; they resume
at lastRead's page. Home carries three resume doors: read (lastRead),
recite (the latest recorded session's own lock position, anchored on entry),
listen (the surah last chosen for playback — written by the play sheet and
audio library at the moment of choosing).

**Search folds Arabic.** The stored names are fully vocalised
(سُورَةُ ٱلْفَاتِحَةِ), so a bare query never matched; both sides now fold
marks and alef variants (`arabicFold` in `TextDir.kt`). Home and Choose.

**Find.** The reader's magnifier opens one field that reads whichever of four
things the query is: a page (`564`), an ayah reference (`67:27`), a surah (its
Arabic or English name, or its number), or a word through the engine. A bare
number can be both a page and a surah, so both rows appear and the reader picks.
It replaces the "Move to" dialog, whose three linked dropdowns had no search -
reaching page 564 meant scrolling a 604-row menu - and could not answer a surah
name at all. The sheet is English chrome in an Arabic app, so it lays out
left-to-right and takes its field, cursor, ripple and drag handle from the
picked theme rather than Material's default blue.

**Reader chrome follows the picked theme.** The accent and gold used by the
header, the Recite control and the standing word are the theme's own, moved
only as far toward black or white as the page requires to clear 4.5:1
(`readableInk`). The reader had kept NightGarden's fixed teal and gold, so on
FancyLight its controls were a different app's colours, and on Ink and Silver
the gold was 1.5:1 against the cream page.

**System bars follow the screen.** The status and navigation bars are
transparent over the window background, so they now name the paper actually on
screen: the app's ground on app screens, the reader's cream by day and its
`#1A1A1C` by night. Bar icons flip with it. Before this the reader could be
black with a pale status band and dark nav bar, or cream by day on a dark app
theme with white icons; the bars followed only the app theme. The reader
reports its day/night choice up (`onBarMode`) and clears it on exit.

**Sheets follow the app.** The reader's three sheets and its dialog read the
app palette (`LocalIqraColors`) instead of the reader's light scheme — on a
dark theme they had been cream panels from a different app. The recite bar's
progress strip shows for every recitation, not only hide mode.

**The engine lens (new).** LiveMode carries a toggleable band (heart icon,
remembered in ReaderPrefs) that shows the recogniser working: pipeline chips
(engine/gate/VAD/decoder/mic level), the coverage trio (NEXT/HERE/BACK)
against their gold threshold ticks, session counts, and each verdict as it
lands. It reads only already-published state; nothing in PracticeViewModel
moved. A lock that sits still now shows its cause — a bar short of its tick.

**The engine console (build #285+).** The live instruments moved off the
recitation screen onto their own surface — `EngineConsoleScreen`, reachable
from the recite screen's heart icon (back returns to the running session) and
from Settings → About. Five bands, all reading published state at poll
cadence with no sampling of engine internals: what the model heard (the
phoneme tail, newly published as `heardUnits` — the one additive piece on the
recogniser's surface, ~15 lines, hot path untouched, and the seam a future
engine keeps to keep the dashboard alive), the reading with its measured
spots (waqf junctions, unsounded finals, thin evidence — amber, never red,
from the advisory channel), the coverage trio against their thresholds with
the live why-line, the engine's own event ring, and the session counts. The
in-Live band and its pref are gone; the recite screen is byte-identical in
behaviour to its shipping state except the heart now navigates. Letter-level
tajweed colouring remains gated on the measured letter→class table
(docs/TAJWEED_AND_MEMORISATION.md) — the console renders the spots the
engine can already prove.

**The console v2 — the confirmed design (build #292).** The visual prototype
was confirmed against the representative session shape and ported to
`EngineConsoleScreen` as the reciter's instrument: the reading band (words
landing in their verdict colours, tap-for-alignment), the judgment hero
(expected units from the word-aligned table above, heard units from the
ayah's own window below, the mapper's own per-unit charge, the verdict seal
animated to the word's coverage), the session pulse (accuracy ring, the
coverage trio against their gold ticks, health lanterns), the model's breath
(the heard tail as beads, newest glowing) with the **transcript row** — the
same units stitched into words as they are matched, the documented "recited
transcript" made live — and **ليل الجلسة**: the night timeline whose
envelope, lock path and gate mist are sampled by the console itself from
published state, whose stars are the engine's own verdict timeline
(`verdictTimeline`, additive, published at the `wt` latch so the night and
the record share one timeline), and whose scrubber replays the accumulated
session interactively.

Additive engine surface, all read-or-emit-only: `verdictTimeline`,
`ayahAlignmentFor` (one read-only DP over the same window the poll just
judged), `sessionNowMs`, `heardUnits`. The hot path is untouched. Gate
checks: `device_blame_parity`'s terminal-latch assertion re-pointed to the
behaviour through the refactor's variable (the time is still taken at the
first-terminal latch), fault shape unchanged. Known follow-up: per-unit
blame bridges (the replay's depth) stay in the replay tools; the live hero
shows coverage share + verdict seal until the alignment trace is published.

**The record night completed (build #300).** The record's JSON always carried
the frame ring; the parser dropped it. `Record.frameRows` now parses it, and
the record-mode night replays the lock walk from the frames and shows the
silence mist from the stretches where nothing was judged (empty-window runs
and gaps longer than a few polls). The scrubber gained the inspect loop: the
verdict nearest the cursor is one chip, one tap from its alignment, with the
console auto-scrolling to the hero. The record-mode hero gained the hear
button — the six seconds around the word's own decision instant, from the
session WAV anchored by the record's clock (the report's player pattern).
Device-verified over record #272: reading band, hero units (after the
1-based/0-based word-index fix at the key boundary), the night's stars and
emission-density wave, and the nearest-verdict chip showing the right verdict
at its scrub position. The walk/mist render and the hear button are wired and
compile-verified; their on-device pass waits for the next hand-held session —
adb swipe injection was being dropped by MIUI's input pipeline under
sustained automation (DPAD and clicks delivered fine; the main thread slept),
so the last screen was verified by hand-events only up to the chip.

**Placement and wiring, corrected (build #299).** The console had been filed
under Settings — a watching instrument in the changing-things place, three
taps from where it is needed. Rewired to the two moments it serves:
**mid-session**, from the recite screen's heart (back returns to the running
session); **post-session**, from the session report's own card ("مرصد هذه
الجلسة"), where the session just ended and its data is freshest. And the
post-session console reads **the record itself** (`recordName` wired from the
report; `PracticeLog.record`), not the cleared live state: stars from
`wordRows[].wt`, the envelope from emission density (what the engine actually
received per second), the heard stream and transcript from `emissions`, the
selected word's units from the word-aligned table loaded on demand. What the
record does not carry — the lock walk, the gate history — is absent in record
mode and labelled as such. The live mode keeps everything. Verified end to
end on the device: live path (session → heart → console → back → session
alive) and record path (practice → report → card → console over record #272:
٩٧٪ ring, ٢٦٧/٩/٥٥ counts, the night's stars and density wave, the hero on
67:26:1 with the word's own sounds). The record's word index is 1-based,
the table's `unitWord`/mapper's `emitWord` are 0-based — the console converts
once, at the key boundary.

## Shipped, 31 October — the mistake kind, phase 1 (report-only)

The review round's last open item (e): a wrong verdict can now say WHAT KIND
of mistake it charged, and nothing in the verdict path moved.

- The alignment derives three per-word arrays from the SAME traceback every
  other field comes from: units the emission answered with a different sound
  (`wsub`), units it answered with nothing (`wmiss`), of the word's own units
  (`wunits`). No second alignment — the kind line and the verdict under it
  cannot disagree. A WRONG verdict needs `bad > 0`, so `wsub >= 1` on every
  row written; a word whose units were all missed stays SKIPPED and stays out.
- EXTRA stays out of phase 1, deliberately: the aligner drops insertions from
  per-word attribution (istiaadha, basmala and leading noise are insertions
  by design), and inventing a per-word attribution would be the fallback that
  "explains" wrong ayah audio (AGENTS rule 10).
- The capture sits on the WRONG path beside `wu` (last WRONG frame wins, the
  same contract), and clears with the other per-session maps. The record
  writes `wsub`/`wmiss`/`wunits` only on WRONG rows; every older record reads
  exactly as it did.
- The report's wrong rows print the split under the position line, in both
  locales, absent when the record predates the split.
- Harness mirror: `word_verdicts.mistake_counts` (the same partition), and a
  new gate check `mistake_kind_parity` (44 checks now): exact counts on
  deterministic cases — one sub plus one miss is exact even where the
  traceback ties, because the cost structure fixes the counts, not the path —
  the partition invariant, WRONG ⇒ `wsub >= 1`, an all-zeros counter must
  fail the case list, and source pins from align's ref-loop through the
  writer to the reader. Four fault injections, each red, each reverted.
- Not yet: the desktop replay and the console's record-mode hero can read the
  same fields when wanted. EXTRA per word stays out until an honest
  attribution exists (Tarteel names the kind; its aligner decides it
  server-side, which is not an attribution this engine can copy).

## The kind split reaches the console hero and the desktop replay (31 October, same day)

The follow-up named by phase 1, closed the same day: the console's
record-mode judgment hero prints the record's own kind split under the blame
line (the report's string, so both surfaces name the same mistake), refusing
a zero-substitution split like the report does; `replay_export.py` passes
`wsub`/`wmiss`/`wunits` through as the cause payload's `kind`, and the
desktop replay's cause panel renders it. Verified on the emulator over the
derived fixture: the hero shows 67:10:1 — ✕ wrong, blame at unit 1, "1 of 5
units said with a different sound, none went unheard", decided at second
106.7 — the mirror's own numbers.

## The idle console was redrawing the whole screen 8x a second (31 October, perf)

The user's standing observation — "frame updates and render are not just
audio latency" — put on the instrument. gfxinfo on the emulator, warm pass:
the app's CPU-side stages are healthy (input+anim median 8.5 ms, draw record
1.3–1.6 ms across home and report scrolls); the cost sits in the GPU
pipeline, and roughly doubles on the report's dense Arabic panels. But one
mechanism was fully the app's own: the console's sampling loop wrote
`nowMs` (the live night's x-axis) from the wall clock every 120 ms whether
or not a session was recording — an always-different value, so the entire
screen re-invalidated ~8×/second while showing the same picture, and the
night canvas redrew with it. The loop now ticks only while recording; the
idle axis holds its last value. Measured on the emulator: the visible
record-mode console produced **0 frames in 8 s of idling** (previously ~8/s
by structure). Two sibling cadence loops were audited and left alone: the
diagnostics screen's 300 ms readout (visible only when opened) and the
observer's 60 ms transport (runs only while playing). The recite bar's
14 Hz waveform lives on the recitation screen and was not touched — the
reader screen stays frozen.

## The three-ayah orbit, priced on the user's own records (31 October)

The user's proposal - the lock opens to a three-ayah "orbit" moving with the
reciter - was put to the measurement before anything was built
(`orbit_pilot.py`, read-only): for each ayah of the pulled device records,
the THREE ayat as one expected text, ONE monotone alignment with the app's
own DP and costing, against the slice the record's own spans rebuild; every
word then compared with the verdict the phone actually gave. All pulled
records (surahs 1, 2, 3, 18, 67), 7,250 words compared, harness numbers:

- **Verdict stability collapses in the naive form.** 3,193 device-CORRECT
  words lose their verdict (1,961 -> UNKNOWN, 1,232 -> SKIPPED): a static
  slice's audio covers ~1.5 ayat while the expected text is 3, so the path
  eats ~1.5 ayat of deletions and starves words whichever way the tie-breaks
  fall. Only 78 of the device's 378 WRONG verdicts survive as WRONG.
- **But the wider context absolves a measured class:** 22 WRONG->CORRECT
  with sub 0, miss 0 - every unit matched once the neighbours' text was in
  the same path. Among them 2:4:12, the twins-in-window case TODO item 5
  named (أَمْوَالَهُمْ / أَمْوَالَكُمْ), 3:126:16 and 67:28:14. The monotone
  path over a page IS the "window truth" model that item said the census
  must wait for.
- **71 accusations added**, every one a single substituted unit (sub 1 of
  5-8) on a device-CORRECT word - the same shape as the known recogniser
  single-unit miss class, unpriced without the audio.

Reading: the orbit as a naive window-widening is not shippable - it starves
verdicts faster than it forgives. The measured path forward, if the user
wants it, is LESSONS 7's real design: a page-level monotone aligner with
per-word attribution, where the path's cost model handles the audio/text
coverage mismatch instead of eating it as deletions. That is a build, not a
flip, and it stays his decision. The tool and the full matrix stand in
engine/replay/orbit_pilot.py (run: orbit_pilot.py <records...>).

## Device-verified: the kind split is live (1 November, build 298 on the phone)

The remaining pass closed itself: session #298 (surah 1 + Al-Baqarah's
opening, 359 words, recited on the phone on build 298 — the current HEAD)
carries the kind split on every one of its 10 WRONG rows — wsub=1, wmiss=0,
wunits 5–7, each consistent with its own `wu` position (the 40%-at-last-unit
shape intact). Record #289 (build 289, 43 WRONG words over surah 4) predates
the split and reads exactly as before — the optional-field path on real
data. device_blame's read-back on #298 agrees with the device on 7 of 10;
the three disagreements are all-missed vs one-substituted at the verdict
instant — the rebuilt-window composition class, documented since 19 October.
The device's own rows are the ground truth of what the app computed; the
field data for kind-based analysis now exists on the phone.

## The language round and the design direction (1 November, on the phone)

The phone walk's most visible finding was not a widget but a voice: an
Arabic interface that changed language mid-line wherever the data layer held
an English string — the home doors read "Al-Baqara · صفحة ٤", the session
rows read "294 of 359 words · 5m ٠٦s · finished · ملاحظات…", three languages
in one line. `SurahInfo.displayName(configuration)` picks the stored
vocalised Arabic name for the running language; `shortDateLocalized` carries
the month names AND the digits; `formatSecs` became a resource (٥ د ٠٦ ث);
the session row's every fragment is a resource now. And the relocation he
asked for: the session list opens the practice screen — it is what a review
visit comes for, and it sat five screens of aggregate below the fold.
Verified on the phone (build 299): "سُورَةُ البَقَرَةِ · صفحة ٤ · ٢٨٦ آيات"
on the doors, "٢٩٤ من ٣٥٩ كلمة · ٥ د ٠٦ ث · اكتملت · ملاحظات على ٢٣٤ كلمات"
on the rows, the sessions card first.

The deeper visual direction was approved ("good proposal... a visual
cleanup that does not diminish the investigative achievement, and keep
adding") and landed the same day: each session card in the practice screen
is now a recessed instrument — AccuracyRoundel (the report's own number and
thresholds drawn as its arc) and SessionNightStrip (every decided word a
mark at its `wt` instant, gold with a soft halo where the verdict is WRONG,
above the heard-density wave binned from the record's `emMs`). Both draw
only what the record holds — a record without emission times has no strip,
never an invented timeline. Verified on the phone by screenshot (build 300).
The investigative layer keeps its place: denominators, notes-in-words,
Arabic dates all intact under the visual one.

## The screens night, 1–2 November — the whole surface, not one piece

His verdict on the four-screen proposal: build it, raise the standard
everywhere, then the technical defects. What landed, verified on the phone
at each boundary:

- **The report argues its mistakes.** Each wrong word is a recessed row that
  OPENS: a kind chip beside the word (sound swap / swap+unheard), and
  unfolded - the blame position, the kind split, the expected against the
  heard in the Qur'an face, the clip of the moment, and the road to the
  session's full alignment. A kind summary counts swaps and unheard-unit
  rows from the record's own splits. The audio transport gained
  skip-previous/next between the mistakes' own instants.
- **The home wears the proposal**: the hero act, the three resume doors in
  one quiet row (dimming when empty, not vanishing), the last two sessions
  beneath, the full log one tap away.
- **Settings in reasoned groups**: language and look (text size, night,
  direction, both themes), recitation behaviour (never-accuse family,
  advisories, strictness, metric, diagnostics), reference audio, data and
  privacy. fmtMb through Locale.US; the live-theme line names its theme by
  resource.
- **The face the eye asked for**: IBM Plex Sans Arabic as the UI face
  (bundled, ~720 KB, full Typography), Amiri kept for the Qur'an text and
  the unit beads alone; inkFaint lifted one step in the three dark palettes
  - the 10sp meta lines sat below comfortable contrast.
- **Latin digits by standing policy**, ended the mixed-digit rows: n()/n1()
  format once, numeric resources take pre-formatted strings. Every numeric
  resource the touched screens use was swept.
- **Session management**: long-press deletes a session with its audio and
  drops the aggregate cache so nothing reports a session that is gone.

Field-verified: the drill-down opens on a real session row and shows the
record's own truth (1 of 7 units said with a different sound, none
unheard - matched against the pulled record, row 4:144:10); the doors, the
mini sessions, the regrouped settings, the new face throughout. No crash
dialog on any surface walked.

Three crashes the night buried: two format-string resource mismatches (the
Arabic practice_min_secs and the new report_errors_kinds - the class
lesson 14 names, met at display time) and one real race: ayahAlignmentFor
handed the console a view over the live emission log, and a session died
mid-recitation when data-class equals walked it under the poll loop - the
alignment now freezes snapshots at the boundary.

Open, next session: the technical defects round he queued (computational
and logical), the deeper colour work against the reference competitor's
calm state, and the parked engine items (the qalqalah-form guard, the
page-level monotone aligner) on his go.

## The technical round's first kill: the charts were drawing inside one pixel

He said the charts had been broken since day one, and he was right in the
precise way: `trendX` hands TrendLine x in 0..1 and the canvas drew that as
RAW PIXELS - every accuracy history since the first chart rendered as a
vertical hairline in the leftmost pixel of its own panel. The x now scales
by the canvas width. The accuracy chart's y-range fits its data (padded 4%)
instead of the 0..100 sky, so a history between 60 and 97% shows its
differences; the gridline labels carry real values; the date labels moved to
the top corners out of the bars' ground. Verified on the phone: the line
crosses the full width, dates in the corners.

The language sweep closed its last surfaces: the audio library's rows and
delete dialog, and the choose CTA, speak the running language. The
last-passage subtitle stays the Latin name by design - the bilingual pairing
the surah rows use - and latin_wrap_parity held that line when I reached
past it.

## The words group themselves; the sessions answer a hold (2 November)

The words-to-work-on list stopped being twelve unrelated lines: grouped by
surah with each group's burden in its header (words and misses), folded, and
unfolded every word is a door to its own ayah through the mushaf pages the
screen already holds. A held session opens its sheet - the friendly title
from the summary the row read, open the report, or delete behind the
confirmation. Pace metrics joined the Latin-digit policy.

The settings agent's four precision fixes landed: the history count
re-reads after a clear (keyed on the tick), ChoiceRow dispatches by index
not by localized string identity across six callers, the misplaced theme
KDoc sits on its own composable, and the raw sessions-prefs block carries
its contract comment. Gate 44/44; verified on the phone over the live
sessions (the manage sheet, the grouped card).

## The follow-through, 2 November (later)

- **A search hit lands on its own ayah's page**: tapping an ayah search
  result opened the surah's first page unless the ayah happened to sit
  there - the searcher found a word on page 137 and was sent to page 1.
  pageOfVerse resolves the real page now. SearchResults' text scale also
  re-reads keyed on the prefs tick (a size change in Settings reached
  nothing already open).
- **The drill-down states survive the scroll**: openKey, openGroup, the
  wrong-only filters and the show-all toggles were remember inside
  LazyColumn items torn down on scroll - an opened piece of evidence closed
  itself when the list moved. rememberSaveable holds them on both screens.
- **The instruments move**: the practice rings sweep in with the
  composition; the pace chart fits its y-range to the data as the accuracy
  chart does.
- **docs/DEVICE_TESTS.md**: the five device tests written for the voice
  that runs them - the reader bounce, the continuous two-surah walk,
  repeat-to-refresh, the gated long jump, the kind split - each with what
  to do, what to watch, and what the record must show.

## The colour round and the field pass (2 November, night)

The hairlines were neutral white-alpha - grey lines floating cold on tinted
grounds. Each dark palette's hairline now carries its own hue (teal for the
night garden, blue for ink and silver, warm for parchment; high contrast
brightens), so the structure sits IN the surface. Verified on the phone.

The field pass over the newest session (#314, 594 words, 21 wrong): the kind
split clean on every row, zero violations, the read-back agreement as
documented. The night's full stretch: the drill-down, the transport, the
fonts, the home, the settings groups, the icon, the chart day-one bug, the
grouped words, the manage sheet, the Latin digit policy to its last line,
the drill states surviving the scroll, the moving instruments, the search
hit landing on its own page - all committed and pushed.

**The letters count, silent (build #301).** The owner asked for an encouraging
counter on the letter-hadith basis (Sunan al-Tirmidhi 2910), then correctly
rejected the first design: a golden hasanat scoreboard quantifies what the
ورع forbids quantifying. What shipped instead counts **بصمت**:
`sessionLetters()` at record-flush sums base-letter codepoints (U+0621-064A +
alef-wasla) of the mushaf text over CORRECT words only - unheard and
contradicted words earn nothing, and the count is stored in the record
(`letters`), shown once in the report as a plain figure among the other
figures ("Letters recited this session: N", same muted typography as the
unheard note), and accumulated into the practice stats as "Letters recited"
all-time (Agg.foldedLetters, the same re-fold undo pattern as foldedHard).
No hasanat arithmetic is displayed, no hadith banner, nothing on the recite
screen - the count is data, not decoration. Old records carry no field and
show nothing. Tarteel comparison: their "Deeds Estimated" hasanat estimate is
server-side and displayed as a stat; ours is computed on device from verified
words and displayed as a stat - the similarity ends at the disclaimer, which
both carry.

## The consolidation read, and a converging layer (6 November)

The study's R2, read-time slice: the report's ayah-by-ayah card now shows,
for every ayah the record's frame ring can speak for, HOW MANY TIMES the
lock visited it (a maximal run of frames on one lock = one pass) and whether
the last visit was clean - every word decided inside that pass's window
CORRECT. Computed from frameRows + wordRows at read time; records before
build 300 keep their counts alone; nothing accuses, nothing enters the
score.

And the parallel session's own layer converged onto the same ground from
the other side: ayatDone (ayat fully decided) and totalTimeSec entered the
aggregate while this read landed - two halves of one story. The passes say
how often the reciter RETURNED; the ayatDone says how much they finished.
The revision plan ranks what needs the next return. The three together are
the seed of the muraja'ah layer the study named as the biggest core gap.

**The ayat count, and the time it took (build #337).** The owner asked for the
completed-ayat count and invited more of the same silent family. What the
flush already knew made it small: the ayahStatus block carries per-ayah
verdict counts and the writer's own denominator (`surahAyahWordCount`), so
`ayatDone` = ayat where every mushaf word carries a verdict (CORRECT or
WRONG; SKIPPED and UNKNOWN are absence). Written silently beside `letters`,
parsed into the record, folded into the aggregate with the same re-fold undo
as letters, and displayed as two more plain figures: the report's letter line
gains an ayat line, and the practice stats gain "Ayat completed" and
"Recitation time" all-time (summed from the persisted series' durations).
Digits follow the house policy (`n()` formatted args into `%s` resources).
Parser note: a later writer restructure moved `letters` inside the counters
object, so the parser reads counters first and falls back to the top level.
On-device: the record fields verified on a fresh silence session (#337
record: `letters: 0`, `ayatDone: 0` both present); the report lines render on
the next report the owner opens.

## The scored unit, and the coverage sweep that did not ship (8 December)

The verdict rule now asks one more question before it accuses: is the
contradiction on a unit the engine can fairly grade? A **scored** unit is a
consonant. **Advisory** units are madd length, the idgham merge material
(`۾۾۾`), the marked qalqalah form and ghunnah. An advisory contradiction can
still make a word *uttered* (so it is not read as `SKIPPED`), but it can never
be the reason a word is WRONG. This is the general form of the madd and
qalqalah guards, which stay for records from older builds.

Measured on the 25 #336 device records through the Twin's app-window replay
(7,295 reconstructable words):

| rule | WRONG | removed | new WRONG |
|---|---|---|---|
| shipped, before this change | 327 | - | - |
| scored blame (shipped) | 303 | 24 | **0** |
| `heardness = (ok+bad)/total`, `bad >= 2` | 859 | 327 | **859** |

The second row is the change. All 327 shipped WRONG words had exactly one
contradicted unit (`wsub == 1`, `bad == 1`): the 0.80 hearing floor means a
word with two contradictions almost never reaches WRONG. That is the rule's
known shape, not a new defect, but it is why a whole-word substitution retires
`UNKNOWN` rather than red. The `bad >= 2` variant catches those words and
accuses 859 of them on the same records - rejected as a verdict rule. It is a
candidate for an advisory ("this word may not be the expected one"), never for
red, once a same-build session can say which of the 859 are real.

The coverage half of the stage did **not** ship. On 728 ayahs, with the app's
own window `[arrival(N-1), arrival(N))`:

| policy | mean coverage | crossings |
|---|---|---|
| shipped (all units) | 0.737 | - |
| scored-only denominator | 0.751 | 9 down at `ADVANCE=0.60`, 2 down at `WEAK=0.40`, 40 up at `STRONG=0.85`, 20 up at `JUMP=0.92` |
| unmatched advisory freed | 0.802 | 109 up at 0.85, 42 up at 0.92, 5 up at 0.60, no down |

Strict scored-only coverage is not a fix: it makes a few more advances wait and
a few more jumps fire, with no net gain. Freeing unmatched advisory units lifts
the mean but changes 109 strong advances and 42 jumps on a reconstruction, which
is too permissive to ship without a same-build shadow. Coverage and
`wordCoverage` are unchanged; only the verdict rule moved.

`twin.py --policy idgham_final` now changes 8 words, all `UNKNOWN -> CORRECT`,
with 0 new WRONG and 0 WRONG removed: the 7 idgham WRONG removals it used to
measure are subsumed by the scored rule. It remains a candidate, not shipped.

## The repeat counter, the report's pass read, and the clock (8 December)

**Repeat practice credited the wrong event.** `startRepeat` anchors the lock to
the ayah being repeated, and the counter decremented when
`lockedAyah >= target`. That was true on the first poll after arming, so the
count drained one repetition per poll with nothing recited, and the reciter saw
"3 left" reach 0 before speaking. It now credits a pass when the lock has
actually moved past the target, or when the target's **current slice** (audio
since the last rebase, not the wide ayah window that still holds the previous
pass) reaches the same 0.60 the lock uses AND the newest emission is charged to
the ayah's last word, under a latch that requires the slice to fall back before
the next pass can count. The last-word test is the ending: at 0.60 alone a
reciter mid-ayah would be reset and the rest of the pass would land in the next
one. Not measured on a phone yet: the gate checks the decision table and the
source, and only a same-build session can say how it feels.

**The report's pass line dropped the surah and the acquittal.** Each frame row
has carried `s` since build 300, but `FramePoint` did not parse it, so the pass
read split on the ayah alone and joined 2:1 with 3:1 across a handoff. A word
was dated by `wt` (the accusation) rather than `wa` (the acquittal), so a green
word landed in the pass that charged it. A visit with no judged word was called
clean, which is a datum the record does not hold. It now splits on surah and
ayah, dates `wa ?: wt`, counts only the span's own ayah, and requires a judged
word for `clean`. A same-lock repeat is still one span; the frame ring has no
pass event, and the counts do not claim more than that.

**The session clock gained the replayed tail on every move.** `advanceLockTo`
advanced `streamBaseSec` by the whole `fedTotal`, then replayed `tailBuf` into
the new stream and counted it in `fedTotal` again. The base now advances by
`fedTotal - refed`, so `heardAtOf` no longer drifts forward by a tail per lock
move. The unreachable `al == null -> "no-align"` diagnostic branch is gone:
`align` is non-null, and a null `al` already means the window is null or empty.

**Four tautologies and two why values the record could never carry.** The word
loop's `al == null` arm `continue`s, so every later `al != null` inside it is
always true: the `else 0` / `else -1f` arms of the UNKNOWN shape could not run,
and the compiler printed each as "Condition is always 'true'" on every build.
The same structure made `no-window` and `no-audio-window` unreachable as `why`
values - the words they describe are written UNKNOWN by the null path, which
stores no shape at all. The tests and the two values were removed rather than
writing a shape from a branch that cannot reach the write. The null path still
records no `uwhy`; that is an acknowledged gap, not a claimed diagnosis.

## The posterior bridge's window was not broken (16 December)

A hypothesis was raised and killed. `ctc_frames.py` fed the graph 48 new frames
followed by 13 frames of look-ahead; upstream sherpa's C++ does exactly that
(`DecodeStream` reads `GetFrames(processed, ChunkLength())` and advances
`ChunkShift()`, and `InitStates` fills every cache with zeros). On two device
prefixes the forward window did fail: 10 s diverged at token 32 and 20 s inserted
`وووَ` before `للَ`. Feeding 13 frames of left context instead matched both,
which looked like a 13-frame window bug.

It is not. The feature array is not shifted: a bulk `get_frames(0, n)` and
per-chunk `get_frames(off, 61)` calls are byte-identical, so the forward window
is the recogniser's own input. The device failure was one near-tie,
`وووَ` p=0.437 against blank p=0.386, whose argmax our ONNX Runtime build
resolves the other way. The left-context feed is decisively wrong on other
audio:

| clip | forward window | left-context window |
|---|---|---|
| `103.raw` (17.1 s) | **67/67** | 69 tokens, `ءِ` for `للَ` at token 19, p=0.899 |
| `104.raw` (41.4 s) | **123/123** | first diff at token 14 |
| `102.raw` (41.9 s) | **115/115** | first diff at token 34 |
| `106`, `107`, `105`, `109` | **exact** | exact |
| `095.raw` (36.5 s) | 143/144, `مَ`/`فَ` | first diff at token 8 |

On the full 212.4 s device session (`s-1797095738003-67`, 1260 sherpa tokens):

| window | tokens | matched | diffs | decisive? |
|---|---|---|---|---|
| forward | 1260 | **1258/1260** | 3 | no: `وووَ` 0.437/0.386; `نِ`/`نَ` 0.519/0.481; deleted `وَ` at `لَ`=0.767 |
| left-context | 1262 | 1241/1262 | 22 | yes: `للِ`->`ننننَ` p=0.926, `بِ` 0.934, `م` 0.874, ... |

So the bridge is faithful, and the residual disagreements are near-ties between
ONNX Runtime builds, not a frame-grid error. One consequence is a limit that
must be stated with any posterior: token-exact replay of the device's streaming
state is not claimed on long audio. On this session 99.8% of symbols match; the
three that do not are the close calls. `ctc_parity` now demands exact parity on
**two** clips, `112.raw` (44 tokens) and `103.raw` (67 tokens). The left-context
variant was fault-injected into `run_frames` and the check went red on 103 at
`ءِ`, so the fixture is able to fail.

## `67:15:9` is not the model failing to know `م` (16 December)

`مَنَاكِبِهَا` is charged on its first unit in three of five surah-67 sessions,
with three different heard tokens, and the other six units match every time:

| session | verdict | heard at unit 1 |
|---|---|---|
| `s-1796923101837` | UNKNOWN (4/7 substituted) | — |
| `s-1797008451244` | WRONG | `اا` |
| `s-1797095738003` | WRONG | `هَ` |
| `s-1797182768907` | UNKNOWN (3/7 substituted) | — |
| `s-1797267596086` | WRONG | `وَ` |

The posterior on the session audio, at the token before the six matched units:

| audio | onset token | p(onset) | p(مَ) |
|---|---|---:|---:|
| `s-1797095738003` | `وَ` | 0.497 (`هَ` 0.330, `نَ` 0.130) | 0.024 |
| `s-1797267596086` | `وَ` | **0.993** | 0.001 |
| reference `067.raw` | **`مَ`** | **1.000** | 1.000 |

The model is not incapable of this onset. On the reference reciter's own
surah-67 clip it gives `مَ` p=1.000 at the same word. On the device it gives the
onset almost no `م` mass and, in one session, is sure of `وَ`. The six units
after the onset sit at p=0.98–1.00 on the device audio, so the word is not
generally misaligned.

Two explanations remain and the recogniser cannot separate them: the user's
onset is acoustically `/w/`-like (a real articulation difference the app should
teach), or the device chain removes the nasal cue. The app records from
`MediaRecorder.AudioSource.VOICE_RECOGNITION`, which applies the platform's
speech processing; the reference corpus is a clean recording. A controlled
device experiment is owed: record the same word with `VOICE_RECOGNITION` and
with `MIC`/`UNPROCESSED`, and compare p(مَ) at the same onset. Do not change the
verdict rule or the audio source on this evidence. A 6.5 s clip around the
onset is at `/tmp/opencode/67-15-9-context.wav` for the plain-language check:
if the word was recited normally, the input chain is the suspect; if it was not,
the charge is true.

## The stream recycle was re-logging the previous ayah (16 December)

The 212.4 s device record `s-1797095738003-67` carries **1,528** emissions. The
replay of its own audio decodes **1,260** tokens. `difflib` against the device
stream finds 35 device-only fragments totalling **273 symbols**, four
replay-only symbols, and 30 replacements. The first fragment is at the end of
67:2:

| stream | around the end of 67:2 |
|---|---|
| device | `... عَ مَ لَ ءَ ح سَ نُ ءَ لَ وووَ هُ وَ ...` |
| replay | `... عَ مَ لَ وووَ هُ وَ ...` |

The replay hears `أَحْسَنُ عَمَلًا` once. The device log records a second,
mangled copy (`ءَ ح سَ نُ ءَ لَ`) immediately after it. That is not a recitation
repeat; it is the re-fed tail.

At every lock move `advanceLockTo` replays the last 1.5 s (`tailBuf`) into a
fresh stream to rebuild decoder state, and the first decode returns that tail's
re-decode. `streamConsumed` was zeroed, so `appendEmissions` logged the
re-decode as new symbols. `sliceStart = res.symbols.size` kept it out of the
current slice, but the next ayah's arrival was written **before** the append,
so the new window began with the previous ayah's re-decoded last words. The
count has the shape of the moves: 29 moves, 35 fragments, one or two per move.

The fix has two parts, both in `PracticeViewModel.kt`: the re-fed tail is
decoded and discarded (`decodeIfReady` until the stream is no longer ready, with
`streamConsumed` carried to its size), and `ayahArrival` is recorded after
`appendEmissions`, the same boundary `sliceStart` uses. `evidence_window_parity`
now pins the order and the drain. Both were fault-injected: writing the arrival
inside the rebase block before the append fails with "the re-fed tail sits at
the front of the next ayah's window"; deleting the drain fails with "the
re-fed tail is not drained before the move returns". Restored, the check passes
and `:app:compileDebugKotlin` is clean.

This is a source-and-record finding, not a device measurement. The phone is not
visible to adb, so nothing is installed. The next session written by a build
with this fix must show a log close to the replay's token count, and the
per-move duplicate fragments must be absent. Until then the 212 s record's
1,528-symbol log is known contaminated at each move, and any window that starts
inside a re-decoded tail is suspect.

## Onset-policy pricing, refreshed with the #384 sessions (17 December)

The 10 December pricing counted the 25 `#336` records: 400 device WRONGs.
Eleven `#384` sessions were pulled since and are not in `dashboard/records`;
they add 108 WRONGs (all `wsub=1, wmiss=0` except one `wsub=2`), for **508**.

Candidate boundaries, against the corpus's 13 accusations:

| scope | corpus removed | #336 demoted (incidents / distinct words) | #384 demoted | all demoted |
|---|---:|---:|---:|---:|
| A: first unit, ayah's first word | 11 | 27 / 13 | 5 / 5 | 32 / 18 |
| B: ayah's first word, any unit | 12 | 52 / 26 | 10 / 9 | 62 / 31 |
| C: first unit, any word | 11 | 131 / 99 | 37 / 33 | 168 / 123 |

C is the only scope that covers `67:15:9` (mid-ayah first unit, 3 `#384`
charges). It removes the same 11 corpus charges as A — zero additional corpus
support, because the corpus has no mid-ayah first-unit charge at all — while
demoting 168 incidents / 123 words instead of 32 / 18. It cannot be justified
from the corpus; `67:15:9` stays a measurement question (the mic-source
experiment), not a policy.

B adds one corpus near-miss (`79:38:1` unit 4, p=0.104, rank 2) and demotes 30
more incidents / 13 more words than A. The 13th charge (`98:5:9`, mid-ayah last
unit, p=0.222) is outside every onset scope.

Two words drove the `#336` ayah-onset count: `67:10:1` ×9 and `67:6:1` ×6 of
the 27. In the five `#384` surah-67 sessions both are CORRECT in every session
(`67:10:1` UNKNOWN once) and the five `#384` ayah-onset charges are five
different words (`76:15:1`, `80:24:1`, `18:31:1`, `18:42:1`, `18:104:1`). On
the latest build A would demote 5 distinct words across 11 sessions. Whether
those are real errors or false accusations still needs a declared-correct
device take. At pricing time no policy shipped; the narrower first-unit-only
guard (scope C) ships on 17 December — see below.

## Delayed tail tokens survive the drain (#393, 17 December)

Build `#393` was installed at 03:15 on `35d5637e`; it carries the tail drain
(`a914979`) and arrival-after-append (`6acdbea`), not the timestamp filter below.
Its first session `s-1797470675663-67-#393` recorded 1408 emissions, 285
CORRECT, 40 UNKNOWN, 7 WRONG (three at `wu=0`: `67:11:4`, `67:16:1`,
`67:20:12`; `67:15:9` was UNKNOWN with coverage 0.571 and three substituted of
seven units), and 1 SKIPPED.

Replaying the session audio through sherpa gives 1329 raw tokens (1333 with
0.5 s padding), against 1408 logged. Before the drain the older 212 s `#384`
record logged 1528 against 1260. The drain cut device-only tokens from 305 to
154 but did not remove them: a move drains only the re-fed tail tokens ready at
that instant, and the encoder's streaming lookahead emits the trailing ones on
later polls after fresh audio arrives. In the `#393` log, indices 297–304
duplicate `عَذَابُ جَهَنَّمَ وَ`, and the `67:6` arrival at index 302 sits inside
that duplicate; the delayed tokens were logged and entered the next window
because `sliceStart` had already been taken at the first post-rebase result.

The source fix records `streamDropBeforeSec = refed / 16000f - 0.04f` for the new
stream and `withoutReplayedTail` drops tokens whose stream-clock timestamp is
below it before the growth check, log append or window slice. The one-frame
tolerance comes from measurement: simulating a reset at T=42.5 s on the `#393`
audio, keeping tokens at `ts >= 1.46` (tail 1.5 s minus 40 ms) gave 426 tokens
against 423 for the reference and no duplicate block; `1.44` kept the duplicate
`ۥۥ` and `1.50` dropped the genuine `فِ` at 1.48. This is a source-and-replay
finding, not yet a new device session. `evidence_window_parity` now pins the
cutoff and filter; deleting the filter call and changing the tolerance were both
fault-injected and each turned the check red.

## Onset-only guard ships (17 December)

The user confirmed `67:15:9` (`مَنَاكِبِهَا`) was recited correctly as
"مناكبها" with only a slight millisecond voice crack. The three `#384` WRONG
verdicts on it were false accusations; in each, only the opening unit was
charged and the other six units matched. The guard now demotes to UNKNOWN any
WRONG whose only contradiction is the word's first unit (`wrongAtWordStart`,
`wordSubstituted == 1`, `wordMissed == 0`) and writes `ONSET_ONLY`, before the
wrong streak and archive. It is unconditional and has no setting.

Measured across the 39 unique device records now collected (25 `#336`, 13
`#384`, 1 `#393`): 526 WRONG total, **175** fit the guard (all had
`wsub=1, wmiss=0, wu=0`), covering **124 distinct words**. In `#393`, three of
seven WRONGs fit (`67:11:4`, `67:16:1`, `67:20:12`). The remaining 351 WRONGs
are untouched; a later contradiction, multiple substitutions or a missed unit
still accuses.

This is a deliberate trade-off, recorded as a measured negative for recall: a
real error only on a word's first sound will now read UNKNOWN instead of WRONG.
The 114-dump reference corpus contains no mid-ayah first-unit-only charge, so
the corpus cannot price the collateral. The rule ships because the device
evidence and the user's confirmed take show this class is where the recogniser
fails on onset; it has not yet been exercised by a new device session. The
`onset_only_parity` check exercises the Python mirror and the Kotlin guard and
was fault-injected by removing the guard and by changing each condition.

## Live completion bar (17 December)

`LiveMode` now draws a thin progress bar below `سُمِع N من M`. It reads the same
scope-filtered `judged` count of terminal verdicts and guards a zero total by
drawing zero progress. No new string or fabricated score was added.

## Offline isolated-word probe: measured negative (17 December)

The user's proposal was to re-test a suspicious word alone when the engine marks
it WRONG, to separate word-level/model weakness from surrounding context. A
council of three free critics (including the large-context model) recommended
not shipping a live retest UI first: validate the signal offline on saved
recordings, never let a retest change a verdict or counter, and kill the probe
if its result depends on the cut. `engine/replay/isolated_word.py` implements
that offline probe. It is not a device measurement and no app feature uses it.

Command: `engine/.venv-replay/bin/python engine/replay/isolated_word.py` over the
five records that have matching raw audio on disk (four `#384` sessions, one
`#393` session): **68 device-WRONG words**, all 68 locatable from the
full-session decode's own token timestamps. Each word was decoded in five
conditions with the shipped model: the whole ayah as an in-context control, the
word's own audio alone, the word plus preceding-word audio, and the isolated
clip with both edges shifted −200 ms and +200 ms.

| condition | WRONG | CORRECT | UNKNOWN | SKIPPED |
|---|---:|---:|---:|---:|
| whole-ayah in-context replay | 36 | 17 | 15 | 0 |
| word alone | 18 | 7 | 40 | 3 |
| word + preceding-word lead-in | 31 | 13 | 24 | 0 |

The isolated condition did not produce a clean diagnostic split. Of the 36
words whose in-context replay was still WRONG, 14 were WRONG alone, 3 became
CORRECT, 18 became UNKNOWN and 1 SKIPPED. Moving either cut edge by 200 ms
flipped the isolated status for **36 of 68 words (53%): only 32/68 (47%) were
stable**. Among the stable 32, 27 were UNKNOWN, 3 WRONG and only 2 CORRECT, so
the isolated word is mostly *less* judgeable (below the 80% heard floor), not
acquitted. The kill criterion agreed by the council was >20% edge-shift
flips; the probe exceeds it. Isolation-as-diagnosis is therefore refused for
now, and no live "repeat this word alone" UI will ship on this evidence. The
only three `window WRONG -> alone CORRECT` cases (`18:19:2`, `18:61:6`,
`67:26:6`) are not enough to justify one, and could be cut artefacts; a fresh
isolated retake would be a different utterance and still must never change the
original verdict or counter.

## `#394`: the delayed tail is gone, two accusations remain (17 December)

Build `#394` (`3425c8c`) is the first device session with the delayed-tail
timestamp filter. Session `s-1797474329651-67-#394` recorded 169.4 s audio and
333 evaluated words: **278 CORRECT / 52 UNKNOWN / 2 WRONG / 1 SKIPPED**, 29
lock moves, 0 reversals, 6 gate-closed frames, 0 advisories.

The device log holds **1,246** emissions against **1,244** tokens from a fresh
continuous 250 ms replay of the same raw audio (ratio 1.0016); `#393` logged
1,408 against 1,329. `difflib.SequenceMatcher` finds 74 changed regions (80
device-only, 78 replay-only symbols) and the largest device-only fragment is
4 symbols. The `#393` multi-word delayed-tail block
(`عَذَابُ جَهَنَّمَ وَ`, indices 297-304) does not recur. That is one device
record against a replay, not a general improvement claim: UNKNOWN rose from
40 to 52.

The ONSET_ONLY guard did not fire on either WRONG: both have `wu=600/800`
(`wsub=1, wmiss=0`), not `wu=0`. Of the words the user had watched, `67:15:9`
is UNKNOWN (`not-enough-heard`, coverage 0.714, 2/7 substituted), `67:11:4`
CORRECT, `67:20:12` UNKNOWN (same shape, 0.714, 2/7) and `67:26:6` CORRECT.

## Both `#394` WRONGs are reproduced by the lock-move stream reset (offline)

The only two WRONGs in `#394` are `67:23:4` (`wu=600`, expected `ءَ`, heard
`اا`) and `67:30:8` (`wu=800`, expected `كُ`, heard `هِ`), both `wsub=1,
wmiss=0` of 6 units.

Replaying `/tmp/opencode/wavs/s-1797474329651-67-#394.raw` through the app's
model (sherpa greedy, endpoint off), with no source or verdict change:

| replay | tokens | `67:23:4` | `67:30:8` |
|---|---:|---|---|
| continuous, chunk 4000/4200/4400/4800 | 1,244 | CORRECT (4/4) | CORRECT (4/4) |
| reset per recorded move, chunk 4000, tail 1.5 s | 1,130 | **WRONG (`اا`)** | **WRONG (`هِ`)** |
| reset, chunk 4000, tail 5.0 s | 1,165 | CORRECT | CORRECT |

The reset replay throws away the stream at every recorded lock transition (29
from the record's `frames`), re-feeds the last 1.5 s, and drops stream-clock
tokens below 1.46 s (`tail - 0.04`, the app's `streamDropBeforeSec`). At the
app's actual parameters it reproduces both device tokens exactly. Across 12
reset configurations (chunks 4000/4200/4400/4800 x tails 1.5/3/5 s),
`67:30:8` is WRONG in 6/12 (never at tail 5 s; `هِ` five times, `هُ` once),
`67:23:4` in 3/12, and both only at 4000/1.5. The exact reproduction is
parameter-sensitive.

The same no-reset/reset simulation on the five audio-backed records (`#393`
and four `#384` sessions, 68 device-WRONG words) restores only **13/68**
device-WRONG words with no resets and **14/68** with the 1.5 s reset, while
inventing accusations on device-CORRECT words (33 vs 41) and moving others to
UNKNOWN/SKIPPED. Removing resets is not a fix; a longer tail is a candidate
that needs a device A/B, not a shipped policy.

*(23 December: this was wrong. The replay fed a stream that lost what the phone keeps.
With real recitation through the app's own code, the resets were the largest source of
false accusations. They are gone; see the last section.)*

## Frequent word accusations: inconsistent across takes (17 December)

A dossier over 38 deduplicated device records (`#336` 25, `#384` 11, `#393`,
`#394`; 26 surah-67 sessions, 12 other-surah or empty) shows the engine is
inconsistent on a word rather than consistently unable to hear it. The same
word flips verdicts within a build and between adjacent builds.

| key | CORRECT | WRONG | onset-only WRONG | UNKNOWN | `#394` |
|---|---:|---:|---:|---:|---|
| `67:11:4` | 8 | 8 | 7 | 4 | CORRECT |
| `67:15:9` | 5 | 8 | 4 | 7 | UNKNOWN (0.714) |
| `67:20:12` | 7 | 11 | 9 | 2 | UNKNOWN (0.714) |
| `67:26:6` | 16 | 3 | 0 | 1 | CORRECT |
| `67:23:4` | 12 | 4 | 0 | 4 | WRONG (reset-sim) |
| `67:30:8` | 16 | 3 | 0 | 3 | WRONG (reset-sim) |
| `67:14:7` | 15 | 5 | 1 | 0 | CORRECT |
| `67:16:1` | 3 | 11 | 3 | 6 | UNKNOWN |
| `67:23:9` | 12 | 1 | 0 | 7 | UNKNOWN |

`67:15:9` is the only word with user ground truth (the three `#384` WRONGs
were false accusations, all onset-only); in `#393` and `#394` it is UNKNOWN
instead of accused. `67:11:4` is 8 WRONG / 8 CORRECT: in all seven `wu=0`
WRONGs the DP charged its first unit `للِ` against the emitted nasal
`ننننَ` at the join `فَسُحْقًا لِّأَصْحَابِ`, where the table expects `قَ`
followed by the assimilated `للِ`; the other 5 of 6 units matched. In `#394`
no nasal appeared there and the word was CORRECT. This correlates the charges
with that recogniser/table join, but does not establish whether the recitation
there was correct: unlike `67:15:9`, `67:11:4` has no user confirmation. No
new blame rule or live retest UI shipped from this dossier.

## The lock follows the voice, and a word is said in one place (21 December)

The first look at the engine with labels. `engine/sim` runs the app's own view-model on
a desktop computer, and says the recitation itself, so every verdict can be scored.
Numbers marked **simulated** come from it. Nothing below has been on a phone.

### What was wrong

1. **The evidence for a move started "now".** A lock move restarted the lock's evidence,
   and opened the next ayah's window, at the end of the log. The lock is late by its
   confirming frames and the decoder's delay. On a short ayah the next one has begun by
   then: its first word was outside its own window, and the sounds the lock needed for
   its next move were gone. On the 25 `#336` device records an ayah's first word was
   undecided 28.5% of the time, against 17.9% for the words inside an ayah.
2. **A lock two ayat behind could not recover.** Every gate asks how much of the next
   ayah was heard. Simulated, the lock lost 2:12 (2:13 ends almost the same way) and
   stayed 8 to 11 ayat behind for the rest of the session.
3. **The verdict alignment had no idea of distance.** It finished a word with a sound
   from the next ayah. `67:16` was marked correct on `67:17`'s words, which are the same.
4. **The log trim read a view of the list it had cleared.** At 12,000 symbols the log
   was lost, with its base unmoved, and an empty catch hid it.

### What changed

Positions are now positions in one list, the session log. The end of an ayah's own
sounds is found (`UnitAligner.endOf`), and both the window and the evidence start there.
The last 32 sounds are located in the text (`UnitAligner.locate`), and the lock and the
marker go where they are. A verdict is read from an alignment that knows distance
(`UnitAligner.seat`). The lock's own coverage is unchanged, so its measured thresholds
still mean what they meant.

### The numbers

Simulated, 9,958 words at 140 ms per sound with ordinary mistakes, the same recitations
through both builds:

| | before | after |
|---|---:|---:|
| Said right and heard cleanly: `CORRECT` | 74.07% | 99.56% |
| Said right and heard cleanly: `WRONG` | 0.39% | 0.00% |
| Said right and misheard: `WRONG` | 11.53% | 16.24% |
| Said right, all: `WRONG` | 3.43% | 4.44% |
| Said wrong: `WRONG` / `CORRECT` | 17.84% / 8.65% | 21.62% / 4.86% |
| Left out: `SKIPPED` / `CORRECT` | 15.23% / 10.60% | 70.20% / 3.31% |
| Colour after the word, median / slowest tenth | 1,487 / 7,961 ms | 568 / 1,144 ms |
| Marker within a word of the voice | 26.5% | 97.7% |
| Ended on the ayah the reciter ended on | 10 of 22 | 22 of 22 |
| Chains of surahs followed to the end | 2 of 32 | 31 of 32 |
| Single surahs that stayed the end | 40 of 56 | 56 of 56 |

The sounds of the 25 device records, through both builds, no labels: `WRONG` 160 → 139,
`CORRECT` 7,334 → 7,351, `UNKNOWN` 1,875 → 1,836, `SKIPPED` 75 → 123.

### The number that went the wrong way

"Said right, all: `WRONG`" went **up** in simulation. The engine no longer accuses a word
it heard cleanly. It now judges many words it used to leave undecided, and some of those
were misheard by the recognizer in exactly one sound. Of the words it judges, the share
accused is the same (5.7% and 5.6%). On the phone's own sounds the accusations went
down, because real mishearings come in runs and a word with several wrong sounds is
below the 80% floor. If a device session shows more red than before, this is where to
look first.

### Tried, and not shipped

- *An accusation must survive the finished ayah.* Removed 35% of the false ones and 35%
  of the true ones: no better than chance.
- *A contradiction must lie between the word's other sounds.* Removed 5% of the false
  and 4% of the true.
- *Accuse nothing ahead of the lock.* Changed nothing: only the locked ayah can earn a
  `WRONG`.
- *A word heard in scattered pieces is not correct*, as a rule after the old alignment.
  It worked, and the new alignment made it unnecessary.
- *An end found by charging for what came before the ayah.* Correct verdicts fell from
  91% to 52%. `UnitAlignerSeatTest` keeps the case.

### The offline reset replay is not evidence

The replay of 17 December ("Both `#394` WRONGs are reproduced by the lock-move stream
reset") lost 114 of 1,244 symbols over 29 moves. The phone lost none. `reset()` keeps the
audio it has not decoded; a new stream does not have it. The replay "throws away the
stream", so its losses are its own. That two of its verdicts matched the phone's does not
show that the reset caused them.

*(23 December: the replay is still no evidence, but the resets did cause false
accusations, for another reason. See the last section.)*

### Also fixed

A start that fails, a refused microphone and a pause that outlived its session; the
reference reciter judged as the reader; deleting one session deleting most of the history
(25 sessions became 5); words that were not heard listed as mistakes in the history and
the report; a corrected word turning red again; a turn back to an earlier surah arming the
next one; a repeat of a short ayah never counted; a long-press range that threw; the Live
screen reading "Listening" while nothing listened; recordings in the cloud backup.

## Heard twice, in one piece (23 December)

The first look at the engine with real voices. `engine/sim listen` plays recitation from
files through the app's own view-model, with the real recognizer, speech detector and
word checker. The reciters make no mistakes, so 15% of the words are changed in the
*text*, and the reciter is then wrong at places we know. Numbers here are from a
**desktop** with real audio. Nothing below has been on a phone.

The recognizer in these runs is `tilawa-v3-lite`. The gated model that is still the
app's default could not be had here, so its numbers are not known.

### What was wrong

1. **The app cut its own audio.** Each lock move began a new stream in the middle of an
   ayah, and played the last 1.5 seconds into it again. A model that hears the present by
   what came before then misheard the words around the cut. In one surah of Al-Husary this
   happened ten times.
2. **A pause looked like a broken recognizer.** After four seconds without a sound the app
   threw away what had just come in and began again: 0.14 seconds were cut from the next
   word. After three such pauses it could say that the engine had stopped. The logs of the
   25 `#336` records hold 26 of these. In one of them the app gave the engine up, and
   sounds arrived for 13 more seconds.
3. **One listener cannot tell a slip from a mishearing.** By the sounds alone they are the
   same. So the rules that protect the reciter let four wrong letters in five pass, and
   still accused right words.
4. **The table of sounds divided 61 ayat wrongly.** In 31 of them 129 words were never
   judged. In the other 30, 365 words were judged by the sounds of their neighbours.
5. **`mushaf.json` had three misprints** (5:52:12, 11:13:3, 80:25:1), corrected against
   Tanzil's text.
6. **Two threads wrote one record.** A session ended while a poll was at work could keep
   the record from half a minute before.

### What changed

- One stream hears the whole session. A new one begins only in a silence, and only when
  the old one is long. Checked sample by sample against the recording, Al-Husary's 93:
  what the recognizer was not given is ten stretches between ayat, all of them silent, and
  nothing was given twice. Before, 1.5 seconds were played again at ten places.
- A word that was not heard right is put to a second model (Tilawa v5, 2.3 MB, in the
  app). Nothing turns red unless the second model, and the first one in a second hearing
  that starts elsewhere, find the same fault. `docs/CORE_LOGIC.md`, "Two listeners".
- `word_forms.txt` holds each right way to say each word: joined, and stopped on.
- The recognizer is a choice (`VoiceModel`). The two sizes of Tilawa v3 can be fetched in
  Settings. The app's own model stays the default.

### The numbers

The reciters are eight published ones, six of them plain (murattal) and two melodic
(mujawwad): surahs 1, 87 and 93 to 114 by six of them, and fifteen surahs by each of the
other two.

| | said right | `CORRECT` | `UNKNOWN` | `WRONG` | red, then taken back | mistakes | called `WRONG` | called `CORRECT` |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Plain, before | 5,041 | 97.6% | 2.1% | 16 | 15 | 674 | 72% | 1.8% |
| Plain, now | 5,041 | 98.5% | 1.5% | **0** | **0** | 674 | 73% | 1.3% |
| Melodic, before | 1,382 | 91.4% | 7.5% | 10 | 1 | 190 | 41% | 6.3% |
| Melodic, now | 1,382 | 91.2% | 8.3% | **0** | **0** | 190 | 33% | 3.7% |

"Before" is not the last build. It already asks the second model, and its table is
repaired; what differs is the stream and the last conditions for a red. With one listener
alone, on much the same recitation (6,401 words), 19 were `WRONG`, 5% of 313 mistakes
were caught, and 15% of them were called `CORRECT`.

The rules were made on these recordings. So here are others: 2:1-49, 36 and 55 by one
reciter, 19 and 18:1-39 by another, and 67 by six.

| | said right | `CORRECT` | `UNKNOWN` | `WRONG` | red, then taken back | mistakes | called `WRONG` | called `CORRECT` |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Plain, 97 minutes | 3,922 | 99.3% | 0.7% | **0** | 1 | 787 | 73% | 1.0% |
| Melodic, 29 minutes | 542 | 94.6% | 5.4% | **0** | 1 | 124 | 41% | 4.0% |

One rule was widened after the first run of these: two words were red for a second or two
because the reciter had gone back, and now they are not. `WRONG` was 0 before that too.
The two that are left stand next to a word that was changed in the text.

By kind, plain and held out: a letter more in the text 89% caught, another vowel 81%, a
long vowel for a short one 79%, another letter 72%, another word 43% and 12% shown as left
out.

Ordinary readers, held out: 138 clips from phones in which a Libyan reads 83:1-3, 1,794
words. 97.6% are `CORRECT`, 2.3% `UNKNOWN`, one is `WRONG` and one `SKIPPED`. Nobody has
labelled them. The larger model, on the untouched files, hears both as the app does.

Published recitations were part of what Tilawa was trained on, and these are among them.
Expect less from a voice it does not know, and from a noisy room.

### Tried, and not shipped

- *The two hearings must share one changed sound*, or *give the very same word*. The
  first left a false red and lost 12 of 371 mistakes, the second lost 72.
- *Count only changes that the recognizer heard too in the checker's answer.* It left
  both false reds of the melodic reciters and cost 7 of 76 mistakes.
- *Higher thresholds for the checker alone.* They lose more mistakes than false reds.
- *More than 5.5 seconds for the checker.* It was trained on less than four, and then
  called 2 of 7 right words wrong.
- *`CORRECT` when the checker is unsure and the second hearing hears the word right.* It
  would settle 51 of 115 undecided words, and no changed word. But the changes are in the
  text: the reciter said what the mushaf has. A model that knows the mushaf may hear a
  real slip as the right word, and these recordings cannot show that. It needs recordings
  of real mistakes.
- *The sounds of Tilawa's text in the first model's table.* That table must hold what
  that model reports, and it reports other marks.

### Not known

- What the second hearing costs on a phone. In the 25 `#336` records a poll worked for 30
  to 70 ms on 0.3 seconds of audio, so the four to seven seconds of a second hearing may
  take half a second. The app does it for one word in a poll, and for the rest in the
  next ones or in a silence. The checker takes at most three words in a poll.
- How it does with real slips. Every mistake above is a change in the text. A set of
  recordings with labelled mistakes would answer it (`QuranMB` is one, and gated).
- How the default model does in any of this.

### Also fixed

A test that did not notice its last word until somebody spoke again; a scan of every
verdict for every ayah at each poll; the history read from the disk at each step of a
slider in Settings; a first screen that did not say that there is nothing to listen with.

A word doubted because the reader went on into the next ayah without stopping; nine words
whose expected sounds end in a way that nobody says (88:4:3); an exception in every poll
of an ayah whose first words were not heard, which left the ayah unjudged for that poll;
the diagnostics that never showed "speech"; `word_alignment_parity`, which could not
fail; a download of a model that began again from nothing, and was never checked;
`quran.json`, now checked against its SHA-256 before a build uses it.

## An ayah's clean sessions, and a record read off the main thread (24 December)

Two things a memoriser asked for, and one the instruments needed.

**The report says an ayah's clean sessions in a row.** Under each ayah of the
ayah-by-ayah card, when the history knows it: consecutive sessions that *reached*
the ayah with at least one of its words decided right and none wrong. Three
prints "consolidated", in gold. The rules are the whole feature, because the
easy version of this number would lie:

- a session that judged no word at all is not recitation and is skipped whole;
- an ayah the model never heard right is evidence of nothing - it neither adds
  a pass nor breaks one (the model's silence is not the reciter's cleanliness);
- a wrong word breaks the streak to zero, from the share's `missed` as well as
  its counts;
- a share folded before the per-ayah counts existed breaks the chains of the
  ayat it is *known* to have reached - the record that could prove those
  sessions clean is gone - but can never add to one, so old history
  under-counts rather than over-counts;
- order comes from the shares' own clocks, so the caller's list order cannot
  change the answer.

Report-only: no verdict, no score, nothing the engine decides changes. The
durable share now keeps the record's own per-ayah counts (four slots, as
surahs carry them), written only when the fold knew them; shares whose records
are still on the phone are re-folded once so recent history counts from the
first open of a report. One session is one repetition: the record still carries
no within-session repeat, and spaced repetition still waits on that.

**The console reads a finished record off the main thread.** It parsed the
record's JSON during composition; it now reads on IO like the report, says it
is reading while it does, never flashes a previous record or the idle live
state (the record shown is always the one the route names, and going back to
LIVE drops it in the same frame), scopes the selected word to one record, and
warms the 2.7 MB phoneme table and the forms off the main thread the moment a
record opens - a first tap in a fresh process used to parse them on the spot.

**A red CI step says why, where every client can read it.** The run logs live
on a host this sandbox cannot reach, so a failed JVM step arrived as "exit code
1" and nothing else. It re-emits Kotlin compile errors and JUnit failure
messages as annotations now, keeping gradle's own status. This was built after
the first run of the new tests went red on one wrong expectation of mine - the
unattributable share in `PracticeSharesTest` reads two, not three, because it
changes nothing - and the reason was unreadable. The extract was proven by
feeding it a failing JUnit XML: it printed the assertion message as an error
annotation.

**Measured.** Harness, this sandbox: `python3 engine/replay/run_checks.py` -
0 failed, 8 skipped (the model-gated ones). CI on the branch: Measurement gate,
Alignment kernel (JVM, the seven new `PracticeSharesTest` cases among them),
APK build, identity verify, artifact upload - all green; release steps skipped
because it was dispatched, not pushed to main. **None of this has been on a
phone.**

## Phase 1 settlement refactor — shared second-listener settlement

The recognizer and second listener now share `PhonemeMapper.defend` and
`PhonemeMapper.settleSecond`. The session still owns the preference, waqf and
arrival facts; it publishes the returned advisory and applies charge capture,
lock, and persistence streak once for either listener. The retention block was
not changed. `SettleSecondTest.kt` pins the pure settlement fixtures, including
the 67:16:2 `NO_CHARGE` case and the 67:22:6 `ONSET_ONLY` case.

### Validation and limits

- **Red:** the source-only refactor at `ae553c7` was CI run `51724608262`. It
  failed the measurement gate because the old checks still looked for the
  removed VM-side guard blocks. That is the red half of the red/green sequence.
- **Green:** commit `9720db1`, CI run `51725077657`, passed the asset-backed
  measurement gate, JVM tests (including `SettleSecondTest.kt`), debug APK
  build, identity verification, and artifact upload. The final hardening and
  documentation commit is checked by the same PR #2 build.
- **Sandbox:** the 43 non-asset model-free checks passed with 0 failed and 0
  skipped when the asset-dependent `search_parity` was excluded. A full local
  run instead stopped at missing ignored `quran.json`; the pinned release
  download was blocked by the sandbox's network redirect. The eight
  model-gated checks remain skips, not passes. CI fetched the asset and ran the
  complete measurement gate.
- **Phone:** no adb, device, or new #406 reproduction has been obtained. The
  two words above are deterministic JVM fixtures and a device handoff, not a
  measured phone result. `docs/DEVICE_TESTS.md` item 5 remains device-unverified.

## Model swap hardening and simulation recheck (27 December)

Follow-up on PR #2 (`607b9cb`) restoring the missing pipeline doc update and hardening the
model choice end to end:

- `PracticeViewModel` imports the session identity helpers and runs `streamBegins()`
  immediately after `ear.startStream()`, before the identity gate. The latched model id is
  `@Volatile`; the header flush happens under the same monitor `stopRecite` takes, and a
  start cancelled while the engine loads closes any stream that load opened. Cancelled
  session files that cannot be deleted are logged.
- `Voice.choose` also accepts a `VoiceModel` internally so installing a replacement
  `RecogniserFactory` can be tested for swapping the recogniser at the next choose.
- Separate-vowel models keep a trailing letter waiting for its vowel across a stream reset
  (`LetterVowelJoiner`). Its unit stays at the front of every later `Heard` from that
  stream, so the growing-prefix contract used by the emission log holds.
- `SettleSecondTest` names drop the colons Kotlin rejects. `engine/sim/Cases.kt` deletes and
  restores the selected model's file rather than hardcoding Quran-Lab's, and adds a
  cancelled-during-engine-load case.

**Measured.** Sandbox and simulator, not a phone:

- `engine/.venv-replay/bin/python engine/replay/run_checks.py`: **45 passed, 0 failed, 8
  skipped** (the gated-model checks), 156 s. Fault injection made `session_stream`,
  `record_flush_guard`, and `two_witnesses` fail before restoration; `two_witnesses` also
  reports all 26 planted faults caught.
- `./android/gradlew -p android --offline assembleDebug testDebugUnitTest`: **170 tests,
  0 failed**, debug APK built. Fault injection made the new factory-swap and joiner tests
  fail before restoration.
- Simulation `engine/sim/run.sh check` (fake recogniser, virtual clock): all cases held for
  default Quran-Lab, `tilawa-v3-lite`, and `tilawa-v3-full`; the added cancellation case
  passed under all three and fails with the post-ensure close removed. `records` on
  the 12 `#354`–`#409` device records in `/tmp/opencode/dev409` replayed to:
  phone `{CORRECT=6586, SKIPPED=164, UNKNOWN=2183, WRONG=179}`, here
  `{CORRECT=6856, SKIPPED=132, UNKNOWN=2153, WRONG=183}`. That is replay output, not a new
  device count.
- **Measured negative, simulator only:** before the joiner fix, `-Dsim.model=tilawa-v3-lite`
  judged Al-Baqarah `6114 of 6115` words: `2:283:2` had `ucov=0.75` with `ں` missing at the
  4,000-symbol stream reset. The reset cleared the trailing letter that was waiting for its
  vowel. Carrying it only in the next result shifted the consumed index and still failed
  `6114 of 6115`; keeping it as a fixed prefix passed.
- **Device:** `adb devices` had no device. Nothing was installed; the phone remains on build
  `#409`. The PR branch was pushed only; nothing merged to `main`.

### Cancellation between engine ready and `sessionRan` (27 December, local)

Review found a remaining window: after the engine-ready check passed,
`stopRecite()` could increment `sessionGen` on another thread and clean up, then the
start coroutine set `sessionRan = true` without rechecking the generation. Stale
`sessionRan` then made a later stop write a record for a session that never ran.

The transition now rechecks `gen` and `sessionActive` under the same monitor
`stopRecite` holds and sets `sessionRan` inside that block. `session_stream.py` pins
the guarded transition.

**Measured locally, default model:**
- New simulation case `cancelling after the engine is ready` passes. With the
  transition checks disabled it fails (`sessionRan` stayed set, and a later stop left
  a session JSON), so the case can fail.
- `session_stream.py`, `record_flush_guard.py`, and `two_witnesses.py` pass. Removing
  the recheck from the transition makes `session_stream.py` fail.
- `./android/gradlew -p android --offline compileDebugKotlin testDebugUnitTest`:
  **170 tests, 0 failed**.
- The attached emulator was not touched.
