package com.iqra.quran.ml

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rewriting of a model file, on a small one built here field by field. */
class OnnxPackTest {
    private fun number(value: Long): ByteArray {
        var v = value
        val out = ByteArrayOutputStream()
        do {
            val more = v >= 0x80
            out.write((v and 0x7f).toInt() or if (more) 0x80 else 0)
            v = v ushr 7
        } while (more)
        return out.toByteArray()
    }

    private fun field(n: Int, body: ByteArray) = number((n shl 3 or 2).toLong()) + number(body.size.toLong()) + body
    private fun plain(n: Int, value: Long) = number((n shl 3).toLong()) + number(value)
    private fun info(name: String) = field(1, name.toByteArray()) + field(2, ByteArray(200) { it.toByte() })
    private fun join(parts: List<ByteArray>) = parts.fold(ByteArray(0)) { a, b -> a + b }

    private val node = field(1, "a node, and its weights".toByteArray())
    private val weights = field(5, ByteArray(70_000) { (it * 7).toByte() })
    private val inputs = listOf("x", "cache_b", "cache_a").map { field(11, info(it)) }
    private fun outputs(vararg names: String) = names.map { field(12, info(it)) }

    private fun model(outputs: List<ByteArray>) =
        plain(1, 8) + field(2, "someone".toByteArray()) +
            field(7, join(listOf(node) + weights + inputs + outputs)) + field(8, plain(2, 17))

    private fun pack(model: ByteArray, meta: Map<String, String> = mapOf("T" to "45")): ByteArray {
        val out = ByteArrayOutputStream()
        OnnxPack.pack(ByteBuffer.wrap(model), meta, out)
        return out.toByteArray()
    }

    @Test
    fun `the outputs are put in sherpa's order and the others leave`() {
        val given = model(outputs("extra", "new_cache_a", "log_probs", "new_cache_b"))
        val graph = join(listOf(node) + weights + inputs + outputs("log_probs", "new_cache_b", "new_cache_a"))
        val wanted = plain(1, 8) + field(2, "someone".toByteArray()) + field(8, plain(2, 17)) + field(7, graph) +
            field(14, field(1, "T".toByteArray()) + field(2, "45".toByteArray()))
        assertArrayEquals(wanted, pack(given))
    }

    @Test
    fun `packing what was packed changes nothing but the metadata`() {
        val once = pack(model(outputs("log_probs", "new_cache_b", "new_cache_a")), emptyMap())
        assertArrayEquals(once, pack(once, emptyMap()))
    }

    @Test
    fun `a model that lacks a state is refused`() {
        val e = runCatching { pack(model(outputs("log_probs", "new_cache_a"))) }.exceptionOrNull()
        assertTrue("$e", e?.message.orEmpty().contains("new_cache_b"))
    }

    @Test
    fun `a file cut short is refused`() {
        val whole = model(outputs("log_probs", "new_cache_a", "new_cache_b"))
        for (size in listOf(whole.size - 1, whole.size / 2, 3)) {
            assertTrue(runCatching { pack(whole.copyOf(size)) }.isFailure)
        }
    }

    @Test
    fun `the tokens of the models that can be fetched are in the order of their sounds`() {
        for (m in VoiceModel.all) {
            val tokens = m.source?.tokens ?: continue
            assertEquals(38, tokens.size)
            assertEquals("<blk>", tokens[0])
            assertEquals("|", tokens[1])
            // Each letter where the second listener has it: both models share one alphabet.
            for (i in 2..30) assertEquals(Hearing.SOUNDS[i].toString(), tokens[i])
            assertEquals(listOf("a", "i", "u", "aa", "ii", "uu", "foreign"), tokens.takeLast(7))
        }
    }
}
