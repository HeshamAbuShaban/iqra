# Core logic — how this app works, and how far it gets

This document tells you what the app does at each step. Use simple words on
purpose. Short sentences help a new reader, and they help a repairer find the
defect. When you change the code, change this document.

The words follow ASD-STE100 in most places. You write short sentences. You use
one idea in each sentence. You use the active voice. You use approved words,
such as `make`, `use`, `show`, `find`, `keep`, `stop`. You do not use words such
as `utilize`, `commence`, `subsequent` or `facilitate`. Some technical words do
not have a simple alternative. Those words stay. That is why this document is
"80% of the way" and not 100%.

---

## The goal of the app

The app teaches Quran recitation. It listens to you. It finds the word you
recite. It compares that word with correct phonemes. Then it shows you the
result, word by word.

There is one rule that controls everything:

> **A verdict is an accusation.**

When the app marks a word WRONG, it says to you: you made a mistake. The app
must not say this when it is not true. A wrong verdict from bad data is worse
than no verdict. There are six states of a word:

| State | What it means | How the app shows it |
|---|---|---|
| `CORRECT` | The app heard the word. The word agrees with the expected phonemes. | Normal ink |
| `WRONG` | The app heard the word. The word does not agree. The app has enough evidence. | Red |
| `SKIPPED` | The app has no evidence for the word. It does not accuse. | Muted |
| `UNKNOWN` | The app has no verdict. It does not accuse. | Muted |
| `ADVISORY` | The engine has a note. It does not accuse. | Amber (muted in hide mode) |
| `EXTRA` | Not in use. The aligner does not report it. | - |

### Why `EXTRA` is not in use, in one paragraph

`PhonemeMapper.align` returns `List(expected.wordCount)` — one status per
**expected** word. The output array is indexed by the words the ayah is known to
contain, so an emission that matches nothing has nowhere to go: CTC forces it
onto the nearest expected word, where it becomes `WRONG`. There is no free-running
text hypothesis anywhere in the pipeline (`res.symbols` are phoneme/token ids),
so the app cannot name a word the reciter said that is not in the ayah, and
guessing would be worse than silence.

Detecting *unmatched speech* instead — VAD-positive audio arriving where no
expected word was active — is technically possible, but it would be a new
accusation surface with no real recitation behind it. A false positive reads to a
reciter as "you said something wrong", and shipping that untested would be the
opposite of this app's purpose. It needs a labelled corpus of real recitations
first. The honest state is the current one: the app says what it heard, and
nothing more.

Two states show the absence of a verdict: `SKIPPED` and `UNKNOWN`. Keep them
out of any count of judged words.

---

## Step 1 — Detect

The app listens to the microphone. It reads a growing buffer. The reader reads
only the samples nobody has read before.

The loop does this on each pass:

1. Wait for the next poll.
2. Read the new samples.
3. Test the samples for silence.
4. Let the VAD (Voice Activity Detector) test the samples.
5. Feed the samples to the recognizer, or drop them.

The app measures the silence threshold from your room. It does this one time at
the start of a session. It samples the ambient noise, then uses three times that
level. A fixed threshold hurts quiet microphones.

When the gate closes, no audio goes to the recognizer. The app counts those
passes, and it reports them. A session with a closed gate and a session with a
full gate look the same without that count.

**Declared time between polls:** 250 ms.

**Measured time between polls:** the loop takes longer than 250 ms. Each pass
also accepts audio, decodes it, aligns it, and writes the screen state. On one
1,428-second session the app measured a median of 563 ms.

This matters. Any constant that thinks in seconds must use the measured rate,
not the declared rate. Wrong-latch and words-per-minute both do this now. The
session record carries both numbers, so a reader can tell which rate was in
force.

### What can fail here

- The audio ring holds more samples than the app can use. If you pause for too
  long, the ring loses audio. The app resyncs to the present time. It does not
  feed a gap of unrelated audio to the recognizer.
- The recognizer gets audio, but it makes no tokens. The app watches for this.
  It makes one recovery attempt each ten seconds. After the last attempt, it
  says that the decoder has failed. It does not loop a recovery that cannot
  work.

---

## Step 2 — Decode

The app sends audio to a Zipformer speech model. The model writes phoneme
symbols. The app keeps a list of those symbols, one entry per emission.

The app recycles the model stream on each lock move. It keeps a tail of recent
audio, and it replays that tail into the new stream. This bounds the list
length, and it keeps the context across the move.

The re-fed tail is decoded and discarded. Its symbols are not new evidence: the
old stream already logged that audio, and re-logging a second, mangled decode of
it put 273 duplicate symbols over 35 moves into a 212-second record. The next
ayah's arrival is recorded after the append, so the re-decoded tail cannot head
the next window.

Draining at the move only catches the tail tokens ready at that instant. The
streaming encoder's lookahead emits the trailing ones on later polls, once fresh
audio arrives. Measured on the #393 record: 1408 logged emissions against 1329
from a raw replay, 154 device-only symbols over 29 moves, including a duplicate
of `67:6`'s opening. Each new stream therefore keeps a timestamp cutoff at the
re-fed tail duration minus one 40 ms frame; `withoutReplayedTail` drops every
later token stamped below it. On the #393 audio a 42.5 s replay of the reset
point gave 426 tokens against 423 for the reference with no duplicate block
(threshold 1.44 kept the duplicate; 1.50 dropped a genuine `فِ`). Rejecting a
re-decode removes knowledge, never adds it. Gated in
`evidence_window_parity.py`.

The app uses one counter for the symbols it has consumed. That counter is
cleared each time the stream resets. Do not compare a count from one stream
with a count from another stream. Do not clear that counter in `endSession`:
a page jump clears the stream, and `endSession` runs on every jump.

### What can fail here

A reset with a stale counter makes the app read the same symbols again, or read
none. The symptom is a session record with `evaluatedWords` at zero, or with a
large number of words that have no audio window. Real measured sessions show
two faults from this class:

- Before the per-stream fix: a 302-second session that recorded 11,408 words
  with no audio window, and 922 empty windows.
- After the fix: zero and zero, on six device sessions.

In a fourth session (1,428 s, 106 lock moves, 28,000 audio frames), the counter
returns: 2,501 words with no window, across 212 windows. The fault scales with
the length of the session. This is open. See `STATUS.md`.

---

## Step 3 — Judge

The app has a table of expected phonemes for each ayah. It has a table that
says which phonemes belong to which word. It aligns the emitted phonemes to the
expected phonemes. Then it gives a verdict to each word.

The alignment uses a DP (Dynamic Program) that finds the best match. It is
unbanded, so it can move a symbol any distance. It uses affine gaps, so one
deleted word costs less than many wrong sounds. That keeps a skipped word from
becoming a red word.

The table holds one realization per ayah: a stop at each ayah end, a join
everywhere inside. The mushaf carries 9,950 mid-ayah stop marks, across 3,970
ayat. The app cannot represent both realizations, and stopping is legal, so
the app must not accuse at a mark.

### The three rules that protect you

**1. A word must be heard before it can be wrong, and the contradiction must be scored.**
A word is WRONG only when the app heard at least 80% of that word's own units.
Below that level, a contradiction gives `UNKNOWN`. That number comes from 20
Al-Dosari surahs (34,059 CORRECT, 1,454 WRONG).

Hearing is not enough on its own. A WRONG also needs at least one contradicted
**scored** unit - a consonant the engine can fairly grade. Madd length, the
idgham merge material (`۾۾۾`), the marked qalqalah form and ghunnah are
**advisory** units: the table asserts one form and the reciter may lawfully
choose another, or the recogniser may lose the colour without the word being
wrong. An advisory contradiction still marks the word as *uttered* (so it is
not read as `SKIPPED`), but it can never be the reason a word is red. This is
the general rule; the per-class madd and qalqalah guards below are its older,
narrower form and stay for records from builds that predate it. On the #336
device records the scored rule removes 24 WRONG words and adds none; the
measured cases and the negative coverage sweep are in `docs/STATUS.md`.

**2. A madd length is never an accusation.**
The register lists 51,395 madd sites. 9,706 of them let you choose the length.
41,543 are fixed at 2. 146 are fixed at 6. When the length is free, all lengths
of the same madd bearer match. The setting `Madd length` controls this.
Turning it off makes a length accusable, and it is for measurement only.

There is a second madd guard, and it is not a setting. Matching lengths still
charges a word when the reciter chose a legal NON-elongated realisation the
table does not assert - the table stores one length, the reciter is free to hold
another. On the user's #336 device records that was 13 of 67 charged
substitutions (surah 9, 17->18, 67, 18-22 November), every one a false
accusation. When a word's FIRST contradiction sits on a free-choice madd bearer,
the app removes the blame and writes a `MADD_FREE` note. Same shape as the
optional-final guard: blame removed, never added.

**2b. A conjunction waw is the same word at either length.**
The table writes the conjunction at two lengths for the same word: 18:52 is
`وَجَعَلْنَا`, 18:32 is `وووَجَعَلْنَا`; 2:4 is `وَللَذِينَ`, 6:114 is
`وووَللَذِينَ`. Both spellings are units of the recogniser's own alphabet. The
equivalence is applied AFTER the traceback, not inside it: a word is upgraded to
`CORRECT` only when every charge it has is that conjunction length, on the
word's first unit, and every other unit was heard. Letting the pair match inside
the DP removed the same corpus accusations but shifted the path and produced
**5 new WRONGs** on the phone's own judged windows in words with no conjunction
(18:19:22, 18:44:2, 67:9:6, 18:28:8). Measured on the reference corpus: WRONG
21 -> 13, CORRECT 2,214 -> 2,224, no new WRONG. On the phone's judged windows:
10 WRONG -> CORRECT, 17 UNKNOWN -> CORRECT, no new WRONG, no lost CORRECT. The
2-run `ووَ` is deliberately NOT in that class - it is the geminate in
`بِقُووَتِ`, `عَدُووَ` and `تَطَووَعَ`, and equating it to the short form would
hide a real length error. The 3-run form is still advisory, so a contradiction
on it demotes to `UNKNOWN` and can never accuse. Checked by
`waw_conj_parity`.

**Qalqalah form is not an accusation.**
The table asserts the MARKED qalqalah unit (a letter carrying U+0687, e.g.
`قڇ`/`بڇ`/`جڇ`/`دڇ`/`طڇ`). The recogniser often answers with the SAME letter's
plain vowelled form. Measured on the reference corpus (`tajweed_sites.py`): 59
of 2,115 charges are this exact shape, zero are added; the 68 attributed sites
are in `docs/TAJWEED_AND_MEMORISATION.md` §8.2. When EVERY contradiction in a
word is a charged unit whose expectation is a marked qalqalah unit and the
emission that answered it carries the same letter body WITHOUT the mark, the
app removes the blame and writes a `QALQALAH_FORM` note. A different letter
body still accuses; ANY other substitution still accuses. Behind the consumed
setting `Qalqalah form` (`recNoQalqalahForm`, default true); turning it off
restores ordinary substitution accusation for measurement. Checked by
`qalqalah_form_parity`. Same family shape: blame removed, never added.

**3. A stop at a mark is not an accusation.**
When a word begins after a mark, and the mismatch sits on that word's first
unit, the app removes the blame. It writes an advisory instead.

There is one more rule for words whose final letter need not be said. 3,559
mushaf words end in `U+06DF`, 1,733 in `U+06E2`, and 1,667 in `U+06ED`. Those
marks let the final letter go unsaid. When the mismatch sits on the last unit,
the app removes the blame there too. This is not a setting. It is a fact about
the text.

Both guards remove blame. Neither adds blame. This is deliberate. A guard that
could accuse is a new false accuser.

**A lone onset disagreement is not an accusation.**
When a word's ONLY contradiction is its first unit - `wrongAtWordStart`,
exactly one substituted unit, and no missed unit - the app changes WRONG to
UNKNOWN and writes an `ONSET_ONLY` advisory. A later contradiction, a second
substitution or a missed unit still accuses. The guard has no setting: the
recogniser cannot distinguish a weak, clipped or carried-over first sound from
a wrong one. The user confirmed `67:15:9` (`مَنَاكِبِهَا`) was recited correctly
after three `#384` sessions charged only its opening unit with three different
heard tokens while the other six units matched every time. Across 39 device
records, 175 of 526 WRONGs fit this condition (124 distinct words); all 175 had
one substitution and no missed unit. On `#393` the word was already UNKNOWN,
and that build does not yet carry this guard. The trade-off is explicit: a real
mistake only on a word's first sound becomes UNKNOWN rather than WRONG. Checked
by `onset_only_parity`.

### The advisory channel

The engine can see things it cannot judge. It writes a note for each of those
things. Advisories never accuse. They never advance the mistake count, never
paint red, and never show up in hide mode.

| Kind | What it says |
|---|---|
| `MISSED_RULING_POSSIBLE` | A legal stop may have occurred, and the engine cannot model the join. |
| `UNMODELLED_FINAL` | The word ends in a letter that need not be said. |
| `MADD_FREE` | The word holds a free-choice elongation the table fixes at one length. |
| `QALQALAH_FORM` | A marked qalqalah was answered by the same letter's plain form; not accused. |
| `ONSET_ONLY` | The word's only contradiction is its opening unit; the rest matched, so it is not accused. |
| `UNANCHORED_AUDIO` | No previous ayah anchors the window, so its leading audio cannot be attributed. |
| `NO_AUDIO_WINDOW` | The engine had no audio for the word. |
| `LOW_EVIDENCE` | The engine heard a contradiction, but it does not have enough evidence. |
| `DECODER_STARVATION` | The audio stream reset before the engine heard the word. |
| `UNSUPPORTED_REALISATION` | Not in use. No code writes it. |

Count advisories by their shape. A per-frame condition (a word with weak audio
stays weak) counts one time per word. A per-event condition (a reset happens)
counts each event. Count both shapes, and never count frames.

### The confidence bridge

Every verdict above is a hard symbol comparison: the engine knows which phonemes
it heard, not how sure it was. `sherpa-onnx`'s streaming CTC binding cannot
supply that certainty either - it returns an empty `ys_probs`, so
`wordProb` is permanently `-1` and `conf < 0.5` was true for every word.

The graph itself is not blind. `engine/replay/ctc_frames.py` runs the shipped
ONNX model directly and reads its `log_probs`, using sherpa's own fbank frames
from `OnlineStream.get_frames`. The streaming contract comes from the model
metadata, not from a guess: `T = 61` frames per call, `decode_chunk_len = 48`
advanced per call, with `processed_lens` carried as model state (it is a
cursor, not a chunk length). `tokens.txt` is **not** sorted by id - `<blank>`
is id 250 and line 1 - so the id-to-symbol map is built from the second column,
never from line order.

This is a measurement tool, not a verdict input. It has now measured its own
limit. On the 13 residual corpus accusations, the model gives the expected
token 1.3e-4 or less at the heard token's peak on all 11 onset charges, while
the same word's other units sit at 0.74-1.00. A learner's real substitution has
the same shape, so a threshold on p(expected) would demote true errors with
false ones. Confidence can describe the engine; it cannot decide between a
false accusation and a true one, and no threshold has shipped.

The residual is positional: 11 of the 13 are the first unit of the ayah's first
word, where the expected token is absent or marginal. The honest candidate is
an `UNKNOWN` boundary on that unit, never `CORRECT`; it is unshipped pending
device labels, because it would demote every such device charge, real or not.
See `STATUS.md`, 10 December.

`ctc_parity` is the guard: it demands the exact token stream sherpa produces on
two real clips (`112.raw` and `103.raw`), and it fails if the map, the cursor or
the frame grid drifts.

### What can fail here

If the table is wrong, every reciter is accused. The app's own reference
reciter is accused on a small number of words, measured over 114 surahs. Each
of those words is either a table fault or a real limit. See `STATUS.md`.

---

## Step 4 — Move

The app moves a lock. The lock points at the ayah you are reciting. The page
follows the lock.

The lock moves forward when the next ayah has coverage of at least 0.60. If
the coverage is between 0.60 and 0.85, the move needs two or three passes.
Coverage at 0.85 or more moves the lock at once.

The lock moves back when the previous ayah has high coverage, the lock has low
coverage, and no forward move is possible.

There are two escapes, for states the gates above cannot leave:

| Escape | When it fires | What it does |
|---|---|---|
| Pinned-lock | Coverage is high here, and no branch can fire. The lock has been still for a set time. | Advances one ayah. |
| Long jump | You skipped ahead. Coverage of the next ayah is low, coverage here is low, and an ayah ahead has coverage at 0.92 or more. | Moves to that ayah. |

Both escapes are measured states, not guesses. Before the pinned-lock escape
existed, surah 55 could not pass ayah 63.

### Repeat practice

The long-press sheet can pin one ayah and repeat it a set number of times. The
counter is credited per **pass**, not per poll. The old rule decremented when
`lockedAyah >= target`; `startRepeat` anchors the lock TO the target, so that
was already true on the first poll and the count drained without a recitation.
The opposite rule (`>` only) never fires for the reciter the feature exists
for: they repeat the same ayah, so the lock never leaves it.

A pass is complete when the lock has actually moved past the target (the lock
only advances on heard coverage), or when the target's **current slice** -
audio since the last rebase, not the ayah's wide window - reaches the same
0.60 the lock uses to say an ayah is under way, **and** the newest emission is
charged to the ayah's last word. Coverage alone is not an ending: a reciter
sixty percent through the ayah would be reset mid-pass, and the reset cuts the
remaining words into the next pass. After each count the slice and the
recogniser stream are reset, and a `repeatAwaitingPass` latch keeps the coverage
that finished the previous pass from counting again. A repeat does not re-judge:
verdicts stay final for the session, and the pass only moves the lock back so
the reciter can say it again.

### The boundaries

A session can cover one surah or two. When you finish a surah, the app hands
off to the next surah. The handoff needs evidence that you finished the surah
that you leave. It also needs a streak of passes, like the forward move.

"Finished" has two accepted proofs, either of which is sufficient: the last
ayah's own phoneme window covers at least 0.85, **or** every word the mushaf
gives that ayah carries a terminal verdict (`CORRECT` or `WRONG`) in this
session. The second exists because the measured 1:7 had every word decided
while its window coverage stayed near 0.41, so a coverage-only gate could never
hand off and left the lock stranded on the surah's last ayah. `SKIPPED` and
`UNKNOWN` are non-verdicts and never count as completion.

The boundary for a handoff is the **last ayah of the surah**. It is not the
last ayah on the page.

The page may show the next surah before the lock moves, but only when that
surah's opening covers at least 0.50 for three consecutive frames. The earlier
0.25 threshold was below the noise floor between neighbouring surahs: it turned
the page 42 s early, and the reciter had to swipe back twice. A finger-driven
page turn now pins the page. The pin releases only when the engine's target
moves beyond both the pinned page and the page it already wanted when the pin
was set; a jump, anchor, handoff or new session clears it through
`sessionEpoch`. Swiping back onto a page of the current surah also cancels an
armed intent handoff, because that swipe withdraws the intent.

A page boundary must never end a surah. Measured on your own session: the lock
left surah 18 at ayah 27 and went to 19:1 while you were still inside surah 18.
It came back to 18:28 twenty seconds later. An earlier session did the same at
2:164. Both sessions skipped ayat.

The lock can also stand on the wrong surah on a multi-surah page. Measured on
the page-602 walk (surahs 106/107/108 on one page): a sibling surah recited
first left the lock on 106:1 for 35 seconds, then it drifted into 106:2–4 on
stale windows. The **sibling escape** now moves the scope: a surah visible on
the standing page whose *opening ayah* covers at least 0.85 of the audio just
heard (the last 120 phoneme symbols), leading the standing ayah's own coverage
by at least 0.35, held for three consecutive frames, becomes the lock's surah.
Ported from `page_scope_escape.py`, which found zero false escapes on ten other
records. Verdicts never change — only the surah does.

### What can fail here

The long jump can skip one ayah. Measured twice in one session: 18:65 to 18:67,
which skips 18:66, and 18:91 to 18:93, which skips 18:92. Both moves fired with
the next ayah at coverage 0.50, and a mid-page jump on the page-602 walk skipped
short 107:2 entirely — its words retired UNKNOWN because the lock moved on and
nobody re-judged them. The **jump catch-up** now stamps the skipped ayah's
arrival (the slice end is the one position the engine knows it passed that
ayah) and re-judges it against its OWN evidence window — the same window the
paint step reads, not the lock's slice — promoting only words whose every unit
matched: it can turn an UNKNOWN green, it cannot invent a red. Across a jump
of more than one ayah only the first skipped ayah gets a non-empty window; the
rest stay UNKNOWN, which is the truth the engine holds. Gated in
`jump_rejudge_parity.py`, which also keeps the promotion all-of-word and the
catch-up CORRECT-only.

---

## Step 5 — Paint

The app paints each mushaf word with the color of its verdict.

The reader paints a page image. It puts a box over each word. It reads the
verdict for that word, and it applies a style.

There are three things to keep true:

1. Red is only for `WRONG`.
2. `SKIPPED` and `UNKNOWN` are muted.
3. An advisory is amber, and it does not show in hide mode.

The live recitation screen shows how many words were judged out of the scope's
total, with a thin progress bar. The count is terminal verdicts from the
durable archive filtered to the chosen scope; a zero denominator draws zero
progress rather than dividing by zero.

The advisory mark must not show on a masked word. It would show which word the
engine had a note about.

### The marker follows the reciter

The standing word is a position, not a verdict and not a clock. It has its own
per-ayah cursor, `heardWordOf`, written from the alignment's own `emitWord` -
the expected word each emission was actually charged to. Its time is kept in
session seconds, so a stream reset cannot make an old position look newer.

Each pass, the marker stands on the word the newest emission reached. A pause
holds it there; a repeat moves it back; the next ayah's voice moves it forward
even before the lock does. A word the engine charged entirely with
substitutions still counts as reached: the marker says where the voice is, not
which words the engine likes.

The verdict walk and the engine's `timedKey` remain as fallbacks for a session
with no position evidence. `timedKey` may only speak for the locked ayah - it
is one ayah's alignment, so it cannot move the marker across a boundary. The
tracker is dropped with the evidence anchors it indexes: a session clear, a
surah change, the retention prune, a backward lock move, and any reset of the
stream clock. `standing_word.py` holds the decision table and each of those
drop points.

The state colour is not the glyph. The page image prints the word, so a fill
drawn over it dims the letters; painting the glyph in the hue itself made the
word read at night and vanish by day (gold on parchment is 1.75:1). The glyph
stays `onSurface` in both themes and the state lives in the wash. The standing
word and the recitation word also get a 2dp outline, which is visible without
touching the letters. Day ink is the night hue darkened by one factor (0.58)
to clear 4.5:1 on the cream mat; `reader_ink_parity.py` measures all four
state inks on both pages and pins the outline.

The reader's chrome is the picked theme's, not a fixed palette. Its accent and
gold are `readableInk(themeCols.accent/gold)`, moved toward black or white only
as far as the page needs to clear 4.5:1: the Recite control, the header mark
and the standing word all follow the theme, so Ink and Silver's blue and
Parchment's gold do not arrive as NightGarden teal. The system bars are
transparent over the window background, so the reader reports its own day or
night paper up and the window paints that behind the bars, flipping the icons
with it; on exit it hands them back to the app theme. `reader_chrome_parity.py`
pins that wiring and the Find sheet - a page, a surah, an ayah reference, or a
word in one field - which replaced the unsearchable three-dropdown "Move to"
dialog.

### A verdict is final for the session

CORRECT is final: once a word is heard with every unit matched, nothing in the
session takes it back. WRONG can be acquitted: if a later poll produces CORRECT
(every unit matched), the word is cleared and the accusation is withdrawn.
SKIPPED and UNKNOWN can never revoke a terminal verdict. The engine keeps
verdicts (the paint map is seeded from the retained verdicts every poll and
pruned only to the lock ± 2 to bound memory), the record keeps them
(`archiveVerdict`), and the reader keeps its own copy so the colour survives
even that prune. The locked ayah used to be provisional — a frame with no
evidence could delete a verdict already earned — but the painter prefers the
engine's live map over the reader's record, so every deletion was a green word
going grey again: the "paint and unpaint" reported on the phone. The acquittal
avoids that defect because only CORRECT — a terminal verdict with the strongest
possible evidence — can override WRONG. The record keeps both decisions: `wt`
is when the word first earned a terminal verdict, `wa` is when a later CORRECT
withdrew a WRONG. The console timeline gets a point for each, so the green word
has its own time rather than inheriting the red one's.

The ayah being recited next is judged while it is being recited. The lock only
moves at 60% coverage of its target, so waiting for the lock - which the
"never visited" window rule did - meant a whole ayah coloured in one batch
after the reciter had finished it. So `ayahObs` serves the next ayah before
its own arrival exists - but against its own audio, and only its own. The
first version of this anchored the next window on the lock's arrival, which
while the reciter is still inside that ayah is the CURRENT speech; the next
ayah's words matched it, and because a verdict is final the spurious colours
stuck. The device report: "words ahead flash to my current recitation,
sometimes they match the current, more often they don't". The window's left
edge is now raised to `lockedSpeechEnd`, the end of the locked ayah's matched
speech as its own alignment placed it - measured from the SERVED window,
since `emitWord` indexes that, and short by the trim if measured from the raw
start - and the window refuses until that end is known and real audio exists
past it. The untrimmed fallback window, which exists to unseat a trim that
starved an ayah's opening, is gated to visited ayat for the same reason: for
the ahead ayah the wide window IS the flash. A WRONG claim is still only made
for the ayah the lock holds: red ahead of the lock arrives the normal way,
when the lock does. Gated by `ahead_window_parity.py` (six injections red).

The wide window carries its own risk, and the risk is measured now. It
reaches back into the previous ayah's own audio, and the DP will seat this
ayah's opening words there when they fit better than the truth. Over the
phone's three sessions of 19 October, re-judged with the app's own alignment
(545 recorded verdicts reproduced, the arrival and span maps reproduced
exactly), the wide window for 3:118 was 136 symbols of which 80 were 3:117's
own audio, 40 of them charged to 3:118's words 0-9, and four of that
session's sixteen WRONG verdicts were pure borrow charges. A whole-window
borrow test was written, measured and REJECTED: it fired in 621 of 621 guard
firings — the guard can only fire when the trim moved the edge, which is
exactly when the wide window reaches back — so it turned the fallback off,
removing 4 to 6 accusations and costing 25 sound CORRECT verdicts. The wide
window is therefore unchanged, and the borrow test PER WORD — does the
emission charged to this word lie before the previous ayah's recorded span
end — is the next shape to try.

The reader drops its copy exactly where the engine clears its retained
verdicts — a new surah, a jump, an anchor, a new recitation — which the engine
publishes as a session epoch. Teardown is deliberately not one of those: it
clears the paint map only, so stopping a recitation no longer wipes the page.
The Hide toggle persists across visits (`ReaderPrefs`), so a memoriser returns
to the same mode. Gated by `session_epoch_parity.py`.

The live list paints the same verdicts. It takes its words from the mushaf, and
it uses the same word index as the verdict maps. A whitespace split of the
uthmani text does not agree with that index. The mushaf prints `بَعْدَ مَا` as
one word across a space. A split moved every word after that point by one, so
the app painted the wrong word. Use `vm.standWordsFor(ayah)`.

### What can fail here

If the two word indexes disagree, the app paints the wrong word. This is the
failure the app most exists to prevent.

---

## Step 6 — Record

The app writes a record for each session. The record is the evidence for
everything above. A record that lies is worse than no record.

The record holds:

| Field group | What it holds |
|---|---|
| Header | Start time, flush time, surahs, lock, generation, words-per-minute |
| `counters` | Moves, reversals, polls, words evaluated, words judged, words with no window, empty windows, unjudgeable ayat |
| `words` | Every word the archive holds, with its verdict. A WRONG word also carries `wu`: the fraction of its own units at which the contradiction began, 0..1000 — first unit 0, last unit 1000 on `"v":2` records; v1 records carry only the binary 0/1000, where 1000 means "past the first unit". Without that field the app cannot say WHY a word was accused, and it cannot be argued with. Newer builds also carry the kind split on a WRONG row: `wsub` units answered with a different sound, `wmiss` answered with nothing, of `wunits` own units — derived from the same traceback as the verdict, so the two cannot disagree (`mistake_kind_parity`). A CORRECT row that was earlier WRONG also carries `wa`, the acquittal's clock; `wt` stays the time of the accusation it withdrew. |
| `ayahStatus` | Per-ayah counts, including `SKIPPED` and `CORRECT`, and `words`: how many words that ayah was expected to have. Without the denominator the report can only print a bare judged count, and "did I finish the scope" is a question only a denominator can answer. It excludes the verse-end marker, because the mushaf appends the ayah number to the last word and that is not a word anyone said — the live counter excludes it too, so the two can never disagree by one per ayah. |
| `advisories` | The engine's notes, by kind and count |
| `frames` | The policy state at each poll. Each row carries the surah (`s`) as well as the ayah, because ayah numbers repeat across a handoff; the report's pass read splits on both. |
| `emissions`, `arrivals`, `spans` | The retained phoneme stream, each ayah's absolute arrival index, and the span end each ayah's own alignment placed. Arrivals rebuild the raw window; spans rebuild the trimmed one — the two together let a replay reproduce the exact window every verdict was judged against, the evidence the read-back needs to name a charge. |
| `emMs` | When each retained emission arrived, poll-granular, on `wt`'s clock. With `wt` it splits a late colour into engine time (symbols arriving late) and paint time (decided in time, drawn late) — the ambiguity behind the 2.65s floor. One entry per retained emission, trimmed and cleared in lockstep with the stream. |
| `audioFile`, `audioStartMs`, `audioSamples` | The session's own audio (build 260 on): a WAV beside the record, mono 16 kHz 16-bit, continuous where the recogniser's ring keeps only 30 s. `audioStartMs` is the wall time of the WAV's FIRST sample on the record's clock, so sample n sits at `audioStartMs - startedAt + n/rate` and any verdict can be heard. Local only, never uploaded; deleted with its record. Absent on older records — no audio was kept. |
| `diagTail` | Lock moves, handoffs, and engine notes |
| `thresholds` | The thresholds that were in force |
| `pollSec`, `declaredPollSec` | The rate the loop delivered, and the rate it asked for |

The report's consolidation line ("N passes · the last was clean") is read from
the record at display time, not stored. A pass is a maximal run of frames on
the same surah and ayah, so a handoff that reuses ayah 1 does not join 2:1 and
3:1 into one visit. A word is dated by `wa` when it was acquitted and by `wt`
otherwise, so a green word lands in the pass that fixed it. A visit with no
judged word inside it is **not** called clean: that is absence of evidence, not
a clean pass. A repeat of one ayah without a lock move is still one span,
because the frame ring has no per-pass event; the counts do not claim more
than the record knows.

The engine writes the record every 25 polls and once at the end. A record that
is written after teardown would rewrite a good record with reset counters. The
end write happens before the teardown.

The end write runs only for a session that actually ran (`sessionRan`). It used
to be unconditional, and the write's own guards (`!ended && …`) can never stop
an ended=true write — so a page jump with no session running flushed a
zero-identity corpse onto the device: `s-0-0-#<code>.json`, `startedAt` 0,
`surahStart` 0, empty rings, `ended:true`, with `surahNow`/`lockNow` reporting
wherever the reader happened to stand. The session list counted it as a
session; it sat beside nine real records, found 17 October. The start header is
written after the counters, the frame ring and the generation were reset, so a
crash in a session's first seconds leaves a file about *this* session — before,
the header held the previous session's frame tail and counters under the new
session's name.

### Three rules for the record

**1. Only the next session clears a session.**
Counters live from one start to the next start. `endSession` used to clear them.
`endSession` also runs on every page jump, so browsing after a recitation wiped
the counters of the record still open. The record then showed 322 CORRECT words
next to 0 judged words and 0 moves. Clear them in `startRecite` only.

**2. A re-fold must be able to undo itself.**
The app rewrites the record during the session. Each rewrite replaces the old
numbers. The app must store the old numbers so it can subtract them. It stores
them for sessions, correct, wrong, skipped, unknown, ayat, hard words — and it
did not store them for per-surah rows. A ten-minute session therefore inflated
its per-surah totals about 24 times, while the headline numbers stayed correct.
The screen showed one number above another number that disagreed with it.

**3. "No data" and "zero" are different claims.**
A session that judged nothing has no accuracy. A session that judged words and
got all of them wrong has an accuracy of 0.00. If both encode as 0, the trend
chart drops a failed session, and the "up or down on your last session" line
loses its comparison. The app encodes `-1` for no data and `0` for zero.

### What can fail here

Any counter that one path clears and a sibling path does not clear. That class
of fault produced the self-contradicting record above. `resetSessionCounters`
now clears the siblings too: `consecutiveRetreats` and `noiseFloor`.

A write path that is not conditional on the session having run. The guards
inside `flushSessionRecord` cover only the timer path; the end path's
condition lives at its single call site in `stopRecite`, and `sessionRan` —
not `_recording` — is the predicate: a mic-start failure never sets
`_recording` but must still leave a record. `record_flush_guard.py` pins the
condition and the header ordering.

---

## Pausing

Pause is not the opposite of reciting. It is not End with a delay, and it is not
a flag on the screen.

**Pause used to call `stopRecite("paused")` — the same call as End.** So tapping
it flushed the record, released the `AudioRecord`, closed the decoder, and the
auto-finish took the reciter to the session report. It could not be undone:
`startRecite` refuses to run twice, and the archive had already been cleared on
the way in.

There is no recorder-level pause to reach for instead. `AudioRecorder` offers
`start`/`stop`/`reset` and nothing between them. `stop()` **releases** the
`AudioRecord`, and `start()` calls `reset()`, which rewinds the absolute sample
cursor to zero while `fedAbs` keeps its old value — so `readSince` returns null
on every poll, for ever. A stop/start pause is not slow, it is broken.

The VAD cannot simply be deafened: sherpa-onnx has no `SetThreshold`, and
`noiseFloor` cannot help, because the gate is `quiet && vadSilent != false` — a
Silero speech detection opens it however high the floor is.

So pause is enforced at the one seam that can carry it: **the poll loop's
handoff to the recogniser.** Three rules make it safe:

1. **The recorder keeps running.** The loop keeps ticking and the ring keeps
   filling, which is what lets the session survive a pause at all.
2. **The check sits above the starvation watchdog**, which is gated on
   `fedThisFrame`. One line lower and a long pause would trip the `idleSec >= 4`
   reset loop, stamp `DECODER_STARVATION`, and escalate to "Voice decoder stopped
   responding" — manufacturing an engine fault out of the reciter's thumb.
3. **`gateClosedFrames` is not incremented.** `endSession` reports it as
   `gateClosed`, where it means "the room was too quiet and the engine dropped
   it". Counting a deliberate pause there makes a report accuse the reader of a
   fault they chose.

It is read-only with respect to session state: `sessionActive`, `sessionGen`,
`lockedAyah`, the archive and the per-word statuses are all untouched, so a
pause cannot cost a verdict already earned.

**And the screen has to say so.** The engine genuinely is still listening — that
is the design — so `micLevel()` keeps returning real levels and the
engine-derived states keep reporting normally. A pause that only stopped
judging left the status line reading "Listening" with a wave still undulating,
which is the reciter being told the opposite of the truth by the one screen
they were looking at. `LiveState.Paused` therefore outranks the engine states,
and the amplitude reads zero rather than a real level. `pause_scope_report`
holds all of this in place.

---

## The scope is a boundary, and `0` is not a scope

ChooseScreen sends `count = 0` for "The whole surah" — the chip it opens on.
`startAyah until startAyah + 0` is an **empty range**: no ayat, a denominator of
zero, and `scopeAyahs.last()` in the auto-finish throwing `NoSuchElementException`
on the first frame. The default option crashed the screen before it drew.

So `0` is resolved once, on entry, to "to the end of the surah", and every
downstream use reads the resolved `scopeCount`. Both bounds are clamped, because
the same screen is reachable from a restored `rememberSaveable` count.

Numerator and denominator are then drawn from the same set of ayat, and the
numerator is clamped to the denominator. A count can never exceed the number it
is a fraction of.

---

## What the app has achieved, and what it has not

### Achieved, measured

| What | Evidence |
|---|---|
| The lock reaches the end of 104 surahs of 114, and completes 113 of 114 | 26 hours of reference audio |
| The stale-index fault is closed on short sessions | 6 device sessions, `noWindowWords=0` |
| A clean recording no longer looks silent | the same 6 sessions |
| False verdicts on ayah-final words are mostly gone | 16 of 18 → 3 of 11 in your sessions |
| You cannot browse away a recitation's statistics | 3 gate checks |

### Not achieved

| What | Status |
|---|---|
| Legal stop detection | The app removes blame at a mark. It cannot detect the stop itself. |
| The optional-final guard | Measured over the whole corpus on the harness rule: it removes **5%** of the reference reciter's false accusations (28 of 566). On the rule the app actually ships it removes **3%** (16 of 489), because the app's matcher is the more permissive one - see the divergence row below. Worth keeping; not the answer. |
| One matcher rule on both sides | The harness is position-aware (the final-vowel relaxation only at a word's last unit); the app applies it to every unit. Measured 20 October: 566 WRONG (harness) vs 489 (app); position-awareness would add 81 accusations on the reference reciter, all marginal - deferred to a labelled device A/B. `final_vowel_parity` pins the app's shape so the divergence cannot change silently. |
| The unexplained accusation | **71% of the DEVICE class (108 of 152).** Plain mid-ayah words, no signature. Nothing textual separates them from correct words. |
| The per-surah fold | Fixed in code. Not yet confirmed on a device. |
| `noWindowWords` on long sessions | Back at 2,501 on the 1,428-second session. Open. |
| The long jump skips an ayah | Two measured events. Open. |
| Page turns at a surah end | Code changed. Not confirmed on a device. |
| The standing-word pointer | Never null. Since 7 December it tracks the newest emission in any ayah, including the next one before the lock moves, and holds on a pause; the verdict walk is only the fallback. Code changed, not confirmed on a device. |
| UI polish: text size, list order, RTL on live, search to text | Deferred. |

The truth about the goal: the app keeps a clean lock, and it keeps an honest
record. It does not yet keep an honest verdict on every word. On the phone the
size of that failure is 152 accused words in six sessions, and the app cannot
explain 108 of them. Do not report a corpus figure to a user as "accuracy" — it
is the harness's count over its own window, not the phone's.

### A note on where those numbers come from

The harness fits its window tightly to the ayah. The app uses a window three
ayat wide, from the previous ayah's arrival. Those two disagree, and
`docs/HARNESS_FIDELITY_AUDIT.md` already lists 22 places where they do. So a
sweep count is evidence that a class exists. It is not a count of what a user
saw on the phone. When you need the second number, take it from the device
session records.

---

## How to check the work

Run the gate:

```
python3 engine/replay/run_checks.py
```

It runs 51 checks. Every check must be shown able to fail. Break the thing that
a check measures, and see the check go red. A check that cannot fail measures
nothing.

| Check | What it stops |
|---|---|
| `dp_source_parity`, `dp_equivalence` | The two DP paths drifting apart |
| `archive_parity` | A handoff pruning the record |
| `emission_log_replay` | The log freezing at a stream reset |
| `evidence_window_parity` | A judged ayah against the wrong audio |
| `jump_rejudge_parity` | A jump leaving a recited ayah unjudged for good |
| `word_verdicts` (314 cases) | A substitute word read as `SKIPPED` |
| `ctc_parity` | The posterior bridge decoding a different token stream than sherpa, or `tokens.txt` indexed by line rather than by id |
| `lock_trace`, `back_policy_sweep`, `hesitation_policy`, `pinned_escape`, `handoff_boundary` | Lock defects |
| `search_parity`, `ui_state_parity`, `ring_buffer`, `session_stream` | Navigation, search, and buffering |
| `advisory_parity` | An advisory that accuses |
| `pref_consumption` | A switch that nothing reads |
| `session_record_integrity` | A counter that a browse wipes |
| `record_flush_guard` | A record flushed for a session that never ran, or a header describing the previous session |
| `dead_code` | A declaration, or a whole file, that nobody references |
| `unused_imports` | An import that names a component that is not used |
| `word_alignment_parity` | Ayat that get no word verdict, so the count cannot get worse |
| `device_blame_parity` | A WRONG word with no recorded blame position, buckets that collapse, or emission times falling out of lockstep with the log |
| `session_wav_parity` | The session WAV: a tee write inside the ring lock, a WAV opened after the crash-window flush or closed after the final one, a record's WAV that outlives its record, an orphan sweep that takes audio a record still names, and a lying WAV header, frame disagreement, or rate change that `wav_check` fails to catch |
| `arrival_retention_parity` | Arrivals pruned tighter than the emission log they index, or a reader that invents a window |
| `window_anchor_parity` | A window's leading edge trimmed by a default rather than by the alignment |
| `ahead_window_parity` | The ahead ayah judged against audio that belongs to the one being recited, or a dead poll erasing a retained verdict |
| `standing_word` | A null standing pointer, or one that jumps to the ayah's first word |
| `page_turn_boundary` | A swipe that arms a handoff while the reciter is still mid-surah |
| `doc_check_count` | This document claiming a number of checks that the gate does not run |
| `final_vowel_parity` | A word-final consonant deciding a verdict, or the rule leaking inside a word |
| `madd_free_parity` | A free-choice madd deciding a verdict, a real consonant charge hidden, or the guard wired inert |
| `waw_conj_parity` | A sole word-initial conjunction charge not upgraded, another charge hidden by it, or the 2-run geminate joined to the class |
| `qalqalah_form_parity` | A marked qalqalah answered by its plain self accusing, a real body hidden, or the guard wired inert |
| `onset_only_parity` | A lone word-onset contradiction still accusing, or a later/additional contradiction hidden |
| `selection_parity` | A long-press range that cannot open, or a reversed one |
| `paint_scope_parity` | A verdict that dies when the lock moves on, or hide revealing on the layer |
| `hide_mask_parity` | Hide mode printing a hidden word: the standing word, the play-head, the selection, the recite bar's expected-words line, or the live screen |
| `reader_ink_parity` | A state ink that fails AA on the cream or night page, or a standing word filled instead of outlined |
| `reader_chrome_parity` | The reader using a fixed palette instead of the picked theme, system bars ignoring the reader's paper, or the unsearchable Move-to picker returning |
| `session_epoch_parity` | The reader dropping verdicts at teardown, or keeping them across a session change |
| `live_scope_inherit_parity` | A LiveTest that ends before it began, by inheriting the previous session's scope |
| `mistake_kind_parity` | A wrong verdict that cannot say what kind of mistake it charged: a kind split that is not a partition, not gated on WRONG, or not carried from alignment to record to report |
| `honest_numbers` | Two meanings of zero |
| `tone_measurement` | A crest that reads reading speed instead of tone |
| `latin_wrap_parity` | A trailing full stop migrating to the left of an English sentence |
| `mic_gate` | The gate closed on a whisper, or an absent VAD read as silence |
| `pause_scope_report` | A pause that is silent about being paused, an empty default scope, or a record with no denominator |
| `word_rule_sweep` | Per-word collateral damage over 163 real words |

Three of those checks exist because of defects the ones before them could not
see. `dead_code` required four spaces of indentation, so it passed over every
declaration in `MainActivity.kt` while reporting them elsewhere.
`handoff_boundary` grepped for a variable name I had deleted, so it failed on a
name rather than a behaviour. Write the check to a behaviour, then break the
behaviour and watch it go red. Do not write it to a symbol.

When you change a constant in this document, change the measurement too. When
you fix a defect, write the number that shows the fix.

---

## Vocabulary

| Word | Meaning here |
|---|---|
| Ayah | A verse of the Quran. |
| Emission | One phoneme symbol, from the recognizer. |
| Coverage | Matched units divided by total units. 1.0 means all. |
| Lock | The ayah the app considers current. |
| Move | One change of the lock. |
| Reversal | A move that goes against the last move. |
| Gate | The silence test. |
| Window | The audio the app judges an ayah against. |
| Advisory | A note the engine writes when it cannot judge. |
| Mushaf | The printed page layout. |
| VAD | Voice Activity Detector. |
