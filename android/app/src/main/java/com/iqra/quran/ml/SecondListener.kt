package com.iqra.quran.ml

/**
 * A second listener, for the words the first one doubts.
 *
 * The recogniser follows a whole recitation, and now and then mishears a sound in it. A
 * verdict that rests on it alone has to be timid: it stayed silent on four wrong letters
 * in five, and still turned right words red. So a doubtful word is heard again, on its
 * own, by a small model that knows nothing of what came before. It is asked one thing:
 * the text has this, the recogniser heard that; which was said?
 *
 * It serves whatever recogniser is in use, because all it is given is audio and plain
 * sounds. Without it the app judges as it did before.
 */
interface SecondListener {
    /** Names the model in session records. */
    val id: String

    /** How likely each sound is, moment by moment. Null when it could not say. */
    fun listen(audio: FloatArray): Hearing?
}

/**
 * For every moment of a stretch of audio, the log-probability of each of [SOUNDS].
 * The first is silence between sounds, as CTC models use it.
 */
class Hearing(val moments: Int, private val scores: FloatArray) {
    init { require(scores.size == moments * SOUNDS.length) }

    private val best = FloatArray(moments) { t ->
        var top = Float.NEGATIVE_INFINITY
        for (s in SOUNDS.indices) top = maxOf(top, scores[t * SOUNDS.length + s])
        top
    }

    /**
     * How well the audio fits [said], as a log-likelihood of its best alignment.
     *
     * Where an end is [openStart] or [openEnd], other sounds may lie beyond it, and cost
     * what they cost at their best. Only compare values from the same stretch with the
     * same ends. Null when there is too little audio to hold so many sounds.
     */
    fun fit(said: String, openStart: Boolean, openEnd: Boolean): Float? {
        val ids = IntArray(said.length) { SOUNDS.indexOf(said[it]) }
        if (ids.isEmpty() || ids.any { it < 0 }) return null
        // Silence, first sound, silence, second sound, ... silence.
        val states = 2 * ids.size + 1
        var from = FloatArray(states) { NEVER }
        var to = FloatArray(states)
        var before = 0f          // the best the moments before this one could do
        val after = FloatArray(moments + 1)
        for (t in moments - 1 downTo 0) after[t] = after[t + 1] + best[t]
        var result = NEVER
        for (t in 0 until moments) {
            for (s in 0 until states) {
                var b = from[s]
                if (s > 0) b = maxOf(b, from[s - 1])
                // Two sounds may touch, unless they are the same sound twice.
                if (s > 1 && s % 2 == 1 && ids[s / 2] != ids[s / 2 - 1]) b = maxOf(b, from[s - 2])
                if (s < 2 && (t == 0 || openStart)) b = maxOf(b, before)
                to[s] = if (b <= NEVER) NEVER
                else b + scores[t * SOUNDS.length + if (s % 2 == 0) 0 else ids[s / 2]]
            }
            before += best[t]
            if (t == moments - 1 || openEnd) {
                result = maxOf(result, maxOf(to[states - 1], to[states - 2]) + after[t + 1])
            }
            from = to.also { to = from }
        }
        return result.takeIf { it > NEVER / 2 }
    }

    /** What the likeliest sounds come to: nothing can fit better than this. */
    private val ideal = best.sum()

    /** How far [fit] falls short of what this audio allows. Zero is a perfect fit. */
    fun short(fit: Float) = ideal - fit

    /** What was said, sound by sound, by the likeliest at each moment. */
    val read: String by lazy(LazyThreadSafetyMode.NONE) {
        val out = StringBuilder()
        var last = 0
        for (t in 0 until moments) {
            val top = SOUNDS.indices.first { scores[t * SOUNDS.length + it] == best[t] }
            if (top != last && top in 2 until SOUNDS.length - 1) out.append(SOUNDS[top])
            last = top
        }
        out.toString()
    }

    companion object {
        /** Silence, a word's end, the letters, and the vowels short and long. */
        const val SOUNDS = "_|\u0621\u0628\u062a\u062b\u062c\u062d\u062e\u062f\u0630\u0631\u0632\u0633" +
            "\u0634\u0635\u0636\u0637\u0638\u0639\u063a\u0641\u0642\u0643\u0644\u0645\u0646\u0647\u0648" +
            "\u064a\u06baaiuAIU~"
        private const val NEVER = -1e9f
    }
}

/**
 * One doubtful word: what the recogniser heard of it, and every right way to say it.
 *
 * [before] and [after] are the sounds heard on either side. They hold the word in place,
 * so that a sound left out at its edge is seen to be missing. [pardoned] are ways to say
 * it that are not right and are no mistake either. All in plain sounds.
 */
class Doubt(
    val heard: String, val right: List<String>, val before: String, val after: String,
    private val pardoned: List<String> = emptyList(),
) {
    /** The right form nearest to what was heard. */
    val nearest: String = right.minBy { distance(it, heard) }

    /** Whether [said] is a mistake at all: neither right nor pardoned. */
    fun isFault(said: String) = said !in right && said !in pardoned

    /** [said] fits the audio better than the best right form by [by], or, below zero,
     *  worse, and better than the best that would be no mistake by [over]. [short] is how
     *  far it is from a perfect fit. */
    class Weighed(val said: String, val by: Float, val over: Float, val short: Float)

    /**
     * Put it to the audio: was the word said wrongly, and how?
     *
     * What the recogniser heard need not be what was said for the word to be wrong. It
     * may have heard one sound rightly and misheard another, so each difference is
     * weighed on its own as well, and so is what the second listener reads in the audio
     * itself. The one that fits best answers. Null when the audio cannot tell.
     *
     * Its own reading counts only where it is no further from what the recogniser heard
     * than the right word is. Otherwise the two found fault with different sounds, and
     * that is two mishearings, not two witnesses.
     *
     * Unless [anyWord], only what resembles the word is considered: a slip leaves most of
     * a word standing, and what has nothing in common with it was more likely heard in
     * the wrong place.
     */
    fun weigh(h: Hearing, anyWord: Boolean = true): Weighed? {
        fun fit(word: String) = h.fit(before + word + after, before.isNotEmpty(), after.isNotEmpty())
        val should = right.mapNotNull(::fit).maxOrNull() ?: return null
        val may = maxOf(should, pardoned.mapNotNull(::fit).maxOrNull() ?: should)
        return ways(h.read).filter { anyWord || resembles(it) }
            .mapNotNull { said -> fit(said)?.let { Weighed(said, it - should, it - may, h.short(it)) } }
            .maxByOrNull { it.by }
    }

    private fun resembles(said: String) = distance(said, nearest) <= maxOf(1, nearest.length * 2 / 5)

    /** What may have been said. Never a right form. */
    internal fun ways(read: String): List<String> {
        // Nothing was heard in its place. Then only one thing is asked: was it left out?
        if (heard.isEmpty()) return listOf(heard)
        val steps = differences(nearest, heard)
        val one = if (steps.size < 2) emptyList()
        else steps.map { (at, gone, come) -> nearest.substring(0, at) + come + nearest.substring(at + gone) }
        val own = inPlace(read).takeIf { distance(it, heard) <= distance(nearest, heard) }
        return (listOfNotNull(heard, own) + one).filter { it !in right }.distinct()
    }

    /** The part of [read] that stands where the word does, between its neighbours. */
    internal fun inPlace(read: String): String = read.substring(placeIn(read))

    internal fun placeIn(read: String): IntRange {
        val text = before + nearest + after
        // The fewest changes that turn the text into some stretch of what was read.
        val t = Array(text.length + 1) { i -> IntArray(read.length + 1) { if (i == 0) 0 else i } }
        for (i in 1..text.length) for (j in 1..read.length) {
            t[i][j] = minOf(t[i - 1][j - 1] + if (text[i - 1] == read[j - 1]) 0 else 1, t[i - 1][j] + 1, t[i][j - 1] + 1)
        }
        var i = text.length
        var j = read.indices.map { it + 1 }.minByOrNull { t[i][it] } ?: return 0 until 0
        if (after.isEmpty()) j = read.length
        fun paired() = i > 0 && j > 0 && t[i][j] == t[i - 1][j - 1] + if (text[i - 1] == read[j - 1]) 0 else 1
        fun added() = j > 0 && t[i][j] == t[i][j - 1] + 1
        // A sound too many at either end of the word is still in it.
        var to = -1
        while (i > before.length) {
            if (to < 0 && i == before.length + nearest.length) to = j
            if (paired()) { i--; j-- } else if (added()) j-- else i--
        }
        while (!paired() && added()) j--
        return (if (before.isEmpty()) 0 else j) until maxOf(to, j)
    }

    companion object {
        /** Sounds changed, added or left out from [a] to [b]. */
        internal fun distance(a: String, b: String) = table(a, b)[a.length][b.length]

        /**
         * The letters of [a], each with the vowel it carries, that were not said alike in
         * [b]. A letter too many in [b] counts for the two it came between.
         *
         * Not sound by sound: جَهَنَّمَ without its ه and without its ن both lack an `a`,
         * and which of the two it was the sounds do not say.
         */
        internal fun changed(a: String, b: String): Set<Int> {
            val x = letters(a)
            val y = letters(b)
            fun change(i: Int, j: Int) = if (x[i] == y[j]) 0 else if (x[i][0] == y[j][0]) 1 else 3
            val t = Array(x.size + 1) { i -> IntArray(y.size + 1) { j -> 2 * (i + j) } }
            for (i in 1..x.size) for (j in 1..y.size) {
                t[i][j] = minOf(t[i - 1][j - 1] + change(i - 1, j - 1), t[i - 1][j] + 2, t[i][j - 1] + 2)
            }
            val out = HashSet<Int>()
            var i = x.size
            var j = y.size
            while (i > 0 || j > 0) {
                if (i > 0 && j > 0 && t[i][j] == t[i - 1][j - 1] + change(i - 1, j - 1)) {
                    i--
                    j--
                    if (x[i] != y[j]) out.add(i)
                } else if (i > 0 && t[i][j] == t[i - 1][j] + 2) {
                    out.add(--i)
                } else {
                    j--
                    out.add(i - 1)
                    out.add(i)
                }
            }
            return out
        }

        private val LETTER = Regex("[^aiuAIU][aiuAIU]?|[aiuAIU]")
        private fun letters(plain: String) = LETTER.findAll(plain).map { it.value }.toList()

        /** Each stretch where they differ: where in [a], how much of it goes, what comes. */
        internal fun differences(a: String, b: String): List<Triple<Int, Int, String>> {
            val t = table(a, b)
            val out = ArrayList<Triple<Int, Int, String>>()
            var i = a.length
            var j = b.length
            var toI = i
            var toJ = j
            fun close() {
                if (toI > i || toJ > j) out.add(Triple(i, toI - i, b.substring(j, toJ)))
            }
            while (i > 0 || j > 0) {
                if (i > 0 && j > 0 && a[i - 1] == b[j - 1] && t[i][j] == t[i - 1][j - 1]) {
                    close()
                    i--
                    j--
                    toI = i
                    toJ = j
                } else if (i > 0 && j > 0 && t[i][j] == t[i - 1][j - 1] + 1) { i--; j-- }
                else if (i > 0 && t[i][j] == t[i - 1][j] + 1) i--
                else j--
            }
            close()
            return out.reversed()
        }

        private fun table(a: String, b: String): Array<IntArray> {
            val t = Array(a.length + 1) { i -> IntArray(b.length + 1) { j -> i + j } }
            for (i in 1..a.length) for (j in 1..b.length) {
                t[i][j] = minOf(t[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1, t[i - 1][j] + 1, t[i][j - 1] + 1)
            }
            return t
        }
    }
}
