package com.k2fsa.sherpa.onnx

import android.content.res.AssetManager
import com.iqra.quran.audio.AudioRecorder
import java.io.File
import sim.Clock
import sim.Room

// The configuration classes, as far as the app names them.
class OnlineZipformer2CtcModelConfig(var model: String = "")
class OnlineModelConfig(
    var zipformer2Ctc: OnlineZipformer2CtcModelConfig = OnlineZipformer2CtcModelConfig(),
    var tokens: String = "",
    var numThreads: Int = 1,
)
class OnlineRecognizerConfig(
    var modelConfig: OnlineModelConfig = OnlineModelConfig(),
    var decodingMethod: String = "",
    var enableEndpoint: Boolean = false,
)
class OnlineRecognizerResult(
    val text: String,
    val tokens: Array<String>,
    val timestamps: FloatArray,
    val ysProbs: FloatArray,
)
class SileroVadModelConfig(
    var model: String = "",
    var threshold: Float = 0.5f,
    var minSilenceDuration: Float = 0.5f,
    var minSpeechDuration: Float = 0.25f,
    var windowSize: Int = 512,
    var maxSpeechDuration: Float = 5f,
)
class VadModelConfig(
    var sileroVadModelConfig: SileroVadModelConfig = SileroVadModelConfig(),
    var sampleRate: Int = 16000,
    var numThreads: Int = 1,
)

/** Speech until `minSilenceDuration` of quiet has passed, as Silero reports it. The real
 *  detector when there is real audio. */
class Vad(assetManager: AssetManager? = null, private val config: VadModelConfig) {
    private var quiet = Int.MAX_VALUE / 2
    private val real = Ear.on && config.sileroVadModelConfig.let {
        Ear.detector(it.model, it.threshold, it.minSilenceDuration, it.minSpeechDuration)
    }

    fun acceptWaveform(samples: FloatArray) {
        if (real) {
            quiet = if (Ear.speech(samples)) 0 else Int.MAX_VALUE / 2
            return
        }
        val end = samples.indexOfLast { it > 0.05f }
        quiet = if (end >= 0) samples.size - 1 - end else quiet + samples.size
    }

    fun isSpeechDetected() =
        quiet < config.sileroVadModelConfig.minSilenceDuration * config.sampleRate

    fun release() {}
}

/** Audio by the time it was captured, in the order it was fed. */
class OnlineStream(internal val real: Int = -1) {
    internal class Piece(val at: Long, val fromMs: Long, val size: Int)

    internal val pieces = ArrayList<Piece>()
    internal var fed = 0L
    internal var start = 0L
    internal var processed = 0L
    internal val units = ArrayList<String>()
    internal val times = ArrayList<Float>()

    fun acceptWaveform(samples: FloatArray, sampleRate: Int) {
        if (real >= 0) return Ear.accept(real, samples)
        // Everything the app feeds ends where its last read ended: the fresh
        // samples, and the tail it plays again after a lock move.
        pieces.add(Piece(fed, AudioRecorder.lastReadMs - samples.size / 16, samples.size))
        fed += samples.size
    }

    fun release() {
        if (real >= 0) Ear.release(real)
    }
}

/**
 * sherpa-onnx's streaming recognizer, with a perfect ear and none of the model. When
 * there is real audio it is the real one, by way of `ear.py`.
 *
 * The chunk and the amount needed before decoding come from the selected model's
 * metadata, not from Quran-Lab's 48/61-frame constants. `reset()` moves the start and
 * discards no audio, so what was fed and not decoded comes first in the new segment;
 * timestamps count from that start, on a 40 ms grid.
 */
class OnlineRecognizer(assetManager: AssetManager? = null, val config: OnlineRecognizerConfig) {
    companion object {
        private data class Timing(
            val chunk: Long,
            val required: Long,
            val tokenize: ((String) -> List<String>)?,
        )

        /** The app supplies these at simulation setup. Keeping the registry here avoids
         *  compiling the fake against the app's model classes before they are built. */
        private val timings = HashMap<String, Timing>()

        @Synchronized
        fun registerModel(
            path: String,
            chunk: Int,
            required: Int,
            tokenize: ((String) -> List<String>)? = null,
        ) {
            timings[File(path).absolutePath] = Timing(chunk.toLong(), required.toLong(), tokenize)
        }

        private fun timingFor(path: String): Timing =
            checkNotNull(timings[File(path).absolutePath]) {
                "no simulation timing registered for $path; putFilesOnThePhone() must run first"
            }
    }

    private val timing = timingFor(config.modelConfig.zipformer2Ctc.model)
    private val chunk = timing.chunk
    private val needed = timing.required

    /** Add one app-level unit to the fake's token stream. For a separate-vowel model,
     *  the app will join those tokens again in SherpaStream.decodeReady(). */
    private fun addSound(s: OnlineStream, unit: String, time: Float) {
        val tokenize = timing.tokenize
        if (tokenize == null) {
            s.units.add(unit)
            s.times.add(time)
            return
        }
        val tokens = tokenize(unit)
        check(tokens.isNotEmpty()) { "the simulation tokenizer dropped $unit" }
        for (token in tokens) {
            s.units.add(token)
            s.times.add(time)
        }
    }

    private val real = Ear.on && config.modelConfig.let { Ear.model(it.zipformer2Ctc.model, it.tokens) }

    fun createStream(hotwords: String = "") = OnlineStream(if (real) Ear.stream() else -1)

    fun isReady(s: OnlineStream): Boolean =
        if (s.real >= 0) Ear.ready(s.real)
        else if (Room.fromAudio) s.processed + needed < s.fed - s.start
        else s.processed + chunk <= s.fed - s.start || (Room.due() && s.processed < s.fed - s.start)

    fun decode(s: OnlineStream) {
        if (s.real >= 0) {
            Ear.decode(s.real)
        } else if (Room.fromAudio) {
            val from = s.start + s.processed
            val to = from + chunk
            val heard = ArrayList<Pair<Long, String>>()
            for (p in s.pieces) {
                val a = maxOf(from, p.at)
                val b = minOf(to, p.at + p.size)
                if (b <= a) continue
                val ms = p.fromMs + (a - p.at) / 16
                val end = p.fromMs + (b - p.at) / 16
                var i = Room.first(ms)
                while (i < Room.sounds.size && Room.sounds[i].at < end) {
                    heard.add((a + (Room.sounds[i].at - ms) * 16) to Room.sounds[i].unit)
                    i++
                }
            }
            for ((at, unit) in heard.sortedBy { it.first }) {
                addSound(s, unit, (at - s.start) / 640 * 0.04f)
            }
            s.processed += chunk
        } else {
            s.processed = minOf(s.fed - s.start, s.processed + chunk)
            while (Room.due()) {
                val sound = Room.sounds[Room.next++]
                addSound(s, sound.unit, (s.fed - s.start) / 16000f)
            }
        }
        Clock.now += Room.decodeMs
    }

    fun getResult(s: OnlineStream) = if (s.real >= 0) Ear.result(s.real) else OnlineRecognizerResult(
        s.units.joinToString(" "), s.units.toTypedArray(), s.times.toFloatArray(), FloatArray(0))

    fun reset(s: OnlineStream) {
        if (s.real >= 0) return Ear.reset(s.real)
        s.start += if (Room.fromAudio) s.processed else s.fed - s.start
        s.processed = 0
        s.units.clear()
        s.times.clear()
    }

    fun release() {}
}

// ---- one word at a time ------------------------------------------------------

class FeatureConfig(var sampleRate: Int = 16000, var featureDim: Int = 80, var dither: Float = 0f)
class OfflineZipformerCtcModelConfig(var model: String = "")
class OfflineModelConfig(
    var zipformerCtc: OfflineZipformerCtcModelConfig = OfflineZipformerCtcModelConfig(),
    var numThreads: Int = 1,
    var tokens: String = "",
)
class OfflineRecognizerConfig(
    var featConfig: FeatureConfig = FeatureConfig(),
    var modelConfig: OfflineModelConfig = OfflineModelConfig(),
    var decodingMethod: String = "greedy_search",
)
class OfflineRecognizerResult(val text: String, val tokens: Array<String>)

class OfflineStream {
    internal var audio = FloatArray(0)
    fun acceptWaveform(samples: FloatArray, sampleRate: Int) { audio = samples }
    fun release() {}
}

/** Only there when there is real audio: a simulated voice has nothing to hear twice. */
class OfflineRecognizer(assetManager: AssetManager?, private val config: OfflineRecognizerConfig) {
    init {
        check(Ear.on) { "no audio to listen to" }
        val assets = System.getProperty("sim.assets")
        Ear.checker("$assets/${config.modelConfig.zipformerCtc.model}", "$assets/${config.modelConfig.tokens}")
    }

    fun createStream() = OfflineStream()
    fun decode(s: OfflineStream) {}
    fun getResult(s: OfflineStream) = Ear.check(s.audio).let { OfflineRecognizerResult("", it.split(" ").toTypedArray()) }
    fun release() {}
}
