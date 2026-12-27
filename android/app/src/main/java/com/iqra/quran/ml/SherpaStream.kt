package com.iqra.quran.ml

import android.content.Context
import android.util.Log
import com.iqra.quran.data.AssetPaths
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream

/**
 * A [VoiceModel] running on sherpa-onnx.
 *
 * Any failure degrades to null or false, and leaves its reason in [lastError] or
 * [lastOpError].
 */
class SherpaStream(override val model: VoiceModel) : Recogniser {
    override val id get() = model.id
    /** A letter that waits for its vowel is reported that much later. */
    override val lookahead = model.lookahead + if (model.separateVowels) (VOWEL_WAIT * 16000).toInt() else 0

    @Volatile private var recognizer: OnlineRecognizer? = null
    @Volatile private var stream: OnlineStream? = null
    @Volatile private var failed = false
    @Volatile override var lastError: String? = null
        private set

    /** Chunks decoded since the last reset, so what was heard up to when. */
    private var chunks = 0
    private val joiner = LetterVowelJoiner()
    @Volatile override var undecoded = 0L
        private set

    override fun filesPresent(context: Context) = model.present(context)

    override fun fileReport(context: Context): String =
        listOf(model.modelFile, model.tokensFile)
            .joinToString(" ") { "$it[${AssetPaths.resolveReport(context, it)}]" }

    /** True when the files are present AND the recognizer started. */
    override fun ensure(context: Context): Boolean {
        if (recognizer != null) return true
        if (failed || !model.present(context)) return false
        return try {
            val (weights, tokens) = model.files(context)
            val config = model.config(weights)
            config.tokens = tokens.absolutePath
            config.numThreads = maxOf(1, Runtime.getRuntime().availableProcessors() / 2)
            recognizer = OnlineRecognizer(
                null,
                OnlineRecognizerConfig(
                    modelConfig = config,
                    decodingMethod = "greedy_search",
                    enableEndpoint = false,
                ),
            )
            Log.i(TAG, "$id ready (${weights.length()} bytes)")
            true
        } catch (t: Throwable) {
            Log.w(TAG, "$id unavailable, no voice engine", t)
            lastError = (t::class.simpleName ?: "err") + ": " + (t.message?.take(60) ?: "")
            failed = true
            false
        }
    }

    /** True when a live native stream exists.
     *
     *  "The recognizer is loaded" is NOT the same question. stopRecite()
     *  releases the stream, and every jump - the reader open, a resume, a Go
     *  to page - calls stopRecite(), so a stream can be gone while the
     *  recognizer still reports ready. A readiness check that only asks
     *  whether the recognizer is up will happily report ready for a stream that
     *  no longer exists, and every accept() then fails silently. */
    override fun hasStream(): Boolean = stream != null

    // Native stream access is serialised: the session coroutine feeds and
    // decodes while the UI thread can stop/close. Without this, closeStream()
    // could free the stream underneath an in-flight acceptWaveform/decode.
    @Synchronized
    override fun startStream(): Boolean {
        val rec = recognizer ?: return false
        return try {
            // Release, do not just reset: reset() leaves the native buffers
            // allocated, so resetting here leaked one OnlineStream per session.
            stream?.let { runCatching { it.release() } }
            stream = rec.createStream()
            chunks = 0
            joiner.clear()
            undecoded = 0
            true
        } catch (t: Throwable) {
            Log.w(TAG, "stream start failed", t)
            stream = null
            false
        }
    }

    @Volatile override var lastOpError: String? = null
        private set
    @Volatile override var acceptedSamples = 0L
        private set
    @Volatile override var decodeCalls = 0L
        private set

    private fun noteOpError(op: String, t: Throwable) {
        lastOpError = "$op: ${(t::class.simpleName ?: "err")}: ${(t.message?.take(80) ?: "")}"
        Log.w(TAG, lastOpError, t)
    }

    /**
     * Feed audio to the recogniser. Returns whether it was actually accepted.
     *
     *  This used to return Unit and swallow the "no stream" case, while the
     *  caller unconditionally counted the samples as fed. The diagnostics then
     *  reported tens of thousands of "fed" samples for a stream that had been
     *  released - which is exactly why the dead-stream bug read as "audio was
     *  flowing fine, the model just produced no tokens".
     */
    @Synchronized
    override fun accept(samples: FloatArray): Boolean {
        val s = stream
        if (recognizer == null || s == null) {
            if (samples.isNotEmpty()) lastOpError = "accept: no live stream"
            return false
        }
        if (samples.isEmpty()) return false
        return try {
            s.acceptWaveform(samples, 16000)
            acceptedSamples += samples.size
            undecoded += samples.size
            true
        } catch (t: Throwable) {
            noteOpError("accept", t)
            false
        }
    }

    /**
     * Decode everything the stream has ready; null when nothing was.
     *
     * One call used to decode one chunk. That keeps up at the usual cadence, but
     * a poll that arrived late left a backlog which then cleared one chunk at a
     * time, and every colour behind it was late too.
     *
     * Only ever when sherpa says it is ready: decoding without enough buffered
     * frames trips a native CHECK (features.cc GetFrames) and kills the process.
     */
    @Synchronized
    override fun decodeReady(): Heard? {
        val rec = recognizer
        val s = stream
        if (rec == null || s == null) return null
        return try {
            val before = chunks
            while (rec.isReady(s)) {
                decodeCalls++
                chunks++
                undecoded -= model.step
                rec.decode(s)
            }
            if (chunks == before) return null
            val r = rec.getResult(s)
            if (model.separateVowels) joiner.join(r.tokens, r.timestamps, chunks * model.step / 16000f)
            else Heard(r.tokens.toList(), r.timestamps)
        } catch (t: Throwable) {
            noteOpError("decode", t)
            null
        }
    }

    @Synchronized
    override fun hear(audio: FloatArray): List<String>? {
        val rec = recognizer ?: return null
        return try {
            val apart = rec.createStream()
            try {
                // Quiet on both sides: without it a first sound is often lost, and the
                // last ones wait for what never comes.
                apart.acceptWaveform(FloatArray(QUIET) + audio + FloatArray(lookahead + model.step), 16000)
                while (rec.isReady(apart)) rec.decode(apart)
                val r = rec.getResult(apart)
                if (model.separateVowels) letterAndVowel(r.tokens, r.timestamps, Float.MAX_VALUE).symbols
                else r.tokens.toList()
            } finally {
                apart.release()
            }
        } catch (t: Throwable) {
            noteOpError("hear", t)
            null
        }
    }

    @Synchronized
    override fun resetStream() {
        val rec = recognizer
        val s = stream
        if (rec == null || s == null) return
        try {
            joiner.reset(chunks * model.step / 16000f)
            rec.reset(s)
            chunks = 0
        } catch (t: Throwable) {
            Log.w(TAG, "stream reset failed", t)
        }
    }

    @Synchronized
    override fun closeStream() {
        val s = stream
        stream = null
        joiner.clear()
        s?.let { runCatching { it.release() } }
    }

    /**
     * Zero the run counters at the start of a session.
     *
     * These are process-lifetime, so without this a healthy second session
     * still shows the first session's numbers - the "audio was flowing" illusion
     * in its original form. `lastOpError` mattered most: it is assigned on the
     * first failed accept and never cleared, so one error in session 1 made
     * every later session report a fault that was not happening.
     */
    override fun resetCounters() {
        acceptedSamples = 0L
        decodeCalls = 0L
        lastOpError = null
    }

    @Synchronized
    override fun close() {
        runCatching { stream?.release() }
        try {
            recognizer?.release()
        } catch (_: Throwable) {
        }
        recognizer = null
        stream = null
        joiner.clear()
        // The files may have been replaced since; the next start may try again.
        failed = false
    }

    private companion object {
        const val TAG = "SherpaStream"
        const val QUIET = 4800
    }
}
