#!/usr/bin/env python3
"""The gate. Nothing in this repository is "working" until this says so.

Iqra's rule, kept: a status is an accusation. A claim that the engine advances
correctly is a claim about behaviour, so the claim is executed here on every
push, against fixtures that are labelled synthetic. Checks that need something
this repository does not contain (recordings, a calibrated alphabet, a device)
do not pass and do not fail: they SKIP, loudly, and the gate prints them as
debt.

    python3 engine/replay/run_checks.py

Exit code 0 only when every check PASSED and no check FAILED. SKIPs are
reported separately so "green" can never mean "we measured nothing".
"""
from __future__ import annotations

import random
import sys
import time
import traceback
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT))

from engine import corpus as corpus_mod  # noqa: E402
from engine.aligner import best_span, coverage, heard_coverage, ref_to_query  # noqa: E402
from engine.corpus import Corpus, Segment, Source  # noqa: E402
from engine.fixtures import chunks, session_stream, silent_pass, trim_repeats  # noqa: E402
from engine.lock import Decision, LockKernel, LockPolicy  # noqa: E402
from engine.spoken import normalize, to_units  # noqa: E402
from engine.tracker import EventKind, Tracker  # noqa: E402

DATA = ROOT / "data" / "morning_sample.json"

CHECKS: list[tuple[str, callable]] = []
SKIPS: list[tuple[str, str]] = []


class Skip(Exception):
    """Raised by a check that cannot run here. Not a pass."""


def check(name: str):
    def register(fn):
        CHECKS.append((name, fn))
        return fn

    return register


def skip(name: str, reason: str) -> None:
    SKIPS.append((name, reason))


def expect(cond, msg):
    if not cond:
        raise AssertionError(msg)


def sample() -> Corpus:
    return corpus_mod.load(DATA)


def play(corpus: Corpus, *, noise: float = 0.01, step: int = 3, seed: int = 7) -> Tracker:
    stream = session_stream(
        corpus, seed=seed, substitutions=noise, drops=noise / 2, insertions=noise / 2
    )
    tracker = Tracker(corpus)
    for chunk in chunks(stream, step=step):
        tracker.feed(chunk)
    return tracker


def feed_all(tracker: Tracker, units: list[str], step: int = 3) -> list:
    events = []
    for chunk in chunks(units, step=step):
        events.extend(tracker.feed(chunk))
    return events


def settle(tracker: Tracker, n: int = 4) -> list:
    events = []
    for _ in range(n):
        events.extend(tracker.feed([]))
    return events


# --------------------------------------------------------------------------
# 1. Alphabet: text -> units. Iqra's most expensive bug lived here.
# --------------------------------------------------------------------------
@check("alphabet.harakat_are_silent")
def _():
    expect(normalize("سُبْحَانَ اللَّهِ") == "سبحان الله", "harakat must not reach the units")
    expect(normalize("سـبـحـان") == "سبحان", "tatweel must not reach the units")


@check("alphabet.alef_variants_collapse")
def _():
    forms = ["أحمد", "إحمد", "آحمد", "ٱحمد"]
    units = {to_units(t).units for t in forms}
    expect(len(units) == 1, f"alef variants produced {len(units)} unit strings: {units}")


@check("alphabet.another_script_is_a_hard_error")
def _():
    for bad in ("سبحان الله abc", "الحمد لله Ω"):
        try:
            to_units(bad)
        except ValueError as exc:
            expect("unmapped" in str(exc), "error must say what was unmapped")
        else:
            raise AssertionError(f"a foreign letter was silently dropped: {bad!r}")


@check("alphabet.punctuation_and_numerals_are_silent")
def _():
    # Learned from a real corpus: Bulugh al-Maram carries commas, RLM marks,
    # brackets and numerals inside the matn. They carry no sound, so they must
    # not raise — but they must be *counted*, not quietly disappear.
    base = to_units("هو الطهور ماؤه")
    decorated = to_units("هُوَ الطَّهُورُ مَاؤُهُ، (٣) ۞")
    expect(decorated.units == base.units, f"punctuation changed the units: {decorated.units}")
    expect(decorated.skipped_editorial >= 3, "editorial characters must be reported")


@check("alphabet.spoken_ligatures_expand")
def _():
    # ﷺ is one code point and five words. In a dhikr it must be *said*, not dropped.
    plain = to_units("صلى الله عليه وسلم")
    ligature = to_units("رسول الله ﷺ")
    explicit = to_units("رسول الله صلى الله عليه وسلم")
    expect(ligature.units == explicit.units, "ﷺ must expand to the salawat, not vanish")
    expect(len(ligature.units) > len(to_units("رسول الله").units), "the salawat must add units")
    expect(plain.units == explicit.units[len(explicit.units) - len(plain.units):],
           "the expanded form must be the same units as the words")


@check("alphabet.mixing_tables_is_refused")
def _():
    try:
        to_units("سبحان الله", alphabet="some-other-model")
    except ValueError as exc:
        expect("table must be built" in str(exc), "refusal must explain itself")
    else:
        raise AssertionError("text cannot be aligned in an alphabet with no table")


# --------------------------------------------------------------------------
# 2. Aligner: the DP kernel, copied from Iqra and not to be "cleaned up".
# --------------------------------------------------------------------------
@check("aligner.identity_is_exact")
def _():
    qry, ref = list("abcde"), list("abcde")
    expect(ref_to_query(qry, ref) == [0, 1, 2, 3, 4], "identical sequences must map 1:1")
    expect(coverage(qry, ref) == 1.0, "coverage must be 1.0")


@check("aligner.missing_unit_is_marked_absent")
def _():
    r2q = ref_to_query(list("ac"), list("abc"))
    expect(r2q == [0, -1, 1], f"deleted unit must map to -1, got {r2q}")
    expect(coverage(["a", "c"], list("abc")) < 1.0, "a missing unit lowers coverage")


@check("aligner.heard_is_not_correct")
def _():
    qry, ref = ["a", "x", "c"], list("abc")
    expect(abs(coverage(qry, ref) - 2 / 3) < 1e-9, "substitution is not a correct unit")
    expect(heard_coverage(qry, ref) == 1.0, "a substitution was still heard (Iqra's guard)")


@check("aligner.tiebreak_order_is_pinned")
def _():
    from engine import aligner

    expect(
        (aligner.SUB, aligner.DEL, aligner.INS) == (0, 1, 2),
        "tie-break order must stay substitution > deletion > insertion",
    )
    # Golden tracebacks on inputs where more than one path has the same cost.
    # Iqra found that reordering this silently rewrote its verdicts; the order
    # is therefore pinned by value, so a future "cleanup" fails here loudly.
    expect(ref_to_query(["a"], ["a", "b"]) == [0, -1], "trailing deletion must stay absent")
    expect(ref_to_query(["b"], ["a", "b"]) == [-1, 0], "leading deletion must stay absent")


# --------------------------------------------------------------------------
# 3. Span: contiguous evidence, or the engine advances on ghosts.
# --------------------------------------------------------------------------
@check("span.exact_read_scores_one")
def _():
    span = best_span(list("abc"), list("abc"))
    expect(span.recall == 1.0 and span.compact, f"exact read scored {span}")


@check("span.survives_noise_around_it")
def _():
    span = best_span(["z", "a", "b", "c", "z"], list("abc"))
    expect(span.recall == 1.0, f"noise outside the read must not cost: {span}")
    expect(span.compact, "a tight span is compact")


@check("span.refuses_scattered_units")
def _():
    stretched = []
    for u in "abcdef":
        stretched.extend([u] + ["z", "z"])  # every unit present, spread over 3x its length
    span = best_span(stretched, list("abcdef"))
    expect(span.score < 0.6, f"scattered evidence must be discounted, got {span.score:.2f}")
    expect(span.recall < 1.0, f"scattered units must not read as the whole dhikr: {span}")
    contiguous = best_span(list("abcdef"), list("abcdef"))
    expect(contiguous.recall == 1.0, "the same units, said in order, must score a clean read")


@check("span.does_not_credit_another_dhikr")
def _():
    other = to_units("الحمد لله رب العالمين").units
    target = to_units("سبحان الله وبحمده").units
    span = best_span(list(other), list(target))
    expect(span.score < 0.55, f"a different dhikr must not clear the hold line: {span.score:.2f}")


@check("span.absent_is_zero")
def _():
    span = best_span(["x", "y", "w"], list("abc"))
    expect(span.recall == 0.0 and not span, "units not present must score zero")


# --------------------------------------------------------------------------
# 4. Lock: one window is never enough.
# --------------------------------------------------------------------------
@check("aligner.prefilter_never_hides_a_match")
def aligner_prefilter_never_hides_a_match() -> None:
    """The cheap recall bound may only skip windows that cannot reach `need`.

    Fuzzed against the exact aligner: whenever the true best score is at or above
    the threshold, the prefilted search must return the same span.
    """
    import random
    from collections import Counter

    from engine.aligner import best_span, recall_bound

    rng = random.Random(11)
    hard = 0
    for _ in range(400):
        ref = [rng.choice("abcde") for _ in range(rng.randint(1, 14))]
        qry = [rng.choice("abcde") for _ in range(rng.randint(1, 40))]
        need = rng.choice((0.5, 0.7, 0.95))
        exact = best_span(qry, ref)
        fast = best_span(qry, ref, need=need, qry_counts=Counter(qry))
        if exact.score >= need:
            hard += 1
            expect(
                (fast.recall, fast.span) == (exact.recall, exact.span),
                f"prefilter dropped a reachable span: {qry} vs {ref}",
            )
        else:
            # Below the threshold either answer is allowed: the bound may or may
            # not prove it, and both are "cannot reach `need`" to the caller.
            expect(
                fast.score == 0.0
                or (fast.recall, fast.span) == (exact.recall, exact.span),
                "prefilter changed a below-threshold answer into a different span",
            )
        expect(recall_bound(qry, ref) >= exact.recall, "bound is not an upper bound")


@check("tracker.every_event_is_returned_exactly_once")
def _():
    """A session log must not contain the same event twice.

    Regression: finishing a dhikr mid-corpus returned `events[-2:]`, which
    re-emitted the previous COUNTED. On the real morning corpus that reported a
    7-pass dhikr as 8 completions.
    """
    corpus = sample()
    tracker = Tracker(corpus)
    seen = []
    for segment in corpus.segments:
        for _repeat in range(segment.repeat):
            seen += feed_all(tracker, list(segment.units), step=6)
            seen += settle(tracker, 2)
    expect(
        len(seen) == len({id(e) for e in seen}),
        "the same event object was returned twice",
    )
    expect(seen == tracker.events, "returned stream and recorded stream disagree")
    completions = [e for e in seen if e.kind in (EventKind.COUNTED, EventKind.ADVANCED)]
    expected = sum(seg.repeat for seg in corpus.segments)
    expect(
        len(completions) == expected,
        f"{len(completions)} completions for {expected} passes",
    )


@check("lock.single_window_never_completes")
def _():
    kernel = LockKernel(LockPolicy(consecutive=3))
    decisions = [kernel.observe(0.99, 40) for _ in range(2)]
    expect(all(d is not Decision.COMPLETE for d in decisions), "two windows are not three")


@check("lock.completes_after_sustained_evidence")
def _():
    kernel = LockKernel(LockPolicy(consecutive=3))
    decisions = [kernel.observe(0.99, 40) for _ in range(3)]
    expect(decisions[-1] is Decision.COMPLETE, f"expected completion, got {decisions}")


@check("lock.a_gap_breaks_the_streak")
def _():
    kernel = LockKernel(LockPolicy(consecutive=3))
    kernel.observe(0.99, 40)
    kernel.observe(0.99, 40)
    kernel.observe(0.10, 40)  # nothing heard
    kernel.observe(0.99, 40)
    kernel.observe(0.99, 40)
    expect(kernel.streak == 2, f"streak must restart after silence, got {kernel.streak}")


@check("lock.cools_down_after_completing")
def _():
    kernel = LockKernel(LockPolicy(consecutive=2, cooldown_windows=2))
    kernel.observe(0.99, 40)
    expect(kernel.observe(0.99, 40) is Decision.COMPLETE, "should complete")
    expect(kernel.observe(0.99, 40) is Decision.NONE, "first cooling window claims nothing")
    expect(kernel.observe(0.99, 40) is Decision.NONE, "second cooling window claims nothing")


@check("lock.silence_is_never_a_verdict")
def _():
    kernel = LockKernel(LockPolicy(consecutive=2))
    expect(all(kernel.observe(0.0, 0) is Decision.NONE for _ in range(50)), "silence decides nothing")


@check("lock.policy_refuses_unsafe_settings")
def _():
    for bad in (LockPolicy(consecutive=1), LockPolicy(hold_score=0.9, advance_score=0.5)):
        try:
            bad.validated()
        except ValueError:
            continue
        raise AssertionError(f"unsafe policy accepted: {bad}")


# --------------------------------------------------------------------------
# 5. Tracker: position, counting, and what must never happen.
# --------------------------------------------------------------------------
@check("tracker.a_clean_session_finishes")
def _():
    corpus = trim_repeats(sample(), max_repeat=2)
    tracker = play(corpus, noise=0.01)
    expect(tracker.done, f"session did not finish; stopped at {tracker.position + 1}/{len(corpus)}")
    expect(len(tracker.events) > 0, "a finished session must leave evidence")


@check("tracker.every_dhikr_was_accounted_for")
def _():
    corpus = trim_repeats(sample(), max_repeat=2)
    tracker = play(corpus, noise=0.01)
    reached = {e.segment_id for e in tracker.events if e.kind is not EventKind.FINISHED}
    missing = [s.id for s in corpus.segments[:-1] if s.id not in reached]
    expect(not missing, f"passed through without evidence: {missing}")


@check("tracker.repeats_are_counted_not_skipped")
def _():
    corpus = trim_repeats(sample(), max_repeat=3)
    tracker = play(corpus, noise=0.01)
    counted = [e for e in tracker.events if e.kind is EventKind.COUNTED]
    expect(len(counted) >= 2, f"a dhikr said three times must be counted: {len(counted)} counts")
    repeats = {e.segment_id: e.repeat_index for e in tracker.events}
    expect(any(r >= 2 for r in repeats.values()), f"repeat indices never advanced: {repeats}")


@check("tracker.silence_never_moves_the_position")
def _():
    corpus = sample()
    tracker = Tracker(corpus)
    quiet = silent_pass(corpus.segments[0], random.Random(3), 200)
    feed_all(tracker, quiet)
    expect(tracker.position == 0, f"ambient sound moved the position to {tracker.position}")
    expect(not tracker.events, f"ambient sound produced events: {tracker.record()}")


@check("tracker.heavy_noise_holds_instead_of_advancing")
def _():
    corpus = trim_repeats(sample(), max_repeat=1)
    tracker = play(corpus, noise=0.30)
    expect(tracker.position == 0, f"a quarter-misheard session advanced to {tracker.position}")
    expect(not tracker.events, f"a quarter-misheard session produced events: {tracker.record()}")


@check("tracker.a_jump_needs_repetition_and_a_full_read")
def _():
    corpus = sample()
    target = corpus.segments[1]
    one_window = Tracker(corpus)
    feed_all(one_window, list(target.units[:3]))
    expect(one_window.position == 0, "three units of the next dhikr skipped the first one")

    patient = Tracker(corpus)
    events = feed_all(patient, list(target.units) + list(target.units))
    expect(patient.position == 1, f"a clean read of dhikr 2 must resync, position {patient.position}")
    skipped = [e for e in events if e.kind is EventKind.SKIPPED]
    expect(skipped and skipped[0].passed_over == (corpus.segments[0].id,), f"skip record wrong: {skipped}")


@check("tracker.a_record_never_accuses")
def _():
    corpus = sample()
    tracker = Tracker(corpus)
    feed_all(tracker, list(corpus.segments[1].units) * 2)
    for row in tracker.record():
        for banned in ("wrong", "missed", "error", "failed", "mistake"):
            expect(banned not in str(row).lower(), f"record accuses the person: {row}")


@check("tracker.the_echo_of_a_dhikr_cannot_count_it_twice")
def _():
    corpus = sample()
    tracker = Tracker(corpus)
    feed_all(tracker, list(corpus.segments[0].units))
    settle(tracker, 4)
    first = [e for e in tracker.events if e.segment_id == corpus.segments[0].id]
    expect(first, "the first dhikr should have advanced or counted")
    # The same audio is still in the buffer. Feeding nothing must not re-count it.
    before = len(tracker.events)
    settle(tracker, 20)
    after = [e for e in tracker.events[before:] if e.segment_id == corpus.segments[0].id]
    expect(not after, f"the first dhikr was counted again from its own echo: {after}")


@check("tracker.repeat_count_matches_what_was_said")
def _():
    corpus = sample()
    text = corpus.segments[2].arabic  # a dhikr with repeat > 1 in the sample
    source = Source(kind="quran", collection="test", reference="test")
    target = corpus.segments[2]
    single = Corpus(
        id="repeat", title="repeat",
        segments=(Segment(id="r", kind=target.kind, arabic=text, source=source, repeat=4),),
    )
    tracker = Tracker(single)
    stream = list(single.segments[0].units) * 4
    feed_all(tracker, stream, step=6)
    settle(tracker, 6)
    counted = sum(1 for e in tracker.events if e.kind is EventKind.COUNTED)
    advanced = sum(1 for e in tracker.events if e.kind is EventKind.ADVANCED)
    expect(
        counted + advanced == 4,
        f"four passes must produce four events (3 counted + 1 advanced), got {counted}+{advanced}",
    )
    expect(advanced == 1, f"exactly one advance after the last pass, got {advanced}")


@check("tracker.one_missed_dhikr_does_not_end_the_session")
def _():
    corpus = sample()
    tracker = Tracker(corpus)
    # say dhikr 1, then skip dhikr 2 entirely, then say 3, 4 and 5
    feed_all(tracker, list(corpus.segments[0].units))
    settle(tracker, 3)
    for segment in corpus.segments[2:]:
        feed_all(tracker, list(segment.units))
        settle(tracker, 3)
    expect(
        tracker.position >= len(corpus) - 1,
        f"after one missed dhikr the session must recover, stopped at {tracker.position + 1}/"
        f"{len(corpus)}",
    )
    skipped = [e for e in tracker.events if e.kind is EventKind.SKIPPED]
    expect(skipped, "the recovery must be recorded as a skip, not hidden")


@check("tracker.identical_neighbours_do_not_double_count")
def _():
    text = "سبحان الله وبحمده"
    source = Source(kind="hadith", collection="test", reference="test")
    corpus = Corpus(
        id="twin",
        title="two identical adhkar",
        segments=(
            Segment(id="a", kind="dhikr", arabic=text, source=source, repeat=1),
            Segment(id="b", kind="dhikr", arabic=text, source=source, repeat=1),
        ),
    )
    tracker = Tracker(corpus)
    events = feed_all(tracker, list(corpus.segments[0].units))
    events += settle(tracker, 4)
    expect(tracker.position == 1, f"first of two identical dhikr must advance, got {tracker.position}")
    expect(not [e for e in events if e.segment_id == "b"], "the second was counted from the first's audio")


# --------------------------------------------------------------------------
# 5b. Retrieval: coarse search before exact alignment, for corpora too large
#     for a forward band (a matn collection has thousands of entries).
# --------------------------------------------------------------------------
@check("retrieval.exact_text_ranks_first")
def _():
    from engine.retrieval import Index

    idx = Index()
    idx.add("a", list("abcdefghij"))
    idx.add("b", list("abcdezzzzz"))
    idx.add("c", list("qqqqqqqqqq"))
    hits = idx.search(list("abcdefghij"), k=2)
    expect(hits and hits[0].doc_id == "a", f"the exact document must rank first: {hits}")
    expect(hits[0].score > 0.99, f"an exact match must score ~1.0, got {hits[0].score:.3f}")


@check("retrieval.common_grams_alone_do_not_win")
def _():
    from engine.retrieval import Index

    idx = Index()
    for i in range(20):  # twenty documents sharing a common opening
        idx.add(f"common{i}", list("ab " * 6 + f"x{i}"))
    idx.add("target", list("ab cdefg hij"))
    hits = idx.search(list("ab cdefg hij"), k=3)
    expect(hits[0].doc_id == "target", f"shared filler must not outrank the real match: {hits}")


@check("retrieval.is_deterministic")
def _():
    from engine.retrieval import Index

    idx = Index()
    idx.add("b", list("abcdef"))
    idx.add("a", list("abcdef"))  # identical content: only the id can break the tie
    first = idx.search(list("abcdef"), k=2)
    second = idx.search(list("abcdef"), k=2)
    expect([h.doc_id for h in first] == [h.doc_id for h in second], "same query, same order")
    expect([h.doc_id for h in first] == ["a", "b"], f"ties must break by id: {first}")


@check("retrieval.survives_misheard_units")
def _():
    from engine.retrieval import Index

    idx = Index()
    docs = {
        "one": list("abcdefghijklmnop"),
        "two": list("qrstuvwxzy123456"),
        "three": list("AAAABBBBCCCCDDDD"),
    }
    for doc_id, units in docs.items():
        idx.add(doc_id, units)
    noisy = list("abcdefghijklmnop")
    for i in (2, 7, 11):  # three units misheard, ~19% of a 16-unit query
        noisy[i] = "zz"
    hits = idx.search(noisy, k=2)
    expect(hits and hits[0].doc_id == "one", f"the right text must survive 3 bad units: {hits}")


@check("retrieval.empty_query_returns_nothing")
def _():
    from engine.retrieval import Index

    idx = Index()
    idx.add("a", list("abcdef"))
    expect(idx.search([], k=3) == [], "an empty query must not invent results")


# --------------------------------------------------------------------------
# 6. Corpus discipline: citations, ids, counts.
# --------------------------------------------------------------------------
@check("corpus.every_dhikr_carries_a_citation")
def _():
    for segment in sample().segments:
        expect(segment.source.collection and segment.source.reference, f"{segment.id} has no source")


@check("corpus.a_source_cannot_be_empty")
def _():
    try:
        Source(kind="hadith", collection=" ", reference=" ")
    except ValueError:
        return
    raise AssertionError("an empty citation was accepted")


@check("corpus.ids_are_unique")
def _():
    ids = [s.id for s in sample().segments]
    expect(len(ids) == len(set(ids)), "duplicate ids in the sample corpus")


@check("corpus.repeat_is_positive")
def _():
    for segment in sample().segments:
        expect(segment.repeat >= 1, f"{segment.id} has repeat {segment.repeat}")


@check("corpus.sample_is_labelled_synthetic")
def _():
    raw = DATA.read_text(encoding="utf-8")
    expect("SYNTHETIC" in raw, "the sample corpus must announce that it is not a published compilation")


# --------------------------------------------------------------------------
# 7. Repository discipline.
# --------------------------------------------------------------------------
@check("repo.engine_makes_no_network_calls")
def _():
    banned = ("import " + "requests", "import " + "urllib", "import " + "socket", "import " + "http")
    for path in (ROOT / "engine").rglob("*.py"):
        if path.name == "run_checks.py":
            continue  # the gate names those modules on purpose; it uses none of them
        text = path.read_text(encoding="utf-8")
        for needle in banned:
            expect(needle not in text, f"{path.name} reaches the network: {needle}")


@check("repo.replay_is_deterministic")
def _():
    corpus = trim_repeats(sample(), max_repeat=2)
    first = play(corpus, noise=0.01).record()
    second = play(corpus, noise=0.01).record()
    expect(first == second, "the same synthetic session produced two different records")


@check("repo.a_session_replays_in_reasonable_time")
def _():
    corpus = trim_repeats(sample(), max_repeat=2)
    start = time.perf_counter()
    play(corpus, noise=0.01)
    elapsed = time.perf_counter() - start
    expect(elapsed < 10.0, f"a 62-window replay took {elapsed:.1f}s (budget 10s)")


# --------------------------------------------------------------------------
# 8. Debt: things this repository cannot check yet. These are not passes.
# --------------------------------------------------------------------------
def register_debt() -> None:
    skip(
        "audio.accuracy_on_real_recordings",
        "no recordings in the repository; the demo alphabet is synthetic. Needs a "
        "consented adhkar corpus of at least 10 speakers before any accuracy claim.",
    )
    skip(
        "audio.calibrated_spoken_text",
        "the shipped letter map is demo-ipa-lite-v0. A real table must be generated "
        "from the chosen recogniser's own output units, then re-measured.",
    )
    skip(
        "device.advance_latency",
        "needs a phone: how long after the last word before the UI moves. Target is "
        "under 1.5 s at the 95th percentile; unmeasurable here.",
    )
    skip(
        "product.false_advance_rate",
        "the number that decides whether this idea works: how often the engine moves "
        "while the person is still on the previous dhikr. Requires real sessions.",
    )


def main() -> int:
    register_debt()
    failures: list[tuple[str, str]] = []
    passed = 0
    print(f"gate: {len(CHECKS)} executable checks, {len(SKIPS)} known gaps\n")
    for name, fn in CHECKS:
        try:
            fn()
        except Exception as exc:  # noqa: BLE001 - the gate must catch everything
            failures.append((name, f"{type(exc).__name__}: {exc}"))
            print(f"FAIL  {name}")
            if str(exc):
                print(f"      {exc}")
            traceback.print_exc(limit=2)
        else:
            passed += 1
            print(f"PASS  {name}")

    print(f"\n{passed} passed, {len(failures)} failed, {len(SKIPS)} skipped")
    if SKIPS:
        print("\nSKIPPED — these are debt, not green:")
        for name, reason in SKIPS:
            print(f"  - {name}\n      {reason}")
    if failures:
        print("\nFAILED:")
        for name, err in failures:
            print(f"  - {name}: {err}")
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
