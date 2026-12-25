# Working TODO

Canonical backlog for the recognition work. Update at commit boundaries;
check items only when the shipped code proves them.

## Where this sits — Phase 1 settlement

The report says an ayah's clean sessions in a row - three is "consolidated",
counted from the durable shares with silence counted as nothing - and the
console reads a finished record off the main thread instead of during a frame
(`docs/STATUS.md`, last section). The Phase 1 refactor now shares settlement and
guards between the recognizer and second listener, with pure JVM fixtures and
retargeted model-free gates. CI has gone red then green for that code and test
work on PR #2 (runs `51724608262` and `51725077657`); the final hardening commit
is checked by the same build. **No phone run or #406 reproduction has been
obtained.** In order:

1. The 23 December list stands: one phone session with three slips made on
   purpose (`docs/DEVICE_TESTS.md`, item 5), including the device-unverified
   67:16:2/67:22:6 settlement handoff; then the small Tilawa engine on the same
   page (item 6); real labelled slips; the gated model under the same test.
2. **A plan that knows more than mistakes** (`docs/CORE_GAPS.md`) is now
   narrower: what is due, what was never recited, what was peeked at in hide
   mode. Consolidation is no longer part of it - that ships in the report.
   Spaced repetition still waits on a repetition the record can carry within
   a session.
3. The reader's long-press sheet and `engine/sim check` in CI stand as in the
   block below.

## Where this sits — 23 December

A doubtful word is heard twice before it turns red, the audio is never cut, and the
recognizer is a choice (`docs/STATUS.md`, last section). None of it has been on a phone.
In order:

1. **One session on the phone with three slips made on purpose** (`docs/DEVICE_TESTS.md`,
   item 5). Then the same page with the small Tilawa engine (item 6).
2. **Real slips.** Every mistake the engine was scored on is a change in the text. Ten
   minutes of a learner, with each slip written down, would say more than all of it. Then
   the open question can be settled too: may a word count as right when the checker is
   unsure and the recognizer hears it right the second time? (About half of the undecided
   words.)
3. **The first engine under the same test.** `engine/sim listen` needs its weights, and
   its licence decides what may be published about it.
4. **A plan that knows more than mistakes** (`docs/CORE_GAPS.md`): what is due, what was
   never recited, what was peeked at in hide mode.
5. The reader's long-press sheet: a range cannot be chosen while it is open, Share and
   Copy take one ayah, and a chosen ayah is not marked. The rendering is frozen, so this
   waits for its owner.
6. `engine/sim check` in CI. It needs the app's classes from the Gradle build.

## Where this sits — 21 December

*Item 1 is still to do. Item 3 is done: 27 of those openings were not judged, and now all
are.*

The lock follows the voice, verdicts come from an alignment that knows distance, and the
history is a sum over sessions (`docs/STATUS.md`, last section). None of it has been on a
phone. In order:

1. **A device session of a long and a short passage** (`docs/DEVICE_TESTS.md`, items 1 and
   4). Read `frameErrors`, which must be 0, and compare the reds with what was really said.
   In simulation the engine's own accusations are gone and the recognizer's are not.
2. **Labels.** One recitation with the mistakes written down would settle more than any
   sweep: whether a single wrong sound in a clean word should accuse at all.
3. **The 31 ayat the table divides differently** (2:1, 2:181, the openings of 29 surahs)
   are still not judged.
4. The reader does not mark a selected ayah and does not follow the reference audio word by
   word: `resolveWordLayer` compares a word key with an ayah key. Not touched, because the
   reader's rendering is frozen.

## Where this sits — 31 October

The live state; older blocks below are history, kept because their
measurements still matter.

1. **Review/UX round (a)–(e) shipped** — (a)–(d) on 24/25 October (build
   267); **(e) the mistake kind, phase 1, on 31 October** (STATUS): wsub /
   wmiss / wunits from the one traceback, report-only, gate at 44 checks.
   Follow-ups when wanted: desktop replay + console record-mode hero can read
   the same fields; EXTRA per word stays out until an honest attribution
   exists; device verification waits for the user's next session with a real
   mistake.
2. **The app rule's scope (narrowing) is BLOCKED on a labelled device A/B**
   (TODO item 17 measured +81 false accusations on the reference reciter
   without it). The word-table rebuild is CLOSED by measurement (25/26
   October, STATUS) — do not reopen without new evidence.
3. **The per-word borrow test is CLOSED** (26 October, measured negative:
   221 charges, zero borrowed against the span-end boundary).
4. **Engine comparison — true state (31 October): a skeleton.** The
   decision rule is locked and the two challenger weight sets sit on disk
   (`engine/shootout/weights/`), but the manifest holds one template clip,
   no runner is wired, no `results-*.json` exists, and onnxruntime-node is
   not installed. The baseline's clean-half already exists as the corpus
   sweeps (tilawa: 566 wrong / 6,135 ayat judged, harness numbers). What
   the shootout actually waits for: a labelled mistakes-clip set (lesson 11
   — a human is an instrument you cannot build; the user's own sessions
   are the candidates) and the challenger runners. **Referee pilot** —
   built; the model decision is the user's.
5. **Device items waiting for the user's hand:** the next mid-page session
   (un-anchored guard's first live test), the two-surah page walk, the
   repeat-to-refresh scenario, the reader-bounce repro, the console's
   walk/mist/hear on-device pass.

## Where this sits — 17 October

**Fixed and installed today (08:57 build):**

- **`unjudgeableKeys` reported a phantom ayah.** The record writer joined keys
  inside always-quoted brackets, so an empty set printed `[""]` — a literal
  empty-string key every reader counted as one unjudgeable ayah named "". All
  three 17-October records carried it. The writer now uses a first-flag, like
  the arrivals object.
- **The un-anchored head no longer accuses.** Measured on the user's circling
  experiment: surah 107 was recited first while the lock sat on `106:1`,
  whose window then held 107's audio and blamed `106:1:1` — the only wrong of
  a 15/16-correct session. An ayah with no previous ayah's arrival has no
  anchor; any WRONG from such a window demotes to UNKNOWN with an
  `UNANCHORED_AUDIO` note (the page-602 walk on the guard build itself
  charged 106:1:1 at wu=1000, so no mismatch position is required), behind the `unanchoredNeverAccuses`
  toggle (default on, same ground as waqf and plain madd: the engine cannot
  prove the audio is the reciter's). Blame removed, never added.
  `advisory_parity.py` + `pref_consumption.py`.
- **Spans confirmed on device.** All three records carry the span-end capture
  (14, 4 and 5 entries), with the same retention filter as arrivals.
- **The surah-qualified reader washes** (installed 09:57): wash layers compared
  ayah numbers without surah, so ayah 2 lit across page-mates (your own
  observation). Scope carries the surah now; `paint_scope_parity`.
- **The sibling escape** (installed today): on a multi-surah page the scope
  itself was unmovable — a sibling recited first left the lock standing, then
  drifting on stale windows (the walk's last 20 s: lock walked 106:1→4 while
  the fresh slice held only 107:1). Ported the measured rule
  (`page_scope_escape.py`): sibling opening ≥0.85 of the last 120 symbols,
  leading `here` by ≥0.35, 3 frames → the lock's surah moves. Zero false
  escapes on the ten other records; CORE_LOGIC.md updated.

**Still open, in order — the full list, so nothing is lost:**

1. **Verify today's fixes on the phone.** The next session that starts mid-
   page is the un-anchored guard's first test; re-recite the first ayah and
   the record must show UNKNOWN + note, not red. The sibling escape's first
   test is the same walk: start with a middle surah of a multi-surah page and
   the lock must follow into it (frame tag 3 in the record).
2. **Two-surah page walk** (finish surah 4 onto page 106). The user walked it
   in bits on 17 October — surah 4 pieces, then Quraysh, then the circling
   experiment — and the piecewise sessions behaved, but a continuous walk
   with the page-turn at the boundary is the real test. "Would take some
   time", user says.
3. **The `standingWord`-stays-lit visual** at a completed surah — record the
   behaviour in STATUS. The pointer now follows the reciter past the ayah
   boundary (18 October), so this visit covers both.
4. **Repeat-to-refresh scenario** — backtrack exercised 17 October
   (`reversals: 2`, no false accusation); repeat is not.
5. **The duplicates-in-window charge class.** `4:2:12` was blamed (wu=1000)
   while all 7 of its units match inside the final span-trimmed window — the
   charge was made in an earlier poll, when `أَمْوَالَهُمْ` and `أَمْوَالَكُمْ`
   (both in the 4:2–4:3 stream) were both visible and the window picked the
   wrong twin. Named 17 October with spans; a second case found the same day:
   `76:11:1` blamed وَ while 5/6 units matched — its sibling pair in 76:11
   (`فَوَقَاهُمُ` / `وَلَقَاهُمْ`) shares only a 4-unit suffix (قَ اا هُ م).
   Measured the same evening (`dup_twin.py`): exact and hamming-1 twins are
   ABSENT on reference audio (surah 76: 5 wrong, 0 twins) — a live-session
   window-composition race, not a corpus pattern. The census stays unshipped
   until it can model window truth; device records are the only real evidence.
6. **DONE — whole-corpus measurement, on the table the phone runs.** The
   first sweep (17 October, **699/12**) measured the stale phrase-cut table
   `ordered_quran_phonemes.json` — an old-engine number. Ported the same
   day: `optional_final.py` now loads `word_aligned_phonemes.json` (the
   shipped table) and refuses to run without it. Shipped-table census
   (`python3 engine/replay/optional_final.py $(seq 1 114)`, 114 Al-Dosari
   dumps, 6,135 of 6,236 ayat above the 0.9 gate): the reference reciter is
   accused on **566 words**; the guard removes **28 (5%)** — every marked
   word charged at its final unit. Of 69 final-unit charges, 41 carry no
   licensed mark (the register requires those letters sounded — the guard
   stays out correctly); their letters scatter across 18 types (7×ب, 6×ه,
   no و/ي cluster) — a thin, broad recogniser miss on reference audio.
   The other 497 sit mid-word and stay verdicts. Full list
   `/tmp/opencode/of_shipped_full.log`; the old engine's list at
   `/tmp/opencode/optional_final_full.txt` is superseded.
   **Correction 20 October:** 566 is the HARNESS rule (position-aware). The
   app's `canonicalId` collapses the final-vowel relaxation on every unit, so
   the phone's own rule gives **489 WRONG / 16 guarded** on the same windows.
   The 566 was never the app's number; see STATUS, 20 October, and item 17.
7. **The `-هُمْ` / `-كُمْ` / `-تُمْ` endings** — ANSWERED 18 October
   (night), the 41 re-read to its letters: 17 distinct endings, ب7 ه6 ا4 م3
   ل3 ى3 ط2 ن2 ء2 ج2 + seven singles (ك د ض ر ف ظ ق) (not 18; the earlier
   count slipped). Three of the 41 end in meem by bare form, and only ONE is a
   table defect. 2:136:10 إِبْرَٰهِـۧمَ and 4:94:24 مَغَانِمُ are plain
   recogniser substitutions at the final unit (مَ heard هِ; مُ heard بُ -
   both measured against the corpus dumps at coverage ≥0.99) and no table
   rule reaches them. 57:12:9 وَبِأَيْمَـٰنِهِم IS one: its final unit is
   `۾۾۾`, the phonemizer's idgham/iqlab material for the join into the NEXT
   word's ب, absorbed into the word itself; the model emitted bare `م`
   there, and `۾۾۾` is matchable only by the exact token (`final_vowel_id`
   has no ۾ rule), so the word is charged. Sized: 981 words end on a pure
   ۾-run over 91 surahs; the model emits `۾۾۾` 1,077 times corpus-wide, so
   the table and the model mostly agree - the charge needs the model to
   NOT merge. Candidate fix: a one-sided final-position equivalence
   (`۾۾۾` vs the word's own meem/nun family, remove-blame direction only).
   NOT applied: per item 8's own rule this needs a deliberate corpus
   rescore first. `optional_final.py` now prints `no licensed mark`
   truthfully (the old tag said "mark but not final" on every un-marked
   row; the booleans were always right, only the tag lied).
8. **CLOSED (measured negative) — was: rebuild the word table with case vowels on finals** (26,733 bare-end
   words; the builder's STOP condition needs a deliberate corpus rescore,
   not a weakening).
9. **The 2.65s word-latency floor** — re-read 18 October: the walk's
   `pollSec` counter is 0.310 — the earlier 0.56 claim was decided-frame
   `dt`, never poll cadence (`pollMsEma` measures delay+work, not a
   slowdown). Word batches: s16 full-ayah batches align to ayah pace at
   pollSec 0.301 with 0.6–1.5s stragglers; `s-1792196309286-1` gaps reach
   3.8s at pollSec 0.333. Per-word decode-time reconstruction fails on
   records: no per-emission timestamps and `emissionBase` resets. An
   instrument change (emission times in the record) is the requirement.
   **DONE 18 October (night):** the record now carries `emMs` — one arrival
   time per retained emission, poll-granular, on `wt`'s clock — and
   `device_blame.py` prints the verdict lag (engine time) and the feed
   cadence (poll time), refusing rather than guessing when the times are
   absent. Gated and fault-injected in `device_blame_parity.py`. **DONE 18
   October (evening):** read off the #238 record of the last device session
   - verdict-lag median **-3.8 s** (decisions during the recitation, before
   the ayah's own audio finishes), feed cadence **565 ms** (the model's
   phoneme rate is the floor, not the 250 ms poll; the tool now prints the
   sign's meaning). The cadence experiment: closed by measurement. See
   STATUS, item 5 above.
10. **Engine comparison** per `engine/shootout/README.md`; swap only on loss,
    plugged into the current setup (user's decision).
11. **DONE — Replay screen, desktop first.** `engine/replay/replay_export.py`
    <records...> --glyphdb <ayahinfo_1024.db> --pages-dir <pngs> writes a
    self-contained `out/replay/<record>/` (html+js+data, pages embedded);
    `data.js` carries frames, emissions, arrivals, spans, word verdicts and
    per-WRONG causes where the record can reproduce them (NOT RECONSTRUCTABLE
    otherwise). No headless browser here — open the html.
12. **Noise hardening** — `pollSec` 0.299 → 0.556 under noise. The
    `workPollSec` counter (installed 18 October, `notePollWork`) now splits
    feeding-poll work from the 250 ms cadence delay; the next noise session
    on the new build reads it. The 15 October noise records are gone from
    the device (10-file cap) — 0.556 lives in STATUS only.
13. **UI polish** (deferred but requested): session-list hierarchy, list
    typography, RTL on the Live caption, search deep-link, reference-app
    pop-menu.
14. **Memorisation workflow** — a "hide until recall" mode driven by
    advisories.
15. **Prune asymmetry** (documented, deliberately not changed): arrivals are
    dropped for other surahs on a page handoff but spans are not; the record
    writer's retention filter is what keeps both honest.
16. **DONE — the observer screen on the phone** (18 October, 820a917 +
    4dc644e). "Watch it again" from a session report: timeline scrub, the
    lock's walk from the frame ring, verdicts at their `wt`, lock moves at
    their frame times, the heard stream from `emMs`, real-time playback.
    Advisories carry no time in the record, so they are counted and named
    untimed rather than placed; pre-emMs records get the refusal. Verified
    on device against #238 and two older writers. The desktop replay stays
    the place with per-WRONG cause panels; the phone seat is the smallest
    honest slice the user asked for.
17. **Position-aware matcher (deferred on a measured cost).** The app's
    `canonicalId` applies the final-vowel relaxation to every unit; the
    harness applies it only at a word's last unit. Measured 20 October over
    the 114 dumps: harness 566 WRONG / 28 guarded, app 489 / 16, and making
    the app position-aware adds **81 accusations** (4 to UNKNOWN, 0 cleared),
    all false on the reference reciter, all at coverage 0.80-0.89; net +77
    (+65 after the guard). The benefit (mid-word short-vowel detection) is
    exactly the class the reference reciter realises differently from the
    table, so only a labelled device A/B can price it. The minimal correct
    change is a two-id DP, not a one-line edit; re-scoring the existing
    traceback is worse (601). Do not ship without that A/B.
## The user's leads, recorded — 31 October

His five concerns, in his words, with where each stands:

1. **Performance: word-judging speed, and hiding.** The speed half is
   measured (item 9 above: verdicts land during the recitation, the floor is
   the model's phoneme cadence 565 ms, poll halving buys ≤130 ms); hide mode
   is measured to zero specks on the phone. If he still perceives lag on the
   current build, his next session's `wt`/`emMs` are the instrument — one
   recitation names it.
2. **The pointer keeping pace with the reciter.** The standing pointer and
   paint scope have fault-injected guards; the OPEN defect here is the
   reader bounce (page publish reversing direction, seen in the 19-Oct
   records) — needs a repro on the current build.
3. **The evidence the judgment rests on.** Per-ayah windows with the
   span-end trim, measured charge-honest (221 charges, zero borrowed); the
   kind split (31 Oct) now names what was heard per wrong word.
4. **"The error-counting mechanism isn't really effective."** The kind split
   is the first structural answer; the referee pilot is the second-opinion
   path; his proposal below is the bigger one.
5. **His proposal — open the lock to the whole ayah or a THREE-AYAH ORBIT
   (the reciter's own circle), moving with its range in real time, so the
   comparison runs text-against-what-was-said inside a moving window, with
   sound logical conditions for counting errors and heard material, and a
   Settings control for it.** This is a lock/window policy change — verdict
   path. The house rule: measured before built, him in the loop before it
   ships. The measurable pilot: simulate the 3-ayah rolling window over the
   pulled device records (258/260/272) and the corpus, compare per-word
   verdicts against the records' actual device-verified verdicts, count
   accusations added/removed and lock-moves saved. Build the simulation
   first; no app change until the numbers are read together.
6. **For Muslim developers: freedom to modify, strength of documentation.**
   LICENSE/NOTICE and docs/MAINTAINING.md exist; a contributor-facing entry
   point in README (mission, how to extend, where the docs live) is the
   remaining piece.

## The user's leads, recorded — 19 October

The user's words (morning of 19 October): the reference apps carry "huge
leads" for what this app wants — the audio side may reuse quran_android's
logic outright ("completely fine to use their logic"), and for recognition
and marking Tarteel "has it at best". Two Tarteel surfaces to mine by name:
the free-trial onboarding card, which advertises its capabilities, and
Settings, which carries tajweed letter colouring. "If you can get the needed
value do it" — including through the REA MCP they referred to.

State of that here: the REA MCP is now configured and used — `rea-agents` 6.7.0
registered for opencode (`~/.config/opencode/opencode.jsonc`, backup kept), the
"reverse-engineer-anything" skill installed, `doctor` reporting the
registration aligned. The MCP tools come alive on the next opencode restart;
the CLI was used in the meantime, and Tarteel's client protocol is written
down in `docs/REVERSE_ENGINEERING.md` §8 (135 evidence pointers into a
Hermes v96 disassembly of the shipped bundle). The two named Tarteel
surfaces are still to be read in that disassembly: the free-trial onboarding
card's capability list, and the tajweed letter colouring (which the bundle
shows as a settings slice driving a 53-rule regex engine, not mistake
detection — Tarteel says so itself).

## The evening of 19 October — what the phone's three sessions put on the table

Pulled from the phone (build #249, three sessions, 545 words, nothing entered
git) and measured with the app's own alignment. Details in `docs/STATUS.md`,
"19 October (evening)".

1. **CLOSED 26 Oct by measurement at the honest boundary — was: the borrow test, per word.** Re-projected against the PREVIOUS ayah's recorded SPAN END (where its own alignment said its speech ended) instead of arrival(N): **221 charges across every pulled session, zero dropped** — the span-end trim already does the per-word job, and no charge lies on another ayah's matched speech. The earlier 18-charge projection measured against ARRIVAL, which stamps late by design (the lock arrives at 60% coverage), so pre-arrival audio is mostly the ayah's OWN early words — an arrival-based rule would have excused real first-word mistakes and rebuilt the 5.3% red wall. The guard's untrimmed path remains live-only (the record cannot rebuild it); revisit only if device data ever shows a charge inside a previous ayah's span. The engine item that remains is 9 below (the app rule's scope).
   HISTORICAL: the
   first-word guard's wide window reaches back into the previous ayah's own
   audio, and four of Al-Imran's sixteen WRONG verdicts were charged there.
   A whole-window test was measured and rejected (621/621 firings, 25 sound
   CORRECT verdicts lost). **The per-word rule is now projected
   (`borrow_projection.py`, 24/25 Oct): of 46 reproduced charges across
   eight pulled sessions it would drop 18 and flip 13 accusations clean;
   15 sit 6+ symbols before their ayah's arrival, 2 within poll noise —
   implement MARGIN-GATED (excuse only beyond ~5 symbols), since a lagging
   arrival stamp must not excuse a real mistake.** Implementation sketch:
   PhonemeMapper.align already yields per-charge query indices; thread the
   absolute emission index of each heard symbol alongside, and where a
   charge lands before the ayah's own arrival index (the same map
   `ayahArrival` the record carries), do not count it toward the word's
   `bad` — it cannot cost a CORRECT verdict, since only already-WRONG
   words lose charges. Verify on the harness corpus before/after and on
   the eight pulled records via the projection's expected counts, then
   device-verify with the user before install. THE THREADING, traced 26
   Oct: `align(emitted, expected, probs)` gains `ownStart: Int =
   Int.MIN_VALUE`; the caller passes the window's absolute start (the
   `trimmed` ayahObs already computes, :1730 records it for the locked
   ayah) and the ayah's own arrival (`ayahArrival["$surah:$ayah"]`);
   after `refToQuery`, a charge at absolute index `< ownArrival - 5` is
   not counted in `bad` (the unit becomes unheard — the verdict then
   falls to SKIPPED/UNKNOWN, never an accusation). The coverage probes
   (:3162/:3221/:3266/:3382/:3403) are UNTOUCHED: dropping charges never
   moves `unitsMatched`, so the lock policy cannot drift. Mirror the rule
   in word_verdicts.align for the harness, add a fault-injected parity
   check, and bump the doc check counts.
2. **DONE 20 October — `device_blame.py` built a window the app never saw.**
   It used the record's final arrivals and spans (123 symbols past the judged
   audio) and a DP that costed by raw string equality; that is what made
   three sound accusations look unsupported. It now clamps the right edge at
   the verdict instant (`wt` + `emMs`, bisect) and costs the re-align through
   `app_key` - the app's `canonicalId` key (madd, else the GLOBAL final-vowel
   id) - so a bare/vowelled pair the phone matched is not re-charged by the
   replay. The lag metric deliberately keeps the FINAL window: it measures
   how early a decision is, not what the app saw. Gated with four new
   injections (clamp, app_key, wu label, and the call site itself - the first
   version of the test proved app_key worked while the tool still costed raw).
   **The device re-measure is pending:** the pulled records were wiped from
   /tmp and the phone is unplugged. Re-pull next session and confirm
   Al-Imran's 16 charges reproduce one for one.
3. **`wu` is binary because the writer divides by the charge's own
   position.** `wrongStartFrac[owner] = pos / (total - 1)`, where `total` is
   the unit count up to the charge and `pos = total - 1` - so every
   non-first-unit charge is exactly 1.0. It should divide by the word's FULL
   unit count. The tool now says what the value means (0 = first unit;
   1000 = "second unit or later", never "last"), and the fix needs a new
   build plus one new record to verify real fractions; bump the record's `v`
   when it lands.
4. **The reader bounces (UI defect, seen in all three records).** Every
   session contains a page publish that reverses direction: forward, then back
   to the lock's page, then forward again. The user has reported page-turn
   fights; the device's own log now shows the shape of it.
5. **2:1 can never be judged.** The phoneme table has three words for
   Al-Baqarah's first ayah and the mushaf has one, so the lock started on an
   unjudgeable ayah and the record says so in `unjudgeableKeys`.
6. **The Al-Fatiha record opens with a foreign fence row** — a previous
   session's end row, `ran=no durMs=0`, carrying this session's counters and
   stamped 2 h 27 min earlier than the session's own frames.
7. **Hide mode is closed and guarded** (`hide_mask_parity`, 42 checks): the
   standing word, the play-head, the selection, the recite bar's
   expected-words line and the live screen no longer print a hidden word -
   and the mask itself was measured down to ZERO specks on the phone (page
   584: 17 clusters / 132px gone, a whole-page pixel diff showing nothing
   else moved, the ayah numbers and the surah frame untouched). What the
   check cannot see is the rule's arithmetic, so the arithmetic stays
   measured.
8. **DONE — session sound capture (builds 260–261).** On by default with a
   visible REC indicator, the recorder's own audio tee, a first-sample clock
   anchor in the record, retention that deletes the audio with its record
   plus an orphan sweep, `wav_check` parity, playback in the desktop replay,
   and in-app playback in the report ("hear it" per wrong word and the whole
   session). Verified on three device sessions (records + WAVs agree; every
   verdict time maps inside its WAV).
9. **The harakat and sukun precision work** in the matcher stands: the
   shipped Kotlin collapses short vowels on nineteen letters anywhere in a
   word, while the harness's rule is position-aware — the app is more
   permissive than its own spec, which is the other side of the same
   "the engine can see harakat" question the user raised.

## The user's idea, documented — 17 October

The user proposed, in their words: **(A)** a list capturing the words they
recited, compared to the actual words of the ayah; **(B)** a letter-detection
level that understands tajweed complexity. Surveyed against the code, both
have a partial basis already.

**A — the recited transcript.** Nothing ordered exists today: verdicts are a
map from expected word to status (`statusMap`/`sessionArchive`, Practice-
ViewModel.kt), and the UI shows the expected side coloured
(`ExpectedWordsLine`, MainActivity.kt:481–529; `LineText`/`LineBox` :2464+).
What the user said is only implied by which expected words lit up. The
base for building it exists in the session record: `emissions` (the phoneme
stream) plus spans now reconstruct the exact window per ayah, so the recited
phonemes can be walked against the expected table and printed as "you said X,
the ayah reads Y" — per word, in the session report. This is a display layer
over data that already ships; no new recognition work.

**B — letter-level tajweed.** The engine already aligns at phoneme-unit
level and maps units to mushaf words (`word_aligned_phonemes.json`), and
holds per-word coverage and per-unit mismatch position (`wrongStartFrac`).
What does not exist: named tajweed classes (qalqalah, ikhfa, ghunnah, madd
already has a partial equivalence in `canonicalId`) attributed to specific
letters. The advisory channel is the delivery mechanism that already exists
(`AdvisoryKind`, severity, ONCE_PER_WORD/PER_EVENT), and the waqf/optional-
final/madd guards are the first three members of exactly this family.
`docs/TAJWEED_AND_MEMORISATION.md` tracks the gap list; B is the systematic
version of it. The honest boundary: the unit alphabet must first grow a
checked mapping letter → tajweed class, measured from the reference corpus,
not guessed.

**B measured — 17 October evening:** the class census exists
(`engine/replay/tajweed_sites.py`); first rates in
`TAJWEED_AND_MEMORISATION.md` §8.1. Qalqalah marked sites charge at 2.60× the
corpus baseline (1.80% vs 0.69%) — the ONLY elevated tajweed class; nasal,
madd and geminate are all BELOW baseline (0.40×/0.90×/0.55×). An earlier
letter-binned pass read qalqalah at 4.15×; the honest unit-level split scales
it back, which is exactly why the census bins by what the class occupies.
Next: attribute the 68 charged qalqalah sites to their words, then design the
advisory family (demote, never accuse) like the waqf junctions.
**DONE 31 October — attributed (TAJWEED §8.2): 68 sites / 68 words / 62 ayat,
59 sub + 9 unheard, the uniform shape "expected marked ڇ unit, heard the same
letter's plain vowelled form". The guard design is written there and is
BUILT: a never-accuse family member (QALQALAH_FORM advisory,
toggle-consumed, fault-injected `qalqalah_form_parity`), corpus before/after is one census run.**

(That is "if we aren't already on some bases with this": A is ~80% data-complete,
0% UI; B is ~30% — the alignment and the channel exist, the class table does
not. Both documented here so they are not lost.)

## Where this sits right now — measured, 15 October 2026

Four sessions recited **with background noise**, through the app, on the build
that contains every fix below (APK built 04:57, sessions 18:03–18:13).

| session | length | lock | moves | evaluated | decided | noWindow | pollSec |
|---|---|---|---|---|---|---|---|
| 1 → 2:20 | 300 s | 2:20 | 25 | 269 | 193 | **0** | 0.556 |
| 1 → 1:7 | 55 s | 1:7 | 6 | 29 | 29 | **0** | 0.299 |
| 109 complete | 102 s | 6 | 4 | 26 | 20 | **0** | 0.310 |
| 112 complete | 52 s | 4 | 3 | 15 | 14 | **0** | 0.288 |

Three surahs finished to their last ayah (1:7, 109:6, 112:4) and **two of them
produced zero WRONG verdicts.** `noWindowWords` is 0 in every session, including
the longest, on a phone in a noisy room. That is the record-integrity and
window work holding under real conditions.

**And the thing that did not hold.** 14 WRONG verdicts, and 10 of them (71%) are
still blamed on the word's LAST unit. Every last unit is a bare `م`, `ن`, `هُ` or
`رَ` — letters inside `FINAL_VOWELLESS`, where `final_vowel_parity.py` proves the
rule fires. The APK contains the fix. **So the emission is not the bare/vowelled
pair the rule covers, and nothing currently on record can say what it is.**

That single unanswered question is now the top item, because every other blame
finding is a guess without it.

## Next, in order

0. **Read the residual back on the widened retention.** The two long sessions
   ran on the 110-ayah / 4,000-symbol retention; the build now keeps 300 ayat /
   12,000 symbols. Re-run `device_blame.py` on the next session and confirm the
   last-unit class resolves into named causes instead of refusals.
   ```
   adb -s 35d5637e shell run-as com.iqra.quran cat files/sessions/<file>.json > /tmp/x.json
   python3 engine/replay/device_blame.py /tmp/x.json
   ```
1. **Rebuild the word table with case vowels on finals.** 26,733 of 77,481
   words end bare; the mushaf text carries the vowel; `build_word_table.py`
   already walks word by word. The runtime `final_vowel_id` rule then becomes a
   backstop. The builder's STOP condition (flat units byte-identical) must be
   re-baselined deliberately with a corpus rescore, not weakened.
2. **Replay screen, desktop first.** Data layer complete (reconstructed windows,
   named charges); the time-scrubbed mushaf rendering remains.
3. **Engine comparison** on the noisy human corpus; swap only on loss, per the
   shootout's own decision rule.
4. **Noise hardening.** `pollSec` 0.299 → 0.556 under noise. Measure whether the
   VAD is being honest or the RMS/VAD path costs polls, and whether the
   word-latency floor rises with it.
5. **The 2.65s word-latency floor — CLOSED by measurement, 18 October
   (evening).** The paint half was the ahead rule (see STATUS). The
   verdict-time half: on the #238 record, decisions spread through the
   recitation and the median word is decided 3.8 s BEFORE its ayah's final
   window audio has arrived (negative lag = deciding during recitation);
   the gap between emission stamps is 565 ms, so the floor is the model's
   phoneme cadence, not the 250 ms poll. Poll halving buys ≤ ~130 ms - a
   measured negative, not worth the CPU. See STATUS.
6. **UI polish — status 18 October:** session list carries its denominator
   (done); RTL on the Live caption was already complete (every Latin string
   bidi-isolated); search deep-link already opens the anchored ayah; the
   reader's long-press action sheet already exists. Remaining: none known -
   reopen only with a specific observation.

## Shipped — measured, not hoped

- **Paint scope.** The map is seeded from the session's verdicts, so a word
  keeps its colour when the lock moves on. `paint_scope_parity.py`.
- **Verdicts are final for the session** (18 October). The retention chain is
  final at every position — the locked ayah's provisional revision was what
  produced the paint-and-unpaint — and the reader clears its copy only on the
  engine's session epoch, never at teardown. `archive_parity` (retention
  model), `session_epoch_parity`, both fault-injected. The Hide toggle
  persists across visits.
- **The next ayah colours while it is recited** (18 October). `ayahObs` no
  longer refuses the ayah the lock has not reached yet, so a word earns its
  colour as it is said instead of the whole ayah arriving in one batch at the
  lock move; red still waits for the lock. `evidence_window_parity`.
- **The standing pointer follows the reciter** (18 October) into the next
  ayah once it holds a verdict, and does not move on with stale verdicts
  after a repeat. `standing_word.py`, fault-injected.
- **Word-final vowel rule**, including sukun: `م` and `مْ` now match, because
  pausing at an ayah end is the commonest way to finish a word and the first
  version of the rule charged it as a mistake. `final_vowel_parity.py`.
- **Verdict latency in the record (`wt`).**
- **Tap / long-press selection.** `selection_parity.py`.
- **Hide-mode progress strip.**
- **In-reader search** — the magnifier searches the mushaf and jumps to the ayah.
- **Page-turn follow** — the lock follows an explicit page choice when the
  reciter is silent, and credits nothing.
- **Standing-word pointer** — falls back to the locked ayah's last word;
  confirmed null in the record before the fix. `standing_word.py`.
- **LiveTest scope inheritance** — a finished scope can no longer end the next
  test before it begins. `live_scope_inherit_parity.py`.
- **Arrival/emission retention widened** — 12,000 symbols / 300 ayat, covering a
  full Al-Baqarah, after the 57-minute session showed `noWindowWords=3889`
  from the log rolling past needed audio. `arrival_retention_parity.py`.
- **From the other worker, verified on top:** whisper rescued by the VAD
  (`mic_gate.py`), pause that actually pauses, the denominator that could
  exceed its own count, the tone crest measured from audio being judged rather
  than standing in on words-per-minute, keep-awake, the recitation theme.

## Next, in order (superseded)

1. **Ask which of the 16 WRONG words were genuinely wrong.** They are listed
   by class in `STATUS.md`; 7 of 16 are ambiguous between a real error and a
   table defect. This is the highest-value item on the page because it converts
   the last unknown in the verdict path into data.
2. **DONE — whole-corpus measurement, now on the shipped table.**
   `engine/replay/optional_final.py` points at `word_aligned_phonemes.json`
   (refuses the stale phrase-cut table). Latest: **566** WRONG words on the
   reference reciter over 6,135 ayat judged, **28 (5%)** removed by the
   optional-final guard; 41 of 69 final-unit charges have no licensed mark
   and stay verdicts. Remaining question: whether the 41 are reachable by
   any rule at all (letters scatter across 18 types — item 6/7 above).
3. **The `-هُمْ` / `-كُمْ` / `-تُمْ` endings.** Four of sixteen WRONG words sit on
   these (`أَصَـٰبِعَهُمْ`, `وَأَنتُمْ`, `ءَأَمِنتُمْ`, `يَنصُرُكُمْ`). Whether this is
   a mutamakkin-meem table gap or a real limit is unknown until item 1 answers.
4. **Device validation of the record-integrity fix.** Recite, then jump around
   several pages, then stop. The record must still report the moves and judged
   words of the recitation. `session_record_integrity.py` guards the code path;
   only the phone can show the record.
4b. **Confirm the per-surah fold fix on the device.** The `foldedSurahs` undo is
   new; a long session followed by a page jump is the only proof. The old code
   inflated per-surah totals once per re-fold.
5. **Two legal realisations, beyond the junction guard**: acoustic alternates
   for wasl/waqf at every mark. Cannot be built without measured mappings;
   the waqf downgrade is the safe stopgap. Do not generate alternates by guess.
6. **Standing-word pointer**: restore a never-null current word and surface it
   in the UI; it must not disappear between evidence windows.
7. **Page-turn semantics**: verify all three scenarios on-device and record the
   behaviour in STATUS.
8. **UI polish pass** (deferred but requested): session-list hierarchy, list
   item typography, RTL on the Live caption, search deep-link straight to the
   ayah text, and a reference-app pop-menu on long-press.
9. **Memorisation workflow**: a "hide until recall" mode driven by advisories
   (the alarm channel doubles as the cue-to-recall).

## Parking lot

- Decoder starvation emission more precisely than the pipeline-reset site.
- `tawaqquf`/saktah words as two-realisation candidates.
- Silent-letter and taa-mabsuta cumul-congruences (1,709 + 7 sites) when a
  measured rule lands.
- Session list should show advisory tallies next to the score.
