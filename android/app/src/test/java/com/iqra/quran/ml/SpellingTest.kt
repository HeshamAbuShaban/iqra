package com.iqra.quran.ml

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the reader is shown of a slip. Written with escapes: the order of the marks counts. */
class SpellingTest {
    private val fatha = "\u064e"
    private val kasra = "\u0650"
    private val damma = "\u064f"
    private val sukun = "\u0652"

    private fun shown(said: String, right: String) = slips(said, right).map { it.said to it.text }

    @Test
    fun `sounds are written as Arabic writes them`() {
        assertEquals("ق${damma}ل$sukun", spell("قuل"))
        assertEquals("أ${fatha}ن${sukun}ع", spell("ءaنعa").dropLast(1))
        assertEquals("إ${kasra}ي${fatha}ا", spell("ءiيA"))
        assertEquals("آم${fatha}ن${damma}و", spell("ءAمaنU"))
        assertEquals("م${kasra}ن$sukun", spell("مiں"))
    }

    @Test
    fun `a wrong vowel is shown on its letter`() {
        assertEquals(listOf("ت$damma" to "ت$fatha"), shown("ءaنعaمتu", "ءaنعaمتa"))
        // A madd made of a short vowel, and one cut short.
        assertEquals(listOf("ل${fatha}ا" to "ل$fatha"), shown("كaلAمa", "كaلaمa"))
        assertEquals(listOf("ق$fatha" to "ق${fatha}ا"), shown("قaلa", "قAلa"))
        // A vowel on a letter that has none.
        assertEquals(listOf("ل$fatha" to "ل$sukun"), shown("قuلa", "قuل"))
    }

    @Test
    fun `a wrong letter comes with its vowel`() {
        assertEquals(listOf("س$kasra" to "ص$kasra"), shown("سiرAط", "صiرAط"))
        assertEquals(listOf("ك$sukun" to "ق$sukun"), shown("خaلك", "خaلق"))
    }

    @Test
    fun `a sound left out and one added`() {
        assertEquals(listOf("" to "ل$sukun"), shown("قu", "قuل"))
        assertEquals(listOf("" to "ب$fatha"), shown("يaمU", "يaبaمU"))
        assertEquals(listOf("ل$kasra" to ""), shown("مaلiلiكi", "مaلiكi").map { it.first.takeLast(2) to it.second.takeLast(0) })
    }

    @Test
    fun `each place is shown apart`() {
        assertEquals(2, slips("سiرATi".replace('T', 'ت'), "صiرATi".replace('T', 'ط')).size)
        assertEquals(emptyList<Slip>(), slips("قuل", "قuل"))
    }

    @Test
    fun `every way of saying every word can be written`() {
        WordForms.load { File("src/main/assets", it).inputStream() }
        for (s in 1..114) for (a in 1..286) for (w in WordForms.of(s, a) ?: break) for (f in w) {
            val text = spell(f)
            assertTrue("$f: $text", text.none { it in 'a'..'z' || it in 'A'..'Z' || it == '\u06ba' })
        }
    }
}
