package com.iqra.quran.ml

import android.content.Context
import com.iqra.quran.data.AssetPaths
import com.iqra.quran.ui.ReaderPrefs
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineZipformer2CtcModelConfig
import java.io.File

/**
 * A model the app can listen with, described rather than coded.
 *
 * To add one that sherpa-onnx can run: add an entry to [all]. Say how it is loaded, how
 * far ahead it listens, and how the text of the Quran is written in its sounds. Then run
 * `engine/sim/run.sh listen`, which puts real recitation through this app's own engine
 * with the model, before anybody recites to it. See `docs/MAINTAINING.md`.
 */
class VoiceModel(
    val id: String,
    /** Its files, in the shared folder or the app's own: the model, then its tokens. */
    val modelFile: String,
    val tokensFile: String,
    /** Frames of 10 ms it reads each time it decodes, and frames it then moves on by:
     *  `T` and `decode_chunk_len` in the model's metadata. */
    private val reads: Int,
    private val moves: Int,
    /** How the text is written in its sounds. */
    val text: SpokenText,
    /** It writes a letter and its vowel as two tokens. See [letterAndVowel]. */
    val separateVowels: Boolean = false,
    /** Where the app may fetch it. Null when only the reader can supply it. */
    val source: Source? = null,
    val config: (File) -> OnlineModelConfig = { OnlineModelConfig(zipformer2Ctc = OnlineZipformer2CtcModelConfig(model = it.absolutePath)) },
) {
    /** Samples it needs past a sound before it reports it. sherpa waits for one frame more
     *  than it reads, and the window of a frame ends 120 samples after the frame does. */
    val lookahead: Int get() = requiredSamples + FRAME + 120

    /** Samples in one decoding chunk. Kept separate from the native look-ahead so
     *  a desktop fake can use the same metadata instead of hardcoding one model. */
    val decodeChunkSamples: Int get() = moves * FRAME

    /** Samples of audio the native decoder needs before it can decode a chunk. */
    val requiredSamples: Int get() = reads * FRAME

    /** Samples it moves on by each time it decodes. */
    val step: Int get() = decodeChunkSamples

    /**
     * A model that may be redistributed: where it is, and what must arrive. [shape] is
     * written into its metadata and [tokens] beside it, see [OnnxPack].
     */
    class Source(
        val url: String, val bytes: Long, val sha256: String,
        val shape: Map<String, String>, val tokens: List<String>,
    )

    /** Turn the file that was fetched into the two that the app listens with. */
    internal fun install(fetched: File, model: File, tokens: File) {
        val source = checkNotNull(source)
        OnnxPack.pack(fetched, model, source.shape)
        tokens.writeText(source.tokens.withIndex().joinToString("") { (i, t) -> "$t $i\n" })
    }

    fun files(context: Context): List<File> =
        listOf(modelFile, tokensFile).map { AssetPaths.file(context, it) }

    fun present(context: Context): Boolean = files(context).all { it.isFile && it.length() > 0L }

    companion object {
        private const val FRAME = 160

        /** What the app was built on, and still its default. The weights are gated:
         *  the reader copies them to the phone. */
        val QURAN_LAB = VoiceModel(
            id = "quranlab-p-arabic-v3",
            modelFile = "model.int8.onnx",
            tokensFile = "tokens.txt",
            reads = 61,
            moves = 48,
            text = TaughtText,
        )

        private const val TILAWA = "https://github.com/yazinsai/tilawa/releases/download/models-v3"

        /** Tilawa v3 (MIT, Yazin Sai). It writes a letter and its vowel separately, and
         *  what was said rather than what the page has. */
        val TILAWA_LITE = tilawa(
            "tilawa-v3-lite", "tilawa-v3-lite-c16-l256-int8", 24_869_045L,
            "532f6195f75e4801ce4f99797de891debc5dc6bde27d9cfc4d9a8ab87409533a",
            dims = "192,256,256,256,256,256", layers = "2,2,2,2,2,2",
        )
        val TILAWA_FULL = tilawa(
            "tilawa-v3-full", "tilawa-v3-full-c16-l256-int8", 68_114_094L,
            "411d8e8b2767953c456bb0fe1daa937b7de8631f8e88e8fbed647c3b09c4f6b0",
            dims = "192,256,384,512,384,256", layers = "2,2,3,4,3,2",
        )

        private fun tilawa(
            id: String, name: String, bytes: Long, sha: String, dims: String, layers: String,
        ) = VoiceModel(
            id = id,
            modelFile = "$id.onnx",
            tokensFile = "$id.tokens.txt",
            reads = 45,
            moves = 32,
            text = PlainText,
            separateVowels = true,
            source = Source(
                "$TILAWA/$name-1.onnx", bytes, sha,
                shape = mapOf(
                    "model_type" to "zipformer2", "encoder_dims" to dims, "num_encoder_layers" to layers,
                    "left_context_len" to "256,128,64,32,64,128", "num_heads" to "4,4,4,8,4,4",
                    "query_head_dims" to "32,32,32,32,32,32", "value_head_dims" to "12,12,12,12,12,12",
                    "cnn_module_kernels" to "31,31,15,15,15,31", "T" to "45", "decode_chunk_len" to "32",
                ),
                tokens = listOf("<blk>", "|") + Hearing.SOUNDS.drop(2).dropLast(7).map(Char::toString) +
                    listOf("a", "i", "u", "aa", "ii", "uu", "foreign"),
            ),
        )

        val all = listOf(QURAN_LAB, TILAWA_LITE, TILAWA_FULL)

        /** Look up a named model without silently turning an unknown name into another
         *  model. Callers replaying records should use this and report the unknown id. */
        fun find(id: String): VoiceModel? = all.firstOrNull { it.id == id }

        /** Records from before models had names were all made with the first one. */
        fun of(id: String): VoiceModel = find(id) ?: QURAN_LAB

        fun chosen(context: Context): VoiceModel = of(ReaderPrefs.voiceModel(context))
    }
}
