package com.iqra.quran.ml

import android.content.Context

/** The sounds a recogniser has reported since its stream was last reset, with the
 *  second of the stream each began at. Only ever grows until the next reset. */
class Heard(val symbols: List<String>, val timestamps: FloatArray)

/**
 * A speech recogniser: audio in, sounds of the recitation out.
 *
 * This is everything the rest of the app may ask of one. The lock, the verdicts and the
 * screens never learn which model is behind it, so another can be put in its place; see
 * [VoiceModel] for a model that runs on sherpa-onnx, which needs no code at all.
 *
 * Calls come from the session's thread and from the screen, so an implementation has to
 * serialise the ones that touch its stream.
 */
interface Recogniser {
    /** The model description this recogniser was built for. The text and record id
     *  must come from this same object; a second, independent choice can drift. */
    val model: VoiceModel

    /** The Quran text written in this model's sounds. */
    val text: SpokenText get() = model.text

    /** Names the model in session records. Never reuse one for another model. */
    val id: String

    /** Samples it must hear past a sound before it reports that sound. */
    val lookahead: Int

    fun filesPresent(context: Context): Boolean

    /** Where each file was looked for, for the log. */
    fun fileReport(context: Context): String

    /** Load the model. Blocking. True when a stream can be started. */
    fun ensure(context: Context): Boolean
    val lastError: String?

    fun startStream(): Boolean
    fun hasStream(): Boolean

    /** Whether the audio was really taken: false without a live stream. */
    fun accept(samples: FloatArray): Boolean

    /** Decode everything that is ready. Null when nothing was. */
    fun decodeReady(): Heard?

    /**
     * The sounds in [audio], heard from its beginning and apart from the stream. A
     * recogniser takes its audio in steps, and hears a doubtful sound differently when the
     * steps fall elsewhere. Null when it cannot.
     */
    fun hear(audio: FloatArray): List<String>?

    /** Forget what was said, and keep any audio not decoded yet. */
    fun resetStream()

    /** Samples it has taken and not decoded: the ones a reset keeps. */
    val undecoded: Long
    fun closeStream()
    fun close()

    /** Counters of this session, for the diagnostics. */
    val acceptedSamples: Long
    val decodeCalls: Long
    val lastOpError: String?
    fun resetCounters()
}

/** Whether the record's latched identity names this exact recogniser. Ids are unique
 *  by contract; a preference read is not a substitute for this latch. */
internal fun sessionEngineMatches(recordModelId: String?, engineId: String): Boolean =
    recordModelId != null && recordModelId == engineId

/** The additional liveness requirement before audio or a verdict is allowed. */
internal fun sessionEngineReady(recordModelId: String?, engineId: String, streamLive: Boolean): Boolean =
    sessionEngineMatches(recordModelId, engineId) && streamLive

/** Builds a recogniser for one model description. Install another implementation at
 *  [Voice.install] without changing the lock, verdict or screen code. */
fun interface RecogniserFactory {
    fun create(model: VoiceModel): Recogniser
}

/** The production factory. Keeping it here makes the default explicit and testable. */
object SherpaRecogniserFactory : RecogniserFactory {
    override fun create(model: VoiceModel): Recogniser = SherpaStream(model)
}

/** The recogniser in use. One at a time: a model holds a hundred megabytes. */
object Voice {
    @Volatile var ear: Recogniser = SherpaStream(VoiceModel.QURAN_LAB)
        private set

    @Volatile private var requestedFactory: RecogniserFactory = SherpaRecogniserFactory
    @Volatile private var activeFactory: RecogniserFactory = SherpaRecogniserFactory

    /** Create one without touching the process-wide recogniser. Tests and other
     *  hosts can therefore supply a different engine with the same model contract. */
    fun create(model: VoiceModel, factory: RecogniserFactory = SherpaRecogniserFactory): Recogniser =
        factory.create(model)

    /** Install the factory to use at the next session boundary. This does not close a
     *  live stream: callers must install between sessions, as [choose] already does. */
    @Synchronized
    fun install(factory: RecogniserFactory) {
        requestedFactory = factory
    }

    /** Bring in the model the reader chose. Between sessions, never inside one. */
    @Synchronized
    fun choose(context: Context): Recogniser = choose(VoiceModel.chosen(context))

    @Synchronized
    internal fun choose(model: VoiceModel): Recogniser {
        val factory = requestedFactory
        // The factory is part of the identity too: installing a replacement for the
        // same model must not leave the old Sherpa object in use.
        if (model.id != ear.id || model !== ear.model || factory !== activeFactory) {
            ear.close()
            ear = create(model, factory)
            activeFactory = factory
        }
        return ear
    }
}
