package com.iqra.quran.data

/**
 * What one session adds to the history, and the sums taken over them.
 *
 * Every figure the practice surface shows is a sum over the sessions it came
 * from, worked out when it is asked for. It used to be a running total that each
 * change had to subtract itself from, and a total is only as good as the
 * subtraction nobody forgot: the engine rewrites a record every ~25 s, so a
 * ten-minute session once counted itself twenty-four times; letters were
 * subtracted but never saved; and deleting one session threw the whole history
 * away, because there was no way to take back just its part. A session is now
 * replaced or removed as one thing, and the figures follow.
 *
 * No `android.*` and no `org.json`, so that CI can execute it.
 */
class SessionShare(
    /** The record file's modification time when it was read. */
    val flushedAt: Long,
    /** When the recitation began; 0 when the record did not say. */
    val startedAt: Long,
    val dayKey: Long,
    val correct: Int,
    val wrong: Int,
    val skipped: Int,
    val unknown: Int,
    /** Distinct ayat with a verdict, over every surah of the session. */
    val ayat: Int,
    val letters: Long,
    val ayatDone: Int,
    val wpm: Double,
    val durationSec: Int,
    /** The surah it began in. */
    val surah: Int,
    /** surah -> correct, wrong, skipped, unknown. */
    val surahs: Map<Int, IntArray>,
    /** surah -> the ayat visited, as runs: from, to, from, to... */
    val reached: Map<Int, IntArray>,
    /** Words the session ended on WRONG. */
    val missed: List<String>,
    /** Words it ended on CORRECT that some session had missed before. */
    val recovered: List<String>,
    /**
     * "surah:ayah" -> [correct, wrong, skipped, unknown] as this session had
     * them; null when the share was folded before the field existed.
     *
     * [reached] says WHERE a session went; this says how it went there. It is
     * what lets a clean pass be told from a silence: an ayah the model never
     * heard right is not an ayah the reciter said right, and counting it as a
     * pass would print a consolidation the evidence does not hold.
     */
    val perAyah: Map<String, IntArray>? = null,
) {
    /** Words the engine decided. A skipped or unheard word is not a decision. */
    val judged: Int get() = correct + wrong

    /**
     * Whether it counts as practice.
     *
     * A session in which nothing was judged keeps its place in the list, where
     * its report can say why. It is not a day practised and it does not carry a
     * streak: opening the recitation screen is not reciting.
     */
    val counts: Boolean get() = judged > 0
}

object PracticeShares {

    /** Clean recitations since the last miss after which a word is done with. */
    const val RECOVERED_AFTER = 2

    /**
     * Consecutive clean sessions after which an ayah counts as consolidated.
     * Three is the memoriser's own rule of thumb, and the number the report's
     * line prints against; it is a label, never a verdict.
     */
    const val CONSOLIDATED_AFTER = 3

    class Miss(
        val key: String,
        /** Sessions that ended with the word WRONG. */
        val times: Int,
        val lastAt: Long,
        /** Sessions since then that ended with it CORRECT. */
        val cleanSince: Int,
    )

    /**
     * The words to work on, most missed first.
     *
     * Only a WRONG is a miss. An UNKNOWN used to count as half of one, so a word
     * the engine had simply not heard was listed under "words you got wrong" -
     * the same false accusation the verdict rules exist to prevent, kept for
     * weeks. And a word leaves once it has been recited correctly twice since:
     * the list said it was what to recite next, and nothing ever left it.
     */
    fun toWorkOn(shares: Collection<SessionShare>): List<Miss> {
        val times = HashMap<String, Int>()
        val last = HashMap<String, Long>()
        for (s in shares) for (w in s.missed) {
            times[w] = (times[w] ?: 0) + 1
            last[w] = maxOf(last[w] ?: 0L, s.startedAt)
        }
        val clean = HashMap<String, Int>()
        for (s in shares) for (w in s.recovered) {
            val at = last[w] ?: continue
            if (s.startedAt > at) clean[w] = (clean[w] ?: 0) + 1
        }
        return times.keys
            .map { Miss(it, times.getValue(it), last.getValue(it), clean[it] ?: 0) }
            .filter { it.cleanSince < RECOVERED_AFTER }
            .sortedWith(compareByDescending<Miss> { it.times }
                .thenByDescending { it.lastAt }.thenBy { it.key })
    }

    /**
     * How pressing a word is: how often it was missed, how long ago, and whether
     * it has come right since. The hint under the plan prints this formula, so
     * the two change together.
     */
    fun urgency(times: Int, daysSince: Long, cleanSince: Int): Float =
        times * (1f + kotlin.math.ln(1f + daysSince.coerceAtLeast(0L))) / (1 + cleanSince)

    /**
     * "surah:ayah" -> consecutive sessions that reached the ayah with at least
     * one of its words decided right and none of them wrong, walking the
     * shares oldest first. [CONSOLIDATED_AFTER] of them is a consolidated
     * ayah. Every rule here exists because the easy version of this number
     * would lie:
     *
     *  - a session that judged no word at all is not recitation and is
     *    skipped whole - the same rule [days] uses;
     *  - an ayah reached but with nothing decided right is skipped, not
     *    counted: the model's silence is not the reciter's cleanliness, and
     *    it does not break a streak either, because it is no evidence at all;
     *  - a wrong word breaks the streak to zero - the one thing a share can
     *    always prove, from [SessionShare.missed] as well as the counts;
     *  - a share folded before per-ayah counts existed ([SessionShare.perAyah]
     *    null) breaks the streak of every ayah it is known to have reached:
     *    the record that could prove those sessions clean is gone, and
     *    unverifiable is not clean. A share that cannot say what it reached
     *    (the oldest folds) changes nothing at all. Old history therefore
     *    under-counts rather than over-counts;
     *  - order is taken from the shares' own clocks, so the caller's list
     *    order can never change the answer.
     */
    fun cleanPasses(shares: Collection<SessionShare>): Map<String, Int> {
        val out = HashMap<String, Int>()
        val ordered = shares.sortedWith(compareBy({ it.startedAt }, { it.flushedAt }))
        for (s in ordered) {
            if (!s.counts) continue
            // "surah:ayah:word" -> "surah:ayah". A miss speaks for its ayah
            // even when the share carries no per-ayah counts.
            val wrongAyah = HashSet<String>()
            for (w in s.missed) wrongAyah.add(w.substringBeforeLast(':'))
            val pa = s.perAyah
            if (pa == null) {
                for (k in wrongAyah) out[k] = 0
                // Known to have come, counts gone with the record: the chain
                // cannot stand on this session. `reached` empty means the
                // fold predates knowing - nothing to attribute, nothing to do.
                for ((sn, runs) in s.reached) {
                    for (i in 0 until runs.size / 2) {
                        for (a in runs[2 * i]..runs[2 * i + 1]) out["$sn:$a"] = 0
                    }
                }
                continue
            }
            for ((k, v) in pa) {
                when {
                    v.getOrElse(1) { 0 } > 0 || k in wrongAyah -> out[k] = 0
                    v.getOrElse(0) { 0 } > 0 -> out[k] = (out[k] ?: 0) + 1
                    // nothing decided right: no evidence, no count, no break
                }
            }
            // A miss whose ayah carries no counts entry should not exist (both
            // come from the same record); if one ever does, it still breaks.
            for (k in wrongAyah) if (k !in pa) out[k] = 0
        }
        return out
    }

    /** Distinct ayat of [surah] visited in any session. */
    fun reached(shares: Collection<SessionShare>, surah: Int): Int {
        val seen = HashSet<Int>()
        for (s in shares) {
            val runs = s.reached[surah] ?: continue
            for (i in 0 until runs.size / 2) for (a in runs[2 * i]..runs[2 * i + 1]) seen.add(a)
        }
        return seen.size
    }

    /** Ayah numbers as runs of consecutive ones: 3,4,5,9 is 3,5,9,9. */
    fun runs(ayat: Collection<Int>): IntArray {
        val out = ArrayList<Int>()
        for (a in ayat.toSortedSet()) {
            if (out.isNotEmpty() && out.last() == a - 1) out[out.size - 1] = a
            else { out.add(a); out.add(a) }
        }
        return out.toIntArray()
    }

    /** Days with practice in them, oldest first. */
    fun days(shares: Collection<SessionShare>): List<Long> =
        shares.filter { it.counts && it.dayKey > 0L }.map { it.dayKey }.distinct().sorted()

    /** surah -> correct, wrong, skipped, unknown, sessions. */
    fun bySurah(shares: Collection<SessionShare>): Map<Int, IntArray> {
        val out = HashMap<Int, IntArray>()
        for (s in shares) for ((n, v) in s.surahs) {
            val acc = out.getOrPut(n) { IntArray(5) }
            for (i in 0 until 4) acc[i] += v[i]
            if (v[0] + v[1] > 0) acc[4]++
        }
        return out
    }
}
