package com.iqra.quran.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * Loads the authentic Madani Mushaf layout (604 pages) from `mushaf.json`.
 * Source: zonetecde/mushaf-layout (per-word `location` = surah:verse:wordIndex,
 * Arabic text with full harakat). Used to render a real paged mushaf and to
 * map recognition results onto display words.
 */
object Mushaf {
    @Volatile private var cache: List<MushafPage>? = null

    suspend fun load(context: Context): List<MushafPage> = withContext(Dispatchers.IO) {
        cache ?: run {
            val raw = context.assets.open("mushaf.json").bufferedReader().use { it.readText() }
            val arr = JSONArray(raw)
            val pages = ArrayList<MushafPage>(arr.length())
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                val pageNum = p.getInt("page")
                val linesArr = p.getJSONArray("lines")
                val tmpLines = ArrayList<MutableList<WordTmp>>()
                val flat = ArrayList<WordTmp>()
                for (li in 0 until linesArr.length()) {
                    val line = linesArr.getJSONObject(li)
                    val type = line.getString("type")
                    if (type == "text") {
                        val wordsArr = line.getJSONArray("words")
                        val tmp = ArrayList<WordTmp>()
                        for (wi in 0 until wordsArr.length()) {
                            val w = wordsArr.getJSONObject(wi)
                            val loc = w.getString("location").split(":")
                            val surah = loc[0].toInt()
                            val verse = loc[1].toInt()
                            val wiv = loc[2].toInt()
                            val rawWord = w.getString("word")
                            val t = WordTmp(surah, verse, wiv, rawWord, lineIdx = tmpLines.size)
                            tmp.add(t)
                            flat.add(t)
                        }
                        tmpLines.add(tmp)
                    }
                }
                // Compute isVerseEnd across the flat (page-order) sequence.
                for (idx in flat.indices) {
                    val cur = flat[idx]
                    val nxt = flat.getOrNull(idx + 1)
                    val end = nxt == null || nxt.surah != cur.surah || nxt.verse != cur.verse
                    cur.isVerseEnd = end
                    cur.text = stripVerseNumber(cur.rawWord)
                }
                val outLines = ArrayList<MushafLine>(linesArr.length())
                var textLineIdx = 0
                for (li in 0 until linesArr.length()) {
                    val line = linesArr.getJSONObject(li)
                    val type = line.getString("type")
                    when (type) {
                        "text" -> {
                            val words = tmpLines[textLineIdx].map {
                                MushafWord(it.surah, it.verse, it.wiv, it.text, it.isVerseEnd, pageNum, line = textLineIdx)
                            }
                            outLines.add(MushafLine("text", null, words))
                            textLineIdx++
                        }
                        "surah-header" -> outLines.add(MushafLine("surah-header", line.optString("text"), null))
                        else -> outLines.add(MushafLine("basmala", null, null))
                    }
                }
                pages.add(MushafPage(pageNum, outLines))
            }
            Log.i("Mushaf", "loaded ${pages.size} pages")
            // Build the surah/page indexes while still on the IO dispatcher.
            // `ayahWords`, `wordsForSurah` and `firstPageOfSurah` are called
            // from composition; without this warm-up their first call scans
            // all 77,429 words on the main thread. Publish the cache only
            // after the indexes are ready, so another caller cannot observe a
            // half-built cache.
            buildIndex(pages)
            cache = pages
            pages
        }
    }

    private data class WordTmp(
        val surah: Int,
        val verse: Int,
        val wiv: Int,
        val rawWord: String,
        val lineIdx: Int,
        var text: String = "",
        var isVerseEnd: Boolean = false,
    )

    private fun stripVerseNumber(raw: String): String {
        // The layout appends the Arabic-Indic verse number to the last word of
        // each verse (e.g. "ٱلرَّحِيمِ ١"). Drop a trailing space + digits.
        return raw.replace(Regex("[\\s﻿]*[٠-٩١-٩]+$"), "")
    }

    // Both lookups below scan all 604 pages and every word. wordsForSurah runs
    // on every jump and handoff, and firstPageOfSurah runs on every poll while
    // the handoff page is latched; each call was O(mushaf). The index is built
    // once per loaded pages list - identity is a safe key because load() is a
    // singleton cache and hands back the same list.
    @Volatile private var indexSource: List<MushafPage>? = null
    private var firstPage: Map<Int, Int> = emptyMap()
    private var wordsBySurah: Map<Int, List<MushafWord>> = emptyMap()

    private fun buildIndex(pages: List<MushafPage>) {
        if (indexSource === pages) return
        val first = HashMap<Int, Int>()
        val words = HashMap<Int, MutableList<MushafWord>>()
        for (p in pages) {
            for (line in p.lines) {
                if (line.type != "text") continue
                for (w in line.words ?: emptyList()) {
                    first.putIfAbsent(w.surah, p.page - 1)
                    words.getOrPut(w.surah) { ArrayList() }.add(w)
                }
            }
        }
        firstPage = first
        wordsBySurah = words
        indexSource = pages
    }

    /** 0-based pager index of the first page that contains the given surah. */
    fun firstPageOfSurah(pages: List<MushafPage>, surah: Int): Int {
        buildIndex(pages)
        return firstPage[surah] ?: 0
    }

    /**
     * The words of one ayah, indexed as the engine's "surah:ayah:word" keys are.
     *
     * Not the ayah's text split at spaces: in 327 ayat that gives another number
     * of words, and every word after the difference would be named wrongly.
     * Empty until [load] has run; the caller then names the ayah instead.
     */
    fun ayahWords(surah: Int, ayah: Int): List<String> =
        cache?.let { wordsForSurah(it, surah) }.orEmpty()
            .filter { it.verse == ayah }.map { it.text }

    /** All text words of a surah, in recitation order, for recognition alignment.
     *  The returned list is shared and must be treated as read-only. */
    fun wordsForSurah(pages: List<MushafPage>, surah: Int): List<MushafWord> {
        buildIndex(pages)
        return wordsBySurah[surah] ?: emptyList()
    }
}

data class MushafWord(
    val surah: Int,
    val verse: Int,
    val wordInVerse: Int,
    val text: String,
    val isVerseEnd: Boolean,
    val page: Int,
    val line: Int,
)

data class MushafLine(
    val type: String, // "surah-header" | "basmala" | "text"
    val text: String?,
    val words: List<MushafWord>?,
)

data class MushafPage(
    val page: Int,
    val lines: List<MushafLine>,
)
