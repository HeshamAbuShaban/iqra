package com.iqra.quran.ml

import com.iqra.quran.ml.PhonemeMapper.Alignment.Beside
import com.iqra.quran.ml.PhonemeMapper.Alignment.Place

/**
 * Keeps the audio behind what was heard, and puts each doubtful word to a
 * [SecondListener]. Before a word is called wrong the recogniser hears it once more as
 * well, by way of [again], and has to find the same fault in it. A slip is in the audio
 * and comes out alike each time; what was misheard comes out right, or wrong otherwise.
 *
 * Positions are samples of 16 kHz audio since the session began, counting only what the
 * recogniser was given: silence it never saw is not in here either.
 */
class Witness(private val again: (FloatArray) -> List<String>?, private val listener: () -> SecondListener?) {

    enum class Answer {
        /** It was said as the text has it, and the recogniser misheard. */
        RIGHT,
        /** Something else was said: both listeners say so. */
        WRONG,
        /** They disagree, or the audio does not tell. */
        UNSURE,
        /** What follows the word has not been heard yet. */
        WAIT,
    }

    /**
     * [said] is what was said in place of [right], in plain sounds, when that is the
     * answer; otherwise what the recogniser heard. [weight] is how much better the audio
     * fits it, see [Doubt.weigh], and null when nobody was asked.
     */
    class Opinion(val answer: Answer, val said: String, val right: String, val weight: Float?)

    private val ring = FloatArray(SECONDS * RATE)
    private var end = 0L

    /** Samples it was given in all: where the next one will go. */
    val heardTo get() = end

    /** What was asked about each word last, and the answer. */
    private val asked = HashMap<String, Asked>()
    private class Asked(val at: Long, val doubt: Doubt, val opinion: Opinion) {
        /** Whether the recogniser heard the same fault again. Null until it was asked. */
        var stands: Boolean? = null
    }

    /** Words put to the listener since [newRound]: each costs a few hundredths of a second. */
    private var round = 0

    /** Words the recogniser heard again since then. That is seconds of audio, and on a
     *  phone about half a second of work, in which nothing else is judged. */
    private var hearings = 0

    val present get() = listener() != null

    fun remember(audio: FloatArray) {
        for (v in audio) ring[(end++ % ring.size).toInt()] = v
    }

    /** Another passage: the same word may be said again. */
    fun forget() = asked.clear()

    fun newRound() {
        round = 0
        hearings = 0
    }

    private fun cut(from: Long, to: Long): FloatArray? {
        val a = maxOf(from, 0L)
        val b = minOf(to, end)
        if (a < end - ring.size || b - a < RATE / 6) return null
        return FloatArray((b - a).toInt()) { ring[((a + it) % ring.size).toInt()] }
    }

    /** A word of the text: every way it may be said, and every way of saying each of the
     *  words shortly before it; whether it begins its ayah, and whether it ends it. */
    class Word(
        val key: String, val right: List<String>, private val earlier: List<List<String>> = emptyList(),
        val begins: Boolean = false, val ends: Boolean = false,
    ) {
        private val passage by lazy(LazyThreadSafetyMode.NONE) { earlier.joinToString("") { it[0] } }

        /**
         * Is [said], with what [follows], from the words before this one: one of them, or
         * any piece of them? A long one may be misheard in one sound. But where the text
         * repeats a word, a slip in it is as near to the first as to this one, and is none
         * the less a slip.
         */
        internal fun before(said: String, follows: String): Boolean {
            val slip = right.minOf { Doubt.distance(it, said) }
            if (earlier.any { ways ->
                    ways.any { it == said || said.length >= 5 && slip > 1 && Doubt.distance(it, said) == 1 }
                }) return true
            val piece = (said + follows).take(maxOf(said.length, PIECE + 1))
            return said.isNotEmpty() && piece.length >= PIECE && piece in passage
        }
    }

    /**
     * Was [w] said right? [place] is where it was heard in [sounds], and [at] where in the
     * audio each of them began. [silent] when nobody is speaking.
     *
     * Null when nothing about it is doubtful, or there is no listener to ask.
     */
    fun ask(w: Word, sounds: List<String>, at: (Int) -> Long, place: Place, silent: Boolean): Opinion? {
        val first = place.sounds.first
        val last = place.sounds.last
        val word = plainOf(sounds.subList(first, last + 1))
        if (word in w.right || w.right.isEmpty()) return null
        val listener = listener() ?: return null
        val start = if (first < sounds.size) at(first) else end
        val known = asked[w.key]?.takeIf { it.doubt.heard == word && it.at == start }
        if (known == null && !silent && (!place.over || round >= A_ROUND)) {
            return Opinion(Answer.WAIT, word, w.right[0], null)
        }
        val it = known ?: put(w, sounds, at, place, word, listener, start, silent).also { asked[w.key] = it }
        if (it.opinion.answer != Answer.WRONG) return it.opinion
        // Right is said at once, and wrong only when nothing speaks against it.
        val follows = plainOf(sounds.subList(last + 1, minOf(last + 1 + AROUND, sounds.size)))
        return when {
            // Going back a few words to take up the meaning. The app still waits for the
            // next word then, and takes something from before for it. In 2:39 whoever goes
            // back to أُو۟لَٰٓئِكَ أَصْحَٰبُ ٱلنَّارِ has said the first letter of that where هُمْ was next.
            // Each of the two who listened may have heard it better.
            w.before(word, follows) || w.before(it.opinion.said, follows) -> it.opinion.but(Answer.UNSURE)
            !certain(place, it.opinion, w.right, silent) -> it.opinion.but(Answer.WAIT)
            it.stands == null && !silent && hearings > 0 -> it.opinion.but(Answer.WAIT)
            else -> {
                val stands = it.stands ?: hearAgain(w, sounds, at, place, start, it.doubt, it.opinion.said)
                it.stands = stands
                if (stands) it.opinion else it.opinion.but(Answer.UNSURE)
            }
        }
    }

    private fun Opinion.but(answer: Answer) = Opinion(answer, said, right, weight)

    /** Is this where the word was said, and all of what was said is its own? */
    private fun certain(place: Place, o: Opinion, right: List<String>, silent: Boolean): Boolean {
        val settled = place.settled || silent && place.before == Beside.WHOLE
        // One neighbour that was heard whole holds it, or two that were heard in part.
        // With less, the word beside it may be the one that was said wrongly.
        val held = place.before == Beside.WHOLE || place.after == Beside.WHOLE ||
            place.before == Beside.YES && place.after != Beside.NO
        // A sound too many at the word's edge may be the start of the word beside it, if
        // that one was said wrongly, or the end of it.
        val theirs = right.any {
            o.said.length > it.length && (o.said.startsWith(it) && place.after != null && place.after != Beside.WHOLE ||
                o.said.endsWith(it) && place.before != Beside.WHOLE)
        }
        return settled && held && !theirs
    }

    private fun put(
        w: Word, sounds: List<String>, at: (Int) -> Long, place: Place, word: String,
        listener: SecondListener, start: Long, silent: Boolean,
    ): Asked {
        round++
        val first = place.sounds.first
        val last = place.sounds.last
        // A neighbour further off than FAR would make the stretch longer than the model
        // has seen, and between it and the word there is a pause or a held vowel.
        var b = first
        while (b > 0 && b > first - BESIDE && start - at(b - 1) < FAR) b--
        val lastAt = if (last >= first) at(last) else start
        var e = last
        while (e < sounds.size - 1 && e < last + BESIDE && at(e + 1) - lastAt < FAR) e++
        val doubt = Doubt(
            word, w.right, plainOf(sounds.subList(b, first)), plainOf(sounds.subList(last + 1, e + 1)),
            faint(w.right, first = w.begins || b == first, last = w.ends || e == last, brokenOff = silent && e == last),
        )
        val from = when {
            b < first -> at(b) - MARGIN
            b > 0 -> maxOf(at(b - 1) + FAR / 2, start - FAR / 2)
            else -> start - FAR / 2
        }
        val to = when {
            e > last -> at(e) + AFTER
            // All of it up to the next sound: a letter may follow a madd of six.
            e < sounds.size - 1 -> at(e + 1) - MARGIN
            else -> end
        }
        val between = place.before == Beside.WHOLE && place.after != null && place.after != Beside.NO
        val weighed = cut(from, to)?.takeIf { it.size <= LONGEST }?.let(listener::listen)?.let { doubt.weigh(it, anyWord = between) }
        val answer = when {
            weighed == null -> Answer.UNSURE
            weighed.by <= RIGHT_AT -> Answer.RIGHT
            !doubt.isFault(word) -> Answer.UNSURE
            weighed.over < WRONG_AT + weighed.short / 5 -> Answer.UNSURE
            weighed.short > maxOf(POOR_FIT, weighed.by * 3 / 4) -> Answer.UNSURE
            else -> Answer.WRONG
        }
        return Asked(start, doubt, Opinion(answer, weighed?.said ?: word, doubt.nearest, weighed?.by))
    }

    /**
     * Does the recogniser find the same fault in the word when it begins somewhere else,
     * a little before it? It takes in the sound in steps, and in most words it heard
     * wrongly the steps had fallen badly. The fault is one it heard the first time, or
     * the one in what was [said], as the answer has it. No, when it cannot be heard again.
     *
     * And that answer must find fault with a letter that the recogniser did not hear right
     * either, the first time or now. In 79:34, whose madd lasts four seconds, one of them
     * had lost the madd and the other the meem after it: two mishearings of a right word.
     */
    private fun hearAgain(
        w: Word, sounds: List<String>, at: (Int) -> Long, place: Place, start: Long, asked: Doubt, said: String,
    ): Boolean {
        hearings++
        val first = place.sounds.first
        val last = place.sounds.last
        var b = first
        while (b > 0 && start - at(b - 1) < RUN_UP) b--
        val e = minOf(last + AROUND, sounds.size - 1)
        val from = if (b < first) at(b) - MARGIN else start - FAR / 2
        val audio = cut(from, at(maxOf(e, minOf(first, sounds.size - 1))) + FAR) ?: return false
        val read = plainOf(again(audio) ?: return false)
        val word = asked.heard
        val right = asked.nearest
        val found = Doubt(
            word, asked.right, plainOf(sounds.subList(maxOf(b, first - AROUND), first)), plainOf(sounds.subList(last + 1, e + 1)),
        ).placeIn(read)
        val heard = read.substring(found)
        if (!asked.isFault(heard) || w.before(heard, read.substring(found.last + 1))) return false
        if (word.isEmpty()) return true
        val faults = Doubt.differences(right, word) + Doubt.differences(right, said)
        return Doubt.differences(right, heard).any { it in faults } &&
            Doubt.changed(right, said).any { it in Doubt.changed(right, word) + Doubt.changed(right, heard) }
    }

    companion object {
        /**
         * [right] as it may be heard where the voice begins or dies away. Its first
         * letter after a silence, and its last sound before one, are often too soft for a
         * microphone, the bounce of a qalqalah there is easily heard as a vowel, and a word
         * [brokenOff] was never finished. None of it is a mistake.
         */
        internal fun faint(right: List<String>, first: Boolean, last: Boolean, brokenOff: Boolean): List<String> =
            right.flatMap {
                val out = ArrayList<String>()
                if (first && it.length > 3) {
                    out.add(it.drop(1))
                    if (it[1] in VOWELS) out.add(it.drop(2))
                }
                if (last && it.length > 3 && it.last() !in VOWELS + LONG) out.add(it.dropLast(1))
                if (last && it.last() in QALQALAH) for (v in VOWELS) out.add(it + v)
                if (brokenOff) for (n in 1 until it.length) out.add(it.take(n))
                out
            }.distinct().filter { it !in right }

        private const val VOWELS = "aiu"
        private const val LONG = "AIU"

        private const val RATE = 16000

        /** Seconds of audio kept. A word is asked about within a few of being said. */
        const val SECONDS = 20

        /** How much better the audio must fit the one than the other, see [Doubt.weigh].
         *  For a red more is asked the less well the listener follows the audio. */
        const val WRONG_AT = 6f
        const val RIGHT_AT = -2f

        /** Further than this from a perfect fit, the listener does not follow what it
         *  hears: another way of reciting, or another voice in the room. */
        const val POOR_FIT = 25f

        /** Sounds taken along on either side, and how far off they may be. */
        private const val BESIDE = 2
        private const val FAR = RATE * 6L / 5
        private const val MARGIN = RATE / 10L
        private const val AFTER = RATE / 4L

        /** How much of what was said before a word the recogniser hears with it the second
         *  time, and by how many sounds on either side the word is then found again. */
        private const val RUN_UP = RATE * 2L
        private const val AROUND = 6

        /** So many sounds in a row are not alike by chance in a passage of a few words. */
        private const val PIECE = 6

        /** The longest stretch put to the listener. It was trained on less than four
         *  seconds, and heard as well up to this. */
        private const val LONGEST = RATE * 11 / 2
        private const val A_ROUND = 3
    }
}
