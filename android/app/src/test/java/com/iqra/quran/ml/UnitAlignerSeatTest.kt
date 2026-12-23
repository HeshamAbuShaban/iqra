package com.iqra.quran.ml

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * The three kernels a verdict and a position are read from, executed by CI.
 *
 * Units are small ints and each is its own letter unless a test says otherwise.
 * `noise` is a sound that belongs to nobody.
 */
class UnitAlignerSeatTest {

    private fun seat(qry: IntArray, ref: IntArray) = UnitAligner.seat(qry, ref, qry, ref)

    private fun matched(qry: IntArray, ref: IntArray) =
        seat(qry, ref).withIndex().count { (j, q) -> q >= 0 && qry[q] == ref[j] }

    private val noise = 90

    // ---- a word is said in one place ----------------------------------------

    @Test
    fun `a missing sound is not borrowed from the next ayah`() {
        // The ayah is 1..5 and its 5 was not heard. Ten sounds later the next
        // ayah says a 5. The lock's alignment takes it; a verdict must not.
        val ref = intArrayOf(1, 2, 3, 4, 5)
        val qry = intArrayOf(1, 2, 3, 4) + IntArray(10) { noise + it } + intArrayOf(5)
        assertEquals("the lock's alignment borrows it", 14, UnitAligner.refToQuery(qry, ref)[4])
        assertArrayEquals(intArrayOf(0, 1, 2, 3, -1), seat(qry, ref))
    }

    @Test
    fun `nor from the ayah before`() {
        val ref = intArrayOf(1, 2, 3, 4, 5)
        val qry = intArrayOf(1) + IntArray(10) { noise + it } + intArrayOf(2, 3, 4, 5)
        assertArrayEquals(intArrayOf(-1, 11, 12, 13, 14), seat(qry, ref))
    }

    @Test
    fun `a sound or two in between does not break a word`() {
        val ref = intArrayOf(1, 2, 3, 4)
        assertArrayEquals(intArrayOf(0, 1, 3, 4), seat(intArrayOf(1, 2, noise, 3, 4), ref))
        assertArrayEquals(intArrayOf(0, 1, 4, 5), seat(intArrayOf(1, 2, noise, noise + 1, 3, 4), ref))
    }

    @Test
    fun `a long interruption is crossed when the ayah goes on after it`() {
        // A cough, a restart, a word to someone: more than one sound waits on the
        // far side, so the leap is worth it.
        val ref = IntArray(12) { it + 1 }
        val qry = IntArray(6) { it + 1 } + IntArray(25) { noise + it } + IntArray(6) { it + 7 }
        assertEquals(12, matched(qry, ref))
    }

    @Test
    fun `sounds before and after the ayah cost nothing`() {
        val ref = intArrayOf(1, 2, 3)
        val qry = IntArray(40) { noise + it } + ref + IntArray(40) { noise + it }
        assertArrayEquals(intArrayOf(40, 41, 42), seat(qry, ref))
    }

    @Test
    fun `what has not been said yet is not looked for in what was`() {
        // 9 is the fourth unit and the last. Only the first four were said.
        val ref = intArrayOf(1, 2, 3, 9, 4, 5, 6, 7, 9)
        assertArrayEquals(intArrayOf(0, 1, 2, 3, -1, -1, -1, -1, -1), seat(intArrayOf(1, 2, 3, 9), ref))
        // Nor when a sound was misheard as one that only comes much later.
        val long = IntArray(17) { it + 1 }
        assertEquals(-1, seat(intArrayOf(1, 2, 3, 17), long)[16])
        // Once the end is said it is found, whatever was left out before it.
        assertArrayEquals(intArrayOf(0, 1, 2, 3, -1, -1, 4, 5, 6), seat(intArrayOf(1, 2, 3, 9, 6, 7, 9), ref))
    }

    // ---- what a verdict needs to see ------------------------------------------

    @Test
    fun `a wrong sound in the word is seated on what was said`() {
        val ref = intArrayOf(1, 2, 3, 4, 5)
        val out = seat(intArrayOf(1, 2, noise, 4, 5), ref)
        assertArrayEquals(intArrayOf(0, 1, 2, 3, 4), out)
    }

    @Test
    fun `a skipped word takes no sound from its neighbours`() {
        // 1 2 3 | 4 5 6 | 7 8 9, the middle word left out.
        val ref = IntArray(9) { it + 1 }
        val out = seat(intArrayOf(1, 2, 3, 7, 8, 9), ref)
        assertArrayEquals(intArrayOf(0, 1, 2, -1, -1, -1, 3, 4, 5), out)
    }

    @Test
    fun `a missing last sound is missing, not contradicted by what follows`() {
        val ref = intArrayOf(1, 2, 3)
        assertArrayEquals(intArrayOf(0, 1, -1), seat(intArrayOf(1, 2, noise), ref))
    }

    @Test
    fun `the same letter with another vowel is paired, not reported missing`() {
        // Units 1 and 11 are two forms of one letter, at the start of a word.
        val ref = intArrayOf(1, 2, 3)
        val qry = intArrayOf(noise, 11, 2, 3)
        val letters = { u: IntArray -> IntArray(u.size) { u[it] % 10 + if (u[it] >= noise) 1000 else 0 } }
        assertArrayEquals(intArrayOf(1, 2, 3), UnitAligner.seat(qry, ref, letters(qry), letters(ref)))
        // Without the letter it would be: the tie goes to "not heard".
        assertArrayEquals(intArrayOf(-1, 2, 3), seat(qry, ref))
    }

    @Test
    fun `nothing in, nothing out`() {
        assertArrayEquals(intArrayOf(), seat(intArrayOf(1, 2), intArrayOf()))
        assertArrayEquals(intArrayOf(-1, -1), seat(intArrayOf(), intArrayOf(1, 2)))
        assertArrayEquals(intArrayOf(-1, -1), seat(intArrayOf(noise), intArrayOf(1, 2)))
    }

    /** The score a seating earns, by the costs written in the kernel. */
    private fun score(out: IntArray, qry: IntArray, ref: IntArray): Int {
        var total = 0
        var last = -1
        for (j in ref.indices) {
            if (out[j] < 0) { total -= 2; continue }
            if (last >= 0) {
                val extra = out[j] - last - 1
                if (extra > 0) total += maxOf(-2 * extra, -7)
            }
            total += if (qry[out[j]] == ref[j]) 4 else -2
            last = out[j]
        }
        return total
    }

    /** Every seating there is, for shapes small enough to try them all. */
    private fun bestByHand(qry: IntArray, ref: IntArray): Int {
        val out = IntArray(ref.size) { -1 }
        var best = Int.MIN_VALUE
        fun go(j: Int, from: Int) {
            if (j == ref.size) { best = maxOf(best, score(out, qry, ref)); return }
            out[j] = -1
            go(j + 1, from)
            for (q in from until qry.size) { out[j] = q; go(j + 1, q + 1) }
            out[j] = -1
        }
        go(0, 0)
        return best
    }

    private fun check(qry: IntArray, ref: IntArray) {
        val out = seat(qry, ref)
        val used = out.filter { it >= 0 }
        assertTrue("in order, each sound once", used.zipWithNext().all { (a, b) -> a < b })
        assertEquals("${qry.toList()} on ${ref.toList()} gave ${out.toList()}",
            bestByHand(qry, ref), score(out, qry, ref))
    }

    @Test
    fun `it finds the best seating there is`() {
        // A traceback that reads the wrong cell still returns a plausible path.
        // Against every possible seating, on shapes full of ties, it cannot hide.
        val rng = Random(20261221)
        repeat(1500) {
            check(IntArray(rng.nextInt(1, 10)) { rng.nextInt(1, 4) },
                IntArray(rng.nextInt(1, 6)) { rng.nextInt(1, 4) })
        }
    }

    @Test
    fun `also across an interruption full of familiar sounds`() {
        // Long enough to be worth a leap, and made of the ayah's own units, so
        // every cell on the way over has a better-looking way out.
        val rng = Random(20261222)
        repeat(300) {
            val ref = IntArray(6) { rng.nextInt(1, 5) }
            val between = IntArray(rng.nextInt(4, 7)) { rng.nextInt(1, 5) }
            check(ref.copyOf(3) + between + ref.copyOfRange(3, 6), ref)
        }
    }

    // ---- where an ayah ended ----------------------------------------------------

    @Test
    fun `an ayah ends at its last sound, not at the end of what was heard`() {
        val ref = intArrayOf(1, 2, 3, 4)
        assertEquals(4, UnitAligner.endOf(intArrayOf(1, 2, 3, 4), ref))
        // The next ayah has begun, and happens to repeat the last sound.
        assertEquals(4, UnitAligner.endOf(intArrayOf(1, 2, 3, 4, 7, 8, 4, 9), ref))
    }

    @Test
    fun `what came before the ayah does not move its end`() {
        // Charging for the rest of the previous ayah makes a stray early match
        // cheaper than the real one, and the end lands in the wrong ayah. That
        // version cut correct verdicts from 91% to 52% in simulation.
        val ref = IntArray(8) { it + 1 }
        val before = intArrayOf(1, 2) + IntArray(12) { noise + it }
        assertEquals(before.size + 8, UnitAligner.endOf(before + ref, ref))
    }

    @Test
    fun `half an ayah ends where the reciter has got to`() {
        val ref = IntArray(10) { it + 1 }
        assertEquals(3 + 6, UnitAligner.endOf(intArrayOf(noise, noise, noise) + ref.copyOf(6), ref))
        assertEquals("nothing of it was heard", 0, UnitAligner.endOf(IntArray(5) { noise }, ref))
    }

    // ---- where the voice is -------------------------------------------------------

    private fun place(tail: IntArray, text: IntArray): Int {
        val cost = UnitAligner.locate(tail, text)
        assertEquals(text.size + 1, cost.size)
        return cost.indices.minByOrNull { cost[it] }!!
    }

    @Test
    fun `the last sounds name their place in the text`() {
        val rng = Random(5)
        val text = IntArray(400) { rng.nextInt(1, 40) }
        for (end in 32..400 step 23) {
            assertEquals(end, place(text.copyOfRange(end - 32, end), text))
        }
    }

    @Test
    fun `and still do when some were misheard, missed or added`() {
        val rng = Random(6)
        val text = IntArray(400) { rng.nextInt(1, 40) }
        for (end in 40..400 step 17) {
            val said = text.copyOfRange(end - 32, end).toMutableList()
            said[5] = noise
            said.removeAt(12)
            said.add(20, noise + 1)
            assertTrue(kotlin.math.abs(place(said.toIntArray(), text) - end) <= 1)
        }
    }

    @Test
    fun `a repeated phrase is as good in both places`() {
        // The caller needs to see the tie: it is what keeps a refrain from
        // moving the lock.
        val phrase = IntArray(20) { it + 1 }
        val text = phrase + IntArray(30) { noise + it } + phrase
        val cost = UnitAligner.locate(phrase, text)
        assertEquals(0, cost[20])
        assertEquals(0, cost[70])
        assertTrue(cost[45] > 10)
    }
}
