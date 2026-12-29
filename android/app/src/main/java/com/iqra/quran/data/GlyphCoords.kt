package com.iqra.quran.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.RectF
import java.io.File

/**
 * Loads the standard Madinah Mushaf "ayahinfo" database from
 * murtraja/quran-android-images-helper at width 1024. Each row is a visual
 * glyph on the printed page (one per word, plus end-of-ayah markers etc.) in
 * the 1024x1656 page space, so the reader can highlight the EXACT word the
 * user is reciting, and the EXACT word in the reference-audio play-head.
 *
 * Loading and querying are separate operations. The reader calls [lineGroups]
 * from an IO dispatcher; keeping the database connection and its per-page
 * query cache here means a page turn does not reopen the file or repeat a
 * SQLite query on the composition thread.
 */
object GlyphCoords {
    const val PAGE_W = 1024
    const val PAGE_H = 1656
    private const val DB_ASSET = "ayahinfo_1024.db"
    private const val MAX_CACHED_PAGES = 12

    @Volatile
    private var db: SQLiteDatabase? = null

    // RectF values are treated as read-only after they are put in this cache.
    // The reader copies them before normalising or unioning a mask.
    private val pageCache = LinkedHashMap<Int, Map<String, List<RectF>>>(MAX_CACHED_PAGES, 0.75f, true)

    /**
     * Open the database, copying it from shared storage or the APK if needed.
     * This function performs file IO and therefore must not be called from
     * composition. It is synchronized because the ViewModel and the reader can
     * both ask for it while the first page is opening.
     */
    @Synchronized
    fun ensure(context: Context) {
        if (db != null) return
        val out = File(context.getDatabasePath(DB_ASSET).path)
        if (!out.isFile || out.length() < 4096) {
            out.parentFile?.mkdirs()
            // Prefer the shared folder; fall back to the bundled copy so
            // existing installs keep working. Copy to a temporary file first:
            // a cancelled download must never become a half-written database.
            val shared = AssetPaths.file(context, DB_ASSET)
            val tmp = File(out.parentFile, "$DB_ASSET.tmp")
            try {
                if (shared.isFile && shared.absoluteFile != out.absoluteFile) {
                    shared.inputStream().use { input ->
                        tmp.outputStream().use { output -> input.copyTo(output) }
                    }
                } else {
                    context.assets.open(DB_ASSET).use { input ->
                        tmp.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                if (out.exists() && !out.delete()) {
                    throw java.io.IOException("Could not replace incomplete glyph database: $out")
                }
                if (!tmp.renameTo(out)) {
                    // Some external-storage filesystems do not support rename.
                    // The temporary file is complete here, so a copy is safe;
                    // db remains null until this succeeds.
                    tmp.inputStream().use { input ->
                        out.outputStream().use { output -> input.copyTo(output) }
                    }
                    tmp.delete()
                }
            } catch (t: Throwable) {
                tmp.delete()
                throw t
            }
        }
        val opened = SQLiteDatabase.openDatabase(out.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        db = opened
        pageCache.clear()
    }

    /** Whether the glyph database is available for highlighting and hide mode. */
    fun isReady(): Boolean = db != null

    /**
     * @return map of "sura:ayah:line" -> list of word bounding boxes for that
     *         line on the given page, in reading order (position 1..N).
     *         Boxes are in the 1024x1656 page space. The returned map and lists
     *         are read-only; callers must copy a RectF before changing it.
     */
    @Synchronized
    fun lineGroups(page: Int): Map<String, List<RectF>> {
        pageCache[page]?.let { return it }
        val d = db ?: return emptyMap()
        val map = linkedMapOf<String, MutableList<RectF>>()
        val cursor = d.rawQuery(
            "SELECT sura_number,ayah_number,line_number,min_x,min_y,max_x,max_y " +
                "FROM glyphs WHERE page_number=? ORDER BY sura_number,ayah_number,line_number,position",
            arrayOf(page.toString()),
        )
        try {
            while (cursor.moveToNext()) {
                val key = "${cursor.getInt(0)}:${cursor.getInt(1)}:${cursor.getInt(2)}"
                map.getOrPut(key) { mutableListOf() }.add(
                    RectF(
                        cursor.getInt(3).toFloat(),
                        cursor.getInt(4).toFloat(),
                        cursor.getInt(5).toFloat(),
                        cursor.getInt(6).toFloat(),
                    )
                )
            }
        } finally {
            cursor.close()
        }
        val result = linkedMapOf<String, List<RectF>>().also { target ->
            map.forEach { (key, value) -> target[key] = value.toList() }
        }
        while (pageCache.size >= MAX_CACHED_PAGES) {
            val eldest = pageCache.keys.first()
            pageCache.remove(eldest)
        }
        pageCache[page] = result
        return result
    }
}
