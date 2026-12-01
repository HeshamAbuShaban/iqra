package com.iqra.quran.ui

/**
 * Separate tajweed guidance channel. This is VISUAL GUIDANCE, not a verdict:
 * it is never painted as WRONG, never counted in correct/wrong/judgedWords,
 * never advances wrongStreak, and never touches the session record's verdict
 * fields. Tajweed here is limited to harakat/diacritics on a word, not the
 * word itself; a legal reading in a different way is not an error.
 */
enum class TajweedKind {
    /** Expected harakah/diacritic is shown; not a verdict. */
    TAJWEED_HARAKAT_EXPECTED,
    /** Tajweed detail is not modelled; not a verdict. */
    TAJWEED_UNSUPPORTED,
    /** No tajweed hint; not a verdict. */
    TAJWEED_UNKNOWN,
}

data class TajweedHint(
    val key: String,
    val kind: TajweedKind = TajweedKind.TAJWEED_HARAKAT_EXPECTED,
)

/** Arabic harakat/diacritics eligible for separate tajweed hinting. */
fun isTajweedMark(ch: Char): Boolean = when (ch) {
    // shadda, sukun, tanwin, fatha, damma, kasra, superscript alef,
    // small high marks (waqf/tajweed marks), qalqalah variant, etc.
    '\u0651', '\u0652', '\u064B', '\u064C', '\u064D', '\u064E', '\u064F', '\u0650',
    '\u0653', '\u0654', '\u0655', '\u0656', '\u0657', '\u0658', '\u0659', '\u065A',
    '\u065B', '\u065C', '\u065D', '\u065E', '\u065F', '\u0670',
    '\u06D6', '\u06D7', '\u06D8', '\u06D9', '\u06DA', '\u06DB', '\u06DC',
    '\u06DD', '\u06DE', '\u06DF', '\u06E0', '\u06E1', '\u06E2', '\u06E3',
    '\u06E4', '\u06E5', '\u06E6', '\u06E7', '\u06E8', '\u06E9', '\u06EA',
    '\u06EB', '\u06EC', '\u06ED', '\u0687' -> true
    else -> false
}
