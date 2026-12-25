package com.iqra.quran.ml

import com.iqra.quran.data.WordStatus
import com.iqra.quran.ml.PhonemeMapper.Alignment.Beside
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verdicts on words as the phone really heard them.
 *
 * The expected units are the shipped table's and the heard ones are out of the
 * device records in `dashboard/records`, so each of these is a verdict the app
 * gave, or should have given, to the person reciting.
 */
class PhonemeMapperJudgeTest {

    /** "word / word / word", units separated by spaces. */
    private fun ayah(text: String): PhonemeMapper.Expected {
        val words = text.split("/").map { w -> w.trim().split(" ") }
        val owner = words.flatMapIndexed { i, w -> w.map { i } }
        return PhonemeMapper.Expected(words.size, words.flatten(), owner.toIntArray())
    }

    private fun heard(text: String) = text.trim().split(" ")

    // 67:14, "... وَهُوَ ٱللَّطِيفُ ٱلْخَبِيرُ", then 67:15, "هُوَ ٱلَّذِى جَعَلَ لَكُمُ ٱلْأَرْضَ ..."
    private val end14 = "وَ هُ وَ / للَ طِ ۦۦ فُ / ل خَ بِ ۦۦۦۦ ر"
    private val said15 = "هُ وَ للَ ذِ ۦۦ جَ عَ لَ لَ كُ مُ ل ءَ ر ضَ"

    @Test
    fun `an ayah's last word is not finished with the next ayah's sounds`() {
        // Two sounds of ٱلْخَبِيرُ were not heard. Both occur in 67:15, and the lock's
        // alignment takes them from there and calls the word perfect.
        val obs = heard("وَ هُ وَ للَ طِ ۦۦ فُ ل خَ بِ $said15")
        assertEquals(WordStatus.CORRECT, PhonemeMapper.align(obs, ayah(end14)).statuses[2])
        val al = PhonemeMapper.judge(obs, ayah(end14))
        assertNotEquals(WordStatus.CORRECT, al.statuses[2])
        assertNotEquals("and not hearing them is no mistake", WordStatus.WRONG, al.statuses[2])
        assertEquals(WordStatus.CORRECT, al.statuses[1])
    }

    @Test
    fun `an ayah's last sound may fade`() {
        // Only the final ر is missing: the voice stops on it.
        val obs = heard("وَ هُ وَ للَ طِ ۦۦ فُ ل خَ بِ ۦۦ $said15")
        assertEquals(WordStatus.CORRECT, PhonemeMapper.judge(obs, ayah(end14)).statuses[2])
    }

    @Test
    fun `but only at the end of the ayah`() {
        // The same loss in the middle of an ayah is a word not heard whole.
        val mid = "ل خَ بِ ۦۦۦۦ ر / هُ وَ / للَ ذِ ۦۦ"
        val al = PhonemeMapper.judge(heard("ل خَ بِ ۦۦ هُ وَ للَ ذِ ۦۦ"), ayah(mid))
        assertEquals(WordStatus.UNKNOWN, al.statuses[0])
        assertEquals(WordStatus.CORRECT, al.statuses[1])
    }

    @Test
    fun `and it excuses only its own word`() {
        // Both words lost a sound. The last one lost the ayah's last.
        val text = "ل خَ بِ ۦۦۦۦ ر / ل عَ لِ ۦۦۦۦ م"
        val al = PhonemeMapper.judge(heard("ل خَ بِ ۦۦ ل عَ لِ ۦۦ"), ayah(text))
        assertEquals(listOf(WordStatus.UNKNOWN, WordStatus.CORRECT), al.statuses)
    }

    @Test
    fun `an ayah's last word said wrongly is not excused by it`() {
        // ٱلْخَبِيرُ with a ك for its ب: the last sound is missing as well.
        val obs = heard("وَ هُ وَ للَ طِ ۦۦ فُ ل خَ كِ ۦۦ $said15")
        assertNotEquals(WordStatus.CORRECT, PhonemeMapper.judge(obs, ayah(end14)).statuses[2])
    }

    @Test
    fun `a wrong sound inside a word is still a mistake`() {
        // 67:11, فَٱعْتَرَفُوا with a hamza for its ع.
        val text = "فَ ع تَ رَ فُ ۥۥ / بِ ذَ ۾۾۾ / بِ هِ م"
        val al = PhonemeMapper.judge(heard("سسَ عِ ۦۦ ر فَ ءَ تَ رَ فُ ۥۥ بِ ذَ ۾۾۾ بِ هِ م"), ayah(text))
        assertEquals(WordStatus.WRONG, al.statuses[0])
        assertEquals(WordStatus.CORRECT, al.statuses[2])
    }

    @Test
    fun `an opening waw is a waw at either length`() {
        // 67:5, 67:6, 67:10 and 67:13 open on وَ in the table and وووَ on the phone.
        val text = "وَ لَ قَ دڇ / زَ ييَ ننننَ"
        val al = PhonemeMapper.judge(heard("سِ ۦۦ ر وووَ لَ قَ دڇ زَ ييَ ننننَ"), ayah(text))
        assertEquals(listOf(WordStatus.CORRECT, WordStatus.CORRECT), al.statuses)
    }

    @Test
    fun `a word left out is reported as left out`() {
        val text = "قُ ل / هُ وَ / للَ ذِ ۦۦ / ءَ ںںں شَ ءَ كُ م / وَ جَ عَ لَ / لَ كُ مُ"
        val al = PhonemeMapper.judge(heard("قُ ل هُ وَ للَ ذِ ۦۦ وَ جَ عَ لَ لَ كُ مُ"), ayah(text))
        assertEquals(WordStatus.SKIPPED, al.statuses[3])
        assertTrue(al.statuses.filterIndexed { i, _ -> i != 3 }.all { it == WordStatus.CORRECT })
    }

    // ---- where in what was heard a word stands --------------------------------

    private val text18 = "ءِ ننننَ / هَ اا ذَ اا / لَ فِ / صصُ حُ فِ / ل ءُ ۥۥ لَ اا"

    @Test
    fun `an ayah half said is not stretched to its end`() {
        // 87:18 as far as هَٰذَا. Its last word ends on the same sound.
        val al = PhonemeMapper.judge(heard("ءِ ننننَ هَ اا ذَ اا"), ayah(text18))
        assertEquals(WordStatus.CORRECT, al.statuses[1])
        assertEquals("nothing of the last word was said", 0f, al.wordCoverage[4], 0f)
        assertEquals(null, al.heardOf(3))
    }

    @Test
    fun `a word's place, and whether it is over`() {
        val now = PhonemeMapper.judge(heard("ءِ ننننَ هَ اا ذَ اا لَ"), ayah(text18)).heardOf(1)!!
        assertEquals(2..5, now.sounds)
        assertEquals(false, now.over)
        val later = PhonemeMapper.judge(heard("ءِ ننننَ هَ اا ذَ اا لَ فِ صصُ حُ فِ ل"), ayah(text18)).heardOf(1)!!
        assertEquals(listOf(true, true, Beside.WHOLE, Beside.WHOLE), listOf(later.over, later.settled, later.before, later.after))
    }

    @Test
    fun `a neighbour half heard does not vouch for a word`() {
        val al = PhonemeMapper.judge(heard("ءِ ننننَ ذَ اا لَ فِ صصُ حُ فِ ل"), ayah(text18))
        assertEquals(Beside.YES, al.heardOf(2)!!.before)
        assertEquals(Beside.WHOLE, al.heardOf(3)!!.before)
        assertEquals("the first sound of what follows is missing", Beside.NO, al.heardOf(0)!!.after)
        assertEquals(Beside.WHOLE, al.heardOf(2)!!.after)
        assertEquals("nothing of an ayah follows its last word", null, al.heardOf(4)!!.after)
    }

    @Test
    fun `something else said at the edge of a word belongs to it`() {
        // 87:6, its first sound misheard.
        val text = "سَ نُ ق رِ ءُ كَ / فَ لَ اا"
        val al = PhonemeMapper.judge(heard("ح وَ اا فَ نُ ق رِ ءُ كَ فَ لَ اا"), ayah(text))
        assertEquals(3..8, al.heardOf(0)!!.sounds)
        assertEquals("unless another word has it", 4..8, al.heardOf(0) { it != 3 }!!.sounds)
    }

    @Test
    fun `a word left out has a place and no sounds`() {
        val al = PhonemeMapper.judge(heard("ءِ ننننَ هَ اا ذَ اا صصُ حُ فِ ل ءُ ۥۥ لَ اا"), ayah(text18))
        val gone = al.heardOf(2)!!
        assertEquals(true, gone.sounds.isEmpty())
        assertEquals(6, gone.sounds.first)
    }

    @Test
    fun `a word has a place whatever was heard of the ayah`() {
        // Nothing of the words before it, so no sound lies before its own.
        assertEquals(Beside.NO, PhonemeMapper.judge(heard("فِ صصُ حُ فِ ل"), ayah(text18)).heardOf(2)!!.before)
        val said = text18.split(" ").filter { it != "/" }
        for (from in said.indices) for (to in from + 1..said.size) {
            val al = PhonemeMapper.judge(said.subList(from, to), ayah(text18))
            for (w in 0..4) al.heardOf(w)?.let {
                assertTrue("$w of $from until $to: ${it.sounds}", it.sounds.first >= 0 && it.sounds.last < to - from)
            }
        }
    }

    @Test
    fun `the end of what was heard of an ayah`() {
        val text = ayah(end14)
        val said = heard("وَ هُ وَ للَ طِ ۦۦ فُ ل خَ بِ ۦۦ ر")
        assertEquals(said.size, PhonemeMapper.heardThrough(said + heard(said15), text))
        assertEquals(0, PhonemeMapper.heardThrough(emptyList(), text))
    }
}
