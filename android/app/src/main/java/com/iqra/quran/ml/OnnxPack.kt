package com.iqra.quran.ml

import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * Makes a streaming zipformer2 CTC model loadable by sherpa-onnx, on the phone.
 *
 * sherpa wants the log-probabilities as the first output, the new states after it in the
 * order of the inputs, and the model's shape in the metadata. A model exported for
 * another runtime has other outputs and no metadata. Only those two are written anew;
 * every weight and every node is copied byte for byte.
 *
 * It works on the file as protobuf lays it out - a run of numbered fields - so it needs
 * no ONNX library and never holds the model in memory.
 */
internal object OnnxPack {
    // Field numbers, from onnx.proto.
    private const val MODEL_GRAPH = 7
    private const val MODEL_METADATA = 14
    private const val GRAPH_INPUT = 11
    private const val GRAPH_OUTPUT = 12
    private const val INFO_NAME = 1

    private class Field(val number: Int, val start: Int, val body: Int, val end: Int)

    fun pack(from: File, to: File, metadata: Map<String, String>) {
        RandomAccessFile(from, "r").use { file ->
            val data = file.channel.map(FileChannel.MapMode.READ_ONLY, 0, file.length())
            to.outputStream().buffered(1 shl 16).use { out -> pack(data, metadata, out) }
        }
    }

    fun pack(data: ByteBuffer, metadata: Map<String, String>, out: OutputStream) {
        val model = fields(data, 0, data.limit())
        val graph = model.single { it.number == MODEL_GRAPH }
        val parts = fields(data, graph.body, graph.end)
        val outputs = parts.filter { it.number == GRAPH_OUTPUT }.associateBy { name(data, it) }
        val states = parts.filter { it.number == GRAPH_INPUT }.map { name(data, it) }.drop(1)
        val wanted = (listOf("log_probs") + states.map { "new_$it" })
            .map { requireNotNull(outputs[it]) { "the model has no output $it" } }
        val kept = parts.filter { it.number != GRAPH_OUTPUT }

        for (f in model) if (f !== graph) copy(data, f, out)
        writeTag(out, MODEL_GRAPH)
        writeNumber(out, (kept + wanted).sumOf { (it.end - it.start).toLong() })
        for (f in kept + wanted) copy(data, f, out)
        for ((key, value) in metadata) {
            val entry = text(1, key) + text(2, value)
            writeTag(out, MODEL_METADATA)
            writeNumber(out, entry.size.toLong())
            out.write(entry)
        }
    }

    private fun fields(data: ByteBuffer, from: Int, to: Int): List<Field> {
        val out = ArrayList<Field>()
        var at = from
        fun number(): Long {
            var value = 0L
            var shift = 0
            while (true) {
                val b = data.get(at++).toInt()
                value = value or ((b and 0x7f).toLong() shl shift)
                if (b >= 0) return value
                shift += 7
            }
        }
        while (at < to) {
            val start = at
            val tag = number().toInt()
            when (tag and 7) {
                0 -> { val body = at; number(); out.add(Field(tag ushr 3, start, body, at)) }
                2 -> { val size = number().toInt(); out.add(Field(tag ushr 3, start, at, at + size)); at += size }
                else -> error("not an ONNX model")
            }
        }
        check(at == to) { "the file is cut short" }
        return out
    }

    private fun name(data: ByteBuffer, f: Field): String {
        val n = fields(data, f.body, f.end).first { it.number == INFO_NAME }
        return String(ByteArray(n.end - n.body) { data.get(n.body + it) })
    }

    private fun copy(data: ByteBuffer, f: Field, out: OutputStream) {
        val chunk = ByteArray(1 shl 16)
        val from = data.duplicate()
        from.position(f.start)
        from.limit(f.end)
        while (from.hasRemaining()) {
            val n = minOf(chunk.size, from.remaining())
            from.get(chunk, 0, n)
            out.write(chunk, 0, n)
        }
    }

    private fun text(number: Int, s: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val bytes = s.toByteArray()
        writeTag(out, number)
        writeNumber(out, bytes.size.toLong())
        out.write(bytes)
        return out.toByteArray()
    }

    /** Every field written here is a run of bytes, wire type 2. */
    private fun writeTag(out: OutputStream, number: Int) = writeNumber(out, (number shl 3 or 2).toLong())

    private fun writeNumber(out: OutputStream, value: Long) {
        var v = value
        while (v >= 0x80) {
            out.write((v and 0x7f or 0x80).toInt())
            v = v ushr 7
        }
        out.write(v.toInt())
    }
}
