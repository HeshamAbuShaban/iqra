# Scope and users

## The user is not "a Muslim" — the user is a student with a method

People who memorise hadith already have a routine, and it is not "open an app". A tool survives only if
it fits inside the routine they already have.

### Persona A — طالب علم في حلقة, 18–30
- Memorises **mutun**: الأربعون النووية → عمدة الأحكام → بلوغ المرام → رياض الصالحين.
- Recites to a sheikh weekly; revises daily, often walking or between prayers.
- Needs: *"did I really say the whole matn?"* and *"where did I stumble last time?"*
- Will not type, tap or log. Will accept: phone in pocket, glance afterwards.

### Persona B — حافظ متقدّم / معيد
- 300–1,500 matn in memory, revising on a rotation.
- Needs weak-spot detection across months, and *"which hadith is this?"* when a phrase surfaces.
- Values retrieval more than grading.

### Persona C — مبتدئ يبني عادة
- Forty hadith, first time. Needs a low bar, not a judge.

**Design consequence:** the primary surface is a *position and a count*, not a test. Grading is a
secondary, opt-in mode with its own vocabulary.

## In scope

1. **Position tracking over a chosen matn collection** — hands-free, on-device, offline.
2. **Retrieval**: recite a phrase → find the hadith (book, chapter, number).
3. **Revision sessions**: a rotation driven by where the engine actually got stuck.
4. **A session record of evidence** — what was heard, what was not; never "you were wrong".

## Out of scope (first two years at least)

- Sanad memorisation and narrator biographies.
- Judging authenticity (تصحيح/تضعيف) — the app displays sourced gradings; it does not compute one.
- Ijaza, certification, "completion" claims.
- Anything that sends a person's voice off the device.

## The workflow the app must fit (not invent)

```
choose matn/bāb → recite (phone in pocket) → glance: "١٢ / ٤٥" → end: review of unheard parts
                   ↑ engine tracks position, no taps
```

Two moments carry all the value:
- **While reciting:** never ask for attention, never interrupt. The screen is a status light.
- **After:** «في هذا الموضع لم أفهم ثلاثة ألفاظ» — evidence, phrased as the engine's limitation.

## Success, in user terms

| Signal | Target |
|---|---|
| Sessions where the student never touches the phone | > 90% |
| Position correct at end of a 10-minute session | > 95% |
| "You were wrong" statements judged incorrect by the student | < 2% |
| Returns within a week | > 40% (real retention, not vanity) |

If row three cannot be met, grading is cut and the product becomes position + retrieval. That is a
legitimate outcome, and writing it down now prevents defending a bad feature later.
