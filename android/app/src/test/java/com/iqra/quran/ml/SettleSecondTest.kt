package com.iqra.quran.ml

import com.iqra.quran.data.WordStatus
import com.iqra.quran.ml.PhonemeMapper.Guard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The second listener may confirm or refute the first alignment, but may not
 * originate a charge that the first alignment did not carry.
 *
 * These are pure settlement cases: no audio, recognizer, preference, or phone
 * is needed. The session supplies the lock/streak and advisory side effects;
 * this class pins the value and guard returned by both paths.
 */
class SettleSecondTest {
    private fun alignment(
        status: WordStatus = WordStatus.WRONG,
        coverage: Float = 1f,
        wrongStart: Boolean = false,
        wrongEnd: Boolean = false,
        madd: Boolean = false,
        qalqalah: Boolean = false,
        substituted: Int = 1,
        missed: Int = 0,
        total: Int = 4,
    ) = PhonemeMapper.Alignment(
        statuses = listOf(status),
        emitWord = IntArray(0),
        wordProb = FloatArray(0),
        wordCoverage = floatArrayOf(coverage),
        wrongAtWordStart = booleanArrayOf(wrongStart),
        wrongAtWordEnd = booleanArrayOf(wrongEnd),
        wrongAtMadd = booleanArrayOf(madd),
        wordSubstituted = intArrayOf(substituted),
        wordMissed = intArrayOf(missed),
        wordUnitsTotal = intArrayOf(total),
        wrongAtQalqalahForm = booleanArrayOf(qalqalah),
    )

    private fun opinion(answer: Witness.Answer, said: String = "بَ") =
        Witness.Opinion(answer, said, "right", 1f)

    private fun settle(
        answer: Witness.Answer,
        al: PhonemeMapper.Alignment,
        said: String = "بَ",
        waqfStop: Boolean = false,
        optionalFinal: Boolean = false,
        qalqalahEnabled: Boolean = false,
        unanchored: Boolean = false,
    ) = PhonemeMapper.settleSecond(
        opinion(answer, said), al, 0,
        waqfStop, optionalFinal, qalqalahEnabled, unanchored,
    )

    @Test
    fun `WAIT and UNSURE decide nothing`() {
        for (answer in listOf(Witness.Answer.WAIT, Witness.Answer.UNSURE)) {
            val result = settle(answer, alignment())
            assertEquals(WordStatus.UNKNOWN, result.status)
            assertNull(result.guard)
        }
    }

    @Test
    fun `RIGHT needs half of the word to be heard`() {
        assertEquals(
            WordStatus.CORRECT,
            settle(Witness.Answer.RIGHT, alignment(coverage = PhonemeMapper.HEARD_ENOUGH)).status,
        )
        assertEquals(
            WordStatus.UNKNOWN,
            settle(Witness.Answer.RIGHT, alignment(coverage = PhonemeMapper.HEARD_ENOUGH - 0.01f)).status,
        )
    }

    @Test
    fun `an empty said word is SKIPPED before any charge guard`() {
        val alignments = listOf(
            alignment(status = WordStatus.UNKNOWN, substituted = 0, missed = 0),
            alignment(status = WordStatus.WRONG, wrongStart = true, substituted = 1, missed = 0),
        )
        for (al in alignments) {
            val result = settle(Witness.Answer.WRONG, al, said = "", waqfStop = true)
            assertEquals(WordStatus.SKIPPED, result.status)
            assertNull(result.guard)
        }
    }

    @Test
    fun `67 16 2: an advisory-only first alignment cannot be charged by the second`() {
        val result = settle(
            Witness.Answer.WRONG,
            alignment(status = WordStatus.UNKNOWN, substituted = 0, missed = 0),
        )
        assertEquals(WordStatus.UNKNOWN, result.status)
        assertEquals(Guard.NO_CHARGE, result.guard)
    }

    @Test
    fun `an all match conflict is still NO_CHARGE`() {
        val result = settle(
            Witness.Answer.WRONG,
            alignment(status = WordStatus.CORRECT, substituted = 0, missed = 0),
        )
        assertEquals(WordStatus.UNKNOWN, result.status)
        assertEquals(Guard.NO_CHARGE, result.guard)
    }

    @Test
    fun `67 22 6: an onset-only first charge keeps its own guard`() {
        val result = settle(
            Witness.Answer.WRONG,
            alignment(status = WordStatus.WRONG, wrongStart = true, substituted = 1, missed = 0, total = 7),
        )
        assertEquals(WordStatus.UNKNOWN, result.status)
        assertEquals(Guard.ONSET_ONLY, result.guard)
    }

    @Test
    fun `a mid word substitution and an additional contradiction still accuse`() {
        val midWord = settle(Witness.Answer.WRONG, alignment(status = WordStatus.WRONG))
        assertEquals(WordStatus.WRONG, midWord.status)
        assertNull(midWord.guard)

        val additional = settle(
            Witness.Answer.WRONG,
            alignment(status = WordStatus.WRONG, wrongStart = true, substituted = 2, missed = 0),
        )
        assertEquals(WordStatus.WRONG, additional.status)
        assertNull(additional.guard)
    }

    @Test
    fun `waqf fact is passed through and takes precedence over onset`() {
        val al = alignment(status = WordStatus.WRONG, wrongStart = true, substituted = 2, missed = 0)
        val guarded = settle(Witness.Answer.WRONG, al, waqfStop = true)
        assertEquals(WordStatus.UNKNOWN, guarded.status)
        assertEquals(Guard.WAQF_STOP, guarded.guard)

        val notAtWaqf = settle(Witness.Answer.WRONG, al, waqfStop = false)
        assertEquals(WordStatus.WRONG, notAtWaqf.status)
        assertNull(notAtWaqf.guard)
    }

    @Test
    fun `the other shared guards apply to the second listener too`() {
        val final = settle(
            Witness.Answer.WRONG,
            alignment(status = WordStatus.WRONG, wrongEnd = true, substituted = 2),
            optionalFinal = true,
        )
        assertEquals(WordStatus.UNKNOWN, final.status)
        assertEquals(Guard.OPTIONAL_FINAL, final.guard)

        val madd = settle(
            Witness.Answer.WRONG,
            alignment(status = WordStatus.WRONG, madd = true, substituted = 2),
        )
        assertEquals(WordStatus.UNKNOWN, madd.status)
        assertEquals(Guard.MADD_FREE, madd.guard)

        val qalqalah = settle(
            Witness.Answer.WRONG,
            alignment(status = WordStatus.WRONG, qalqalah = true, substituted = 2),
            qalqalahEnabled = true,
        )
        assertEquals(WordStatus.UNKNOWN, qalqalah.status)
        assertEquals(Guard.QALQALAH_FORM, qalqalah.guard)

        val unanchored = settle(
            Witness.Answer.WRONG,
            alignment(status = WordStatus.WRONG, substituted = 2),
            unanchored = true,
        )
        assertEquals(WordStatus.UNKNOWN, unanchored.status)
        assertEquals(Guard.UNANCHORED, unanchored.guard)
    }

    @Test
    fun `the qalqalah setting still controls only that guard`() {
        val al = alignment(status = WordStatus.WRONG, qalqalah = true, substituted = 2)
        val disabled = settle(Witness.Answer.WRONG, al, qalqalahEnabled = false)
        assertEquals(WordStatus.WRONG, disabled.status)
        assertNull(disabled.guard)
    }

    @Test
    fun `guards never invent blame for a non wrong first status`() {
        for (status in listOf(WordStatus.CORRECT, WordStatus.SKIPPED, WordStatus.UNKNOWN)) {
            val result = PhonemeMapper.defend(
                status, alignment(status = status), 0,
                waqfStop = true, optionalFinal = true,
                qalqalahEnabled = true, unanchored = true,
            )
            assertEquals(status, result.status)
            assertNull(result.guard)
        }
    }
}
