package com.iqra.quran.ml

import com.iqra.quran.ml.SpeechGate.State
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What reaches the recogniser. A poll here is 0.3 s, as the session reads it. */
class SpeechGateTest {
    private val poll = 4800
    private val lookahead = VoiceModel.QURAN_LAB.lookahead
    private val voice = 0.05f
    private val whisper = 0.0015f
    private val still = 0.0004f

    /** Every sample is different, so what was fed can be told apart. */
    private fun sound(level: Float, n: Int, size: Int = poll) =
        FloatArray(size) { i -> (if (i % 2 == 0) level else -level) * (1f + (n * poll + i) * 1e-7f) }

    private fun gate(detector: (FloatArray) -> Boolean? = { null }) = SpeechGate(lookahead, detector)

    /** A gate that has been quiet long enough to have closed. */
    private fun closed(detector: (FloatArray) -> Boolean? = { null }) = gate(detector).also { g ->
        for (n in 0 until 10) g.pass(sound(still, n))
        assertEquals(State.CLOSED, g.state)
    }

    @Test
    fun `a voice is fed and silence is not`() {
        val g = closed()
        assertNull(g.pass(sound(still, 50)))
        assertTrue(g.pass(sound(voice, 51)) != null)
        assertEquals(State.OPEN, g.state)
    }

    @Test
    fun `a whisper is fed when the detector hears speech`() {
        // Under the loudness floor, as a whisper is. Only the detector can save it.
        var hears = false
        val g = closed { hears }
        assertNull(g.pass(sound(whisper, 50)))
        hears = true
        assertTrue(g.pass(sound(whisper, 51)) != null)
    }

    @Test
    fun `a missing detector is no opinion and not silence`() {
        val g = closed { null }
        assertTrue(g.pass(sound(voice, 50)) != null)
    }

    @Test
    fun `a loud sound is fed even when the detector doubts it`() {
        val g = closed { false }
        assertTrue(g.pass(sound(voice, 50)) != null)
    }

    @Test
    fun `the detector hears every poll`() {
        // It listens continuously: a hole in its input is a wrong answer later.
        var heard = 0
        val g = gate { heard += it.size; null }
        for (n in 0 until 20) g.pass(sound(if (n % 5 == 0) voice else still, n))
        assertEquals(20 * poll, heard)
    }

    @Test
    fun `the last sounds before a pause are let through`() {
        // The recogniser reports a sound only after hearing its look-ahead.
        val g = closed()
        g.pass(sound(voice, 50))
        var after = 0
        for (n in 51..70) g.pass(sound(still, n))?.let { after += it.size }
        assertTrue("$after samples after the voice", after >= lookahead)
        assertTrue("$after samples after the voice", after < lookahead + poll)
        assertEquals(State.CLOSED, g.state)
    }

    @Test
    fun `the quiet beginning of a word comes with it`() {
        // A long س before its vowel is quieter than the floor for more than one poll.
        val g = closed()
        val quiet = listOf(sound(still, 50), sound(whisper, 51))
        for (q in quiet) assertNull(g.pass(q))
        val first = sound(voice, 52)
        val fed = g.pass(first)!!
        val all = quiet[0] + quiet[1] + first
        assertArrayEquals(all, fed.copyOfRange(fed.size - all.size, fed.size), 0f)
    }

    @Test
    fun `but never more than eight tenths of a second of it`() {
        // After a stall one poll holds seconds of room.
        val g = closed()
        val long = sound(still, 50, 60_000)
        val first = sound(voice, 80)
        assertNull(g.pass(long))
        assertArrayEquals(long.copyOfRange(60_000 - SpeechGate.PREROLL, 60_000) + first, g.pass(first)!!, 0f)
    }

    @Test
    fun `nothing is fed twice or out of order`() {
        val said = (0 until 60).map { sound(if (it % 13 in 5..7) voice else still, it) }
        val fed = ArrayList<Float>()
        val g = gate()
        for (s in said) g.pass(s)?.forEach { fed.add(it) }
        val all = said.flatMap { it.toList() }
        var at = 0
        for (v in fed) {
            while (at < all.size && all[at] != v) at++
            assertTrue("a sample came again or too late", at < all.size)
            at++
        }
    }

    @Test
    fun `a loud room raises the floor and a silent one does not lower it`() {
        val g = gate()
        g.calibrate(sound(0.01f, 0))
        assertEquals(0.03f, g.floor, 0.0005f)
        g.calibrate(sound(0f, 0))
        assertEquals(SpeechGate.SILENCE_RMS, g.floor, 0f)
        g.calibrate(FloatArray(0))
        assertEquals(SpeechGate.SILENCE_RMS, g.floor, 0f)
    }
}
