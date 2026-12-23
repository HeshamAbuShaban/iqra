package com.iqra.quran.ml

import kotlin.math.sqrt

/**
 * Decides which audio reaches the recogniser: the voice, and never less than the whole
 * of it.
 *
 * It opens on loudness or on the speech detector, whichever comes first. Two things it
 * must not do. It must not close on the end of a word: a recogniser reports a sound only
 * after listening [lookahead] samples past it. And it must not open on the middle of
 * one. A voice begins softly - a long س or ه before its vowel is quieter than the room it
 * is said in - and by the time a poll is loud enough, that sound had been thrown away.
 * So the last of the quiet is kept, and handed over with the first loud poll.
 *
 * No Android here, so CI runs its tests.
 */
class SpeechGate(private val lookahead: Int, private val detector: (FloatArray) -> Boolean?) {
    enum class State {
        /** Somebody is speaking. */
        OPEN,
        /** The voice stopped; the recogniser still needs what follows it. */
        CLOSING,
        CLOSED,
    }

    var state = State.CLOSING
        private set
    var floor = SILENCE_RMS
        private set

    private var quietFor = 0
    private var held = FloatArray(0)

    /** Learn how loud this microphone is in this room when nobody speaks. */
    fun calibrate(room: FloatArray) {
        if (room.isNotEmpty()) floor = maxOf(SILENCE_RMS, rms(room) * 3f)
    }

    /** The audio to feed for [fresh], or null while nobody is speaking. */
    fun pass(fresh: FloatArray): FloatArray? {
        val quiet = rms(fresh) < floor
        // Asked every time, also when the poll is loud: it listens continuously, and a
        // hole in what it hears is a wrong answer later.
        val speech = detector(fresh)
        if (!quiet || speech == true) {
            val feed = if (state == State.CLOSED) held + fresh else fresh
            state = State.OPEN
            quietFor = 0
            held = FloatArray(0)
            return feed
        }
        state = if (quietFor < lookahead) State.CLOSING else State.CLOSED
        quietFor += fresh.size
        if (state == State.CLOSING) return fresh
        held = (held + fresh).let { if (it.size > PREROLL) it.copyOfRange(it.size - PREROLL, it.size) else it }
        return null
    }

    companion object {
        /** Below this the microphone is as good as silent. */
        const val SILENCE_RMS = 0.0025f

        /** The most that is handed over from before the voice: 0.8 s. */
        const val PREROLL = 12800

        fun rms(a: FloatArray): Float {
            if (a.isEmpty()) return 0f
            var sum = 0.0
            for (v in a) sum += v * v
            return sqrt(sum / a.size).toFloat()
        }
    }
}
