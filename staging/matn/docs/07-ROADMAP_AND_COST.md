# Roadmap and cost

Assumes one experienced Android/ML engineer, part-time scholar review, no cloud backend (on-device only).

## Phase 0 — this study (done)

Deliverable: this repository. Exit: the four experiments are specified well enough that someone else can
run them and get the same answer.

## Phase 1 — evidence (**mostly done on 2027-01-01, text domain**)

E1, E2, E3 and E3b are built and run (`tools/`, results in `docs/measurements/`). What remains from
this phase is the part that needs humans and microphones: **E4**, which decides whether grading ever
ships. Estimated remaining: 3 weeks, dominated by recruiting 5+ speakers and a reviewing teacher.

- E1 corpus pipeline (Nawawi 42 + 100 from عمدة)
- E2 retrieval baseline + first acoustic numbers
- E3 alignment on prose; threshold proposal
- E4 accusation precision study (needs speakers + teacher)

**Exit:** a measurements document with all four numbers, including the bad ones. **Go/no-go happens
here**, not later.

## Phase 2 — the engine (6–8 weeks, only if Phase 1 passes)

- Port the adhkar kernel to Kotlin (or keep it in a shared multiplatform module)
- Matn index + retrieval + snapshot serialisation
- Phrase segmentation; hierarchical position; variant sets
- Gate: ≥ 40 executable checks including retrieval and segmentation; SKIPs for anything needing audio
  or a device
- CLI harness that replays a recorded session and prints the position trail

**Exit:** replaying 20 real sessions reproduces the correct end position in ≥ 95%.

## Phase 3 — the app (6–8 weeks)

- One screen: current matn, phrase, count, quiet progress
- Offline model + index; < 120 MB; battery budget 20 min < 5% on a mid-range phone
- Session record: what was heard, what was not; export as text
- Opt-in test mode (only if E4 passed)

**Exit:** a student recites a full bāb from بلوغ المرام, phone in pocket, and the record is correct
without touching the device.

## Phase 4 — content and community (ongoing)

- Mutun library with verified citations and a named reviewer per book
- Sheikh review loop: export a session, teacher annotates, the app learns nothing automatically
- Arabic-first UI

## Rough cost table

| Phase | Engineer-weeks | Non-engineering |
|---|---|---|
| 1 evidence | 5–6 (3 done) | teacher review ~10 h; 5–10 speakers |
| 2 engine | 6–8 | – |
| 3 app | 6–8 | design ~2 weeks |
| 4 content | 2 per collection | verification is the real cost |
| **To first real user** | **17–22 weeks** | plus corpus verification |

## Things that will make it late (be honest now)

1. **Whispered speech** — how people actually revise, and where ASR dies. Budget a collection round; do
   not discover it in month five.
2. **Diacritics** — datasets disagree; a wrong vowel is a wrong unit and a false accusation.
3. **Variants** — discovering a third authentic wording after shipping means re-indexing the corpus.
4. **App-store religious-content review** — sourcing questions arrive as rejections, not advice.

## What "done" means

A student can put the phone in a pocket, recite a bāb, and afterwards see — accurately and without having
been interrupted — where the engine followed and where it could not hear. Everything else is scope creep
until that sentence is true.
