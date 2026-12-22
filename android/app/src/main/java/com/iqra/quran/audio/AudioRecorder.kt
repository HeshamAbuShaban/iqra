package com.iqra.quran.audio

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import java.io.File

/**
 * Captures mono 16 kHz 16-bit PCM from the microphone and exposes it as a
 * normalized float32 buffer in [-1, 1].
 *
 * Storage is a fixed primitive ring, not a growing list. The recogniser polls
 * every 250ms and only ever wants the samples since its last read, but this
 * used to hand out a full copy of everything captured so far on every poll.
 * That is O(n) per poll on an unbounded, boxed ArrayList<Float>: quadratic over
 * a session, with the whole buffer duplicated four times a second and a
 * growing pile of short-lived Float objects for the collector. A five-minute
 * session ended up copying and re-boxing millions of samples for nothing.
 *
 * The ring is 30s - far more than a poll needs - and consumers read by
 * ABSOLUTE sample index, so "what did I not see yet" is a range copy of a few
 * thousand floats rather than a scan of the whole session.
 */
class AudioRecorder(private val sampleRate: Int = 16000) {
    private var record: AudioRecord? = null
    private var thread: Thread? = null

    @Volatile
    private var running = false

    private val lock = Any()

    /** Ring capacity. Only the tail is ever read; older audio is discarded. */
    private val cap = sampleRate * 30
    private val buf = FloatArray(cap)

    /** Next write index into [buf]. */
    private var write = 0

    /** Retained sample count, saturating at [cap]. */
    private var filled = 0

    /** Absolute samples captured since the last [reset]. Never decreases
     *  between resets, so it is the cursor a consumer tracks. */
    private var total = 0L

    /**
     * The session tee: every captured sample also lands in this WAV, in
     * capture order, unbounced by the ring. The ring discards audio older
     * than 30 s; the record's `audioSamples` needs all of it. Null when no
     * session WAV is open. Only the capture thread calls [append], so the
     * reference may be volatile rather than locked.
     */
    @Volatile
    private var tee: SessionWavWriter? = null

    /** Begin the session WAV. Every sample captured from now on is kept. */
    fun startTee(file: File) {
        stopTee()
        tee = SessionWavWriter.open(file, sampleRate)
    }

    /**
     * Close the session WAV (header patched, sizes final). Returns the CLOSED
     * writer so the caller can read its final sample count and first-sample
     * stamp, or null when no tee was open.
     */
    fun stopTee(): SessionWavWriter? = synchronized(this) {
        val t = tee ?: return null
        tee = null
        t.close()
        t
    }

    /** The live tee, for the record's `audioSamples`/`audioStartMs` fields. */
    fun teeWriter(): SessionWavWriter? = tee

    fun start() {
        if (running) return
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufSize = maxOf(minBuf, sampleRate * 2)
        record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufSize,
        )
        failure = null
        try {
            // Throws when the microphone could not be opened: no permission, or
            // another app holds it. The half-built AudioRecord is released
            // here, or the next attempt would find the device still taken.
            record?.startRecording()
            check(record?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                "microphone did not start"
            }
        } catch (e: Exception) {
            record?.release()
            record = null
            throw e
        }
        running = true
        reset()
        thread = Thread {
            val shortBuf = ShortArray(1024)
            val rec = record ?: return@Thread
            var errors = 0
            while (running) {
                val read = rec.read(shortBuf, 0, shortBuf.size)
                if (read > 0) {
                    errors = 0
                    append(shortBuf, read)
                } else if (read < 0 && ++errors >= MAX_READ_ERRORS) {
                    // A negative read is an error code and it repeats. This
                    // loop used to spin on it at full speed with the screen
                    // still saying "listening"; now it stops and says so.
                    failure = "read error $read"
                    Log.w("AudioRecorder", "capture lost: $failure")
                    return@Thread
                } else if (read < 0) {
                    Thread.sleep(20)
                }
            }
        }.also { it.start() }
    }

    /** Why capture stopped on its own, or null while it is healthy. */
    @Volatile
    var failure: String? = null
        private set

    /**
     * The capture-level pause. While set, the capture thread keeps DRAINING
     * the driver (an AudioRecord left unread backs up) but writes nothing
     * anywhere: no ring, no session WAV. This is what makes the user's pause
     * real under the surface - pause used to only stop judging while the
     * microphone kept feeding the session record, so the kept audio contained
     * moments the reciter believed were excluded. Resumption is instant from
     * the same session; nothing was kept in between.
     */
    @Volatile
    private var capturePaused = false

    fun setCapturePaused(paused: Boolean) {
        capturePaused = paused
    }

    /** Append [n] converted samples, overwriting the oldest on overflow. The
     *  tee write runs OUTSIDE the ring lock: it is file I/O and must never
     *  stall a recogniser poll, and only the capture thread ever gets here. */
    private fun append(src: ShortArray, n: Int) {
        if (capturePaused) return
        tee?.write(src, n)
        synchronized(lock) {
            for (i in 0 until n) {
                buf[write] = src[i] / 32768.0f
                write = (write + 1) % cap
            }
            if (filled < cap) filled = minOf(cap, filled + n)
            total += n
        }
    }

    fun stop() {
        running = false
        thread?.join(1500)
        thread = null
        record?.stop()
        record?.release()
        record = null
        val n = totalCount()
        Log.i("AudioRecorder", "captured $n samples (${"%.1f".format(n / sampleRate.toFloat())}s)")
    }

    /** Drop captured audio and restart the absolute cursor (re-anchor recognition). */
    fun reset() = synchronized(lock) {
        write = 0
        filled = 0
        total = 0L
    }

    /** Absolute samples captured since the last [reset]. */
    fun totalCount(): Long = synchronized(lock) { total }

    /**
     * Samples captured at or after absolute index [since], oldest first.
     *
     * Returns null if those samples have already been overwritten (the caller
     * was idle for longer than the ring is deep) and it must resync rather
     * than silently receive a gap of unrelated audio.
     */
    fun readSince(since: Long): FloatArray? = synchronized(lock) {
        val oldest = total - filled
        if (since < oldest) return null
        if (since >= total) return FloatArray(0)
        val from = (since - oldest).toInt()
        val n = (total - since).toInt().coerceAtMost(filled - from)
        val out = FloatArray(n)
        var i = ((write - filled + from) % cap + cap) % cap
        for (k in 0 until n) {
            out[k] = buf[i]
            i = (i + 1) % cap
        }
        out
    }

    /** The newest [max] samples, oldest first - without copying the rest. */
    fun recentSamples(max: Int): FloatArray = synchronized(lock) {
        val n = minOf(max, filled)
        val out = FloatArray(n)
        var i = ((write - n) % cap + cap) % cap
        for (k in 0 until n) {
            out[k] = buf[i]
            i = (i + 1) % cap
        }
        out
    }

    /** Total captured since the last reset, without copying (stall detection). */
    fun sampleCount(): Int = synchronized(lock) { total.toInt() }

    private companion object {
        /** Consecutive failed reads (20 ms apart) before capture is called lost. */
        const val MAX_READ_ERRORS = 25
    }
}
