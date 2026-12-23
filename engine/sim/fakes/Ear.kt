package com.k2fsa.sherpa.onnx

import java.io.DataInputStream
import java.io.DataOutputStream

/** `ear.py`: the real recognizer in a process of its own. On when `sim.python` names a
 *  Python that has sherpa-onnx. */
object Ear {
    private val python: String? = System.getProperty("sim.python")
    val on = python != null

    private val process by lazy {
        ProcessBuilder(python, System.getProperty("sim.ear")).redirectError(ProcessBuilder.Redirect.INHERIT).start()
    }
    private val say by lazy { DataOutputStream(process.outputStream.buffered(1 shl 16)) }
    private val hear by lazy { DataInputStream(process.inputStream.buffered(1 shl 16)) }

    private fun DataOutputStream.text(s: String) = s.toByteArray().let { writeInt(it.size); write(it) }
    private fun DataOutputStream.audio(a: FloatArray) { writeInt(a.size); for (v in a) writeFloat(v) }
    private fun <T> ask(op: Char, what: DataOutputStream.() -> Unit, reply: DataInputStream.() -> T): T {
        tell(op, what)
        say.flush()
        return hear.reply()
    }
    private fun tell(op: Char, what: DataOutputStream.() -> Unit) {
        say.writeByte(op.code)
        say.what()
    }

    internal fun model(path: String, tokens: String) = ask('M', { text(path); text(tokens) }) { readByte() > 0 }
    internal fun stream() = ask('S', {}) { readInt() }
    internal fun accept(s: Int, a: FloatArray) = tell('A') { writeInt(s); audio(a) }
    internal fun ready(s: Int) = ask('R', { writeInt(s) }) { readByte() > 0 }
    internal fun decode(s: Int) = tell('D') { writeInt(s) }
    internal fun reset(s: Int) = tell('Z') { writeInt(s) }
    internal fun release(s: Int) = tell('X') { writeInt(s) }
    internal fun result(s: Int) = ask('G', { writeInt(s) }) {
        val tokens = Array(readInt()) { String(readNBytes(readInt())) }
        OnlineRecognizerResult(tokens.joinToString(" "), tokens, FloatArray(tokens.size) { readFloat() }, FloatArray(0))
    }

    internal fun detector(path: String, threshold: Float, silence: Float, speech: Float) =
        ask('V', { text(path); writeFloat(threshold); writeFloat(silence); writeFloat(speech) }) { readByte() > 0 }
    internal fun speech(a: FloatArray) = ask('v', { audio(a) }) { readByte() > 0 }

    internal fun checker(path: String, tokens: String) = ask('C', { text(path); text(tokens) }) { readByte() > 0 }
    private var checks = 0
    internal fun check(a: FloatArray) = System.getProperty("sim.crops").let { d ->
        if (d != null) DataOutputStream(java.io.File(d, "${checks++}.f32").outputStream().buffered()).use { o -> for (v in a) o.writeFloat(v) }
    }.let { ask('c', { audio(a) }) { String(readNBytes(readInt())) } }

    /** Any audio file, at 16 kHz in one channel. */
    fun file(path: String) = ask('F', { text(path) }) { FloatArray(readInt()) { readFloat() } }
}
