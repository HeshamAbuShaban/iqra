package com.iqra.quran.ml

import android.util.Log
import com.iqra.quran.data.WordStatus
import org.json.JSONObject
import java.io.File

/**
 * Maps zipformer phoneme emissions onto mushaf words using the canonical
 * phonemisation table (ordered_quran_phonemes.json: "S:A" ->
 * {"aya_phonemes_list": [...]}). Pure logic, no audio, no Android UI.
 *
 * CRITICAL: the table's `aya_phonemes_list` entries are per-WORD phoneme
 * STRINGS ("بِسمِ"), but the model emits per-PHONEME UNITS ("بِ", "س", "مِ").
 * Comparing them directly yields coverage of exactly 0.00 - no ayah can ever
 * be detected. Every expected word is therefore EXPLODED into the model's own
 * unit inventory (tokens.txt) before alignment, with a unit->word map kept so
 * per-word verdicts still work.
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
 * The id for a word-FINAL consonant, ignoring the case vowel on it.
 *
 * [canonicalId] applies this to EVERY unit, not only the last one, so the
 * shipped matcher is the GLOBAL-collapse variant: 'نَ' mid-word and bare 'ن'
 * share an id, and a mid-word short vowel can never decide a verdict. 'ن'
 * inside 'مِن' is a different sound from the 'ن' that ends 'مِنْ', which is
 * why the harness rule is position-aware instead - and the two rules were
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
    if (!maddEquivalenceMatching) return u
    return when {
        u in ALEF_MADD -> "<madd-alef>"
        u in WAW_MADD -> "<madd-waw>"
        u in YAA_MADD -> "<madd-ya>"
        else -> finalVowelId(u) ?: u
    }
}

/**
 * The same equivalence, for a unit known to be the LAST of its word.
 *
 * This is a NO-OP in the shipped default: [canonicalId] already applies
 * [finalVowelId] to every unit, so the last unit was rewritten before it got
 * here, and the non-final branch at the call site means exactly the same
 * thing. It is kept because the call site documents the intent, and because
 * a position-aware [canonicalId] - the harness rule, measured but not
 * shipped (docs/STATUS.md, 20 October) - would make it load-bearing again.
 */
internal fun finalUnitId(u: String): String = finalVowelId(u) ?: canonicalId(u)

/**
 * Look up an emitted symbol that only matches a word-FINAL unit.
 *
 * The emitted side cannot know which units end a word, so this is a fallback
 * consulted only after [canonicalId] missed. It returns -1 when the ayah does not
 * assert that consonant at any word's end, which keeps the substitution intact.
 */
private fun finalEmissionId(u: String, ids: Map<String, Int>): Int {
    val fv = finalVowelId(u) ?: return -1
    return ids[fv] ?: -1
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

    @Volatile private var table: Map<String, List<String>>? = null

    /** Model unit inventory, longest-first for greedy matching. */
    @Volatile private var unitsByLength: List<String>? = null
    @Volatile private var unitSet: Set<String>? = null
    private val expectedCache = HashMap<String, Expected>()

    /**
     * Word-aligned units per ayah, from `word_aligned_phonemes.json`.
     *
     * The canonical table segments an ayah on phoneme-PHRASE boundaries: idgham
     * across a word boundary, or a waqf mark, merges two Mushaf words into one
     * entry. The word count is therefore lost by the physics of connected
     * recitation, and `PracticeViewModel` refuses to judge an ayah whose counts
     * disagree - which silently left 4,116 of 6,236 ayat (66%) with no colouring
     * at all. Not a rendering fault: no status reached the renderer.
     *
     * This table carries the same model units, attributed to Mushaf words by the
     * Quran-Lab tajweed dataset (`word_index` per phone, with its own lab's
     * bijection onto the old 250-unit inventory, stated as aligned across all
     * 6,236 ayat with 0 mismatches). It is the SAME units, so the flat sequence
     * the DP runs over is identical for 6,170 of 6,236 ayat and differs by one
     * unit on the other 66 - a doubled alef present or absent, or a vowel
     * attached to the neighbouring consonant. Only word ownership moves.
     */
    private var wordTable: Map<String, Array<Array<String>>>? = null

    @Volatile private var wordTableLoaded = false

    /**
     * Idempotent. Kept separate from [ensureTable] so a missing word-aligned
     * file degrades to the old behaviour rather than failing the engine.
     */
    @Synchronized
    fun ensureWordTable(source: java.io.InputStream): Boolean {
        if (wordTableLoaded) return wordTable != null
        wordTableLoaded = true
        return try {
            val root = JSONObject(source.bufferedReader().use { it.readText() })
            val map = HashMap<String, Array<Array<String>>>(7000)
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val arr = root.optJSONArray(k) ?: continue
                val words = Array(arr.length()) { _ -> emptyArray<String>() }
                for (i in 0 until arr.length()) {
                    val wa = arr.optJSONArray(i) ?: continue
                    words[i] = Array(wa.length()) { j -> wa.optString(j) }
                }
                map[k] = words
            }
            wordTable = map
            Log.i(TAG, "word-aligned table ready (${map.size} ayat)")
            true
        } catch (t: Throwable) {
            Log.w(TAG, "word-aligned table load failed", t)
            false
        }
    }

    /** Idempotent; ~5 MB JSON parsed once per process. */
    fun ensureTable(file: File): Boolean {
        if (table != null) return true
        return try {
            if (!file.exists() || file.length() == 0L) return false
            val root = JSONObject(file.bufferedReader().use { it.readText() })
            val map = HashMap<String, List<String>>(7000)
            val keys = root.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val o = root.optJSONObject(k) ?: continue
                val arr = o.optJSONArray("aya_phonemes_list") ?: continue
                val words = ArrayList<String>(arr.length())
                for (i in 0 until arr.length()) words.add(arr.optString(i))
                map[k] = words
            }
            table = map
            Log.i(TAG, "phoneme table ready (${map.size} ayat)")
            true
        } catch (t: Throwable) {
            Log.w(TAG, "phoneme table load failed", t)
            false
        }
    }

    /**
     * Load the acoustic model's unit inventory from tokens.txt. Without this
     * the expected side cannot be expressed in the model's own alphabet.
     */
    fun ensureUnits(tokensFile: File): Boolean {
        if (unitsByLength != null) return true
        return try {
            if (!tokensFile.exists() || tokensFile.length() == 0L) return false
            val set = HashSet<String>(512)
            tokensFile.bufferedReader().useLines { lines ->
                for (line in lines) {
                    val s = line.trimEnd('\n', '\r')
                    if (s.isEmpty()) continue
                    val sp = s.lastIndexOf(' ')
                    if (sp <= 0) continue
                    val sym = s.substring(0, sp)
                    if (sym.isNotEmpty()) set.add(sym)
                }
            }
            if (set.isEmpty()) return false
            unitSet = set
            // Longest first: units are multi-codepoint and ambiguous if
            // scanned shortest-first ("ا" vs "اا" vs "اااااا").
            unitsByLength = set.sortedByDescending { it.length }
            Log.i(TAG, "model unit inventory ready (${set.size} units)")
            true
        } catch (t: Throwable) {
            Log.w(TAG, "unit inventory load failed", t)
            false
        }
    }

    fun isReady(): Boolean = table != null && unitsByLength != null


    /**
     * An ayah expressed in the model's own alphabet: the phoneme UNITS to
     * align against, plus the unit->word map used for per-word verdicts.
     */
    data class Expected(
        val wordCount: Int,
        val units: List<String>,
        /** units[i] belongs to word unitWord[i]. */
        val unitWord: IntArray,
    ) {
        /** Each unit's letter; see [letterOf]. */
        val letters: IntArray by lazy(LazyThreadSafetyMode.PUBLICATION) {
            IntArray(units.size) { letterOf(units[it]) }
        }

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
                    m = HashMap<String, Int>(units.size * 2)
                    // The last unit of a word registers BOTH its bare form and
                    // the form with a case vowel, so the reciter's `نَ` can find
                    // the id the table gave the bare `ن`. Registering the extra
                    // key cannot make a wrong word right: it only lets the DP
                    // treat two spellings of one final sound as a match, and the
                    // id is only reachable if this ayah really asserts that
                    // consonant at the end of a word.
                    val lastIdx = HashMap<Int, Int>(wordCount)
                    for (k in unitWord.indices) lastIdx[unitWord[k]] = k
                    val isFinal = BooleanArray(units.size)
                    for (k in lastIdx.values) if (k < isFinal.size) isFinal[k] = true
                    for (i in units.indices) {
                        val u = units[i]
                        if (!m.containsKey(canonicalId(u))) m[canonicalId(u)] = m.size
                        if (isFinal[i]) {
                            val fv = finalVowelId(u)
                            if (fv != null && !m.containsKey(fv)) m[fv] = m.size
                        }
                    }
                    ids = m
                }
                return m
            }
    }

    /** Split a word's phoneme string into model units (greedy longest match). */
    private fun explode(wordPhonemes: String): List<String> {
        val ordered = unitsByLength ?: return wordPhonemes.split(" ").filter { it.isNotEmpty() }
        val out = ArrayList<String>(wordPhonemes.length)
        var i = 0
        val n = wordPhonemes.length
        while (i < n) {
            var matched = false
            for (u in ordered) {
                if (u.length <= n - i && wordPhonemes.regionMatches(i, u, 0, u.length)) {
                    out.add(u)
                    i += u.length
                    matched = true
                    break
                }
            }
            if (!matched) i++ // codepoint the model does not emit
        }
        return out
    }

    /** Expected units for an ayah, cached. Null if the table has no entry. */
    @Synchronized
    fun expected(surah: Int, ayah: Int): Expected? {
        val key = "$surah:$ayah"
        expectedCache[key]?.let { return it }
        // Word-aligned first: it carries the same units with Mushaf-correct
        // ownership. Already exploded, so explode() is skipped entirely.
        wordTable?.get(key)?.let { wa ->
            if (wa.isNotEmpty()) {
                var n = 0
                for (w in wa) n += w.size
                if (n > 0) {
                    val units = ArrayList<String>(n)
                    val unitWord = ArrayList<Int>(n)
                    for (wi in wa.indices) {
                        for (u in wa[wi]) {
                            units.add(u)
                            unitWord.add(wi)
                        }
                    }
                    val e = Expected(wa.size, units, unitWord.toIntArray())
                    if (expectedCache.size > 8000) expectedCache.clear()
                    expectedCache[key] = e
                    return e
                }
            }
        }
        val words = table?.get(key) ?: return null
        if (words.isEmpty()) return null
        val units = ArrayList<String>(words.size * 4)
        val unitWord = ArrayList<Int>(words.size * 4)
        for (wi in words.indices) {
            for (u in explode(words[wi])) {
                units.add(u)
                unitWord.add(wi)
            }
        }
        if (units.isEmpty()) return null
        val e = Expected(words.size, units, unitWord.toIntArray())
        if (expectedCache.size > 8000) expectedCache.clear()
        expectedCache[key] = e
        return e
    }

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
    ) {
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

    /** The ayah's units as ids, in order. */
    private fun refIds(expected: Expected): IntArray {
        val flat = expected.units
        val wordOf = expected.unitWord
        val ids = expected.symbolIds
        // The LAST unit of each word is matched through the final-vowel rule.
        // Everywhere else uses the plain canonical id, because a vowel inside a
        // word is load-bearing: the 'ن' in 'مِن' is not the 'ن' that ends 'مِنْ'.
        val isFinal = BooleanArray(flat.size)
        val lastOfWord = HashMap<Int, Int>(expected.wordCount)
        for (k in flat.indices) lastOfWord[wordOf[k]] = k
        for (k in lastOfWord.values) isFinal[k] = true
        return IntArray(flat.size) {
            val u = flat[it]
            ids[if (isFinal[it]) finalUnitId(u) else canonicalId(u)] ?: -1
        }
    }

    /** What was heard, in the ids of [expected]; -1 where the ayah has no such unit. */
    private fun queryIds(emitted: List<String>, expected: Expected): IntArray {
        val ids = expected.symbolIds
        return IntArray(emitted.size) {
            ids[canonicalId(emitted[it])] ?: finalEmissionId(emitted[it], ids)
        }
    }

    /**
     * How many of [emitted]'s symbols it took to say [expected] as far as it
     * was said; 0 when none of it was heard. See [UnitAligner.endOf].
     */
    fun heardThrough(emitted: List<String>, expected: Expected): Int =
        UnitAligner.endOf(queryIds(emitted, expected), refIds(expected))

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
        val flat = expected.units
        val wordOf = expected.unitWord
        val n = emitted.size
        val len = flat.size
        if (len == 0 || n == 0) {
            return Alignment(
                if (len == 0) List(m) { WordStatus.SKIPPED } else emptyList(),
                IntArray(n) { -1 },
                FloatArray(m) { -1f },
                0, len,
            )
        }
        // Units are interned to ints once per ayah, so the hot loop compares
        // ints instead of Arabic strings. Value-identical: an emitted symbol
        // outside this ayah's vocabulary becomes -1, which can never equal a ref
        // id (every expected unit is in the map by construction), so it stays a
        // substitution exactly as the string compare was.
        val ref = refIds(expected)
        // No safe-call: `emitted` is a List<String>, so element access is
        // non-null and the `?.let` plus the trailing `?: -1` on the line this
        // replaces could never fire. The reference side above does it right.
        //
        // An emitted symbol is matched through the final-vowel rule only when
        // the DP can tell it belongs to a word-final position. It cannot, until
        // the alignment has run - so instead the query side interns BOTH forms
        // of a consonant that can end a word, and the reference side is the
        // narrower of the two. That is sound because `symbolIds` is built from
        // the reference side: a bare `ن` only gets an id here if the ayah
        // actually asserts one.
        val qry = queryIds(emitted, expected)

        // The traceback itself lives in UnitAligner so CI can execute it on the
        // JVM. Everything below is DERIVED from that one path, so the flags, the
        // word map and the coverage cannot drift from the alignment that
        // produced them - there is only one traceback in the codebase.
        val refToQuery = if (forVerdict) UnitAligner.seat(
            qry, ref, IntArray(n) { letterOf(emitted[it]) }, expected.letters,
        ) else UnitAligner.refToQuery(qry, ref)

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
        return Alignment(
            statuses, emitWord, wordProb, unitsMatched, len, wordHeard,
            wrongAtWordStart, wrongAtWordEnd, wrongStartFrac, wrongAtMadd,
            wordSubstituted, wordMissed, wordUnitsTotal, wrongAtQalqalahForm,
        )
    }
}
