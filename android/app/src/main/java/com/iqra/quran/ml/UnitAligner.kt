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
    // leap costs more than one sound can earn: MATCH - MISS is 6, FAR is 7.
    //
    // Most of these can move by half without moving the result: CORRECT on the
    // device records changed by 2.3% at most. One relation may not: pairing two
    // different letters must never be cheaper than not hearing one of them. With
    // OTHER above MISS the same records carried a fifth more accusations.
    private const val MATCH = 4
    /** The same letter, said with another vowel or length. */
    private const val KIN = -1
    private const val OTHER = -2
    /** An expected unit that was not heard. */
    private const val MISS = -2
    /** Each extra sound inside the ayah, up to [FAR] for any number of them. */
    private const val NEAR = -2
    private const val FAR = -7
    private const val NEVER = -1_000_000

    private const val PAIR = 1
    private const val SKIP_REF = 2
    private const val EXTRA = 3
    private const val LEAP = 4
    private const val LEAP_GOES_ON = 8

    /**
     * Seat each unit of [ref] on the sound of [qry] that said it, or -1.
     *
     * Same contract as [refToQuery], different costs: see above. [qryLetter] and
     * [refLetter] name the letter behind each unit, so that a unit heard with
     * another vowel is paired with it rather than reported as missing.
     *
     * Ties go to "not heard" over "something else was heard". A sound that could
     * equally be the next word's is no contradiction of this one.
     */
    fun seat(qry: IntArray, ref: IntArray, qryLetter: IntArray, refLetter: IntArray): IntArray {
        val n = qry.size
        val len = ref.size
        val out = IntArray(len) { -1 }
        if (n == 0 || len == 0) return out
        val width = len + 1
        // Two states per cell, aligned and inside a leap, packed in one byte: the
        // low bits say how the cell was reached, a flag whether the leap was
        // already under way. An ordinary gap needs no state of its own, because
        // each of its sounds costs the same.
        val dir = ByteArray((n + 1) * width)
        var best = IntArray(width)
        var next = IntArray(width)
        val leap = IntArray(width) { NEVER }
        for (j in 1..len) {
            best[j] = best[j - 1] + MISS
            dir[j] = SKIP_REF.toByte()
        }
        var top = best[len]
        var end = 0
        for (i in 1..n) {
            val q = qry[i - 1]
            val ql = qryLetter[i - 1]
            val row = i * width
            next[0] = 0
            for (j in 1..len) {
                var flags = 0
                // A gap lies between two expected units. Past the last one the
                // sounds are free: the ayah ended.
                val extra = if (j < len) best[j] + NEAR else NEVER
                if (j < len) {
                    if (leap[j] > best[j] + FAR) flags = LEAP_GOES_ON
                    leap[j] = maxOf(best[j] + FAR, leap[j])
                }
                val same = q == ref[j - 1]
                var score = best[j - 1] + when {
                    same -> MATCH
                    ql == refLetter[j - 1] -> KIN
                    else -> OTHER
                }
                var how = PAIR
                val miss = next[j - 1] + MISS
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
            if (next[len] > top) {
                top = next[len]
                end = i
            }
            val t = best
            best = next
            next = t
        }

        var i = end
        var j = len
        var leaping = false
        while (j > 0) {
            val d = dir[i * width + j].toInt()
            val how = if (leaping) LEAP else d and 7
            when (how) {
                PAIR -> {
                    out[j - 1] = i - 1
                    i--
                    j--
                }
                SKIP_REF -> j--
                EXTRA -> i--
                else -> {
                    // `leap` was read in this row, so its first sound is here too.
                    leaping = d and LEAP_GOES_ON != 0
                    i--
                }
            }
        }
        return out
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
