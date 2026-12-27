package com.iqra.quran.ml

import java.io.InputStream

/**
 * The text of the Quran in the sounds one model reports, word by word as the mushaf
 * prints it.
 *
 * The app judges by comparing what was heard with what should have been, so both must be
 * written alike. A model that writes other sounds needs its own of these. Nothing else.
 */
interface SpokenText {
    /** Read whatever it needs from the app's assets. Blocking, once. */
    fun load(asset: (String) -> InputStream): Boolean

    /** Each word of an ayah in units, as it is said when the reader goes on to the next
     *  word, or, for the last, stops. Null when there is no such ayah. */
    fun words(surah: Int, ayah: Int): List<List<String>>?

    /** Every other right way to say each word: stopped on, or begun with. */
    fun otherWays(surah: Int, ayah: Int): List<List<List<String>>>

    /** Every right way to say each word in plain letters and vowels, the same for every
     *  model: what a [SecondListener] is asked about, and what the reader can be shown. */
    fun plain(surah: Int, ayah: Int): List<List<String>>? = WordForms.of(surah, ayah)
}

/**
 * Every way each word may rightly be said, in plain letters and vowels.
 *
 * `word_forms.txt` is made by `engine/words/build_forms.py`, which says where it comes
 * from: a line for each ayah, an empty one between surahs, `|` between words and `/`
 * between the forms of a word, the usual one first.
 */
object WordForms {
    @Volatile private var lines: List<List<String>> = emptyList()

    @Synchronized
    fun load(asset: (String) -> InputStream): Boolean {
        if (lines.isEmpty()) {
            val all = ArrayList<List<String>>(114)
            var surah = ArrayList<String>()
            asset("word_forms.txt").bufferedReader().useLines { text ->
                for (line in text) {
                    if (line.isNotEmpty()) surah.add(line) else {
                        all.add(surah)
                        surah = ArrayList()
                    }
                }
            }
            all.add(surah)
            lines = all
        }
        return lines.size == 114
    }

    fun of(surah: Int, ayah: Int): List<List<String>>? =
        lines.getOrNull(surah - 1)?.getOrNull(ayah - 1)?.split("|")?.map { it.split("/") }
}

// ---- plain sounds and units ------------------------------------------------

private const val AYAT = 6236

private const val SHORT = "aiu"
private const val LONG = "AIU"
private const val HARAKAT = "\u064e\u0650\u064f"
private val LENGTH = arrayOf("\u0627\u0627", "\u06e6\u06e6", "\u06e5\u06e5")

/** Three more signs of the app's first model: a meem held in the nose before a ba, a
 *  bent alif, and a hamza eased between hamza and alif. */
private const val HIDDEN_MEEM = '\u06fe'
private const val TATWEEL = '\u0640'
private const val EASED_HAMZA = '\u0672'

/** Letters that bounce when they carry no vowel, and the mark for it. */
internal const val QALQALAH = "\u0642\u0637\u0628\u062c\u062f"
private const val BOUNCE = "\u0687"

/** Plain sounds as units of a letter and its vowel, a long vowel's length on its own:
 *  the way the app's first model writes, and the size its thresholds were measured in. */
internal fun unitsOf(plain: String): List<String> {
    val out = ArrayList<String>(plain.length)
    var i = 0
    while (i < plain.length) {
        val c = plain[i++]
        // A vowel with no letter before it was half heard. The letter is then missing,
        // which is no accusation; written down alone it would be another sound.
        if (c in SHORT || c in LONG) continue
        val v = plain.getOrNull(i)
        val short = v?.let { SHORT.indexOf(it) } ?: -1
        val long = v?.let { LONG.indexOf(it) } ?: -1
        when {
            short >= 0 -> { out.add("$c${HARAKAT[short]}"); i++ }
            long >= 0 -> { out.add("$c${HARAKAT[long]}"); out.add(LENGTH[long]); i++ }
            else -> out.add(c.toString())
        }
    }
    return out
}

/**
 * The other way round: units of either model in plain letters and vowels, without the
 * doubling, the length of a madd past a long vowel, or the bounce.
 *
 * Every word of the app's table comes out as one of its own forms this way, but for the
 * few where the table itself differs from the text.
 */
internal fun plainOf(units: List<String>): String {
    val out = StringBuilder(units.size * 2)
    for (u in units) {
        val long = LENGTH.indexOfFirst { it[0] == u[0] }
        if (long >= 0 && u.length > 1) {
            if (out.isNotEmpty() && out.last() in SHORT) out.setLength(out.length - 1)
            out.append(LONG[long])
            continue
        }
        when (u[0]) {
            HIDDEN_MEEM -> out.append('\u0645')
            TATWEEL -> out.append('A')         // the bent alif of 11:41
            EASED_HAMZA -> out.append("\u0621a") // 41:44
            else -> {
                out.append(u[0])
                HARAKAT.indexOf(u.last()).let { if (it >= 0) out.append(SHORT[it]) }
            }
        }
    }
    return out.toString()
}

/**
 * Reads the tokens of a model that writes a letter and its vowel apart.
 *
 * A unit that was handed over is not taken back, so the last letter waits [VOWEL_WAIT] s
 * for its vowel, and one that comes later than that stays out of it.
 */
internal fun letterAndVowel(
    tokens: Array<String>,
    times: FloatArray,
    decodedTo: Float,
    onHeld: ((String, Float) -> Unit)? = null,
): Heard {
    val units = ArrayList<String>(tokens.size)
    val at = ArrayList<Float>(tokens.size)
    fun time(i: Int) = times.getOrElse(i) { 0f }
    var i = 0
    while (i < tokens.size) {
        val token = tokens[i]
        val from = time(i++)
        val alone = VOWELS[token]
        if (alone != null) {
            // Too late for its letter, or the letter was not heard. The length of a long
            // vowel is a unit of its own, so that much was heard.
            if (alone in LONG) {
                units.add(LENGTH[LONG.indexOf(alone)])
                at.add(from)
            }
            continue
        }
        if (token.length != 1 || token[0] !in '\u0621'..'\u06ba') continue
        val vowel = tokens.getOrNull(i)?.let { VOWELS[it] }?.takeIf { time(i) - from < VOWEL_WAIT }
        if (vowel == null) {
            if (i == tokens.size && decodedTo - from < VOWEL_WAIT) {
                onHeld?.invoke(token, from)
                break
            }
            units.add(token)
            at.add(from)
            continue
        }
        for (u in unitsOf("$token$vowel")) {
            units.add(u)
            at.add(from)
        }
        i++
    }
    return Heard(units, at.toFloatArray())
}

/** Seconds. In recitation at every pace the vowel followed 0.04 s after its letter in
 *  most cases, and later than this in one of 500 at the slowest. */
internal const val VOWEL_WAIT = 0.4f
private val VOWELS = mapOf("a" to 'a', "i" to 'i', "u" to 'u', "aa" to 'A', "ii" to 'I', "uu" to 'U')

/**
 * Joins the tokens of a separate-vowel model into units across decodes and across a
 * stream reset.
 *
 * A trailing letter waits for its vowel. `OnlineStream.reset` clears the tokens that
 * carry it, so the waiter is carried into the new stream. Its unit stays at the front of
 * every [Heard] from that stream, as the app treats the list as a growing prefix, and
 * its timestamp is shifted to the new stream's origin in [reset].
 */
internal class LetterVowelJoiner {
    private data class Held(val token: String, val at: Float)
    private data class Unit(val symbol: String, val at: Float)
    private var held: Held? = null
    private var carried: Held? = null
    private var prefix: List<Unit> = emptyList()
    private var skipRaw = 0

    fun clear() {
        held = null
        carried = null
        prefix = emptyList()
        skipRaw = 0
    }

    fun reset(processed: Float) {
        val pending = carried ?: held
        carried = pending?.let { Held(it.token, it.at - processed) }
        held = null
        prefix = emptyList()
        skipRaw = 0
    }

    fun join(tokens: Array<String>, times: FloatArray, decodedTo: Float): Heard {
        val waiting = carried
        if (waiting != null) {
            val vowel = tokens.firstOrNull()?.let { VOWELS[it] }
            val firstAt = times.getOrElse(0) { 0f }
            when {
                vowel != null && firstAt - waiting.at < VOWEL_WAIT -> {
                    prefix = unitsOf("${waiting.token}$vowel").map { Unit(it, waiting.at) }
                    skipRaw = 1
                    carried = null
                }
                tokens.isEmpty() && decodedTo - waiting.at < VOWEL_WAIT -> {
                    held = null
                    return Heard(emptyList(), floatArrayOf())
                }
                else -> {
                    prefix = listOf(Unit(waiting.token, waiting.at))
                    skipRaw = 0
                    carried = null
                }
            }
        }
        val start = minOf(skipRaw, tokens.size)
        var tail: Held? = null
        val raw = if (start == 0) {
            letterAndVowel(tokens, times, decodedTo) { token, at -> tail = Held(token, at) }
        } else {
            letterAndVowel(
                tokens.copyOfRange(start, tokens.size),
                times.copyOfRange(start, times.size),
                decodedTo,
            ) { token, at -> tail = Held(token, at) }
        }
        held = tail
        if (prefix.isEmpty()) return raw
        val symbols = ArrayList<String>(prefix.size + raw.symbols.size)
        val at = ArrayList<Float>(prefix.size + raw.timestamps.size)
        for (u in prefix) {
            symbols.add(u.symbol)
            at.add(u.at)
        }
        symbols.addAll(raw.symbols)
        at.addAll(raw.timestamps.toList())
        return Heard(symbols, at.toFloatArray())
    }
}

/**
 * The tokens that [letterAndVowel] turns back into one plain-text unit.
 *
 * Live audio never needs this direction: the recogniser supplies tokens. The desktop
 * fake does, because its `Sound` and session records contain the app's already-joined
 * units. Keeping the inverse beside the decoder makes a model with separate vowels
 * replayable without a second, drifting token table.
 */
internal fun plainUnitToTokens(unit: String): List<String> {
    val length = LENGTH.indexOf(unit)
    if (length >= 0) return listOf(arrayOf("aa", "ii", "uu")[length])
    if (unit in arrayOf("aa", "ii", "uu")) return listOf(unit)
    if (unit.length == 2) {
        val vowel = when {
            unit[1] in HARAKAT -> HARAKAT.indexOf(unit[1])
            unit[1] in SHORT -> SHORT.indexOf(unit[1])
            else -> -1
        }
        if (vowel >= 0) return listOf(unit[0].toString(), SHORT[vowel].toString())
    }
    require(unit.length == 1) { "not a plain-text unit: $unit" }
    return listOf(unit)
}

// ---- the two texts ---------------------------------------------------------

/** The forms of a word that the matcher has to be told of. One that only gives the last
 *  letter its vowel is not: the matcher takes a letter with a vowel or without. */
private fun otherThan(forms: List<String>) =
    forms.drop(1).filterNot { it.length == forms[0].length + 1 && it.startsWith(forms[0]) && it.last() in SHORT }

/** [forms], and each of them stopped on: any word may lose a final short vowel so. */
internal fun withStops(forms: List<String>): List<String> =
    (forms + forms.filter { it.length > 1 && it.last() in SHORT }.map { it.dropLast(1) }).distinct()

/** The text in plain letters and vowels, for a model that writes what was said. */
object PlainText : SpokenText {
    override fun load(asset: (String) -> InputStream) = WordForms.load(asset)

    override fun words(surah: Int, ayah: Int) =
        WordForms.of(surah, ayah)?.map { unitsOf(it[0]) }

    override fun otherWays(surah: Int, ayah: Int) =
        WordForms.of(surah, ayah).orEmpty().map { forms -> otherThan(forms).map(::unitsOf) }
}

/**
 * The text as Quran-Lab's model was taught to write it: doubled letters, the length of
 * every madd, the bounce of qalqalah.
 */
object TaughtText : SpokenText {
    // Kept as the text of the file and read an ayah at a time. As lists it was three
    // hundred thousand objects, for a session that looks at a few dozen ayat.
    private var file = ""
    @Volatile private var start: Map<Int, Int> = emptyMap()

    @Synchronized
    override fun load(asset: (String) -> InputStream): Boolean {
        if (start.isEmpty()) {
            file = asset("word_aligned_phonemes.json").bufferedReader().use { it.readText() }
            val found = HashMap<Int, Int>(9000)
            var at = file.indexOf('"')
            while (at >= 0) {
                val colon = file.indexOf(':', at)
                val quote = file.indexOf('"', colon)
                found[file.substring(at + 1, colon).toInt() * 1000 + file.substring(colon + 1, quote).toInt()] =
                    file.indexOf("[[", quote) + 2
                at = file.indexOf('"', file.indexOf("]]", quote))
            }
            start = found
        }
        return start.size == AYAT && WordForms.load(asset)
    }

    override fun words(surah: Int, ayah: Int): List<List<String>>? {
        val from = start[surah * 1000 + ayah] ?: return null
        return file.substring(from, file.indexOf("]]", from)).split("], [")
            .map { word -> word.trim('"').split("\", \"") }
    }

    override fun otherWays(surah: Int, ayah: Int): List<List<List<String>>> {
        val words = words(surah, ayah) ?: return emptyList()
        val forms = WordForms.of(surah, ayah) ?: return emptyList()
        if (forms.size != words.size) return emptyList()
        return words.indices.map { w ->
            val ways = ArrayList<List<String>>()
            // In a few dozen words the file differs from the text. 88:4 ends on تَ اا there,
            // and whoever stops says ه. The text's own form is then another way, too.
            val asTaught = plainOf(words[w]) == forms[w][0]
            for (form in otherThan(forms[w]) + if (asTaught) emptyList() else forms[w].take(1)) {
                val way = respell(if (asTaught) words[w] else emptyList(), unitsOf(forms[w][0]), unitsOf(form))
                ways.add(way)
                // A bounce at the end is not always heard.
                if (way.last().endsWith(BOUNCE)) ways.add(way.dropLast(1) + way.last().dropLast(1))
            }
            ways
        }
    }

    /**
     * [taught] is this model's writing of [usual]; give its writing of [other].
     *
     * What the two forms share keeps the units it has, with their doubling and their
     * length. Only what differs is spelled afresh.
     */
    private fun respell(taught: List<String>, usual: List<String>, other: List<String>): List<String> {
        val fresh = other.map { if (it.length == 1 && it in QALQALAH && it == other.last()) it + BOUNCE else it }
        // A madd is one unit here and may be several letters long there, so units are
        // paired only while both sides write the same number of them.
        if (taught.size != usual.size) return fresh
        var head = 0
        while (head < minOf(usual.size, other.size) && usual[head] == other[head]) head++
        var tail = 0
        while (tail < minOf(usual.size, other.size) - head &&
            usual[usual.size - 1 - tail] == other[other.size - 1 - tail]
        ) tail++
        return taught.take(head) + fresh.subList(head, fresh.size - tail) + taught.takeLast(tail)
    }
}
