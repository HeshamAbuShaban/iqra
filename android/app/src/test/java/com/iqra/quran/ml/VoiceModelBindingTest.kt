package com.iqra.quran.ml

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The model, its expected text, and its engine are one choice, not three lookups. */
class VoiceModelBindingTest {
    /** A recogniser with no Sherpa or native dependency. */
    private class ReplacementRecogniser(override val model: VoiceModel) : Recogniser {
        override val id get() = model.id
        override val lookahead = 0
        override val lastError: String? = null
        override val undecoded = 0L
        override val acceptedSamples = 0L
        override val decodeCalls = 0L
        override val lastOpError: String? = null

        override fun filesPresent(context: Context) = false
        override fun fileReport(context: Context) = "replacement"
        override fun ensure(context: Context) = false
        override fun startStream() = false
        override fun hasStream() = false
        override fun accept(samples: FloatArray) = false
        override fun decodeReady(): Heard? = null
        override fun hear(audio: FloatArray): List<String>? = null
        override fun resetStream() {}
        override fun closeStream() {}
        var closed = false
        override fun close() { closed = true }
        override fun resetCounters() {}
    }

    @Test
    fun `a replacement is built for the selected model and keeps its text and record id`() {
        val model = VoiceModel.TILAWA_LITE
        val replacement = ReplacementRecogniser(model)
        var requested: VoiceModel? = null

        val ear = Voice.create(model, RecogniserFactory {
            requested = it
            replacement
        })

        assertSame(replacement, ear)
        assertSame(model, requested)
        assertSame(model, ear.model)
        assertSame(PlainText, ear.text)
        assertEquals(model.id, ear.id)
    }

    @Test
    fun `installing a factory swaps the recogniser at the next choose`() {
        val first = ReplacementRecogniser(VoiceModel.QURAN_LAB)
        val second = ReplacementRecogniser(VoiceModel.QURAN_LAB)
        try {
            Voice.install(RecogniserFactory { first })
            assertSame(first, Voice.choose(VoiceModel.QURAN_LAB))

            Voice.install(RecogniserFactory { second })
            assertSame(second, Voice.choose(VoiceModel.QURAN_LAB))
            assertTrue(first.closed)
            assertFalse(second.closed)

            assertSame(second, Voice.choose(VoiceModel.QURAN_LAB))
            assertFalse(second.closed)
        } finally {
            Voice.install(SherpaRecogniserFactory)
            Voice.choose(VoiceModel.QURAN_LAB)
        }
    }

    @Test
    fun `session identity needs the latched id and a live stream`() {
        assertTrue(sessionEngineMatches("tilawa-v3-lite", "tilawa-v3-lite"))
        assertFalse(sessionEngineMatches(null, "tilawa-v3-lite"))
        assertFalse(sessionEngineMatches("another-model", "tilawa-v3-lite"))
        assertTrue(sessionEngineReady("tilawa-v3-lite", "tilawa-v3-lite", true))
        assertFalse(sessionEngineReady("tilawa-v3-lite", "tilawa-v3-lite", false))
        assertFalse(sessionEngineReady(null, "tilawa-v3-lite", true))
    }

    @Test
    fun `model metadata keeps each engine's text and chunking distinct`() {
        assertSame(TaughtText, VoiceModel.QURAN_LAB.text)
        assertSame(PlainText, VoiceModel.TILAWA_LITE.text)
        assertSame(PlainText, VoiceModel.TILAWA_FULL.text)
        assertEquals(48 * 160, VoiceModel.QURAN_LAB.step)
        assertEquals(32 * 160, VoiceModel.TILAWA_LITE.step)
        assertEquals(48 * 160, VoiceModel.QURAN_LAB.decodeChunkSamples)
        assertEquals(32 * 160, VoiceModel.TILAWA_LITE.decodeChunkSamples)
        assertEquals(61 * 160, VoiceModel.QURAN_LAB.requiredSamples)
        assertEquals(45 * 160, VoiceModel.TILAWA_LITE.requiredSamples)
        assertEquals((61 + 1) * 160 + 120, VoiceModel.QURAN_LAB.lookahead)
        assertEquals((45 + 1) * 160 + 120, VoiceModel.TILAWA_LITE.lookahead)
        assertNull(VoiceModel.find("not-a-model"))
        assertSame(VoiceModel.QURAN_LAB, VoiceModel.of(""))
    }
}
