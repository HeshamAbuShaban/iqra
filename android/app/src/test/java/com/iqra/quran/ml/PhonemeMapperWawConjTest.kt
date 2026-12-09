package com.iqra.quran.ml

import com.iqra.quran.data.WordStatus
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The conjunction waw at the two lengths the shipped table itself uses.
 *
 * 18:52 writes `وَجَعَلْنَا` and 18:32 writes `وووَجَعَلْنَا`; 2:4 writes
 * `وَللَذِينَ` and 6:114 writes `وووَللَذِينَ`. Both spellings are units of the
 * recogniser's alphabet, so charging one against the other accuses a reciter
 * who said the table's own word. The equivalence is a POST-TRACEBACK upgrade,
 * not a matcher rule: only a word whose sole charge is that length, on its first
 * unit, becomes CORRECT. Letting it match inside the DP shifted the path and
 * produced new WRONGs on the phone's own judged windows.
 *
 * The 2-run `ووَ` is NOT in the class: it is the geminate in `بِقُووَتِ`,
 * `عَدُووَ` and `تَطَووَعَ`.
 */
class PhonemeMapperWawConjTest {

    private fun exp(units: List<String>, unitWord: IntArray = IntArray(units.size), wordCount: Int = 1) =
        PhonemeMapper.Expected(wordCount, units, unitWord)

    private val tail = listOf("جَ", "عَ", "ل", "نَ")

    @Test fun longConjunctionAnswersShortExpectation() {
        val al = PhonemeMapper.align(listOf("وووَ") + tail, exp(listOf("وَ") + tail))
        assertEquals(WordStatus.CORRECT, al.statuses[0])
        assertEquals(0, al.wordSubstituted[0])
    }

    @Test fun shortConjunctionAnswersLongExpectation() {
        val al = PhonemeMapper.align(listOf("وَ") + tail, exp(listOf("وووَ") + tail))
        assertEquals(WordStatus.CORRECT, al.statuses[0])
        assertEquals(0, al.wordSubstituted[0])
    }

    @Test fun geminateDoesNotAnswerShortConjunction() {
        // `ووَ` is the geminate, not the conjunction. The short conjunction
        // heard as the geminate stays a charge.
        val al = PhonemeMapper.align(listOf("ووَ") + tail, exp(listOf("وَ") + tail))
        assertEquals(WordStatus.WRONG, al.statuses[0])
        assertEquals(1, al.wordSubstituted[0])
    }

    @Test fun differentConsonantStillAccused() {
        val al = PhonemeMapper.align(listOf("بَ") + tail, exp(listOf("وَ") + tail))
        assertEquals(WordStatus.WRONG, al.statuses[0])
    }

    @Test fun anotherChargeKeepsTheWordAccused() {
        val units = listOf("وَ", "جَ", "عَ", "لَ", "اا", "مَ", "نَ", "تُ", "هُ", "رَ")
        val heard = listOf("وووَ", "جَ", "بَ", "لَ", "اا", "مَ", "نَ", "تُ", "هُ", "رَ")
        val al = PhonemeMapper.align(heard, exp(units))
        assertEquals(WordStatus.WRONG, al.statuses[0])
        assertEquals(2, al.wordSubstituted[0])
    }

    @Test fun medialConjunctionDoesNotQualify() {
        val units = listOf("لَ", "وَ", "جَ", "عَ", "لَ", "اا", "مَ")
        val heard = listOf("لَ", "وووَ", "جَ", "عَ", "لَ", "اا", "مَ")
        val al = PhonemeMapper.align(heard, exp(units))
        assertEquals(WordStatus.WRONG, al.statuses[0])
        assertEquals(1, al.wordSubstituted[0])
    }

    @Test fun longConjunctionStaysUngradeable() {
        // Moved to the conjunction MATCH class, but still an advisory unit:
        // a contradiction on it is evidence the word was uttered, not a WRONG.
        val al = PhonemeMapper.align(listOf("بَ") + tail, exp(listOf("وووَ") + tail))
        assertEquals(1, al.wordSubstituted[0])
        assertEquals(WordStatus.UNKNOWN, al.statuses[0])
    }
}
