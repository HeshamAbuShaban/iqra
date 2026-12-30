# Device tests — the evidence only your voice can produce

Some things only a phone and a voice can answer. Since 23 December most questions about
the engine can be asked without either (`engine/sim/README.md`, `listen`), so what is
left here is what a recording cannot show: the microphone, the room, the speed of the
phone, the screen, and slips that you really make. Each
test below says what to do, what to watch, and what the record must show
afterwards — pull the record (`adb shell run-as com.iqra.quran cat
files/sessions/<file>.json`) and the tools name the rest.

Run them on the newest build (versionCode = the commit count, floored at the
last shipped build; confirm with `dumpsys package com.iqra.quran`). One
recitation can cover several tests if it follows the shape.

## 1. The reader bounce (page publish reversing direction)

Seen in every 19-October record: a page publish that goes forward, then back
to the lock's page, then forward again — the page-turn fight you reported.

- **Do**: recite across a page boundary (finish a page, continue onto the
  next) at your normal pace, and once recite slowly near the boundary.
- **Watch**: the page during the seconds around the turn — does it hold, or
  flick back to the previous page before settling?
- **Record must show**: the frame ring's page publishes (tag 2/3 rows) and
  the walk. `device_blame.py` prints the verdict timeline; the bounce reads
  as a lock reversal inside the frames.

## 2. The two-surah page walk (the continuous version)

The piecewise sessions behaved; the continuous walk with the page turn at
the boundary is the real test.

- **Do**: start mid-page on a page where one surah ends and the next begins
  (e.g. page 106, finishing surah 4 into Quraysh), and recite continuously
  across the boundary without stopping.
- **Watch**: does the lock follow you into the second surah, or wait?
- **Record must show**: the sibling-escape tag (3) firing at the boundary,
  and no accusation on the first word of the second surah
  (`unanchoredNeverAccuses` guard).

## 3. Repeat-to-refresh

Backtracking was exercised on 19 October (2 reversals, no false
accusation); REPEAT is not.

- **Do**: recite an ayah, then REPEAT it two or three times (the memoriser's
  consolidation pattern), then move on.
- **Watch**: does the verdict stay earned (no red flash on the repeated
  ayah), and does the re-emission read as hesitation rather than a stall?
- **Record must show**: `reversals` counted, no WRONG on the repeated ayah's
  words, and the standing word holding its verdict.
- **Also, since 21 December**: pin one short ayah (112:2) with the long-press sheet and
  repeat it three times without a pause. The count must fall once for each time.

## 4. Following the voice (new on 21 December; replaces the long jump)

The lock now goes where the last sounds you said sit in the text. This has only run in
simulation, so this is the test that matters most.

- **Do**: recite Al-Ikhlas, Al-Falaq and An-Nas in one breath, at your fastest. Then, in
  a long surah, SKIP one ayah on purpose, and later go BACK two ayat and carry on.
- **Watch**: the gold word. Is it on the word you are saying, all the way through? After
  the skip and after going back, does it arrive within a few seconds?
- **Record must show**: `frameErrors` 0, `jumpTo` in `frames` naming the ayah you went to,
  and the ayat you did recite judged on both sides of the skip. The skipped ayah has no
  `CORRECT` and no `WRONG`.

## 5. Two listeners (new on 23 December)

A doubtful word is now heard a second time by a small model, and nothing turns red unless
both listeners find the same fault. On recordings that works. The original phone test is
still outstanding, and the Phase 1 settlement refactor has not been run on a phone either.

- **Do**: recite one page as you always do, and in it make three slips on purpose: one
  wrong vowel, one letter changed for its neighbour (`س` for `ص`), one word left out.
  Write them down.
- **Watch**: do the three turn red within about a second, and does anything else? Open
  each red word in the report: it says what was heard and what the text has.
- **Record must show**: `hd` (heard), `rt` (right) and `dw` (how sure) on each of the
  three, `frameErrors` 0, and `pollSec` no higher than in a session with "Listen twice"
  turned off in Settings. A red that you did not say wrongly is the most useful thing you
  can send.

#### Phase 1 settlement handoff — device-unverified

The new pure JVM fixtures cover two charge-boundary shapes, but they are not phone
evidence. On a future session that reaches these words, inspect the record for:

- **67:16:2**, with an advisory-only first `UNKNOWN` and a second `WRONG`: the result
  must be `UNKNOWN` with `LOW_EVIDENCE` (`NO_CHARGE`), never a new `WRONG`.
- **67:22:6**, with an onset-only first `WRONG` and a second `WRONG`: the result must be
  `UNKNOWN` with `ONSET_ONLY`, never a new `WRONG`.

A guarded or `NO_CHARGE` answer must not arm the wrong streak. Keep the three deliberate
slips and the `hd`/`rt`/`dw`, `frameErrors=0`, and `pollSec` checks above in the same
handoff. No such phone run or #406 reproduction has been obtained; this section is a
test plan, not a measured result.

## 6. Another voice engine (new on 23 December)

- **Do**: Settings, voice engine, download the small one (24 MB). Leave the screen while
  it loads, and turn the network off for a moment. Then recite the same page with it.
- **Watch**: does the download go on where it stopped? Does the session start?
- **Record must show**: `model` naming the engine you chose. Compare its reds, its
  `UNKNOWN` words and `workPollSec` with the session of the first engine.

## 7. A long silence before an ayah (repaired on 23 December)

A pause of more than four seconds used to cut the beginning of the next word, and three
such pauses could make the app say that the engine had stopped.

- **Do**: recite three ayat, and before each of them stay silent for ten seconds.
- **Watch**: the first word after each silence. No message about the engine may appear.
- **Record must show**: the first word of each ayah `CORRECT`, and no `decoder` line in
  `diagTail`.

## 8. The kind split, live on your own mistakes

Already verified on one session; every new session feeds it.

- **Do**: recite with two deliberate mistakes (one mid-word, one skipped
  word).
- **Watch**: the report's wrong rows — tap one open: the kind chip, the
  split (units said differently / never said), the heard beads, the clip.
- **Record must show**: `wsub >= 1` on every WRONG row, `wmiss` carrying the
  skipped word's units, and the zero-substitution guard refusing a
  contradictory row.
