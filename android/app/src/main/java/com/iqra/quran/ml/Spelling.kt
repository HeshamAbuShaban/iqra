package com.iqra.quran.ml

/**
 * One place where what was said parts from the text, both in Arabic script: a letter with
 * its vowel. [said] is empty where a sound was left out, [text] where one was added.
 *
 * Only ever the part that differs. Plain sounds know no shaddah, so a whole word written
 * from them would be a word of the Quran misspelt; the word itself is the mushaf's to show.
 */
class Slip(val said: String, val text: String)

/** Where [said] parts from [right], both in plain sounds. */
fun slips(said: String, right: String): List<Slip> = Doubt.differences(right, said).map { (at, gone, come) ->
    var from = at
    var to = at + gone
    var heard = come
    // "aب" missing between two a's is "بa" missing: a syllable, not two halves.
    while (heard.isEmpty() && right[from] in VOWELS && to < right.length && right[to] == right[from]) {
        from++
        to++
    }
    while (from == to && heard[0] in VOWELS && to < right.length && right[to] == heard[0]) {
        heard = heard.drop(1) + heard[0]
        from++
        to++
    }
    fun starts(s: String) = s.firstOrNull()?.let { it in VOWELS } ?: false
    fun ends(s: String) = s.lastOrNull()?.let { it !in VOWELS } ?: false
    // A vowel alone would be a mark on nothing, and a letter without its vowel another one.
    if (from > 0 && (starts(heard) || starts(right.substring(from, to)))) {
        from--
        heard = right[from] + heard
    }
    if (to < right.length && right[to] in VOWELS && (ends(heard) || ends(right.substring(from, to)))) {
        if (heard.isNotEmpty()) heard += right[to]
        to++
    }
    Slip(spell(heard), spell(right.substring(from, to)))
}

private const val VOWELS = "aiuAIU"
private const val SUKUN = '\u0652'
private val WRITTEN = mapOf(
    'a' to "\u064e", 'i' to "\u0650", 'u' to "\u064f",
    'A' to "\u064e\u0627", 'I' to "\u0650\u064a", 'U' to "\u064f\u0648",
)

/** Plain sounds in Arabic script, every vowel written. */
internal fun spell(plain: String): String {
    val out = StringBuilder()
    for ((i, c) in plain.withIndex()) {
        val vowel = plain.getOrNull(i + 1)?.takeIf { it in VOWELS }
        when (c) {
            // آ is written as one letter.
            'A' -> if (plain.getOrNull(i - 1) != '\u0621') out.append(WRITTEN['A'])
            in VOWELS -> out.append(WRITTEN[c])
            '\u0621' -> out.append(
                when (vowel) { 'A' -> '\u0622'; 'i', 'I' -> '\u0625'; null -> '\u0621'; else -> '\u0623' },
            )
            '\u06ba' -> out.append('\u0646')
            else -> out.append(c)
        }
        if (c !in VOWELS && vowel == null) out.append(SUKUN)
    }
    return out.toString()
}
