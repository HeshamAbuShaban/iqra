package com.iqra.quran.data

import android.content.Context
import com.iqra.quran.ml.VoiceModel
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Fetches the freely redistributable data files straight from their original
 * sources when they are missing. The app's first voice model is gated upstream and is
 * deliberately NOT here - the user supplies that one by USB. A model that may be
 * redistributed is fetched by [fetchVoice].
 *
 * Downloads land in a .part file and are moved into place only on success, so an
 * interrupted transfer can never leave a truncated file that later looks valid.
 */
object DataFetcher {
    data class Progress(
        val done: Int,
        val total: Int,
        val label: String,
        val bytesThisFile: Long,
        val fileTotal: Long,
    )

    suspend fun fetchAll(
        context: Context,
        onProgress: (Progress) -> Unit = {},
    ) = withContext(Dispatchers.IO) {
        val missing = AssetPaths.allStatuses(context).filter { !it.present && it.spec.kind == AssetPaths.Kind.FETCHABLE }
        val total = missing.size
        if (total == 0) return@withContext

        var done = 0
        for (st in missing) {
            val spec = st.spec
            if (spec.page in 1..AssetPaths.PAGE_COUNT) continue // handled below, as a set
            val dest = AssetPaths.file(context, spec.key)
            download(spec.key, spec.fetchUrl, dest) { bytes ->
                onProgress(Progress(done, total, spec.key, bytes, spec.bytes))
            }
            done++
        }

        // The 604 page images.
        val pageStatus = AssetPaths.allStatuses(context).firstOrNull { it.spec.key == "pages" }
        if (pageStatus != null && !pageStatus.present) {
            for (p in 1..AssetPaths.PAGE_COUNT) {
                val dest = AssetPaths.pageFile(context, p)
                if (dest.isFile && dest.length() > 1024) continue
                download("page %03d".format(p), AssetPaths.pageUrl(p), dest) { bytes ->
                    onProgress(Progress(total, total, "page %03d/%d".format(p, AssetPaths.PAGE_COUNT), bytes, 0))
                }
            }
        }
    }

    /**
     * Fetch a voice model that may be redistributed, and make it ready to listen with.
     *
     * [onBytes] is told how much has arrived. Cancelling keeps what did, and the next
     * call goes on from there.
     */
    suspend fun fetchVoice(context: Context, model: VoiceModel, onBytes: (Long) -> Unit) = withContext(Dispatchers.IO) {
        val source = checkNotNull(model.source) { "${model.id} cannot be fetched" }
        val (weights, tokens) = model.files(context)
        val fetched = File(weights.parentFile, weights.name + ".fetched")
        download(model.id, source.url, fetched, source.sha256) {
            ensureActive()
            onBytes(it)
        }
        // Built beside its place and moved there whole: a model half written would be
        // found, loaded, and take the app down with it.
        val packed = File(weights.parentFile, weights.name + ".packed")
        model.install(fetched, packed, tokens)
        check(packed.renameTo(weights)) { "could not keep $weights" }
        fetched.delete()
    }

    /**
     * Bring [url] to [dest]. With [sha256] the file is checked before it counts, and a
     * transfer that broke off goes on where it stopped; without it there is no way to
     * know that the two halves belong together, so it starts again.
     */
    internal fun download(
        label: String,
        url: String?,
        dest: File,
        sha256: String? = null,
        onBytes: (Long) -> Unit,
    ) {
        if (url == null) return
        dest.parentFile?.mkdirs()
        val part = File(dest.parentFile, dest.name + ".part")
        var got = if (sha256 != null && part.isFile) part.length() else 0L
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            if (got > 0L) setRequestProperty("Range", "bytes=$got-")
        }
        try {
            val code = conn.responseCode
            // 416: there is nothing past what we have. The check below says whether that
            // is because it is whole.
            if (code != 416) {
                if (code !in 200..299) throw IOException("HTTP $code for $label")
                if (code != 206) got = 0L
                val total = conn.contentLengthLong.let { if (it > 0L) got + it else -1L }
                conn.inputStream.use { ins ->
                    FileOutputStream(part, got > 0L).use { outs ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val n = ins.read(buf)
                            if (n <= 0) break
                            outs.write(buf, 0, n)
                            got += n
                            onBytes(got)
                        }
                    }
                }
                if (total > 0L && got < total) throw IOException("$label broke off at $got of $total")
            }
            if (sha256 != null && AssetPaths.sha256(part) != sha256) {
                part.delete()
                throw IOException("$label did not arrive as it was sent")
            }
            if (dest.exists()) dest.delete()
            if (!part.renameTo(dest)) {
                part.copyTo(dest, overwrite = true)
                part.delete()
            }
        } finally {
            conn.disconnect()
        }
    }
}
