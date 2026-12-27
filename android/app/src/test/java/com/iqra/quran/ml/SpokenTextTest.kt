package com.iqra.quran.ml

import com.iqra.quran.data.WordStatus
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The text of the Quran in the sounds of each model, read from the shipped files. */
class SpokenTextTest {
    // Gradle runs the tests in android/app.
    private fun load(text: SpokenText) =
        assertTrue(text.load { File("src/main/assets", it).inputStream() })

    private fun units(s: String) = s.split(" ")

    @Test
    fun `a letter and its vowel are one unit and a long vowel's length another`() {
        assertEquals(units("لَ اا هِ"), unitsOf("لAهi"))
        assertEquals(units("رَ ح مَ اا نِ"), unitsOf("رaحمAنi"))
        assertEquals(units("ي وُ ۥۥ مِ ۦۦ"), unitsOf("يوUمI"))
    }

    @Test
    fun `both texts have every word of every ayah`() {
        load(TaughtText)
        load(PlainText)
        assertEquals(units("للَ اا هِ"), TaughtText.words(1, 1)!![1])
        assertEquals(units("لَ اا هِ"), PlainText.words(1, 1)!![1])
        assertEquals(TaughtText.words(114, 6)!!.size, PlainText.words(114, 6)!!.size)
        assertEquals(128, PlainText.words(2, 282)!!.size)
        assertNull(PlainText.words(114, 7))
        assertNull(TaughtText.words(115, 1))
        assertNull(PlainText.words(0, 1))
    }

    @Test
    fun `plain units survive the separate-vowel token round trip`() {
        load(PlainText)
        var words = 0
        for (s in 1..114) for (a in 1..286) {
            val forms = PlainText.words(s, a) ?: break
            val others = PlainText.otherWays(s, a)
            for ((w, first) in forms.withIndex()) {
                for (word in listOf(first) + others.getOrNull(w).orEmpty()) {
                    val tokens = word.flatMap(::plainUnitToTokens)
                    val heard = letterAndVowel(
                        tokens.toTypedArray(), FloatArray(tokens.size) { 0f }, Float.MAX_VALUE,
                    )
                    assertEquals("$s:$a:${w + 1}", word, heard.symbols)
                    words++
                }
            }
        }
        // Every first form and every alternative retained by otherWays(), not a sample.
        assertEquals(93_338, words)
    }

    private fun ways(surah: Int, ayah: Int, word: Int, text: SpokenText) =
        listOf(text.words(surah, ayah)!![word - 1]) + text.otherWays(surah, ayah)[word - 1]

    @Test
    fun `a word may be stopped on`() {
        load(TaughtText)
        load(PlainText)
        // 2:7, غِشَٰوَةٌ: joined to وَلَهُمْ it ends on tanwin, stopped on it ends on ه.
        for (text in listOf(TaughtText, PlainText)) {
            val ways = ways(2, 7, 9, text)
            assertTrue("$ways", ways.any { it.last() == "ه" })
            assertTrue("$ways", ways.any { it.last() != "ه" })
        }
        // عَذَابٌ, the word but one after it: the bounce at the end is not always heard.
        assertTrue(ways(2, 7, 11, TaughtText).map { it.last() }.containsAll(listOf("ب", "بڇ")))
    }

    @Test
    fun `every word may be stopped on and every ayah joined to the next`() {
        load(PlainText)
        assertEquals(listOf("ءaنعaمتa", "ءaنعaمت"), withStops(listOf("ءaنعaمتa")))
        assertEquals("a letter alone keeps its vowel", listOf("a"), withStops(listOf("a")))
        // 83:2, يَسْتَوْفُونَ وَإِذَا: ordinary readers go on. Half of them were doubted for it.
        assertTrue("يaستaوفUنa" in PlainText.plain(83, 2)!!.last())
        var one = 0
        for (s in 1..114) for (a in 1..286) if ((PlainText.plain(s, a) ?: break).last().size == 1) one++
        // Ayat that end in a long vowel, on ـهُمْ, or on a letter's name sound alike either way.
        assertEquals(416, one)
        // The matcher takes a letter with its vowel or without, so it is not told of these.
        assertEquals(emptyList<List<String>>(), PlainText.otherWays(83, 3).last())
    }

    @Test
    fun `what the forms of a word share is written as the model writes it`() {
        load(TaughtText)
        // 2:7 again. Only the ending is spelled afresh; the opening keeps its units.
        val ways = ways(2, 7, 9, TaughtText)
        for (w in ways) assertEquals(ways[0].take(4), w.take(4))
    }

    @Test
    fun `where the first model's file differs from the text both are right`() {
        load(TaughtText)
        // 88:4, حَامِيَةً. The file has the ending تَ اا, which is neither a stop nor a join.
        val ways = ways(88, 4, 3, TaughtText)
        assertEquals(units("حَ اا مِ يَ تَ اا"), ways[0])
        assertTrue("$ways", units("حَ اا مِ يَ ه") in ways)
        assertTrue("$ways", units("حَ اا مِ يَ تَ ن") in ways)
        // Every form of every word can be said to it, but for the final vowels it takes anyway.
        for (s in 1..114) for (a in 1..286) {
            val forms = TaughtText.plain(s, a) ?: break
            for (w in forms.indices) {
                val known = ways(s, a, w + 1, TaughtText).map(::plainOf)
                for (f in forms[w]) assertTrue("$s:$a:${w + 1} $f of $known", f in known || f.dropLast(1) in known || known.any { it.dropLast(1) == f })
            }
        }
    }

    @Test
    fun `both models' units read back as the plain text`() {
        load(TaughtText)
        assertEquals("لAهi", plainOf(units("للَ اا هِ")))
        assertEquals("ءaحaد", plainOf(units("ءَ حَ دڇ")))
        assertEquals("ينفiقUن", plainOf(units("ي ںںں فِ قُ ۥۥۥۥ ن")).replace('ں', 'ن'))
        var words = 0
        val odd = ArrayList<String>()
        for (s in 1..114) for (a in 1..286) {
            val forms = TaughtText.plain(s, a) ?: break
            val taught = TaughtText.words(s, a)!!
            for (w in forms.indices) {
                words++
                if (plainOf(taught[w]) !in forms[w]) odd.add("$s:$a:${w + 1}")
                for (f in forms[w]) assertEquals(f, plainOf(unitsOf(f)))
            }
        }
        assertEquals(77_429, words)
        // Words where the table lacks a vowel or writes ه as تَ اا. One more is a fault here.
        assertTrue("${odd.size}: $odd", odd.size <= 53)
    }

    // ---- joining a model's letters and vowels -------------------------------

    private fun joined(said: String, decodedTo: Float = 99f): Heard {
        val t = said.split(" ").toTypedArray()
        return letterAndVowel(t, FloatArray(t.size) { it * 0.1f }, decodedTo)
    }

    @Test
    fun `what was heard is joined into the same units`() {
        assertEquals(unitsOf("بiسمi") + unitsOf("لAهi"), joined("ب i س م i | ل aa ه i").symbols)
    }

    @Test
    fun `each unit begins with its letter`() {
        // ب at 0.0, س at 0.2, م at 0.3; the bar is no sound; the madd is where its letter is.
        assertArrayEquals(floatArrayOf(0f, 0.2f, 0.3f, 0.3f), joined("ب i س م aa |").timestamps, 1e-6f)
    }

    @Test
    fun `the last letter waits for its vowel`() {
        // Handed over as م, it would be م for good, and مَ comes a moment later.
        assertEquals(units("بِ س"), joined("ب i س م", decodedTo = 0.5f).symbols)
        assertEquals(units("بِ س مِ"), joined("ب i س م i", decodedTo = 0.5f).symbols)
        assertEquals("a letter with no vowel is reported in the end", units("بِ س م"), joined("ب i س م", decodedTo = 0.9f).symbols)
    }

    @Test
    fun `a vowel that comes too late does not change the letter that was reported`() {
        // نّ held for its ghunnah: the letter at 0.0, its vowel at 0.6.
        val said = arrayOf("ن", "aa")
        assertEquals(units("ن"), letterAndVowel(said.copyOf(1).requireNoNulls(), floatArrayOf(0f), 0.5f).symbols)
        assertEquals(units("ن اا"), letterAndVowel(said, floatArrayOf(0f, 0.6f), 0.8f).symbols)
        assertEquals(units("ن"), letterAndVowel(arrayOf("ن", "a"), floatArrayOf(0f, 0.6f), 0.8f).symbols)
    }

    @Test
    fun `a letter still waiting for its vowel survives a stream reset`() {
        val joiner = LetterVowelJoiner()
        // The first stream ends on a held letter, then resets after decoding 0.32 s.
        val first = joiner.join(arrayOf("ك", "u", "ں"), floatArrayOf(0f, 0f, 0.28f), 0.32f)
        assertEquals(units("كُ"), first.symbols)
        joiner.reset(0.32f)
        // The next stream begins with a new sound: the carried letter is not lost.
        val next = joiner.join(arrayOf("ت", "u"), floatArrayOf(0f, 0f), 0.32f)
        assertEquals(units("ں تُ"), next.symbols)
        assertArrayEquals(floatArrayOf(-0.04f, 0f), next.timestamps, 1e-6f)
        // Later polls keep the carried unit at the front, so the list stays a growing prefix.
        val later = joiner.join(arrayOf("ت", "u", "م"), floatArrayOf(0f, 0f, 0.14f), 0.6f)
        assertEquals(units("ں تُ م"), later.symbols)
    }

    @Test
    fun `a carried letter is reported once its wait is over even with no new tokens`() {
        val joiner = LetterVowelJoiner()
        val first = joiner.join(arrayOf("ب", "i", "س", "م"), floatArrayOf(0f, 0f, 0.1f, 0.2f), 0.25f)
        assertEquals(units("بِ س"), first.symbols)
        joiner.reset(0.25f)
        assertTrue(joiner.join(emptyArray(), floatArrayOf(), 0.16f).symbols.isEmpty())
        val later = joiner.join(emptyArray(), floatArrayOf(), 0.4f)
        assertEquals(units("م"), later.symbols)
        assertArrayEquals(floatArrayOf(-0.05f), later.timestamps, 1e-6f)
    }

    @Test
    fun `a unit that was handed over is never taken back`() {
        val said = "ق u ل | ه u و a | ل aa ه u | ء a ح a د | ن a م ii".split(" ")
        val at = FloatArray(said.size)
        // A letter's vowel comes soon, late, or later than anybody waits.
        for (i in 1 until said.size) at[i] = at[i - 1] + floatArrayOf(0.04f, 0.12f, 0.5f, 0.3f, 0.08f, 0.9f)[i % 6]
        var before = emptyList<String>()
        for (chunk in 1..60) {
            val to = chunk * 0.16f
            val n = at.count { it < to }
            val now = letterAndVowel(said.take(n).toTypedArray(), at.copyOf(n), to).symbols
            assertEquals(before, now.take(before.size))
            before = now
        }
        assertTrue(before.size > 10)
    }

    @Test
    fun `a sound outside the alphabet is left out, and the vowel after it unless it is long`() {
        assertEquals(units("بِ مَ"), joined("ب i foreign a م a").symbols)
        assertEquals(units("بِ اا مَ"), joined("ب i foreign aa م a").symbols)
    }

    // ---- a verdict accepts any right way ------------------------------------

    private fun ayah(vararg words: List<String>) = PhonemeMapper.Expected(
        words.size,
        words.flatMap { units(it[0]) },
        words.flatMapIndexed { i, w -> units(w[0]).map { i } }.toIntArray(),
        words.map { w -> w.drop(1).map(::units) },
    )

    @Test
    fun `a word stopped on in the middle of an ayah is right`() {
        // غِشَٰوَةٌ: joined it ends on tanwin, stopped on it ends on ه, a sound that only
        // this way of saying it has.
        val text = ayah(listOf("غِ شَ اا وَ تُ ںںں", "غِ شَ اا وَ ه"), listOf("وَ لَ كُ م"))
        val joined = PhonemeMapper.judge(units("غِ شَ اا وَ تُ ںںں وَ لَ كُ م"), text)
        val stopped = PhonemeMapper.judge(units("غِ شَ اا وَ ه وَ لَ كُ م"), text)
        assertEquals(listOf(WordStatus.CORRECT, WordStatus.CORRECT), joined.statuses)
        assertEquals(listOf(WordStatus.CORRECT, WordStatus.CORRECT), stopped.statuses)
    }

    @Test
    fun `a wrong letter is wrong in every way`() {
        val text = ayah(listOf("غِ شَ اا وَ تُ ںںں", "غِ شَ اا وَ ه"), listOf("وَ لَ كُ م"))
        val al = PhonemeMapper.judge(units("غِ شَ اا رَ ه وَ لَ كُ م"), text)
        assertEquals(WordStatus.WRONG, al.statuses[0])
        assertEquals(WordStatus.CORRECT, al.statuses[1])
        // Neither خ nor ه is a sound of the usual form. They are still two sounds.
        assertEquals(WordStatus.WRONG, PhonemeMapper.judge(units("غِ شَ اا وَ خ وَ لَ كُ م"), text).statuses[0])
    }

    @Test
    fun `the lock does not look at the other ways`() {
        // Its thresholds were measured against the usual form alone.
        val text = ayah(listOf("غِ شَ اا وَ تُ ںںں", "غِ شَ اا وَ ه"), listOf("وَ لَ كُ م"))
        assertTrue(PhonemeMapper.align(units("غِ شَ اا وَ ه وَ لَ كُ م"), text).coverage < 1f)
    }
}
