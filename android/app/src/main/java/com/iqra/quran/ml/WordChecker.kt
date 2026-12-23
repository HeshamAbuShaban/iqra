package com.iqra.quran.ml

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineZipformerCtcModelConfig

/**
 * The [SecondListener] the app ships with: Tilawa's word checker (v5, MIT, Yazin Sai),
 * 2.3 MB, packed for sherpa-onnx by `engine/checker/pack.py`.
 *
 * sherpa returns tokens and no scores, so the packed model writes its scores as tokens:
 * for each moment one for every sound, a letter and the log-probability in steps of -0.25.
 */
object WordChecker : SecondListener {
    override val id = "tilawa-v5"

    @Volatile private var model: OfflineRecognizer? = null
    @Volatile private var failed = false

    val loaded get() = model != null

    /** Load it. Blocking, a tenth of a second. A failure leaves the app with one listener. */
    @Synchronized
    fun ensure(context: Context): Boolean {
        if (model != null) return true
        if (failed) return false
        return try {
            model = OfflineRecognizer(
                context.assets,
                OfflineRecognizerConfig(
                    featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
                    modelConfig = OfflineModelConfig(
                        zipformerCtc = OfflineZipformerCtcModelConfig(model = "word_checker.onnx"),
                        tokens = "word_checker.tokens.txt",
                        numThreads = 1,
                    ),
                    decodingMethod = "greedy_search",
                ),
            )
            true
        } catch (t: Throwable) {
            Log.w(TAG, "no second listener", t)
            failed = true
            false
        }
    }

    @Synchronized
    override fun listen(audio: FloatArray): Hearing? {
        val m = model ?: return null
        if (audio.size <= LEAD) return null
        return try {
            val stream = m.createStream()
            try {
                stream.acceptWaveform(audio.copyOfRange(LEAD, audio.size), 16000)
                m.decode(stream)
                read(m.getResult(stream).tokens)
            } finally {
                stream.release()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "the second listener gave up", t)
            null
        }
    }

    internal fun read(tokens: Array<String>): Hearing? {
        val moments = tokens.size / Hearing.SOUNDS.length
        if (moments == 0) return null
        return Hearing(moments, FloatArray(moments * Hearing.SOUNDS.length) { -0.25f * tokens[it].substring(1).toInt() })
    }

    @Synchronized
    fun close() {
        runCatching { model?.release() }
        model = null
    }

    private const val TAG = "WordChecker"

    /** sherpa's first window begins 120 samples before the audio, and the one this model
     *  was trained on begins with it. Half a window off is a different score. */
    private const val LEAD = 120
}
