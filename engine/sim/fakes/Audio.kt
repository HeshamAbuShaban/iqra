package com.iqra.quran.audio

import java.io.File
import sim.Clock
import sim.Room

/**
 * The microphone. Same surface as the app's `AudioRecorder`, on the virtual clock. It
 * hears the recording in [Room.wave] when there is one. When there is none, its
 * samples are loud while something is being said and nearly silent otherwise. What
 * was said is not in them. The recognizer works that out from WHEN they were read.
 */
class AudioRecorder(private val sampleRate: Int = 16000) {
    private var running = false
    private var paused = false
    private var last = 0L
    private var total = 0L
    private var tee: SessionWavWriter? = null

    /** Set by a scenario to take the microphone away in mid-session. */
    var failure: String? = null

    val isPaused get() = paused

    private fun capture() {
        if (!running) return
        val ms = Clock.now - last
        last = Clock.now
        if (!paused && ms > 0) total += ms * sampleRate / 1000
    }

    fun startTee(file: File) {
        stopTee()
        tee = SessionWavWriter.open(file, sampleRate)
    }

    fun stopTee(): SessionWavWriter? {
        val t = tee ?: return null
        tee = null
        t.close()
        return t
    }

    fun teeWriter(): SessionWavWriter? = tee

    fun start() {
        if (running) return
        check(!Room.microphoneFails) { "startRecording() called on an uninitialized AudioRecord." }
        failure = null
        running = true
        last = Clock.now
        total = 0
    }

    fun stop() {
        capture()
        running = false
    }

    fun setCapturePaused(paused: Boolean) {
        capture()
        this.paused = paused
    }

    fun reset() {
        capture()
        total = 0
    }

    fun totalCount(): Long {
        capture()
        return total
    }

    fun sampleCount(): Int = totalCount().toInt()

    fun readSince(since: Long): FloatArray? {
        capture()
        if (since < maxOf(0L, total - sampleRate * 30L)) return null
        lastReadMs = Clock.now
        return samples((total - since).coerceAtLeast(0L).toInt())
    }

    fun recentSamples(max: Int): FloatArray {
        capture()
        return samples(minOf(max.toLong(), total).toInt())
    }

    private fun samples(n: Int): FloatArray {
        val wave = Room.wave ?: return drawn(n)
        val from = (Clock.now - Room.waveAt) * (sampleRate / 1000) - n
        return FloatArray(n) { i ->
            val at = from + i
            (if (at in wave.indices) wave[at.toInt()] else 0f) + Room.hiss * HISS[(at and 0xffff).toInt()]
        }
    }

    private fun drawn(n: Int) = FloatArray(n) { i ->
        val level = if (Room.loud(Clock.now - (n - i) / 16)) 0.12f else 0.0006f
        if ((i and 7) < 4) level else -level
    }

    companion object {
        /** When the audio last handed out ended. The recognizer reads it. */
        var lastReadMs = 0L

        private val HISS = java.util.Random(1).let { r -> FloatArray(1 shl 16) { r.nextGaussian().toFloat() } }
    }
}

/** The phone's audio focus. A scenario can take it away. */
class AudioTurn(context: android.content.Context, private val onInterrupted: () -> Unit) {
    var held = false
        private set
    var alone = false
        private set

    init {
        all.add(this)
    }

    fun take(alone: Boolean) {
        held = true
        this.alone = alone
    }

    fun release() {
        held = false
    }

    companion object {
        val all = ArrayList<AudioTurn>()

        fun interrupt() {
            for (t in all.filter { it.held }) {
                t.held = false
                t.onInterrupted()
            }
        }
    }
}
