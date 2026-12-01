package com.iqra.quran.ml

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import com.iqra.quran.data.WordStatus
import org.junit.Test

/**
 * QALQALAH_FORM safe accounting, executed by CI (not only source-pinned).
 *
 * A marked qalqalah answered by the same letter's plain form is not evidence;
 * ANY other substitution keeps the word accused. No-data can never flag.
 */
class PhonemeMapperQalqalahFormTest {

    private fun exp(units: List<String>, unitWord: IntArray = IntArray(units.size), wordCount: Int = 1) =
        PhonemeMapper.Expected(wordCount, units, unitWord)

    @Test fun markedQalqalahAnsweredByPlainSameBody_flags() {
        val al = PhonemeMapper.align(listOf("قَ"), exp(listOf("قڇ")))
        assertArrayEquals(booleanArrayOf(true), al.wrongAtQalqalahForm)
        assertEquals(1, al.wordSubstituted[0])
        assertEquals(0, al.wordMissed[0])
    }

    @Test fun sameBodyDifferentHarakah_flags() {
        val al = PhonemeMapper.align(listOf("قِ"), exp(listOf("قڇ")))
        assertArrayEquals(booleanArrayOf(true), al.wrongAtQalqalahForm)
    }

    @Test fun mixedRealSubstitution_doesNotFlag() {
        val units = listOf("قڇ", "كَ")
        val uw = intArrayOf(0, 0)
        val al = PhonemeMapper.align(listOf("قَ", "بَ"), exp(units, uw))
        assertEquals(2, al.wordSubstituted[0])
        assertArrayEquals(booleanArrayOf(false), al.wrongAtQalqalahForm)
    }

    @Test fun differentBody_doesNotFlag() {
        val al = PhonemeMapper.align(listOf("بَ"), exp(listOf("قڇ")))
        assertArrayEquals(booleanArrayOf(false), al.wrongAtQalqalahForm)
    }

    @Test fun markedAnsweredByMarked_doesNotFlag() {
        val al = PhonemeMapper.align(listOf("قڇ"), exp(listOf("قڇ")))
        assertArrayEquals(booleanArrayOf(false), al.wrongAtQalqalahForm)
        assertEquals(WordStatus.CORRECT, al.statuses[0])
    }

    @Test fun unmarkedExpectation_doesNotFlag() {
        val al = PhonemeMapper.align(listOf("قَ"), exp(listOf("قَ")))
        assertArrayEquals(booleanArrayOf(false), al.wrongAtQalqalahForm)
    }

    @Test fun noData_doesNotFlag() {
        assertArrayEquals(booleanArrayOf(), PhonemeMapper.align(emptyList(), exp(listOf("قڇ"))).wrongAtQalqalahForm)
        assertArrayEquals(booleanArrayOf(), PhonemeMapper.align(listOf("قَ"), exp(emptyList(), intArrayOf(), 1)).wrongAtQalqalahForm)
    }

    @Test fun unheardMarkedQalqalah_doesNotFlag() {
        val al = PhonemeMapper.align(emptyList(), exp(listOf("قڇ"))).let {
            // empty emission -> early return, empty flag; not QALQALAH_FORM
            it
        }
        assertEquals(0, al.wrongAtQalqalahForm.size)
    }
}
