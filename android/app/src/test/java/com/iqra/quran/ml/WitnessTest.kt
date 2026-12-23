package com.iqra.quran.ml

import com.iqra.quran.ml.PhonemeMapper.Alignment.Beside
import com.iqra.quran.ml.PhonemeMapper.Alignment.Beside.NO
import com.iqra.quran.ml.PhonemeMapper.Alignment.Beside.WHOLE
import com.iqra.quran.ml.PhonemeMapper.Alignment.Beside.YES
import com.iqra.quran.ml.PhonemeMapper.Alignment.Place
import com.iqra.quran.ml.Witness.Answer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * When a doubtful word is put to the second listener, and what may be made of the answer.
 *
 * The audio here says which sound it is, sample by sample, so the listener hears exactly
 * what was said, and so does the recogniser the second time. What it made of it the first
 * time is written down beside it.
 */
class WitnessTest {
    private var asked = 0
    private var again = 0

    /** What the recogniser hears the second time, when it is not what was said. */
    private var second: ((String) -> String?)? = null

    /** A sound the listener does not hear at all. */
    private var deafTo: Char? = null

    private fun soundAt(audio: FloatArray, t: Int) = Math.round(audio[t * MOMENT + MOMENT / 2] * 100)

    private fun hearAgain(audio: FloatArray): List<String>? {
        again++
        val said = (0 until audio.size / MOMENT).map { Hearing.SOUNDS[soundAt(audio, it)] }
            .fold("") { s, c -> if (s.lastOrNull() == c) s else s + c }.replace("_", "")
        return second.let { if (it == null) said else it(said) }?.let(::unitsOf)
    }

    private val listener = object : SecondListener {
        override val id = "test"
        override fun listen(audio: FloatArray): Hearing {
            asked++
            val n = Hearing.SOUNDS.length
            val moments = audio.size / MOMENT
            val scores = FloatArray(moments * n) { -6f }
            for (t in 0 until moments) {
                val sound = soundAt(audio, t)
                scores[t * n + if (Hearing.SOUNDS[sound] == deafTo) 0 else sound] = -0.05f
                deafTo?.let { scores[t * n + Hearing.SOUNDS.indexOf(it)] = -20f }
            }
            return Hearing(moments, scores)
        }
    }

    /** A recitation: what was really said, and what the recogniser reported of it. */
    private inner class Session {
        val witness = Witness(::hearAgain) { listener }
        val sounds = ArrayList<String>()
        val at = ArrayList<Long>()

        /** Say [plain], heard as [heard], unit for unit when they have as many. */
        fun say(plain: String, heard: String = plain): IntRange {
            val from = sounds.size
            val start = witness.heardTo
            for (c in plain) sound(c, 4)
            val units = unitsOf(heard)
            for ((i, u) in units.withIndex()) {
                sounds.add(u)
                at.add(start + (witness.heardTo - start) * i / units.size)
            }
            return from until sounds.size
        }

        fun silence(moments: Int) = sound('_', moments)

        private fun sound(c: Char, moments: Int) =
            witness.remember(FloatArray(moments * MOMENT) { Hearing.SOUNDS.indexOf(c) / 100f })

        /** The word in a poll of its own. */
        fun ask(
            place: IntRange, vararg right: String, over: Boolean = true, settled: Boolean = true,
            before: Beside = WHOLE, after: Beside? = WHOLE, begins: Boolean = false, ends: Boolean = false,
            earlier: List<String> = emptyList(), silent: Boolean = false,
        ): Witness.Opinion? {
            witness.newRound()
            return witness.ask(
                Witness.Word("w", right.toList(), earlier.map { listOf(it) }, begins, ends), sounds, { at[it] },
                Place(place, over, settled, before, after), silent,
            )
        }
    }

    @Test
    fun `nobody is asked about a word heard as it should be`() {
        val s = Session()
        val w = s.say("قuل")
        s.say("هuوaلAهu")
        assertNull(s.ask(w, "قaل", "قuل"))
        assertEquals(0, asked)
    }

    @Test
    fun `a word misheard is right`() {
        val s = Session()
        s.say("مiں")
        val w = s.say("سaنuقرiءuكa", heard = "فaنuقرiءuكa")
        s.say("فaلAتaںسA")
        assertEquals(Answer.RIGHT, s.ask(w, "سaنuقرiءuكa")!!.answer)
    }

    @Test
    fun `a word said wrongly is wrong, and it is known how`() {
        val s = Session()
        s.say("صiرATa".replace('T', 'ط'))
        val w = s.say("ءaنعaمتu")
        s.say("عaلaيهiم")
        val o = s.ask(w, "ءaنعaمتa")!!
        assertEquals(Answer.WRONG, o.answer)
        assertEquals("ءaنعaمتu", o.said)
        assertEquals("ءaنعaمتa", o.right)
    }

    @Test
    fun `one difference real and another misheard`() {
        // 114:2 said rightly, against a text that has مiلiكi, and heard with a syllable twice.
        val s = Session()
        s.say("نAس")
        val w = s.say("مaلiكi", heard = "مaلiلiكi")
        s.say("نAس")
        val o = s.ask(w, "مiلiكi")!!
        assertEquals(Answer.WRONG, o.answer)
        assertEquals("مaلiكi", o.said)
    }

    @Test
    fun `it waits until the word is over, and with a red until its place is settled`() {
        val s = Session()
        s.say("قaد")
        val w = s.say("قaلa")
        assertEquals(Answer.WAIT, s.ask(w, "قAلa", over = false, settled = false)!!.answer)
        assertEquals("not asked yet", 0, asked)
        s.say("لAهu")
        assertEquals(Answer.WAIT, s.ask(w, "قAلa", settled = false)!!.answer)
        assertEquals(Answer.WRONG, s.ask(w, "قAلa")!!.answer)
        assertEquals("asked once", 1, asked)
    }

    @Test
    fun `green does not wait`() {
        val s = Session()
        s.say("قaد")
        val w = s.say("قAلa", heard = "قaلa")
        s.say("لAهu")
        assertEquals(Answer.RIGHT, s.ask(w, "قAلa", settled = false)!!.answer)
    }

    @Test
    fun `when the voice stops there is nothing to wait for`() {
        val s = Session()
        s.say("وaلaم")
        val w = s.say("ءaحaت")
        s.silence(30)
        assertEquals(Answer.WRONG, s.ask(w, "ءaحaد", over = false, settled = false, silent = true)!!.answer)
        assertEquals("unless its place is a guess", Answer.WAIT,
            s.ask(w, "ءaحaد", over = false, settled = false, before = YES, silent = true)!!.answer)
    }

    @Test
    fun `a word broken off is not a wrong one`() {
        val s = Session()
        s.say("وaلaم")
        val w = s.say("يaكف")
        s.silence(30)
        assertEquals(Answer.UNSURE, s.ask(w, "يaكفuرUن", over = false, settled = false, silent = true)!!.answer)
    }

    @Test
    fun `a soft beginning lost after a silence is not one either`() {
        val s = Session()
        val w = s.say("يaقUلu")
        s.say("ءaهلaكتu")
        assertEquals(Answer.UNSURE, s.ask(w, "سaيaقUلu")!!.answer)
        val t = Session()
        t.say("هuم")
        val v = t.say("يaقUلu")
        t.say("ءaنA")
        assertEquals("in mid-phrase it was left out", Answer.WRONG, t.ask(v, "سaيaقUلu")!!.answer)
        val u = Session()
        u.say("هuم")
        val x = u.say("يaقUلu")
        u.say("ءaنA")
        assertEquals("an ayah begins after a silence, short as it may be", Answer.UNSURE, u.ask(x, "سaيaقUلu", begins = true)!!.answer)
    }

    @Test
    fun `the last sound of an ayah dies away`() {
        // 89:3, وَٱلْوَتْرِ stopped on.
        val s = Session()
        s.say("فعi")
        val w = s.say("وaلوaت")
        s.silence(40)
        s.say("وaليaل")
        assertEquals(Answer.UNSURE, s.ask(w, "وaلوaتر", "وaلوaترi", after = null, ends = true)!!.answer)
        val t = Session()
        t.say("فعi")
        val v = t.say("وaلوaتن")
        t.silence(40)
        t.say("وaليaل")
        assertEquals("another in its place does not", Answer.WRONG, t.ask(v, "وaلوaتر", "وaلوaترi", after = null, ends = true)!!.answer)
    }

    @Test
    fun `one sound lost in a silence and another misheard is no mistake`() {
        // 79:3, وَٱلسَّٰبِحَٰتِ.
        val s = Session()
        val w = s.say("سAبiحAتi", heard = "سAبiحAكi")
        s.say("سaبحA")
        assertEquals(Answer.UNSURE, s.ask(w, "وaسAبiحAتi", begins = true)!!.answer)
    }

    @Test
    fun `nobody is accused of what was heard only once`() {
        val s = Session()
        s.say("صiرAطa")
        val w = s.say("ءaنعaمتu")
        s.say("عaلaيهiم")
        second = { it.replace("متu", "متa") }
        assertEquals(Answer.UNSURE, s.ask(w, "ءaنعaمتa")!!.answer)
        assertEquals(Answer.UNSURE, s.ask(w, "ءaنعaمتa")!!.answer)
        assertEquals("heard again once, not at every poll", 1, again)
        s.witness.forget()
        second = { null }
        assertEquals("nor when it cannot be heard again", Answer.UNSURE, s.ask(w, "ءaنعaمتa")!!.answer)
        s.witness.forget()
        second = { it.replace("متu", "متi") }
        assertEquals("nor when another fault is heard in its place", Answer.UNSURE, s.ask(w, "ءaنعaمتa")!!.answer)
        s.witness.forget()
        second = { it.replace("ءa", "هa") }
        assertEquals("the same fault, and one more", Answer.WRONG, s.ask(w, "ءaنعaمتa")!!.answer)
    }

    @Test
    fun `two who find fault with different sounds have both misheard`() {
        // 79:34, ٱلطَّآمَّةُ, with a madd of four seconds before its meem.
        val s = Session()
        s.say("ءaتi")
        val w = s.say("طAمaتu", heard = "طAتu")
        s.say("لكuبرA")
        second = { it.replace("طAمa", "طA") }
        deafTo = 'A'
        val o = s.ask(w, "طAمaتu", "طAمaه")!!
        assertEquals(Answer.UNSURE, o.answer)
        assertEquals("طمaتu", o.said)
        s.witness.forget()
        second = { it.replace("طAمa", "طمa") }
        assertEquals("the same one is a fault", Answer.WRONG, s.ask(w, "طAمaتu", "طAمaه")!!.answer)
    }

    @Test
    fun `the bounce of a last letter is not a vowel`() {
        // 85:12, لَشَدِيدٌ, and after a breath the next ayah.
        val s = Session()
        s.say("بiكa")
        val w = s.say("لaشaدIدu")
        s.silence(60)
        s.say("ءiنaهU")
        assertEquals(Answer.UNSURE, s.ask(w, "لaشaدIد", "لaشaدIدuن", after = null, ends = true)!!.answer)
        // The checker took the next ayah's first letter for the word's last.
        val r = Session()
        r.say("بiكa")
        val y = r.say("لaشaدIدuل", heard = "لaشaدIدu")
        r.say("ءiنaهU")
        assertEquals(Answer.UNSURE, r.ask(y, "لaشaدIد", "لaشaدIدuن", after = null, ends = true)!!.answer)
        // 113:1, ٱلْفَلَقِ. No way of saying it has that vowel.
        val q = Session()
        q.say("رaبiل")
        val z = q.say("فaلaقa")
        q.silence(60)
        q.say("مiں")
        assertEquals(Answer.UNSURE, q.ask(z, "فaلaق", "فaلaقi", after = null, ends = true)!!.answer)
        // One who goes on has said a vowel. Against a text that has none there:
        val t = Session()
        t.say("بiكa")
        val v = t.say("لaشaدIدu")
        t.say("ءiنaهU")
        assertEquals(Answer.WRONG, t.ask(v, "لaشaدIد")!!.answer)
        // A fault that was gone the second time, with a bounce that was not.
        val u = Session()
        u.say("بiكa")
        val x = u.say("لaشiدIدu")
        u.silence(60)
        u.say("ءiنaهU")
        second = { it.replace("شi", "شa") }
        assertEquals(Answer.UNSURE, u.ask(x, "لaشaدIد", after = null, ends = true)!!.answer)
    }

    @Test
    fun `a word is not heard again before its place is settled`() {
        val s = Session()
        s.say("قaد")
        val w = s.say("قaلa")
        s.say("لAهu")
        s.ask(w, "قAلa", settled = false)
        assertEquals(0, again)
    }

    @Test
    fun `going back to take up the meaning is no mistake`() {
        val s = Session()
        s.say("صaلAتa")
        val w = s.say("وaيuقIمU")
        s.say("صaلAتa")
        assertEquals(Answer.WRONG, s.ask(w, "وaيuءتU")!!.answer)
        assertEquals(Answer.UNSURE, s.ask(w, "وaيuءتU", earlier = listOf("حuنaفAءa", "وaيuقIمU", "صaلAتa"))!!.answer)
    }

    @Test
    fun `nor is the first half of a word said again`() {
        // 98:5, back to وَيُقِيمُوا۟ where وَيُؤْتُوا۟ was next.
        val before = listOf("حuنaفAءa", "وaيuقIمU", "صaلAتa")
        val s = Session()
        s.say("صaلAتa")
        val w = s.say("وaيu")
        s.say("قIمU")
        assertEquals(Answer.UNSURE, s.ask(w, "وaيuءت", after = NO, earlier = before)!!.answer)
        assertEquals("nobody said it before", Answer.WRONG, s.ask(w, "وaيuءت", after = NO)!!.answer)
        // What follows is the next word: this one was broken off, not that one begun.
        val t = Session()
        t.say("صaلAتa")
        val v = t.say("وaيu")
        t.say("زaكA")
        assertEquals(Answer.WRONG, t.ask(v, "وaيuءت", earlier = before)!!.answer)
    }

    @Test
    fun `nor is any piece of what was said before`() {
        // 2:29, back to فَسَوَّىٰهُنَّ سَبْعَ. What was taken for وَهُوَ is its second half.
        val before = listOf("فaسaوAهuنa", "سaبعa", "سaمAوAتi")
        val s = Session()
        s.say("سaمAوAتi")
        s.say("فaسa")
        val w = s.say("وAهuنa")
        s.say("سaبعaسaمAوAتi")
        assertEquals(Answer.UNSURE, s.ask(w, "وaهuوa", earlier = before)!!.answer)
        assertEquals("nobody said it before", Answer.WRONG, s.ask(w, "وaهuوa")!!.answer)
        // 2:39, back to أُو۟لَٰٓئِكَ. A sound was heard before it, and only the listener knows better.
        val t = Session()
        t.say("نAرi")
        val v = t.say("ءu", heard = "هءu")
        t.say("لAءiكaءaصحAبu")
        second = { it }
        assertEquals(Answer.UNSURE, t.ask(v, "هuم", earlier = listOf("ءuلAءiكa", "ءaصحAبu", "نAرi"))!!.answer)
        // 36:36, back to مِمَّا where وَمِنْ was next, and here the recogniser is the one who knows.
        val q = Session()
        q.say("لءaرضu")
        val z = q.say("مiن", heard = "مi")
        q.say("مAتuںبiتu")
        assertEquals(Answer.UNSURE, q.ask(z, "وaمiن", earlier = listOf("مiمA", "تuںبiتu", "لءaرضu"))!!.answer)
        // Back to أُو۟لَٰٓئِكَ again, and the first time its madd was not heard.
        val p = Session()
        p.say("نAرi")
        val m = p.say("ءu")
        p.say("لAءiكaءaصحAبu", heard = "لaءiكaءaصحAبu")
        assertEquals(Answer.UNSURE, p.ask(m, "هuم", earlier = listOf("ءuلAءiكa", "ءaصحAبu", "نAرi"))!!.answer)
        p.witness.forget()
        assertEquals("nobody said it before", Answer.WRONG, p.ask(m, "هuم")!!.answer)
        // 67:5, back to وَجَعَلْنَـٰهَا. A piece as long as this needs nothing after it.
        val l = Session()
        l.say("طIنi")
        val n = l.say("وaجaعaلنA")
        l.say("هرuجUمa")
        assertEquals(Answer.UNSURE, l.ask(n, "وaءaعتaدنA", earlier = listOf("وaجaعaلنAهA", "رuجUمa", "لiشaيAطIنi"))!!.answer)
        // 109:5 says again what 109:3 said. A slip there is not the first of the two misheard.
        val r = Session()
        r.say("ءaںتuم")
        val y = r.say("عAبuدUنa")
        r.say("مAءaعبuد")
        val first = listOf("ءaںتuم", "عAبiدUنa", "مA", "ءaعبuد", "وaلA", "ءaںتuم")
        assertEquals(Answer.WRONG, r.ask(y, "عAبiدUنa", earlier = first)!!.answer)
        assertEquals("one that this word is not", Answer.UNSURE, r.ask(y, "قAءiمUنa", earlier = first)!!.answer)
        // A slip with the right words after it is not from before, however alike the two are.
        val u = Session()
        u.say("ءiنa")
        val x = u.say("مiعa")
        u.say("لعuسرiيuسرA")
        assertEquals(Answer.WRONG, u.ask(x, "مaعa", earlier = listOf("فaءiنa", "مaعa", "لعuسرi", "يuسرA", "ءiنa"))!!.answer)
    }

    @Test
    fun `a sound too many belongs to nobody while the word beside it was not heard`() {
        // 104:7, عَلَى ٱلْأَفْـِٔدَةِ. Its lam is the next word's, whatever became of that word.
        val s = Session()
        s.say("تaطaلiعu")
        val w = s.say("عaلaل")
        s.say("ءaفءiدaه")
        assertEquals(Answer.WAIT, s.ask(w, "عaلa", "عaلA", after = YES)!!.answer)
        assertEquals(Answer.WAIT, s.ask(w, "عaلa", "عaلA", after = YES, settled = false, silent = true)!!.answer)
        assertEquals("with both neighbours whole it was added", Answer.WRONG, s.ask(w, "عaلa", "عaلA")!!.answer)
        // At its beginning the word before is the one that has to have been heard.
        val t = Session()
        t.say("مiں")
        val v = t.say("تكiتAبi")
        t.say("لAهu")
        assertEquals(Answer.WAIT, t.ask(v, "كiتAبi", before = YES)!!.answer)
        assertEquals(Answer.WRONG, t.ask(v, "كiتAبi")!!.answer)
    }

    @Test
    fun `another word is one only between its neighbours`() {
        val s = Session()
        s.say("هuوa")
        val w = s.say("سaمIع")
        s.say("عaلIم")
        assertEquals(Answer.WRONG, s.ask(w, "حaكUر")!!.answer)
        val o = Session().let { it.say("هuوa"); val v = it.say("سaمIع"); it.say("عaلIم"); it.ask(v, "حaكUر", after = NO) }!!
        assertEquals("what has nothing in common with it was heard in the wrong place", Answer.UNSURE, o.answer)
    }

    @Test
    fun `a word with neither neighbour beside it is out of place`() {
        // 67:8. The أَلَمْ of the text was looked for in the سَأَلَهُمْ that was said.
        val s = Session()
        s.say("سa")
        val w = s.say("ءaلaهuم")
        s.say("خaزaنaتuهA")
        assertEquals(Answer.WAIT, s.ask(w, "ءaلaم", before = NO, after = NO)!!.answer)
        assertEquals("with half of one", Answer.WAIT, s.ask(w, "ءaلaم", before = NO, after = YES)!!.answer)
        assertEquals("or of the other", Answer.WAIT, s.ask(w, "ءaلaم", before = YES, after = NO)!!.answer)
        assertEquals(Answer.WRONG, s.ask(w, "ءaلaم", before = NO)!!.answer)
        assertEquals("two halves", Answer.WRONG, s.ask(w, "ءaلaم", before = YES, after = YES)!!.answer)
    }

    @Test
    fun `a word left out`() {
        val s = Session()
        s.say("قuل")
        s.say("لAهu")
        val gone = 2..1
        val o = s.ask(gone, "هuوa")!!
        assertEquals(Answer.WRONG, o.answer)
        assertEquals("", o.said)
        // The recogniser missed it, but it is in the audio.
        val t = Session()
        t.say("قuل")
        t.say("هuوa", heard = "")
        t.say("لAهu")
        assertEquals(Answer.RIGHT, t.ask(2..1, "هuوa")!!.answer)
    }

    @Test
    fun `audio that is gone cannot tell`() {
        val s = Session()
        s.say("قaد")
        val w = s.say("قaلa")
        s.say("لAهu")
        s.silence(50 * Witness.SECONDS)
        val o = s.ask(w, "قAلa")!!
        assertEquals(Answer.UNSURE, o.answer)
        assertNull(o.weight)
        assertEquals(0, asked)
    }

    @Test
    fun `a few words a round`() {
        val s = Session()
        s.say("قaد")
        val w = s.say("قaلa")
        s.say("لAهu")
        fun round(words: IntRange = 1..6, silent: Boolean = false) = words.map { n ->
            s.witness.ask(Witness.Word("w$n", listOf("قAلa")), s.sounds, { s.at[it] }, Place(w, true, true, WHOLE, WHOLE), silent)!!.answer
        }.count { it == Answer.WRONG }.also { s.witness.newRound() }
        assertEquals("one is heard again, and that takes longest", listOf(1, 2, 3), listOf(round(4..6), round(), round()))
        assertEquals(6, asked)
        assertEquals(3, again)
        assertEquals("in a silence there is time for all", 6, round(silent = true))
    }

    private companion object {
        const val MOMENT = 320
    }
}
