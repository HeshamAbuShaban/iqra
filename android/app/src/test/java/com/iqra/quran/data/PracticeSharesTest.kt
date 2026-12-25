package com.iqra.quran.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The history's sums, executed by CI. */
class PracticeSharesTest {

    private fun share(
        at: Long,
        day: Long = at,
        correct: Int = 10,
        wrong: Int = 0,
        unknown: Int = 0,
        missed: List<String> = emptyList(),
        recovered: List<String> = emptyList(),
        surahs: Map<Int, IntArray> = mapOf(67 to intArrayOf(correct, wrong, 0, unknown)),
        reached: Map<Int, IntArray> = emptyMap(),
        perAyah: Map<String, IntArray>? = null,
    ) = SessionShare(
        flushedAt = at, startedAt = at, dayKey = day,
        correct = correct, wrong = wrong, skipped = 0, unknown = unknown,
        ayat = 1, letters = 0L, ayatDone = 0, wpm = 90.0, durationSec = 60, surah = 67,
        surahs = surahs, reached = reached, missed = missed, recovered = recovered,
        perAyah = perAyah,
    )

    private val word = "67:15:9"
    private val ayah = "67:15"

    /** [correct] and [wrong] of one ayah as a share carries them. */
    private fun pa(correct: Int, wrong: Int = 0, skipped: Int = 0, unknown: Int = 0) =
        intArrayOf(correct, wrong, skipped, unknown)

    @Test
    fun `a miss is counted once for each session it was missed in`() {
        val list = PracticeShares.toWorkOn(listOf(
            share(1, missed = listOf(word, "67:2:5")),
            share(2, missed = listOf(word)),
            share(3, unknown = 40),
        ))
        assertEquals(listOf(word to 2, "67:2:5" to 1), list.map { it.key to it.times })
        assertEquals("when it was last missed", 2L, list[0].lastAt)
    }

    @Test
    fun `a word leaves the list after two clean recitations`() {
        val once = listOf(share(1, missed = listOf(word)), share(2, recovered = listOf(word)))
        assertEquals(1, PracticeShares.toWorkOn(once).single().cleanSince)
        assertTrue(PracticeShares.toWorkOn(once + share(3, recovered = listOf(word))).isEmpty())
    }

    @Test
    fun `and comes back when it is missed again`() {
        val list = PracticeShares.toWorkOn(listOf(
            share(1, missed = listOf(word)),
            share(2, recovered = listOf(word)),
            share(3, recovered = listOf(word)),
            share(4, missed = listOf(word)),
        ))
        assertEquals(2, list.single().times)
        assertEquals("what came before the miss is not a recovery from it", 0, list.single().cleanSince)
    }

    @Test
    fun `the order sessions are read in changes nothing`() {
        val shares = listOf(
            share(1, missed = listOf(word)), share(2, recovered = listOf(word)),
            share(3, missed = listOf(word, "67:1:1")), share(4, recovered = listOf(word)),
        )
        val want = PracticeShares.toWorkOn(shares).map { listOf(it.key, it.times, it.lastAt, it.cleanSince) }
        assertEquals(want, PracticeShares.toWorkOn(shares.reversed())
            .map { listOf(it.key, it.times, it.lastAt, it.cleanSince) })
    }

    @Test
    fun `an old miss presses harder than a fresh one, and a clean recitation eases it`() {
        val fresh = PracticeShares.urgency(3, 0, 0)
        assertEquals(3f, fresh, 0.001f)
        assertTrue(PracticeShares.urgency(3, 60, 0) > PracticeShares.urgency(4, 0, 0))
        assertEquals(PracticeShares.urgency(3, 60, 0) / 2, PracticeShares.urgency(3, 60, 1), 0.001f)
    }

    @Test
    fun `opening the screen is not a day of practice`() {
        val shares = listOf(share(20261219), share(20261220, correct = 0, unknown = 30), share(20261221))
        assertEquals(listOf(20261219L, 20261221L), PracticeShares.days(shares))
        // A session of nothing but mistakes is practice.
        assertEquals(1, PracticeShares.days(listOf(share(20261221, correct = 0, wrong = 4))).size)
    }

    @Test
    fun `ayat reached are counted once however often they are recited`() {
        val shares = listOf(
            share(1, reached = mapOf(2 to intArrayOf(255, 255))),
            share(2, reached = mapOf(2 to intArrayOf(255, 257), 3 to intArrayOf(1, 9))),
            share(3, reached = mapOf(2 to intArrayOf(1, 5, 256, 256))),
        )
        assertEquals(8, PracticeShares.reached(shares, 2))
        assertEquals(9, PracticeShares.reached(shares, 3))
        assertEquals(0, PracticeShares.reached(shares, 114))
    }

    @Test
    fun `runs of ayat`() {
        assertArrayEquals(intArrayOf(3, 5, 9, 9), PracticeShares.runs(listOf(5, 3, 4, 9, 4)))
        assertArrayEquals(intArrayOf(), PracticeShares.runs(emptyList()))
    }

    @Test
    fun `a surah's figures are the sum of its sessions`() {
        val by = PracticeShares.bySurah(listOf(
            share(1, surahs = mapOf(67 to intArrayOf(10, 2, 1, 3), 68 to intArrayOf(4, 0, 0, 0))),
            share(2, surahs = mapOf(67 to intArrayOf(5, 1, 0, 0), 68 to intArrayOf(0, 0, 0, 9))),
        ))
        assertArrayEquals(intArrayOf(15, 3, 1, 3, 2), by.getValue(67))
        assertArrayEquals("nothing judged is not a session of it", intArrayOf(4, 0, 0, 9, 1), by.getValue(68))
    }

    // ---- clean passes: the consolidation count ---------------------------

    @Test
    fun `three clean sessions in a row consolidate an ayah`() {
        val streaks = PracticeShares.cleanPasses(listOf(
            share(1, perAyah = mapOf(ayah to pa(15))),
            share(2, perAyah = mapOf(ayah to pa(15))),
            share(3, perAyah = mapOf(ayah to pa(14))),
        ))
        assertEquals(3, streaks.getValue(ayah))
        assertEquals(3, PracticeShares.CONSOLIDATED_AFTER)
        val four = PracticeShares.cleanPasses(listOf(
            share(1, perAyah = mapOf(ayah to pa(15))),
            share(2, perAyah = mapOf(ayah to pa(15))),
            share(3, perAyah = mapOf(ayah to pa(15))),
            share(4, perAyah = mapOf(ayah to pa(15))),
        ))
        assertEquals(4, four.getValue(ayah))
    }

    @Test
    fun `a wrong word breaks the streak, and the next clean session starts at one`() {
        val streaks = PracticeShares.cleanPasses(listOf(
            share(1, perAyah = mapOf(ayah to pa(15))),
            share(2, perAyah = mapOf(ayah to pa(15))),
            share(3, perAyah = mapOf(ayah to pa(12, wrong = 1)), missed = listOf(word)),
            share(4, perAyah = mapOf(ayah to pa(15))),
        ))
        assertEquals("the miss wiped two clean sessions", 1, streaks.getValue(ayah))
    }

    @Test
    fun `a session that never came to the ayah leaves the streak standing`() {
        val streaks = PracticeShares.cleanPasses(listOf(
            share(1, perAyah = mapOf(ayah to pa(15))),
            share(2, perAyah = mapOf(ayah to pa(15))),
            share(3, perAyah = mapOf("67:16" to pa(10))),
            share(4, perAyah = mapOf(ayah to pa(15))),
        ))
        assertEquals(3, streaks.getValue(ayah))
    }

    @Test
    fun `an ayah nothing was decided right of is no evidence at all`() {
        val streaks = PracticeShares.cleanPasses(listOf(
            share(1, perAyah = mapOf(ayah to pa(15))),
            // reached, but every word of it unheard or skipped: not a pass,
            // and not a break either - the record cannot say either way.
            share(2, perAyah = mapOf(ayah to pa(0, skipped = 3, unknown = 12))),
            share(3, perAyah = mapOf(ayah to pa(15))),
        ))
        assertEquals("the silence neither counted nor wiped", 2, streaks.getValue(ayah))
    }

    @Test
    fun `a session that judged nothing at all is not recitation`() {
        val streaks = PracticeShares.cleanPasses(listOf(
            share(1, perAyah = mapOf(ayah to pa(15))),
            share(2, correct = 0, wrong = 0, unknown = 30,
                perAyah = mapOf(ayah to pa(15))),
            share(3, perAyah = mapOf(ayah to pa(15))),
        ))
        assertEquals("the empty session was skipped whole", 2, streaks.getValue(ayah))
    }

    @Test
    fun `a share from before the counts can break a streak but never make one`() {
        val broken = PracticeShares.cleanPasses(listOf(
            share(1, perAyah = mapOf(ayah to pa(15))),
            share(2, perAyah = mapOf(ayah to pa(15))),
            // folded before per-ayah counts existed; its missed list still proves a miss
            share(3, missed = listOf(word)),
            share(4, perAyah = mapOf(ayah to pa(15))),
        ))
        assertEquals(1, broken.getValue(ayah))
        // Reached the ayah but the counts are gone with the record: the chain
        // cannot stand on a session nobody can prove clean.
        val unproven = PracticeShares.cleanPasses(listOf(
            share(1, perAyah = mapOf(ayah to pa(15))),
            share(2, reached = mapOf(67 to intArrayOf(15, 15))),
            share(3, perAyah = mapOf(ayah to pa(15))),
        ))
        assertEquals(1, unproven.getValue(ayah))
        // Cannot even say it came - the oldest folds carry no reached at all:
        // nothing known about it changes nothing: counted, it would be 3;
        // broken, 1. It is 2.
        val unattributable = PracticeShares.cleanPasses(listOf(
            share(1, perAyah = mapOf(ayah to pa(15))),
            share(2),
            share(3, perAyah = mapOf(ayah to pa(15))),
        ))
        assertEquals("neither counted nor broken", 2, unattributable.getValue(ayah))
    }

    @Test
    fun `the order clean passes are read in changes nothing`() {
        val shares = listOf(
            share(1, perAyah = mapOf(ayah to pa(15))),
            share(2, perAyah = mapOf(ayah to pa(13, wrong = 1)), missed = listOf(word)),
            share(3, perAyah = mapOf(ayah to pa(15))),
            share(4, perAyah = mapOf(ayah to pa(15))),
        )
        val want = PracticeShares.cleanPasses(shares)
        assertEquals(want, PracticeShares.cleanPasses(shares.reversed()))
        assertEquals(want, PracticeShares.cleanPasses(shares.shuffled()))
        assertEquals("one miss, then two clean: the streak is two", 2, want.getValue(ayah))
    }
}
