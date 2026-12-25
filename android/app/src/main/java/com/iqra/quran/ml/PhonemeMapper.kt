package com.iqra.quran.ml

import android.util.Log
import com.iqra.quran.data.WordStatus
import java.io.InputStream

/**
 * Compares what was heard with the text of the Quran, word by word. Pure logic: no
 * audio, no Android screens. The text comes from a [SpokenText], written in the sounds
 * of the model that listens.
 */
/**
 * Fraction of a word's own units that must be heard before a WRONG verdict is
 * claimed; below it a contradiction yields UNKNOWN, meaning no verdict.
 *
 * A word cannot be pronounced wrongly on the part of it nobody heard, and the DP
 * will attribute a neighbour's phonemes to a word it only caught part of -
 * especially once a slice rebase lands mid-word, which happens on every lock
 * move. Measured on 20 Al-Dosari surahs (34059 CORRECT, 1454 WRONG): 40 % of the
 * WRONG verdicts sat on words heard below 0.80 of their own units, and were
 * reported on device as the app "wronging" the reciter. It is the same threshold
 * as the existing "barely covered means it was not said" rule, applied to the
 * other side of the word.
 */
internal const val WRONG_MIN_HEARD_COVERAGE = 0.80f

// ---- free-choice madd ------------------------------------------------------
//
// ~19% of madd sites (9,706 of 51,395) are free choice, where the register
// lists several legal lengths and the shipped table asserts only the canonical
// one. A reciter holding a DIFFERENT legal length is not in error, so all
// lengths of the SAME madd bearer intern to one id and score as a match.
// A 'اا' is never a 'وو' or a 'يي'.
private val ALEF_MADD = setOf("اا", "ااۜ", "اااا", "ااااا", "اااااا")
private val WAW_MADD = setOf(
    "وو", "ووو", "ووَ", "ووُ", "ووِ", "وووَ", "وووُ", "وووِ",
    "ۥ", "ۥۥ", "ۥۥۥ", "ۥۥۥۥ", "ۥۥۥۥۥ", "ۥۥۥۥۥۥ",
)
// The conjunction waw as the shipped table itself writes it: 18:52 is
// `وَجَعَلْنَا`, 18:32 is `وووَجَعَلْنَا`; 2:4 is `وَللَذِينَ`, 6:114 is
// `وووَللَذِينَ`. Both spellings are units of the recogniser's own alphabet.
// This is NOT a matcher class: letting the pair match inside the DP shifts the
// traceback, and on the phone's own judged windows that produced 5 new WRONGs
// in words with no conjunction. It is used only by the post-traceback verdict
// upgrade below. `وووَ` stays in WAW_MADD for isMaddUnit (advisory).
// The 2-run `ووَ` is deliberately absent - it is the geminate in
// `بِقُووَتِ`, `عَدُووَ` and `تَطَووَعَ`, and must stay a mismatch.
private val WAW_CONJ = setOf("وَ", "وووَ")
private val YAA_MADD = setOf(
    "يي", "ييي", "ييَ", "ييُ", "ييِ", "يييَ", "يييُ", "ييييي",
    "ۦ", "ۦۦ", "ۦۦۦ", "ۦۦۦۦ", "ۦۦۦۦۦ", "ۦۦۦۦۦۦ",
)

/**
 * True when a unit is a free-choice madd bearer of any class.
 *
 * Used by the verdict guard, not by the matcher: [canonicalId] already interns
 * the LENGTHS of one bearer so a held-4 against a held-2 matches. What it does
 * not do is stop a madd unit being charged when the reciter chose a legal
 * NON-elongated realisation the table does not assert - the register lists
 * several lengths at ~19% of madd sites and the table stores one. That charge
 * is a difference the engine cannot represent, so it must not accuse.
 */
private fun isMaddUnit(u: String): Boolean =
    u in ALEF_MADD || u in WAW_MADD || u in YAA_MADD

private fun isConjunctionPair(a: String, b: String): Boolean =
    a != b && a in WAW_CONJ && b in WAW_CONJ

// ---- advisory units: never the reason for a WRONG --------------------------
//
// Madd length, the idgham merge material (`۾۾۾`), the marked qalqalah form
// (`قڇ` ...), ghunnah (`ں`) and a geminate meem/nun are sounds the engine
// cannot fairly grade: the table asserts one form or length, the reciter may
// lawfully choose another, and the recogniser may lose the colour without the
// word being wrong. They remain evidence that the word was UTTERED; they may
// never be the contradiction that makes it red. This is the general form of
// the madd and qalqalah guards below - those stay because records from older
// builds still need their narrower rule.
private val ADVISORY_TAILS = setOf(
    '\u064e', '\u064f', '\u0650', '\u0652', '\u0651', '\u0670', '\u0640',
)

private fun isAdvisoryUnit(u: String): Boolean {
    if (isMaddUnit(u)) return true
    if (u.contains('\u06FE') || u.contains('\u0687') || u.contains('\u06BA')) return true
    var body = u
    while (body.isNotEmpty() && body.last() in ADVISORY_TAILS) body = body.dropLast(1)
    return body.length >= 2 && body.all { it == body[0] } &&
        (body[0] == '\u0645' || body[0] == '\u0646')
}

// ---- qalqalah form: a marked qalqalah read as its plain self ----------------
// The table asserts the MARKED qalqalah unit (a letter carrying U+0687
// TCHEHEH, e.g. `قڇ`/`بڇ`/`جڇ`/`دڇ`/`طڇ`). The recogniser often answers with
// the SAME letter's plain vowelled form (`قَ`, `بَ`, ...). That charge is a
// difference the engine cannot represent - qalqalah bounce is not reliably
// separable inside an otherwise-passing word - so it must not accuse. Measured
// on the reference corpus (tajweed_sites.py): 59 of 2,115 charges are this
// exact shape, zero are added. Same family shape as the madd guard above.
private const val QALQALAH_MARK = "\u0687"
private val QALQALAH_TAILS = setOf(
    "\u064e", "\u064f", "\u0650", "\u064b", "\u064c", "\u064d", "\u0652",
)

/** Unit minus a trailing harakah/tanwin/sukun and a trailing U+0687 marker. */
private fun qalqalahBody(u: String): Pair<String, Boolean> {
    var body = u
    if (body.isNotEmpty() && body.last().toString() in QALQALAH_TAILS) body = body.dropLast(1)
    var flagged = false
    if (body.isNotEmpty() && body.last() == QALQALAH_MARK[0]) {
        body = body.dropLast(1)
        flagged = true
    }
    return body to flagged
}

/**
 * True when a charged unit's expectation is a MARKED qalqalah unit and the
 * emission that answered it carries the same letter body WITHOUT the mark.
 * Blame removed, never added; a different letter body still accuses.
 */
private fun isQalqalahFormSubstitution(expected: String, heard: String): Boolean {
    val (expBody, expFlagged) = qalqalahBody(expected)
    if (!expFlagged) return false
    val (heardBody, heardFlagged) = qalqalahBody(heard)
    return !heardFlagged && expBody == heardBody
}

@Volatile var maddEquivalenceMatching: Boolean = true
    private set

// ---- final vowel on a word-final consonant ---------------------------------
//
// 26,733 of the table's 77,481 words - 34.5% - end on a bare consonant with no
// i'rab vowel: 'يُنفِقُونَ' is stored as `يُ ںںں فِ قُ ۥۥۥۥ ن`, so the last unit is a
// bare `ن`. The model has no such thing: it emits `نَ`, because a reciter says
// the fatḥa. `ن` and `نَ` are DIFFERENT tokens in tokens.txt, so the DP charges
// the recited vowel as a substitution against that final consonant.
//
// Measured on the user's own 10 October session, using the blame position the
// record now carries: 9 of its 10 WRONG words were blamed on the LAST unit, and
// they are almost all the plural masculine and pronoun endings - 'ٱلضَّآلِّينَ',
// 'يُنفِقُونَ', 'ٱلْمُفْلِحُونَ', 'بِمُؤْمِنِينَ', 'يَعْمَهُونَ', 'وَتَرَكَهُمْ',
// 'يَرْجِعُونَ'. None of them carries a silent-letter mark, so the optional-final
// guard could not see them.
//
// The reference reciter proves the mechanism. In Al-Baqarah he emits `نَ` 680
// times and bare `ن` 450 times, so both forms are real and neither can be
// discarded. The fix therefore mirrors the madd rule: intern every variant of
// ONE word-final consonant to one id, so the DP accepts whichever the reciter
// chose. Like the madd rule, it can only ever remove blame - it cannot accuse.
// Letters measured to end a word BARE in the table while the mushaf prints a
// vowel on them: nun 2,936, ha 2,169, ra 248, mim 228, dal 104, ba 93, ta-marbuta
// 49, lam 41, qaf 24, kaf 13, sin 10.
//
// Waw and ya are deliberately ABSENT. As semi-vowels they carry vowels of their
// own - the fatha on waw is the fatha of 'وَاو' - so relaxing them would hide a
// real error. The list is measured, not chosen: engine/replay/final_vowel_parity.py
// asserts every letter here and asserts that waw and ya stay out.
private val FINAL_VOWELLESS = "نهمردبةقلسعجثزتفطظشح"
private val SHORT_VOWELS = charArrayOf('َ', 'ُ', 'ِ', 'ْ')

/**
 * The id for one of these consonants, ignoring the case vowel on it.
 *
 * [canonicalId] applies this to EVERY unit, not only the last one, so the
 * shipped matcher is the GLOBAL-collapse variant: 'نَ' mid-word and bare 'ن'
 * share an id, and a mid-word short vowel can never decide a verdict. The
 * harness rule is position-aware instead - and the two rules were
 * measured to disagree on 187 words: the app accuses 489, the harness 566,
 * and making the app position-aware would add 81 accusations on the
 * reference reciter (all marginal, all false on reference audio). See
 * docs/STATUS.md, 20 October. Do not "fix" [canonicalId] without
 * re-measuring that sweep.
 */
private fun finalVowelId(u: String): String? {
    if (u.isEmpty()) return null
    val last = u.last()
    if (last in SHORT_VOWELS) {
        val stem = u.dropLast(1)
        if (stem.isNotEmpty() && stem.last() in FINAL_VOWELLESS) return "<fin-${stem.last()}>"
        return null
    }
    if (last in FINAL_VOWELLESS) return "<fin-$last>"
    return null
}

private fun canonicalId(u: String): String {
    // Restoring single-realisation matching (maddNeverAccuses=false) is a
    // MEASUREMENT mode: the DP must then distinguish "held 4" from "held 2",
    // which it cannot do reliably, so the same reciter scores wrong more
    // often. It must never be the basis for a verdict - the pref doc says so,
    // and this branch is the only thing that makes the setting real.
    if (!maddEquivalenceMatching) return finalVowelId(u) ?: u
    return when {
        u in ALEF_MADD -> "<madd-alef>"
        u in WAW_MADD -> "<madd-waw>"
        u in YAA_MADD -> "<madd-ya>"
        else -> finalVowelId(u) ?: u
    }
}

object PhonemeMapper {
    private const val TAG = "PhonemeMapper"

    /**
     * The evidence floor in force right now, which the user's strictness setting
     * can lower. Read from [heardCoverageFloor], set once at engine start.
     *
     * It is a `var` rather than a `const` because a setting must be able to
     * change it, and the recorded constant stays the validated default: a session
     * record carries the floor actually in force, so a number produced under a
     * lowered floor is never mistaken for one produced under the validated one.
     */
    @Volatile var WRONG_MIN_HEARD: Float = WRONG_MIN_HEARD_COVERAGE
        private set

    /**
     * Apply the user's strictness. Called once when the engine starts, never
     * mid-session: changing the floor between two frames of one session would
     * make the verdicts incomparable, which is worse than a strict setting.
     */
    fun setHeardCoverageFloor(floor: Float) {
        WRONG_MIN_HEARD = floor.coerceIn(0.30f, 0.95f)
        Log.i(TAG, "WRONG evidence floor set to $WRONG_MIN_HEARD (validated default $WRONG_MIN_HEARD_COVERAGE)")
    }

    /**
     * Apply the madd-tolerance preference, once at engine start, never
     * mid-session (same contract as [setHeardCoverageFloor]). Default true is
     * the only judging mode: madd length must never decide a verdict. False
     * restores single-realisation matching for measuring only.
     *
     * Clears the expected-unit cache because every ayah's symbol-id table is
     * built through canonicalId; leaving it would let one session be judged by
     * two rules.
     */
    @Synchronized
    fun setMaddEquivalence(on: Boolean) {
        if (maddEquivalenceMatching == on) return
        maddEquivalenceMatching = on
        expectedCache.clear()
        Log.i(TAG, "madd-equivalent matching set to $on")
    }

    /** The text as the model in use writes it. */
    @Volatile private var text: SpokenText = TaughtText
    private val expectedCache = HashMap<Int, Expected>()

    /** Compare with [text] from now on. Between sessions only. False when it cannot be
     *  read, and then nothing changes. */
    @Synchronized
    fun use(text: SpokenText, asset: (String) -> InputStream): Boolean {
        val read = try {
            text.load(asset)
        } catch (t: Throwable) {
            Log.w(TAG, "the text could not be read", t)
            false
        }
        if (read && this.text !== text) {
            this.text = text
            expectedCache.clear()
        }
        return read
    }

    /**
     * An ayah expressed in the model's own alphabet: the phoneme UNITS to
     * align against, plus the unit->word map used for per-word verdicts.
     */
    data class Expected(
        val wordCount: Int,
        val units: List<String>,
        /** units[i] belongs to word unitWord[i]. */
        val unitWord: IntArray,
        /** Per word, every other right way to say it. Only [judge] looks at these. */
        val otherWays: List<List<List<String>>> = emptyList(),
    ) {
        /** Per word its ways, the usual one first. */
        private val ways: List<List<List<String>>> by lazy(LazyThreadSafetyMode.PUBLICATION) {
            val usual = List(wordCount) { ArrayList<String>() }
            for (i in units.indices) usual[unitWord[i]].add(units[i])
            List(wordCount) { w -> listOf(usual[w]) + otherWays.getOrNull(w).orEmpty() }
        }

        internal val paths: UnitAligner.Paths by lazy(LazyThreadSafetyMode.PUBLICATION) {
            UnitAligner.Paths(
                ways.map { w -> w.map { f -> IntArray(f.size) { idOf(f[it]) } } },
                ways.map { w -> w.map { f -> IntArray(f.size) { letterOf(f[it]) } } },
            )
        }

        internal fun unitAt(column: Int): String =
            ways[paths.word[column]][paths.way[column]][paths.unit[column]]

        /** Each unit's process-wide id, comparable across ayat. */
        val textIds: IntArray by lazy(LazyThreadSafetyMode.PUBLICATION) {
            IntArray(units.size) { textId(units[it]) }
        }

        @Volatile private var ids: Map<String, Int>? = null

        /**
         * Unit -> dense id, built once per ayah and reused by every alignment
         * against it. The lock policy aligns the same candidate ayat several
         * times a second, so this must not be rebuilt per call. The lazy init is
         * a benign race: two threads may both build it, both produce identical
         * content, and the last write wins.
         */
        val symbolIds: Map<String, Int>
            get() {
                var m = ids
                if (m == null) {
                    m = HashMap(units.size * 2)
                    for (u in units) m.getOrPut(canonicalId(u)) { m.size }
                    // After the usual units, so that these keep their ids. A sound that
                    // only another way has is still no sound of the usual one.
                    for (w in otherWays) for (f in w) for (u in f) m.getOrPut(canonicalId(u)) { m.size }
                    ids = m
                }
                return m
            }

        internal fun idOf(unit: String): Int = symbolIds[canonicalId(unit)] ?: -1
    }

    /** An ayah as it should be said, cached. Null when the text has no such ayah. */
    @Synchronized
    fun expected(surah: Int, ayah: Int): Expected? {
        val key = surah * 1000 + ayah
        return expectedCache[key] ?: expected(surah, ayah, text)?.also { expectedCache[key] = it }
    }

    /** The same in [text], whichever model is listening now: to read an old record. */
    fun expected(surah: Int, ayah: Int, text: SpokenText): Expected? {
        val words = text.words(surah, ayah) ?: return null
        val owner = IntArray(words.sumOf { it.size })
        var at = 0
        for (w in words.indices) repeat(words[w].size) { owner[at++] = w }
        if (at == 0) return null
        return Expected(words.size, words.flatten(), owner, text.otherWays(surah, ayah))
    }

    /** Sounds heard after a word that show it is over, and that its place is settled. */
    private const val GONE_ON = 2
    private const val SETTLED_AFTER = 6

    /** How much of the word beside it must have been heard to vouch for a word's place. */
    private const val BESIDE_HEARD = 0.75f

    /** Whether [heard] could be the first sounds of an ayah: letter by letter it opens it. */
    fun opens(heard: List<String>, surah: Int, ayah: Int): Boolean {
        val units = expected(surah, ayah)?.units ?: return false
        return heard.size <= units.size && heard.indices.all { letterOf(units[it]) == letterOf(heard[it]) }
    }

    /** Whether [unit] could be the last sound of an ayah. */
    fun closes(unit: String, surah: Int, ayah: Int): Boolean =
        expected(surah, ayah)?.units?.lastOrNull()?.let { letterOf(it) == letterOf(unit) } ?: false

    /** Every right way to say each word of an ayah, in plain letters and vowels. */
    fun plain(surah: Int, ayah: Int): List<List<String>>? = text.plain(surah, ayah)?.map(::withStops)

    data class Alignment(
        val statuses: List<WordStatus>,
        val emitWord: IntArray,
        /** Mean chosen-token probability per expected word (-1 = no evidence). */
        val wordProb: FloatArray,
        /** Expected units aligned 1:1 with an emission. */
        val unitsMatched: Int = 0,
        val unitsTotal: Int = 0,
        /**
         * Per expected word, the fraction of ITS OWN units that were matched -
         * how much of that word the emission accounts for.
         *
         * The per-word ok/total was always computed to build `statuses` and then
         * discarded. It is the evidence needed to tell "this word was said
         * wrongly" from "we only caught part of this word": both produce
         * `bad > 0`, and the WRONG verdict used to be claimed on either. A word
         * cannot be pronounced wrongly on the part of it nobody heard.
         *
         * -1 means the word has no units, so no evidence either way.
         */
        val wordCoverage: FloatArray = FloatArray(0),
        /**
         * For each word, true when its FIRST expected unit was judged wrong -
         * the precise shape of "the reciter may have changed how this word
         * begins" at a waqf mark. Set inside align; never guessed afterward.
         */
        val wrongAtWordStart: BooleanArray = BooleanArray(0),
        /**
         * For each word, true when its LAST expected unit was judged wrong -
         * the precise shape of "the final letter did not sound as the table
         * asserts". 3,559 words in the mushaf end in a high mark (۟, ۢ, ۭ) that
         * licenses the final letter to be unsounded, and a table that cannot
         * represent that must not accuse on it.
         */
        val wrongAtWordEnd: BooleanArray = BooleanArray(0),
        /**
         * For each word, where inside that word the mismatch BEGINS, as a
         * fraction of its own units: 0.0 is the first unit, 1.0 is the last,
         * -1f when the word was not contradicted at all.
         *
         * Added after the whole-corpus sweep and the device sessions disagreed
         * about which words get accused. The corpus (which fits its own window)
         * blames the FIRST word of an ayah 42% of the time; the device blames it
         * 10% of the time, and the dominant device class has no textual
         * signature at all. Neither figure can say WHERE in a word the mismatch
         * sits, and that is the question that separates a boundary artefact from
         * a wrong phoneme. This answers it, per session, from the phone.
         */
        val wrongStartFrac: FloatArray = FloatArray(0),
        /**
         * For each word, true when its FIRST contradicted unit is a free-choice
         * madd bearer (alef/waw/ya elongation). The register lists several legal
         * lengths at ~19% of madd sites and the table asserts one, so a reciter
         * who chose a different legal realisation is charged on a sound the
         * engine cannot represent - the same shape as [wrongAtWordEnd] and the
         * optional-final guard. Set inside align from the same traceback; the
         * verdict guard demotes on it, it never accuses.
         */
        val wrongAtMadd: BooleanArray = BooleanArray(0),
        /**
         * Per expected word, the kind split of its units: how many the emission
         * answered with a DIFFERENT sound, how many it answered with nothing,
         * and the word's own unit count. Derived from the same traceback as
         * every other field - the report's kind line and the verdict it sits
         * under cannot disagree. Report data; no verdict rule reads these.
         * A WRONG verdict requires bad > 0, so substituted >= 1 on every row
         * the record writes; missed alone (bad == 0) falls to SKIPPED.
         */
        val wordSubstituted: IntArray = IntArray(0),
        val wordMissed: IntArray = IntArray(0),
        val wordUnitsTotal: IntArray = IntArray(0),
        /**
         * For each word, true when EVERY contradiction is a charged unit
         * whose expectation is a MARKED qalqalah unit (U+0687) answered by the
         * same letter body WITHOUT the mark - a recogniser failure to hear the
         * bounce inside an otherwise-passing word, not evidence of a mistake.
         * Measured (tajweed_sites.py): 59 of 2,115 corpus charges, zero added.
         * The verdict guard demotes on it; it never accuses. A word with any
         * other substitution is NOT flagged, so blame is not hidden.
         */
        val wrongAtQalqalahForm: BooleanArray = BooleanArray(0),
        /** Per word, how many of its first and of its last units nothing was heard for. */
        private val missingAtStart: IntArray = IntArray(0),
        private val missingAtEnd: IntArray = IntArray(0),
    ) {
        /** How a neighbour of a word was heard: not right beside it, right beside it, or
         *  also well enough to know which sounds are whose. */
        enum class Beside { NO, YES, WHOLE }

        /**
         * What was heard where a word stands: indices of the sounds.
         *
         * [over]: the reciter has gone on from it. [settled]: far enough that its place
         * will not change any more; while an ayah is being recited, words are seated on
         * sounds that turn out to be others'. [before] and [after] are its neighbours. An
         * ayah's first word has none before it, and is well placed where nothing else was
         * said; [after] is null for the last.
         */
        class Place(
            val sounds: IntRange, val over: Boolean, val settled: Boolean, val before: Beside, val after: Beside?,
        ) {
            /** The same place in a list that has [n] sounds before this one. */
            fun from(n: Int) = Place(sounds.first + n..sounds.last + n, over, settled, before, after)

            /** The same without its last sounds, from [n] on. */
            fun until(n: Int) = Place(sounds.first until n, over, settled, before, after)
        }

        /**
         * Where word [w] was heard. The sounds taken for it, and at an edge where it
         * lacks one also those beside it that are [free]: something else said in its
         * place. An empty range when there are none. Null when nothing after the word was
         * heard either, so it has not been reached.
         */
        fun heardOf(w: Int, free: (Int) -> Boolean = { true }): Place? {
            var first = -1
            var last = -1
            var before = -1
            var after = emitWord.size
            var later = 0
            for (i in emitWord.indices) {
                val owner = emitWord[i]
                if (owner == w) {
                    if (first < 0) first = i
                    last = i
                } else if (owner in 0 until w) before = i
                else if (owner > w) {
                    if (later++ == 0) after = i
                }
            }
            val ends = w == wordUnitsTotal.size - 1
            if (first < 0) {
                if (later == 0) return null
                first = if (before >= 0) before + 1 else after
                last = after - 1
            } else {
                var room = missingAtStart.getOrElse(w) { 0 }
                while (room-- > 0 && first - 1 > before && free(first - 1)) first--
                room = missingAtEnd.getOrElse(w) { 0 }
                while (room-- > 0 && last + 1 < after && free(last + 1)) last++
            }
            // Of an ayah's last word what follows is the next ayah's, and no word here
            // claims it.
            val gone = emitWord.size - 1 - last
            val over = if (ends) gone >= GONE_ON else later >= GONE_ON
            fun beside(n: Int, touches: Boolean) = when {
                !touches -> Beside.NO
                wordCoverage[n] >= BESIDE_HEARD -> Beside.WHOLE
                else -> Beside.YES
            }
            return Place(
                first..last, over,
                settled = over && gone >= SETTLED_AFTER,
                before = if (w == 0) (if (first == 0) Beside.WHOLE else Beside.NO)
                else beside(w - 1, before == first - 1 && emitWord.getOrNull(before) == w - 1 && missingAtEnd[w - 1] == 0),
                after = if (ends) null
                else beside(w + 1, after == last + 1 && emitWord.getOrNull(after) == w + 1 && missingAtStart[w + 1] == 0),
            )
        }

        /** Fraction of this ayah's phonemes the emission accounts for. */
        val coverage: Float
            get() = if (unitsTotal == 0) 0f else unitsMatched.toFloat() / unitsTotal
    }

    /**
     * The letter behind a unit, whatever its vowel, length or doubling. The small
     * waw and ya of a long vowel are the letters they stand for.
     */
    private fun letterOf(u: String): Int {
        for (c in u) {
            if (c == '\u06E5') return '\u0648'.code
            if (c == '\u06E6') return '\u064A'.code
            if (c in '\u0621'..'\u063A' || c in '\u0641'..'\u064A') return c.code
        }
        return -1 - (u.hashCode() and 0x7FFFFFFF)
    }

    private val textIdOf = HashMap<String, Int>()

    /** One id space for every ayah. [Expected.symbolIds] is per ayah, so it
     *  cannot compare what was heard with several ayat at once. */
    private fun textId(u: String): Int = synchronized(textIdOf) {
        textIdOf.getOrPut(canonicalId(u)) { textIdOf.size }
    }

    /**
     * Where the last sounds heard sit in the text.
     *
     * [identity] is the share of them the text explains, [lead] how much better
     * that place is than any other: a phrase the passage repeats has no lead.
     */
    class Place(
        val ayah: Int,
        /** Zero-based word within the ayah. */
        val word: Int,
        /** How far into the ayah, 0..1. */
        val into: Float,
        val identity: Float,
        val lead: Float,
    )

    /** Find the reciter in ayat [from]..[to] of [surah]. Null without evidence. */
    fun locate(tail: List<String>, surah: Int, from: Int, to: Int): Place? {
        if (tail.isEmpty()) return null
        val ayat = (from..to).mapNotNull { a -> expected(surah, a)?.let { a to it } }
        val size = ayat.sumOf { it.second.units.size }
        if (size == 0) return null
        val text = IntArray(size)
        var at = 0
        for ((_, e) in ayat) {
            e.textIds.copyInto(text, at)
            at += e.textIds.size
        }
        val cost = UnitAligner.locate(IntArray(tail.size) { textId(tail[it]) }, text)
        var best = 1
        for (j in 1..size) if (cost[j] < cost[best]) best = j
        // The neighbouring positions are the same place, a sound early or late.
        var rival = tail.size
        for (j in 1..size) {
            if (kotlin.math.abs(j - best) > tail.size / 2 && cost[j] < rival) rival = cost[j]
        }
        var start = 0
        for ((a, e) in ayat) {
            if (best <= start + e.units.size) {
                val unit = best - start - 1
                return Place(
                    a, e.unitWord[unit], (unit + 1f) / e.units.size,
                    1f - cost[best] / tail.size.toFloat(),
                    (rival - cost[best]) / tail.size.toFloat(),
                )
            }
            start += e.units.size
        }
        return null
    }

    /** Units as the ids of [expected]; -1 where the ayah has no such unit. */
    private fun ids(units: List<String>, expected: Expected) = IntArray(units.size) { expected.idOf(units[it]) }

    /**
     * How many of [emitted]'s symbols it took to say [expected] as far as it
     * was said; 0 when none of it was heard. See [UnitAligner.endOf].
     */
    fun heardThrough(emitted: List<String>, expected: Expected): Int =
        UnitAligner.endOf(ids(emitted, expected), ids(expected.units, expected))

    /**
     * Unit-level edit DP of emitted phonemes against an ayah's expected units.
     * Insertions (extra sounds) are ignored, so leading noise such as
     * istiaadha or basmala cannot reduce coverage. A word is CORRECT only when
     * every one of its units matches, WRONG on substitution, SKIPPED when none
     * match. emitWord maps each emission index to its expected word index (-1).
     */
    fun align(
        emitted: List<String>,
        expected: Expected,
        probs: FloatArray? = null,
    ): Alignment = align(emitted, expected, probs, forVerdict = false)

    /**
     * The alignment a VERDICT is read from.
     *
     * Same flags, same rules as [align], but each word is seated where it was
     * said - see [UnitAligner.seat]. [align] stays as it is for the lock, whose
     * thresholds were measured on its coverage.
     */
    fun judge(emitted: List<String>, expected: Expected): Alignment =
        align(emitted, expected, null, forVerdict = true)

    private fun align(
        emitted: List<String>,
        expected: Expected,
        probs: FloatArray?,
        forVerdict: Boolean,
    ): Alignment {
        val m = expected.wordCount
        val n = emitted.size
        if (expected.units.isEmpty() || n == 0) {
            return Alignment(
                if (expected.units.isEmpty()) List(m) { WordStatus.SKIPPED } else emptyList(),
                IntArray(n) { -1 },
                FloatArray(m) { -1f },
                0, expected.units.size,
            )
        }
        // Units are interned to ints once per ayah, so the hot loop compares ints
        // instead of Arabic strings. A sound the ayah does not have becomes -1,
        // which never equals an expected id, so it stays a substitution.
        val qry = ids(emitted, expected)

        // The traceback itself lives in UnitAligner so CI can execute it on the
        // JVM. Everything below is DERIVED from that one path, so the flags, the
        // word map and the coverage cannot drift from the alignment that
        // produced them - there is only one traceback in the codebase.
        val flat: List<String>
        val wordOf: IntArray
        val refToQuery: IntArray
        if (forVerdict) {
            // A verdict compares each word with the way it was said.
            val paths = expected.paths
            val seats = UnitAligner.seat(qry, IntArray(n) { letterOf(emitted[it]) }, paths)
            flat = seats.columns.map(expected::unitAt)
            wordOf = IntArray(flat.size) { paths.word[seats.columns[it]] }
            refToQuery = seats.sounds
        } else {
            flat = expected.units
            wordOf = expected.unitWord
            refToQuery = UnitAligner.refToQuery(qry, ids(flat, expected))
        }
        val ref = ids(flat, expected)
        val len = flat.size

        val matched = BooleanArray(len)
        val wrong = BooleanArray(len)
        val emitWord = IntArray(n) { -1 }
        var unitsMatched = 0
        val wordSubstituted = IntArray(m)
        val wordMissed = IntArray(m)
        val wordUnitsTotal = IntArray(m)
        for (j in ref.indices) {
            wordUnitsTotal[wordOf[j]]++
            val qi = refToQuery[j]
            if (qi < 0) {
                wordMissed[wordOf[j]]++
                continue
            }
            if (qry[qi] == ref[j]) {
                matched[j] = true
                unitsMatched++
            } else {
                wrong[j] = true
                wordSubstituted[wordOf[j]]++
            }
            emitWord[qi] = wordOf[j]
        }

        // The table's own conjunction spellings: 18:52 `وَجَعَلْنَا` vs 18:32
        // `وووَجَعَلْنَا`; 2:4 `وَللَذِينَ` vs 6:114 `وووَللَذِينَ`. A word
        // whose ONLY charge is that length, on its FIRST unit, is upgraded
        // here - after the traceback, never inside it. Letting the pair match
        // in the DP removed the same corpus accusations but shifted the
        // traceback: 5 new WRONGs on the phone's own judged windows, in words
        // with no conjunction, because the freed token was charged to a
        // neighbour. This can only turn a charge into a match. Blame removed,
        // never added.
        for (wi in 0 until m) {
            var charges = 0
            var eligible = true
            var missing = false
            for (k in flat.indices) {
                if (wordOf[k] != wi) continue
                if (!wrong[k] && refToQuery[k] < 0) missing = true
                if (!wrong[k]) continue
                charges++
                val qi = refToQuery[k]
                val first = k == 0 || wordOf[k - 1] != wi
                if (!first || qi < 0 || qi >= emitted.size ||
                    !isConjunctionPair(flat[k], emitted[qi])
                ) {
                    eligible = false
                }
            }
            if (charges == 0 || missing || !eligible) continue
            for (k in flat.indices) {
                if (wordOf[k] != wi || !wrong[k]) continue
                wrong[k] = false
                matched[k] = true
                wordSubstituted[wi]--
                unitsMatched++
            }
        }

        val wordHeard = FloatArray(m) { -1f }
        // Which words have a substitution on their very first unit: the marker
        // for "the word's beginning may have been read in isolation" at a waqf
        // boundary. The verdict rule itself stays where it is; this only hands
        // the consumer the information a waqf policy needs.
        val wrongAtWordStart = BooleanArray(m)
        val wrongAtWordEnd = BooleanArray(m)
        // First CONTRADICTED unit per word, and whether it is a free-choice madd
        // bearer. Distinct from wrongAtWordStart (which fires only when the very
        // first unit is wrong): a word can match its opening and be charged on a
        // madd in the middle or at the end, and that charge is the one the guard
        // must see. Blame removed, never added.
        val wrongAtMadd = BooleanArray(m)
        // QALQALAH_FORM: a charged unit whose expectation is a MARKED qalqalah
        // unit answered by the same letter body WITHOUT the mark. Blame removed,
        // never added; a different letter body still accuses.
        val wrongAtQalqalahForm = BooleanArray(m)
        val qalqalahFormCount = IntArray(m)
        val firstWrong = HashMap<Int, Int>(m)
        val lastOwner = HashMap<Int, Int>(m)
        val seenOwner = HashSet<Int>(m)
        for (k in flat.indices) {
            val owner = wordOf[k]
            if (owner !in 0 until m) continue
            if (seenOwner.add(owner) && wrong[k]) wrongAtWordStart[owner] = true
            if (wrong[k] && !firstWrong.containsKey(owner)) firstWrong[owner] = k
            lastOwner[owner] = k
        }
        for ((owner, k) in firstWrong) if (isMaddUnit(flat[k])) wrongAtMadd[owner] = true
        // Scan every charged unit, not only the first: a word can match its
        // opening and be charged on a marked qalqalah in the middle or at the
        // end. Count QALQALAH_FORM charges, then flag only if EVERY contradiction
        // in the word is that class - removing blame must not hide another
        // real substitution. wordSubstituted holds the word's total bad count.
        for (k in flat.indices) {
            val owner = wordOf[k]
            if (owner !in 0 until m || !wrong[k]) continue
            val qi = refToQuery[k]
            if (qi < 0 || qi >= emitted.size) continue
            if (isQalqalahFormSubstitution(flat[k], emitted[qi])) qalqalahFormCount[owner]++
        }
        for (owner in 0 until m) {
            wrongAtQalqalahForm[owner] =
                qalqalahFormCount[owner] > 0 && wordSubstituted[owner] == qalqalahFormCount[owner]
        }
        for ((owner, k) in lastOwner) if (wrong[k]) wrongAtWordEnd[owner] = true
        // Where inside each word the contradiction begins, normalised. Built
        // here because `wrong` is local to align and the caller needs the value
        // per word, in the same pass that builds the flags above.
        //
        // The denominator is the word's FULL unit count: first unit 0, last
        // unit 1, fractions between. It used to count only the units up to the
        // charged one, so the division was pos/pos or 0/0 and every value came
        // out 0 or 1000 - binary, unable to say where in the word the mismatch
        // began (measured on all ten device records through #258: the `wu`
        // histogram was exactly {0: 40, 1000: 71}). Record "v":2 carries the
        // fraction; v1 readers keep the binary reading.
        val wrongStartFrac = FloatArray(m) { -1f }
        for (k in flat.indices) {
            val owner = wordOf[k]
            if (owner !in 0 until m || !wrong[k]) continue
            if (wrongStartFrac[owner] >= 0f) continue
            var total = 0
            var pos = 0
            var found = false
            for (j in flat.indices) {
                if (wordOf[j] != owner) continue
                total++
                if (j == k) { pos = total - 1; found = true }
            }
            if (found && total > 1) wrongStartFrac[owner] = pos / (total - 1).toFloat()
            else if (found) wrongStartFrac[owner] = 0f
        }

        // Emissions the DP assigned to each expected word. Used only by the
        // diagnostic dump; the verdict rule reads `bad` alone, and
        // word_rule_sweep.py measures that at zero collateral.
        val emittedPerWord = IntArray(m)
        for (owner in emitWord) {
            if (owner >= 0 && owner < m) emittedPerWord[owner]++
        }
        val statuses = List(m) { wi ->
            var total = 0
            var ok = 0
            var bad = 0
            var badScored = 0
            for (k in flat.indices) {
                if (wordOf[k] != wi) continue
                total++
                if (matched[k]) ok++
                if (wrong[k]) {
                    bad++
                    if (!isAdvisoryUnit(flat[k])) badScored++
                }
            }
            if (total > 0) wordHeard[wi] = ok / total.toFloat()
            // A WRONG is an accusation, and only a contradiction on a SCORED
            // unit may carry one. An advisory contradiction still makes the
            // word "uttered" (bad) rather than "not said", so it can be
            // UNKNOWN; it can never be the reason for red. This is the general
            // form of the madd/qalqalah guards the caller applies.
            when {
                total == 0 -> WordStatus.SKIPPED
                ok == total -> WordStatus.CORRECT
                // The ayah's very last sound. The voice fades on it at a stop,
                // the recogniser often misses it, and a reciter who carries on
                // into the next ayah lawfully says it another way - the table
                // holds only the stop. A last word otherwise heard whole, with
                // nothing contradicting it, is not held back by that one sound.
                // The old alignment let these pass by accident, finding the
                // missing sound somewhere in the next ayah.
                forVerdict && wi == m - 1 && total >= 3 && ok == total - 1 &&
                    refToQuery[len - 1] < 0 -> WordStatus.CORRECT
                // Barely covered AND contradicted is a different claim from bare
                // coverage, and this used to conflate them.
                //
                // Proven by construction: expected ررَ ح مَ اا نِ against emitted
                // قرَ ك كَ با مِ - every unit replaced by a distant sound - gives
                // ok = 0, wrong = 5 of 5. `ok * 2 < total` fired first, so the
                // verdict was SKIPPED: "not said". The reciter DID say something
                // there and it was not this word, so the result was that a
                // reciter substituting throughout a word is recorded as having
                // skipped it. Found by the substitution test in
                // engine/replay/word_verdicts.py, which could not detect a wrong
                // word at all until this rule changed - the test was reporting
                // 0 detection and calling it a pass.
                //
                // `bad` is non-zero only where the DP actively substituted an
                // emission against a different expectation, so it is evidence the
                // word was UTTERED. Coverage alone cannot distinguish silence
                // from a wrong word, and conflating them turns a real error into
                // an invisible gap. A genuinely skipped word has bad == 0 here:
                // nothing was heard, so nothing contradicts.
                ok * 2 < total ->
                    if (bad > 0) {
                        if (badScored > 0 && ok >= (total * WRONG_MIN_HEARD)) WordStatus.WRONG
                        else WordStatus.UNKNOWN
                    } else {
                        WordStatus.SKIPPED
                    }
                // Contradicted on a SCORED unit, but only after hearing most of
                // the word - see WRONG_MIN_HEARD_COVERAGE. Below the floor this
                // falls through to UNKNOWN, which already means "no verdict",
                // and the caller's streak never accumulates because UNKNOWN is
                // not WRONG.
                badScored > 0 && ok >= (total * WRONG_MIN_HEARD) -> WordStatus.WRONG
                // Partly covered, nothing contradicted: no verdict. This used
                // to be WRONG, which is what made a skipped word paint its
                // neighbour red.
                else -> WordStatus.UNKNOWN
            }
        }
        val wordProb = FloatArray(m) { -1f }
        if (probs != null) {
            val sum = FloatArray(m)
            val cnt = IntArray(m)
            for (k in emitted.indices) {
                val wi = emitWord[k]
                if (wi in 0 until m && k < probs.size) {
                    sum[wi] += probs[k]
                    cnt[wi]++
                }
            }
            for (wi in 0 until m) {
                if (cnt[wi] > 0) wordProb[wi] = sum[wi] / cnt[wi]
            }
        }
        val missingAtStart = IntArray(m)
        val missingAtEnd = IntArray(m)
        val begun = BooleanArray(m)
        for (k in flat.indices) {
            val w = wordOf[k]
            if (refToQuery[k] >= 0) { begun[w] = true; missingAtEnd[w] = 0 }
            else { if (!begun[w]) missingAtStart[w]++; missingAtEnd[w]++ }
        }
        return Alignment(
            statuses, emitWord, wordProb, unitsMatched, len, wordHeard,
            wrongAtWordStart, wrongAtWordEnd, wrongStartFrac, wrongAtMadd,
            wordSubstituted, wordMissed, wordUnitsTotal, wrongAtQalqalahForm,
            missingAtStart, missingAtEnd,
        )
    }

    /**
     * How much of a word must have been heard before its answer may be called
     * right: most of the word came through and the rest was misheard, but a
     * word of which little was heard may still hold a slip nobody noticed.
     * Read by [settleSecond].
     */
    const val HEARD_ENOUGH = 0.50f

    /**
     * A guard that takes blame away from a red verdict. The session turns each
     * one into the advisory note on the word; none of them ever adds blame.
     * Shared by BOTH listeners' paths so the guards cannot drift apart.
     */
    enum class Guard {
        /** Stopped at a marked waqf junction, where stopping is a second legal reading. */
        WAQF_STOP,
        /** The mismatch sits on a final letter the register does not require to be sounded. */
        OPTIONAL_FINAL,
        /** The word's first contradiction is on a free-choice madd. */
        MADD_FREE,
        /** Every contradiction is a marked qalqalah answered by its plain form. */
        QALQALAH_FORM,
        /** The window's leading audio is unattributable (no arrival anchors it). */
        UNANCHORED,
        /** The only contradiction is the word's opening unit; the rest matched. */
        ONSET_ONLY,
        /**
         * The first alignment carries no charge of its own: its own scoring
         * would not call this word wrong, so the second listener alone may not
         * either (#406). A mention is not a guard; this one is.
         */
        NO_CHARGE,
    }

    /** What an answer became, and the guard that shaped it, if any. */
    data class Settled(val status: WordStatus, val guard: Guard?)

    /**
     * The guards that may take a charge away, for either listener's answer.
     *
     * [status] arrives red or not; everything here can do is return UNKNOWN
     * with the reason, never the other way: blame removed, never added. The
     * facts only a session knows - a pref, a waqf mark, an arrival - are
     * passed in, so this stays a pure function of the alignment and those
     * facts and can be tested without a device.
     *
     * - Waqf stop at a marked junction: stopping is a second legal reading,
     *   and the expected table encodes only the join. When the mismatch sits
     *   at the next word's first unit, "stopped on the mark" and "read it
     *   wrongly" are the same observation (measured: the 17 October circling
     *   experiment and the waqf builds before it).
     * - Optional final: the table asserts a sound the reciter is free not to
     *   make; measured on the user's own 6 July sessions, 5 of 16 WRONG
     *   verdicts sat on exactly these words. Narrow on purpose: the mismatch
     *   must be at the word's LAST unit.
     * - Free-choice madd: the register lists several legal lengths at ~19% of
     *   madd sites and the table asserts one; a different legal realisation
     *   is charged on a sound the engine cannot represent.
     * - Qalqalah form: every contradiction is a charged unit whose expectation
     *   is a MARKED qalqalah unit (U+0687) answered by the same letter body
     *   without the mark. Measured: 59 of 2,115 corpus charges removed, zero
     *   added.
     * - Unanchored window: an ayah whose previous ayah has no arrival has no
     *   anchor, so its leading audio is unattributable. Measured twice: the
     *   circling experiment charged 106:1:1 against 107's audio; the page-602
     *   walk charged 106:1:1 at wu=1000 with the mismatch at the LAST unit,
     *   so a guard requiring wrongAtWordStart would not have fired.
     * - Onset only: the word's first sound is weak, clipped or carried over
     *   from the previous word. On 67:15:9 three sessions charged the onset
     *   with three different heard tokens while six of seven units matched
     *   every time, and the reciter confirmed the word was said correctly. A
     *   second substitution or a missed unit in the same word is not this
     *   class.
     */
    fun defend(
        status: WordStatus, al: Alignment, i: Int,
        waqfStop: Boolean, optionalFinal: Boolean,
        qalqalahEnabled: Boolean, unanchored: Boolean,
    ): Settled {
        if (status != WordStatus.WRONG) return Settled(status, null)
        if (waqfStop && al.wrongAtWordStart.getOrElse(i) { false }) {
            return Settled(WordStatus.UNKNOWN, Guard.WAQF_STOP)
        }
        if (optionalFinal && al.wrongAtWordEnd.getOrElse(i) { false }) {
            return Settled(WordStatus.UNKNOWN, Guard.OPTIONAL_FINAL)
        }
        if (al.wrongAtMadd.getOrElse(i) { false }) {
            return Settled(WordStatus.UNKNOWN, Guard.MADD_FREE)
        }
        if (qalqalahEnabled && al.wrongAtQalqalahForm.getOrElse(i) { false }) {
            return Settled(WordStatus.UNKNOWN, Guard.QALQALAH_FORM)
        }
        if (unanchored) {
            return Settled(WordStatus.UNKNOWN, Guard.UNANCHORED)
        }
        if (al.wrongAtWordStart.getOrElse(i) { false } &&
            al.wordSubstituted.getOrElse(i) { 0 } == 1 &&
            al.wordMissed.getOrElse(i) { 0 } == 0
        ) {
            return Settled(WordStatus.UNKNOWN, Guard.ONSET_ONLY)
        }
        return Settled(status, null)
    }

    /**
     * What the SECOND listener's answer may become for word [i].
     *
     * The listener confirms or refutes the first alignment; it may never
     * originate a charge the first alignment's own scoring does not carry.
     * #406 (67:16:2 and 67:22:6, user's device report): a word the first
     * listener could not accuse - its status is not WRONG - turned red here,
     * and every guard in [defend] was skipped. A red now needs BOTH: the
     * first alignment already accusing, and no guard taking it away.
     */
    fun settleSecond(
        o: Witness.Opinion, al: Alignment, i: Int,
        waqfStop: Boolean, optionalFinal: Boolean,
        qalqalahEnabled: Boolean, unanchored: Boolean,
    ): Settled = when (o.answer) {
        // An answer that is no answer decides nothing.
        Witness.Answer.WAIT, Witness.Answer.UNSURE -> Settled(WordStatus.UNKNOWN, null)
        // Most of the word came through and the rest was misheard. A word of
        // which little was heard may still hold a slip nobody noticed.
        Witness.Answer.RIGHT -> Settled(
            if (al.wordCoverage.getOrElse(i) { 0f } >= HEARD_ENOUGH) WordStatus.CORRECT else WordStatus.UNKNOWN,
            null,
        )
        Witness.Answer.WRONG -> when {
            // Nothing said: no verdict, and no charge to weigh.
            o.said.isEmpty() -> Settled(WordStatus.SKIPPED, null)
            // #406: the first alignment does not accuse this word, so a
            // second listener alone may not either. 67:16:2 differs only on
            // an advisory unit; 67:22:6 falls through to the onset guard.
            al.statuses.getOrElse(i) { WordStatus.SKIPPED } != WordStatus.WRONG ->
                Settled(WordStatus.UNKNOWN, Guard.NO_CHARGE)
            else -> defend(WordStatus.WRONG, al, i, waqfStop, optionalFinal, qalqalahEnabled, unanchored)
        }
    }
}
