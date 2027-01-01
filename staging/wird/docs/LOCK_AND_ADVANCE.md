# The lock: how the engine decides to move on

> The request was: *"it shouldn't need Next, and the person shouldn't have to focus or tap."*
> So this file answers one question: **when is it safe to move forward without asking?**

## The asymmetry that shapes everything

- **Lagging** — the person finished dhikr 3, the screen still shows 2. Annoying; they glance or wait a
  second. Recoverable.
- **Rushing** — the engine moves to dhikr 4 while they are still saying 3. The screen now shows
  something they are not saying, the count is wrong, and they cannot tell whether the app is broken or
  they are. Unrecoverable without the tap we removed.

So: **easy to stay, hard to advance.**

## The four guards

```
heard units ──► best_span(region) ──► score ──► LockKernel ──► ADVANCE?
                    │                              │
                    │                              ├─ consecutive windows (3)
                    │                              ├─ cooldown after completion (2)
                    │                              └─ minimum span length (6)
                    └─ compact + recall
```

### 1. Compact + recall, not "coverage somewhere"
`best_span` returns the best *contiguous* run that renders the dhikr and scores it
`matched / max(units, span)`. A clean 12-unit read inside 12 units scores 1.00; the same 12 units
scattered over 60 units of neighbouring adhkar score 0.20.

Iqra learned this expensively: a skipped verse scored 1.00 on a wide window because the window
swallowed its neighbours. Adhkar are worse — they are short and adjacent dhikr share whole phrases.

### 2. Consecutive windows, never a single frame
`consecutive = 3`. One window at 0.95 is usually the tail of the previous dhikr or one lucky phoneme
run. Sustained evidence is the cheapest real signal available.

### 3. Cooldown after every completion
`cooldown_windows = 2`. After a dhikr completes, the next two windows claim nothing: the audio that
finished dhikr 1 is still in the buffer.

### 4. A watermark, stronger than a cooldown
Cooldown counts windows; a long window still contains the previous dhikr for thirty seconds. So the
tracker records the absolute stream position where accepted evidence ended:

```python
offset = max(0, self._watermark - self._buffer_start)
region = self._buffer[offset:]       # only news can produce evidence
```

This is what makes ١٠٠× counting possible: the first pass cannot be counted as the second, because the
second must come from audio that did not exist yet.

## Repetition: the part the Qur'an never needed

- `COUNTED` — one pass finished, `repeat_index` n → n+1, position unchanged.
- `ADVANCED` — the last required pass finished, position moves.

`repeat_index` is exposed to the UI, so «٣ / ٧» is visible without the screen ever asking for a tap. If
the person loses count, the engine's count is the only one there is — another reason `COUNTED` fires
only on the same evidence standard as `ADVANCED`.

## Skipping: a claim, not a default

People start mid-sequence, or say a dhikr silently. The tracker looks at most `resync_band = 2` dhikr
ahead, and a jump requires **all** of:

- a complete, compact read (`recall ≥ 0.95`) of the later dhikr,
- for `consecutive` windows (same standard as an advance),
- while the later dhikr **dominates** that window by `jump_dominance = 0.15` over the current one.

That last margin exists because of a bug the gate caught: al-ikhlas begins «قل هو الله أحد» and
ayat-al-kursi contains «لا إله إلا الله», so the current dhikr scored exactly `hold_score` and reset
the quiet counter every time the jump streak matured. A marginal match must not veto a jump that is
clearly better; a clear match still does.

Then it emits `SKIPPED` with `passed_over=(...)`, and the UI can show «تجاوزنا: …» — transparency, not a
verdict. There is no `MISSED` event and there will not be one.

## What is *not* in the policy, on purpose

- **No gesture, tap or confirm** mixed into the same counter: that makes the automatic accuracy
  unmeasurable.
- **No backwards movement.** You cannot un-say a dhikr. A future "go back" must be a recorded user
  action, never an inference.
- **No accusation.** No red states, no grading. Adhkar are said in buses, half-asleep, with children in
  the room; a tracker that scolds gets deleted.

## Calibration plan (not yet done)

1. Compute `best_span.score` for every window of every recording, labelled by ground truth.
2. Sweep `advance_score × consecutive × cooldown`; plot false advance against latch delay.
3. Pick the point where false advance < 2% and latch delay < 1.5 s p95. If no such point exists, the
   honest answer is a manual fallback — and we will say so rather than ship the nearest tolerable point.
