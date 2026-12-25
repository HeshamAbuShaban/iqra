package com.iqra.quran.ml

/**
 * The unit-level alignment kernel, and nothing else.
 *
 * Split out of [PhonemeMapper] for one reason: it must be **executable by CI**.
 * The recogniser, the Android framework and the gated model cannot run in a
 * hosted runner, but pure Kotlin can - so this file is where the matcher is
 * pinned. That matters because the kernel is the one part of this app that is
 * pure arithmetic on a numeric grid, which is exactly the kind of code that
 * looks correct, reads correctly, and indexes an array at -8.
 *
 * No `android.*`, no `Log`, no [com.iqra.quran.data.WordStatus]. If a future
 * change adds any of those, the JVM test stops compiling and CI says so.
 *
 * The interface is deliberately the smallest thing that is still useful:
 * for each expected unit, which emission index it aligned to, or -1. Everything
 * else the caller needs - matched flags, wrong flags, the word map, coverage -
 * is DERIVED from that, so there is exactly one traceback in the codebase and
 * the two cannot disagree.
 */
object UnitAligner {

    /**
     * Align [qry] (emitted units) against [ref] (expected units).
     *
     * Returns [refToQuery], where result[j] is the index in [qry] that expected
     * unit j was matched to, or -1 if it was deleted. Insertions consume a
     * [qry] index with no [ref] index, which is why [qry] may be longer than
     * [ref] - and that is deliberate: extra sound is how leading istiaadha and
     * basmala are prevented from depressing coverage.
     *
     * The tie-break order is **substitution, then deletion, then insertion**,
     * and it is load-bearing rather than cosmetic. Two alignments with equal
     * edit distance can trace different paths, and a different path means
     * different per-word verdicts. Reordering these three silently changes
     * every verdict in the app; `engine/replay/dp_source_parity.py` exists to
     * make sure nobody does it by accident.
     */
    fun refToQuery(qry: IntArray, ref: IntArray): IntArray {
        val n = qry.size
        val len = ref.size
        val out = IntArray(len) { -1 }
        if (len == 0 || n == 0) return out

        val width = len + 1
        // One flat ByteArray for the direction table. It holds only the values
        // 0, 1 and 2, so a byte each; the previous Array(n+1){IntArray(len+1)}
        // spent four bytes and n+1 allocations for three states. dp is two
        // rolling rows, because the traceback reads dir and never dp.
        val dir = ByteArray((n + 1) * width)
        var prev = IntArray(width) { it } // dp[0][j] = j
        var cur = IntArray(width)
        for (i in 1..n) {
            cur[0] = i // dp[i][0] = i
            val qi = qry[i - 1]
            val row = i * width
            for (j in 1..len) {
                val cost = if (qi == ref[j - 1]) 0 else 1
                val sub = prev[j - 1] + cost
                val del = prev[j] + 1
                val ins = cur[j - 1] + 1
                var best = sub
                var d = 0
                if (del < best) {
                    best = del
                    d = 1
                }
                if (ins < best) {
                    best = ins
                    d = 2
                }
                cur[j] = best
                dir[row + j] = d.toByte()
            }
            val t = prev
            prev = cur
            cur = t
        }

        var i = n
        var j = len
        while (i > 0 || j > 0) {
            if (i > 0 && j > 0) {
                when (dir[i * width + j]) {
                    0.toByte() -> {
                        out[j - 1] = i - 1
                        i--
                        j--
                    }
                    1.toByte() -> i--
                    2.toByte() -> j--
                    // Unreachable for a well-formed table. Returning early is
                    // better than looping forever if one ever is not.
                    else -> return out
                }
            } else if (i > 0) {
                i--
            } else {
                j--
            }
        }
        return out
    }

    /**
     * Where [ref] ends inside [qry]: the length of the shortest prefix of [qry]
     * that contains the best rendering of [ref]. 0 when nothing of it is there.
     *
     * [refToQuery] cannot answer this. It must account for all of [qry], extra
     * sounds cost the same wherever they fall, and its ties seat a match as late
     * as they can - so when the next ayah has already begun, the last unit of
     * this one may be placed on a sound that belongs to it.
     *
     * Here sounds are free on BOTH sides of [ref]. The leading side matters as
     * much as the trailing one: what comes first is the rest of the previous
     * ayah, and charging for it makes a stray early match cheaper than the real
     * one further on, which puts the end in the middle of the wrong ayah.
     *
     * Two rolling rows, no direction table.
     */
    fun endOf(qry: IntArray, ref: IntArray): Int {
        val len = ref.size
        if (len == 0 || qry.isEmpty()) return 0
        var prev = IntArray(len + 1) { it }
        var cur = IntArray(len + 1)
        var best = len
        var end = 0
        for (i in 1..qry.size) {
            cur[0] = 0
            val qi = qry[i - 1]
            for (j in 1..len) {
                val sub = prev[j - 1] + if (qi == ref[j - 1]) 0 else 1
                cur[j] = minOf(sub, prev[j] + 1, cur[j - 1] + 1)
            }
            if (cur[len] < best) {
                best = cur[len]
                end = i
            }
            val t = prev
            prev = cur
            cur = t
        }
        return end
    }

    // ---- the verdict alignment ----------------------------------------------
    //
    // [refToQuery] is the lock's alignment: its coverage is what every lock
    // threshold was measured on. It has no notion of distance - a match twenty
    // sounds away costs the same as the next one - so in a window that also holds
    // the neighbouring ayat it completes a word from sounds that belong to
    // another. Read off the 25 device records: `67:14:7` ends on a sound that was
    // not heard, and was marked correct with the same sound out of 67:15.
    //
    // A verdict needs the opposite: a word is said in one place. So here sounds
    // before and after the ayah are free, a short interruption is cheap, and a
    // leap costs more than one sound can earn: MATCH - MISS is 12, FAR is 14.
    //
    // Most of these can move by half without moving the result: CORRECT on the
    // device records changed by 2.3% at most. One relation may not: pairing two
    // different letters must never be cheaper than not hearing one of them. With
    // OTHER above MISS the same records carried a fifth more accusations.
    private const val MATCH = 8
    /** The same letter, said with another vowel or length. */
    private const val KIN = -2
    private const val OTHER = -4
    /** An expected unit that was not heard, though more of the ayah was heard after it. */
    private const val MISS = -4
    /**
     * One with nothing after it: most likely not said yet. While it cost the same as a
     * gap, an ayah being recited had two seats for its latest sound, the right one and
     * the same sound in the ayah's last word, and the tie went to the last word. Every
     * word in between then looked left out.
     */
    private const val YET = -3
    /** Each extra sound inside the ayah, up to [FAR] for any number of them. */
    private const val NEAR = -4
    private const val FAR = -14
    private const val NEVER = -1_000_000

    private const val PAIR = 1
    private const val SKIP_REF = 2
    private const val EXTRA = 3
    private const val LEAP = 4
    private const val LEAP_GOES_ON = 8

    private const val MEET = 5

    /**
     * Every right way to say an ayah, laid out for one alignment.
     *
     * A word said one way is a run of units. A word that may be said in several is
     * several runs side by side, which meet again behind it. The columns are numbered
     * from 1 in an order where each comes after those before it; 0 is the start.
     */
    class Paths(
        /** For each word its ways, the usual one first, each the ids of its units. */
        ways: List<List<IntArray>>,
        /** The letter behind each of those units. */
        letters: List<List<IntArray>>,
    ) {
        /** Of each column, which unit of which way of which word it is. */
        val word: IntArray
        val way: IntArray
        val unit: IntArray
        internal val id: IntArray
        internal val letter: IntArray
        internal val before: IntArray
        /** Where several ways meet: the last column of each. Null in a unit's column. */
        internal val meets: Array<IntArray?>
        /** Whether something of the ayah still follows this column. */
        internal val inside: BooleanArray
        internal val last: Int
        /** How much of the ayah comes after each column, said the usual way. */
        internal val rest: IntArray
        /** Of each word, the first column of its usual way, and how many there are. */
        private val usual: IntArray
        private val usualSize: IntArray

        init {
            val size = 1 + ways.sumOf { w -> w.sumOf { it.size } + if (w.size > 1) 1 else 0 }
            word = IntArray(size) { -1 }
            way = IntArray(size)
            unit = IntArray(size)
            id = IntArray(size)
            letter = IntArray(size)
            before = IntArray(size)
            meets = arrayOfNulls(size)
            inside = BooleanArray(size) { true }
            rest = IntArray(size)
            usual = IntArray(ways.size)
            usualSize = IntArray(ways.size) { ways[it][0].size }
            var left = usualSize.sum()
            rest[0] = left
            var at = 0
            var from = 0
            for (w in ways.indices) {
                usual[w] = at + 1
                left -= usualSize[w]
                val ends = IntArray(ways[w].size)
                for (f in ways[w].indices) {
                    var prev = from
                    for (u in ways[w][f].indices) {
                        at++
                        word[at] = w
                        way[at] = f
                        unit[at] = u
                        id[at] = ways[w][f][u]
                        letter[at] = letters[w][f][u]
                        before[at] = prev
                        rest[at] = left + ways[w][f].lastIndex - u
                        prev = at
                    }
                    ends[f] = prev
                    if (w == ways.lastIndex) inside[prev] = false
                }
                if (ends.size > 1) {
                    at++
                    meets[at] = ends
                    rest[at] = left
                    if (w == ways.lastIndex) inside[at] = false
                }
                from = at
            }
            last = at
        }

        /** The columns that follow [column] when the ayah is finished the usual way. */
        internal fun after(column: Int): IntArray {
            val out = IntArray(rest[column])
            var n = 0
            // Where ways meet the word is finished; the column before tells which it is.
            val inWord = column > 0 && meets[column] == null
            val w = if (column == 0) -1 else if (inWord) word[column] else word[column - 1]
            if (inWord) {
                var j = column + 1
                while (j <= last && meets[j] == null && word[j] == w && way[j] == way[column]) out[n++] = j++
            }
            for (next in w + 1 until usual.size) for (u in 0 until usualSize[next]) out[n++] = usual[next] + u
            return out
        }
    }

    /** What was said of an ayah: the columns of the ways taken, in order, and for each
     *  the sound that said it, or -1. */
    class Seats(val columns: IntArray, val sounds: IntArray)

    /**
     * Seat each unit of [ref] on the sound of [qry] that said it, or -1.
     *
     * Same contract as [refToQuery], different costs: see above. [qryLetter] and
     * [refLetter] name the letter behind each unit, so that a unit heard with
     * another vowel is paired with it rather than reported as missing.
     */
    fun seat(qry: IntArray, ref: IntArray, qryLetter: IntArray, refLetter: IntArray): IntArray =
        seat(qry, qryLetter, Paths(listOf(listOf(ref)), listOf(listOf(refLetter)))).sounds

    /**
     * Seat an ayah whose words may be said in more than one way, each in the way that
     * fits what was heard, the usual one when several fit alike.
     *
     * Ties go to "not heard" over "something else was heard". A sound that could
     * equally be the next word's is no contradiction of this one.
     */
    fun seat(qry: IntArray, qryLetter: IntArray, paths: Paths): Seats {
        val n = qry.size
        val len = paths.last
        if (len == 0) return Seats(IntArray(0), IntArray(0))
        val width = len + 1
        val before = paths.before
        val meets = paths.meets
        // Two states per cell, aligned and inside a leap, packed in one byte: the
        // low bits say how the cell was reached, a flag whether the leap was
        // already under way. An ordinary gap needs no state of its own, because
        // each of its sounds costs the same. Where ways meet, the high bits say
        // which one was taken.
        val dir = ByteArray((n + 1) * width)
        var best = IntArray(width)
        var next = IntArray(width)
        val leap = IntArray(width) { NEVER }
        fun meet(ends: IntArray, scores: IntArray, j: Int, row: Int) {
            var f = 0
            for (k in 1 until ends.size) if (scores[ends[k]] > scores[ends[f]]) f = k
            scores[j] = scores[ends[f]]
            dir[row + j] = (MEET or (f shl 4)).toByte()
        }
        for (j in 1..len) {
            val ends = meets[j]
            if (ends != null) {
                meet(ends, best, j, 0)
                continue
            }
            best[j] = best[before[j]] + MISS
            dir[j] = SKIP_REF.toByte()
        }
        var top = paths.rest[0] * YET
        var end = 0
        var stop = 0
        for (i in 1..n) {
            val q = qry[i - 1]
            val ql = qryLetter[i - 1]
            val row = i * width
            next[0] = 0
            for (j in 1..len) {
                val ends = meets[j]
                if (ends != null) {
                    meet(ends, next, j, row)
                    continue
                }
                var flags = 0
                // A gap lies between two expected units. Past the last one the
                // sounds are free: the ayah ended.
                var extra = NEVER
                if (paths.inside[j]) {
                    extra = best[j] + NEAR
                    if (leap[j] > best[j] + FAR) flags = LEAP_GOES_ON
                    leap[j] = maxOf(best[j] + FAR, leap[j])
                }
                val same = q == paths.id[j]
                var score = best[before[j]] + when {
                    same -> MATCH
                    ql == paths.letter[j] -> KIN
                    else -> OTHER
                }
                var how = PAIR
                val miss = next[before[j]] + MISS
                if (miss > score || (miss == score && !same)) {
                    score = miss
                    how = SKIP_REF
                }
                if (extra > score) {
                    score = extra
                    how = EXTRA
                }
                if (leap[j] > score) {
                    score = leap[j]
                    how = LEAP
                }
                next[j] = score
                dir[row + j] = (how or flags).toByte()
            }
            for (j in 1..len) {
                val whole = next[j] + paths.rest[j] * YET
                if (whole > top) {
                    top = whole
                    end = i
                    stop = j
                }
            }
            val t = best
            best = next
            next = t
        }

        // Read back from the last column that was said; the arrays fill from the back.
        val yet = paths.after(stop)
        val room = len + yet.size
        val columns = IntArray(room)
        val sounds = IntArray(room) { -1 }
        yet.copyInto(columns, len)
        var at = len
        var i = end
        var j = stop
        var leaping = false
        while (j > 0) {
            val d = dir[i * width + j].toInt()
            when (if (leaping) LEAP else d and 7) {
                MEET -> j = meets[j]!![(d and 0xFF) ushr 4]
                PAIR -> {
                    at--
                    columns[at] = j
                    sounds[at] = i - 1
                    i--
                    j = before[j]
                }
                SKIP_REF -> {
                    at--
                    columns[at] = j
                    sounds[at] = -1
                    j = before[j]
                }
                EXTRA -> i--
                else -> {
                    // `leap` was read in this row, so its first sound is here too.
                    leaping = d and LEAP_GOES_ON != 0
                    i--
                }
            }
        }
        return Seats(columns.copyOfRange(at, room), sounds.copyOfRange(at, room))
    }

    // ---- where in the text the voice is ------------------------------------

    /**
     * For every position in [text], the fewest edits that turn [tail] - the last
     * sounds heard - into the text that ends there. Index 0 is "before the text".
     *
     * Coverage asks how much of one ayah has been heard, which cannot tell a
     * lock that is behind from a reciter who has stopped. This asks where the
     * voice is, and the answer is sharp: the right place matches about nine
     * sounds in ten, an unrelated one about four.
     */
    fun locate(tail: IntArray, text: IntArray): IntArray {
        var prev = IntArray(text.size + 1)
        var cur = IntArray(text.size + 1)
        for (i in 1..tail.size) {
            cur[0] = i
            val q = tail[i - 1]
            for (j in 1..text.size) {
                val sub = prev[j - 1] + if (q == text[j - 1]) 0 else 1
                cur[j] = minOf(sub, prev[j] + 1, cur[j - 1] + 1)
            }
            val t = prev
            prev = cur
            cur = t
        }
        return prev
    }

    /**
     * Fold a whole set of alignments into one 64-bit digest, so Kotlin and the
     * Python reference in `engine/replay/dp_equivalence.py` can be pinned to the
     * same constant by comparing a single number.
     *
     * FNV-1a over the little-endian bytes of each case's (n, len, refToQuery).
     * Every case feeds the bytes 0xFF,0xFF,0xFF,0xFF for a -1, so a length
     * change cannot silently shift the stream into looking identical.
     */
    fun digest(cases: List<Triple<IntArray, IntArray, IntArray>>): Long {
        var h = -0x340d631b7bdddcdbL // 0xcbf29ce484222325 as a signed Long
        fun mix(b: Int) {
            h = h xor (b.toLong() and 0xFF)
            h *= 0x100000001b3L
        }
        fun mixInt(v: Int) {
            mix(v); mix(v ushr 8); mix(v ushr 16); mix(v ushr 24)
        }
        for ((qry, ref, r2q) in cases) {
            mixInt(qry.size)
            mixInt(ref.size)
            for (v in r2q) mixInt(v)
        }
        return h
    }

    /**
     * The canonical vector space both languages walk: every sequence pair up to
     * length 4 over a two-symbol alphabet (961 cases - this is what pins the
     * tie-breaking, because equal-cost paths are dense at these sizes), plus
     * four larger shapes per length up to 48 (192 cases) covering the asymmetry
     * the app actually sees: a slice longer than the ayah, a substitution, and
     * noise at both ends.
     *
     * Both sides derive the alphabet as `i % 2`, so nothing depends on a
     * literal in two files agreeing.
     */
    fun canonicalCases(): List<Triple<IntArray, IntArray, IntArray>> {
        val cases = ArrayList<Triple<IntArray, IntArray, IntArray>>(1200)
        fun seq(pattern: Int, len: Int) = IntArray(len) { (pattern ushr it) and 1 }

        for (lq in 0..4) {
            for (q in 0 until (1 shl lq)) {
                val query = seq(q, lq)
                for (lr in 0..4) {
                    for (r in 0 until (1 shl lr)) {
                        val ref = seq(r, lr)
                        cases.add(Triple(query, ref, refToQuery(query, ref)))
                    }
                }
            }
        }
        for (len in 1..48) {
            val ref = IntArray(len) { it % 2 }
            // 1: query is the expected minus its first unit
            cases.add(Triple(IntArray(len - 1) { ref[it + 1] }, ref,
                refToQuery(IntArray(len - 1) { ref[it + 1] }, ref)))
            // 2: one substitution in the middle
            val sub = ref.copyOf(); sub[len / 2] = 1 - sub[len / 2]
            cases.add(Triple(sub, ref, refToQuery(sub, ref)))
            // 3: noise at both ends
            val noisy = IntArray(len + 6)
            for (i in 0 until len) noisy[i + 3] = ref[i]
            cases.add(Triple(noisy, ref, refToQuery(noisy, ref)))
            // 4: the expected, reversed
            val rev = IntArray(len) { ref[len - 1 - it] }
            cases.add(Triple(rev, ref, refToQuery(rev, ref)))
        }
        return cases
    }
}
