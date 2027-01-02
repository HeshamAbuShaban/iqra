# Search, don't only verify — the horizon this points at

A note on an idea worth taking seriously, written down before it gets lost.

## The observation

A recitation engine as usually built plays one role: **verification**. You tell
it which passage the person is supposed to be reading, it listens and says
whether what it heard matches *that* passage. Iqra's `UnitAligner` does exactly
this, and so does Wird's `Tracker`: a forward band of two or three candidates,
aligned one window at a time.

That framing quietly assumes the engine already knows where the person is. If it
doesn't — the person started in the middle, skipped a dhikr, opened the app at a
different place, jumped back — the verifier has nothing to verify and the session
dies. We measured precisely that: at 10% unit error, Wird reaches 5 of 27
adhkar, and almost every failure is "the engine lost its place and never got it
back".

The alternative frame: **the whole corpus is the search space**. Every window,
ask "where in all of this does what I just heard fit?" — then verify the answer.
Position is not an input, it is the output.

## Why this is now practical and was not before

Searching everything per window used to be absurd: exact alignment is
O(n·m²), and a corpus of thousands of segments with a 700-unit window is minutes
per call. Two things changed:

1. **Retrieval before alignment.** `engine/retrieval.py` (unit 3-gram inverted
   index, IDF scoring) ranks the corpus in microseconds; the exact aligner then
   only has to look at the top few. Measured on 8,984 matn entries elsewhere in
   this project: top-5 recall 99.2% clean, 92.1% at 25% unit error.
2. **A rigorous cheap bound.** `aligner.recall_bound` proves, in one pass, that
   a candidate cannot reach the threshold, so the expensive alignment is skipped
   rather than approximated. Fuzz-checked against the exact aligner (400 cases,
   `aligner.prefilter_never_hides_a_match`).

With both, a global search per window is affordable — which is the whole reason
the "verify only" design was ever necessary.

## What the design looks like

* **Retrieve** over the whole corpus from the current window's units.
* **Align exactly** the top candidates, but with a stricter bar for a *global*
  claim than for a *local* one: the local band can be sloppy, the global search
  may only move forward, and it is recorded as `SKIPPED` with what it passed
  over, so the session log never lies about what the person said.
* **Confirm over consecutive windows.** One window is the recogniser's tail from
  the previous passage; three windows are a person.
* **Keep the band as an optimisation, not as the truth.** The forward band is
  how the engine is fast when everything is going well; the global search is how
  it recovers when it isn't.

Wird already has the pieces — `Index`, `_reanchor`, `SKIPPED` records — but the
global search is currently a **last resort** fired after three quiet windows.
The experiment worth running is making it the **first** thing every window does,
and measuring what changes on the real corpus at 0 / 10 / 20% unit error.

## Why it matters for the model's own rules

If the engine searches the corpus instead of assuming a position, the decoder can
be told to search too. TinyASR's `set_context_phrases` biases beam search toward
given text; Wird knows the exact text of every adhkar in the collection. That
turns a general Arabic recogniser into a **closed-vocabulary locator** — the
question stops being "what did they say?" and becomes "which of these known
texts is being said, and how far through it are they?". Errors that matter in
transcription (a wrong case ending, a wrong dialect word) are exactly the errors
that disappear when the search space is 34 known texts instead of Arabic.

That is the direction this note argues for: the rules worth working on hardest
are the ones that make the *search space* small, not the ones that make the
acoustic model bigger.

## What it measured (2027-01-01) — it did not help

The experiment was run: `staging/wird/tools/measure_search.py`, 27 short adhkar,
word-level noise at 5% and 9%, three modes (band, eager re-anchor, search every
window). **All three produced identical outcomes**; searching cost 1.6–2.7× the
time.

The reason is worth more than the result. In a stalled session the global search
was offered 411 windows and returned a candidate **zero** times. A jump needs
three consecutive *quiet* windows, and on a real adhkar corpus quiet almost never
happens: adhkar share their vocabulary, so audio from a later dhikr still scores
0.5–0.6 against the wrong one, the quiet counter resets, and the engine never
admits it has lost its place. Searching cannot rescue a session that refuses to
notice it is lost.

So the argument above stands as a direction — a corpus-wide search with a
decoder biased toward known text is still the right shape for a *recogniser* —
but it is not the next fix. The next fix is the evidence rule that decides
"still the same dhikr", and it does not need to search anything.

## What would falsify it

* Global search firing on the wrong segment more often than the band loses its
  place. Measure `wrong_target` (currently zero everywhere) and the false-advance
  rate per search mode.
* Cost: if a global search per window costs more than the phone's budget for a
  verdict within 1.5 s, the band stays primary and search stays a recovery path.
