package com.iqra.quran.ml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which of two words was said, on audio we know: each moment names its sound. */
class SecondListenerTest {

    /** One moment for each character, `_` for silence. [sure] is the share the named
     *  sound gets; the others divide the rest. */
    private fun hearing(said: String, sure: Double = 0.9): Hearing {
        val n = Hearing.SOUNDS.length
        val rest = Math.log((1 - sure) / (n - 1)).toFloat()
        val scores = FloatArray(said.length * n) { rest }
        for ((t, c) in said.withIndex()) scores[t * n + Hearing.SOUNDS.indexOf(c)] = Math.log(sure).toFloat()
        return Hearing(said.length, scores)
    }

    @Test
    fun `it knows the sounds a plain text is written in`() {
        assertEquals(38, Hearing.SOUNDS.length)
        for (c in plainOf(unitsOf("ءaبiتuثAجIحUخدذرزسشصضطظعغفقكلمنهويں"))) assertTrue("$c", c in Hearing.SOUNDS)
    }

    @Test
    fun `the word that was said fits best`() {
        val h = hearing("__قق_uuu_لل__")
        val right = h.fit("قuل", false, false)!!
        for (other in listOf("كuل", "قaل", "قUل", "قل", "uل", "قu", "قuلa")) {
            assertTrue(other, h.fit(other, false, false)!! < right - 1)
        }
        assertEquals("every moment named", 13 * Math.log(0.9).toFloat(), right, 1e-3f)
    }

    @Test
    fun `other words around it cost nothing where the ends are open`() {
        val alone = Math.log(0.9).toFloat()
        val inside = hearing("هuوa_قuل_لAهu")
        assertEquals(alone * 13, inside.fit("قuل", true, true)!!, 1e-3f)
        assertTrue(inside.fit("قuل", false, false)!! < alone * 13 - 5)
    }

    @Test
    fun `the same sound twice needs silence between`() {
        assertTrue(hearing("مaم_مa").fit("مaممa", false, false)!! > hearing("مaمممa").fit("مaممa", false, false)!! + 1)
    }

    @Test
    fun `too little audio for so many sounds is no answer`() {
        assertNull(hearing("قu").fit("قuل", false, false))
        assertNull(hearing("قuل").fit("", false, false))
        assertNull("not a plain sound", hearing("قuل").fit("قuX", false, false))
        assertNull(Doubt("ل", listOf("قuل"), "", "").weigh(hearing("لu")))
    }

    @Test
    fun `a doubt is settled by what is in the audio`() {
        val doubt = Doubt("ءaنعaمتu", listOf("ءaنعaمتa", "ءaنعaمت"), "", "عaل")
        assertTrue(doubt.weigh(hearing("ءaنعaم_تuuعaل"))!!.by > 3)
        assertTrue(doubt.weigh(hearing("ءaنعaم_تaaعaل"))!!.by < -3)
        assertTrue("stopped on, which is right too", doubt.weigh(hearing("ءaنعaم_ت__عaل"))!!.by < -3)
    }

    @Test
    fun `a sound left out at the edge of a word is missed`() {
        // With the end open and nothing after it, its last sound would count as somebody else's.
        val doubt = Doubt("قu", listOf("قuل"), "", "هuوa")
        assertTrue(doubt.weigh(hearing("_قu_هuوa"))!!.by > 3)
        assertTrue(doubt.weigh(hearing("_قuلهuوa"))!!.by < -3)
        val last = Doubt("قu", listOf("قuل"), "هuوa", "")
        assertTrue(last.weigh(hearing("هuوaقuل__"))!!.by < -3)
        assertTrue(last.weigh(hearing("هuوaقu___"))!!.by > 3)
    }

    // ---- what may have been said ----------------------------------------------

    @Test
    fun `each difference is a question of its own`() {
        val d = Doubt("صaمIعiن", listOf("سaمIعuن"), "", "")
        assertEquals(setOf("صaمIعiن", "صaمIعuن", "سaمIعiن"), d.ways("").toSet())
    }

    @Test
    fun `the second listener's reading counts where it bears the first one out`() {
        // Said مaلiكi. The recogniser put a syllable too many into it.
        val d = Doubt("مaلiلiكi", listOf("مiلiكi"), "نAس", "نA")
        assertTrue("مaلiكi" in d.ways("Aسمaلiكiنaس"))
        // One missed the ج and the other took the ن for a م: two mishearings.
        assertEquals(listOf("ءaرuن"), Doubt("ءaرuن", listOf("ءaجرuن"), "", "").ways("ءaجرuم"))
    }

    @Test
    fun `with nothing after the word its reading goes to the end`() {
        assertTrue("قuلa" in Doubt("قuلi", listOf("قuل"), "", "").ways("قuلa"))
    }

    @Test
    fun `a word is found again in what was read, with all that was added to it`() {
        val d = Doubt("كiتAبi", listOf("كiتAبi"), "مiں", "لAهu")
        assertEquals("كiتAبi", d.inPlace("aمiںكiتAبiلAهuم"))
        assertEquals("تكiتAبi", d.inPlace("aمiںتكiتAبiلAهuم"))
        assertEquals("كiتAبiت", d.inPlace("aمiںكiتAبiتلAهuم"))
        assertEquals("كiبi", d.inPlace("aمiںكiبiلAهuم"))
        assertEquals("", d.inPlace("aمiںلAهuم"))
    }

    @Test
    fun `which letters of a word were not said alike`() {
        // 98:6, جَهَنَّمَ with a long noon. One lost the ن, the other the ه before it.
        val right = "جaهaنaمa"
        assertEquals(setOf(2), Doubt.changed(right, "جaهaمa"))
        assertEquals(setOf(0, 1), Doubt.changed(right, "جنaمa"))
        assertEquals(emptySet<Int>(), Doubt.changed(right, right))
        assertEquals("another vowel", setOf(1), Doubt.changed(right, "جaهiنaمa"))
        assertEquals("another letter", setOf(3), Doubt.changed(right, "جaهaنaبa"))
        assertEquals("one too many", setOf(1, 2), Doubt.changed(right, "جaهaلaنaمa"))
        assertEquals("one too many before it", setOf(-1, 0), Doubt.changed(right, "وaجaهaنaمa"))
        assertEquals("a long vowel cut short", setOf(0), Doubt.changed("قAلa", "قaلa"))
        assertEquals("one lost and one too many leave the rest", setOf(0, 2, 3), Doubt.changed("قaدaمa", "دaمaرi"))
    }

    @Test
    fun `of a word that was not heard one thing is asked`() {
        assertEquals(listOf(""), Doubt("", listOf("مA"), "ءa", "لقa").ways("ءaبلقa"))
    }
}
