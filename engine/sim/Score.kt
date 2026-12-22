import com.iqra.quran.ml.PhonemeMapper
import com.iqra.quran.ml.UnitAligner
import com.iqra.quran.ui.PracticeViewModel
import java.io.File
import java.util.Random
import java.util.TreeMap
import org.json.JSONObject
import sim.Clock
import sim.Room
import sim.Sound

/**
 * What the recognizer makes of each expected unit, learned from the device records:
 * how often it hears it, misses it, or hears something else, and what.
 *
 * Learned from alignment, so a reciter's own slips are in it as well. Drawn
 * independently for each unit, which real mishearings are not: they come in runs. So
 * the RATES are the phone's, and the pattern is more even than life.
 */
class Hearing(
    private val heard: Map<String, List<Pair<String, Int>>>,
    private val extra: List<Pair<String, Int>>,
    private val extraRate: Double,
) {
    val units: List<String> = heard.keys.sorted()

    fun of(unit: String, r: Random): String = heard[unit]?.let { draw(it, r) } ?: unit
    fun extra(r: Random): String? = if (r.nextDouble() < extraRate) draw(extra, r) else null

    private fun draw(from: List<Pair<String, Int>>, r: Random): String {
        var n = r.nextInt(from.sumOf { it.second })
        for ((unit, count) in from) {
            n -= count
            if (n < 0) return unit
        }
        return from.last().first
    }
}

private val canonical = Class.forName("com.iqra.quran.ml.PhonemeMapperKt")
    .getDeclaredMethod("canonicalId", String::class.java).also { it.isAccessible = true }

/** The app's own idea of "the same sound". */
fun sameAs(unit: String) = canonical.invoke(null, unit) as String

fun learnHearing(): Hearing {
    val heard = HashMap<String, HashMap<String, Int>>()
    val extra = HashMap<String, Int>()
    var units = 0
    var right = 0
    var missed = 0
    val records = File(System.getProperty("sim.records")).listFiles { _, n -> n.endsWith(".json") }!!.sorted()
    for (f in records) {
        val r = JSONObject(f.readText())
        val surah = r.optInt("surahNow")
        if (r.optInt("surahStart") != surah) continue
        val said = r.getJSONArray("emissions").let { a -> List(a.length()) { a.optString(it) } }
        val reached = r.getJSONObject("arrivals").keys().asSequence().map { it.split(":").map(String::toInt) }
            .filter { it[0] == surah }.map { it[1] }.toList()
        if (said.size < 300 || reached.isEmpty()) continue
        val frames = r.getJSONArray("frames")
        val from = minOf(reached.min(), (0 until frames.length()).minOf { frames.getJSONObject(it).getInt("lock") })
        val expected = (from..reached.max()).flatMap { PhonemeMapper.expected(surah, it)?.units.orEmpty() }
        val ids = HashMap<String, Int>()
        fun id(u: String) = ids.getOrPut(sameAs(u)) { ids.size }
        val ref = IntArray(expected.size) { id(expected[it]) }
        val qry = IntArray(said.size) { id(said[it]) }
        val at = UnitAligner.refToQuery(qry, ref)
        fun count(u: String, h: String) {
            heard.getOrPut(u) { HashMap() }.merge(h, 1, Int::plus)
            units++
        }
        var last = -1
        var j = 0
        while (j < ref.size) {
            if (at[j] < 0) {
                // A long run is a passage left out or repeated, not a mishearing.
                var k = j
                while (k < ref.size && at[k] < 0) k++
                if (k - j <= 3) for (x in j until k) { count(expected[x], ""); missed++ }
                j = k
                continue
            }
            if (last >= 0 && at[j] - last - 1 in 1..3) {
                for (x in last + 1 until at[j]) extra.merge(said[x], 1, Int::plus)
            }
            last = at[j]
            count(expected[j], said[last])
            if (qry[last] == ref[j]) right++
            j++
        }
    }
    println("hearing, from the device records: %d units, right %.1f%%, missed %.1f%%, mistaken %.1f%%, added %.1f%%"
        .format(units, 100.0 * right / units, 100.0 * missed / units,
            100.0 * (units - right - missed) / units, 100.0 * extra.values.sum() / units))
    fun sorted(m: Map<String, Int>) = m.entries.map { it.key to it.value }.sortedBy { it.first }
    return Hearing(heard.mapValues { sorted(it.value) }, sorted(extra), extra.values.sum().toDouble() / units)
}

/** What was really done with a word, and when. */
class Said(val key: String, val how: How, val from: Long, val to: Long, val heardCleanly: Boolean)
enum class How { RIGHT, WRONG, LEFT_OUT }

/**
 * Recite [ayat] into [out], starting at [start].
 *
 * [mistakes] scales what goes wrong on purpose. At 1, of a hundred words: 1.5 are left
 * out, 2.5 said with another sound, 1.2 followed by going back a few words, 3 by a pause.
 */
fun recite(
    surah: Int, ayat: IntRange, start: Long, hearing: Hearing, r: Random,
    msPerSound: Int, mistakes: Double, out: MutableList<Sound>,
): List<Said> {
    val said = ArrayList<Said>()
    val others = hearing.units.filter { it.length == 2 && sameAs(it) == it }
    var t = start
    var clean = true
    fun sound(unit: String) {
        val h = hearing.of(unit, r)
        if (h.isNotEmpty()) out.add(Sound(t, h))
        if (h.isEmpty() || sameAs(h) != sameAs(unit)) clean = false
        t += (msPerSound * (0.75 + r.nextDouble() * 0.5)).toLong()
        hearing.extra(r)?.let { out.add(Sound(t - msPerSound / 3, it)) }
    }
    for (a in ayat) {
        val text = ayah(surah, a)
        val words = (0 until text.wordCount).map { w -> text.units.filterIndexed { i, _ -> text.unitWord[i] == w } }
        var w = 0
        var again = 0        // words of a repetition still to say
        while (w < words.size) {
            val key = "$surah:$a:${w + 1}"
            val fresh = again == 0
            val chance = r.nextDouble()
            val from = t
            clean = true
            if (fresh && chance < 0.015 * mistakes) {
                said.add(Said(key, How.LEFT_OUT, from, from, false))
                w++
                continue
            }
            if (fresh && chance < 0.040 * mistakes && words[w].size >= 3) {
                val own = words[w].map(::sameAs)
                val units = words[w].toMutableList()
                units[1 + r.nextInt(units.size - 1)] = others.filter { sameAs(it) !in own }.let { it[r.nextInt(it.size)] }
                units.forEach(::sound)
                said.add(Said(key, How.WRONG, from, t, false))
                w++
                continue
            }
            words[w].forEach(::sound)
            if (fresh) said.add(Said(key, How.RIGHT, from, t, clean)) else again--
            if (mistakes > 0 && fresh && w >= 4 && r.nextDouble() < 0.012) {
                again = 3 + r.nextInt(2)
                w -= again - 1
                t += 700 + if (r.nextBoolean()) 900 else 0
                continue
            }
            if (mistakes > 0 && r.nextDouble() < 0.03) t += 600 + r.nextInt(1800)
            w++
        }
        t += 350 + r.nextInt(900)
    }
    return said
}

/** Recite passages with known mistakes, and score every verdict against what was said. */
fun score(args: List<String>) {
    val ms = args[0].toInt()
    val mistakes = args[1].toDouble()
    val hearing = learnHearing()
    val table = TreeMap<String, TreeMap<String, Int>>()
    val wait = ArrayList<Long>()
    var looks = 0
    var near = 0
    var arrived = 0
    var runs = 0
    for (passage in args.drop(3)) for (seed in 0 until args[2].toInt()) {
        val p = passage.split(":", "-").map(String::toInt)
        val vm = openApp()
        val ayat = if (p.size == 3) p[1]..p[2] else 1..lastAyah(vm, p[0])
        val sounds = ArrayList<Sound>()
        val began = Clock.now
        val said = recite(p[0], ayat, began + 3000, hearing, Random(1000L * p[0] + seed), ms, mistakes, sounds)
        Room.load(sounds)
        val order = said.withIndex().associate { it.value.key to it.index }
        vm.startRecite(vm.pageOfVerse(p[0], ayat.first)!!, p[0] to ayat.first)
        while (Clock.now < sounds.maxOf { it.at } + 4000) {
            Clock.run(300)
            // The marker cannot know a sound before the recognizer reports it.
            val heardBy = Clock.now - 700
            val at = said.indexOfLast { it.how != How.LEFT_OUT && it.from <= heardBy }
            if (at < 0 || heardBy - said[at].to > 1200) continue
            looks++
            val marker = vm.currentKey.value?.let { order[it] } ?: continue
            if (kotlin.math.abs(marker - at) <= 1) near++
        }
        vm.stopRecite()
        Clock.run(500)
        val record = lastRecord()
        val words = record.getJSONArray("words")
        val rows = (0 until words.length()).map { words.getJSONObject(it) }.associateBy { it.getString("key") }
        for (w in said) {
            val row = rows[w.key]
            val verdict = row?.getString("st") ?: "UNKNOWN"
            val kinds = when {
                w.how == How.LEFT_OUT -> listOf("left out")
                w.how == How.WRONG -> listOf("said wrong")
                w.heardCleanly -> listOf("said right", "  heard cleanly")
                else -> listOf("said right", "  misheard")
            }
            for (k in kinds) table.getOrPut(k) { TreeMap() }.merge(verdict, 1, Int::plus)
            if (w.how == How.RIGHT && verdict == "CORRECT") wait.add(row!!.getLong("wt") + began - w.to)
        }
        runs++
        if (record.getInt("lockNow") == ayat.last || record.getInt("surahNow") == p[0] + 1) arrived++
        vm.clear()
    }
    println("%-18s %7s  %8s %8s %8s %9s".format("what was done", "words", "CORRECT", "WRONG", "SKIPPED", "UNKNOWN"))
    for (k in listOf("said right", "  heard cleanly", "  misheard", "said wrong", "left out")) {
        val m = table[k] ?: continue
        val n = m.values.sum()
        fun share(v: String) = "%.2f%%".format(100.0 * (m[v] ?: 0) / n)
        println("%-18s %7d  %8s %8s %8s %9s".format(k, n, share("CORRECT"), share("WRONG"), share("SKIPPED"), share("UNKNOWN")))
    }
    wait.sort()
    println("colour after the word: median %d ms, slowest tenth %d ms".format(wait[wait.size / 2], wait[wait.size * 9 / 10]))
    println("marker within a word of the voice: %.1f%%".format(100.0 * near / looks))
    println("ended on the ayah the reciter ended on: %d of %d".format(arrived, runs))
}

/**
 * Surah to surah. A chain has to be followed to its end; a single surah has to be the
 * end, whatever is said after it.
 */
fun chain(args: List<String>) {
    val ms = args[0].toInt()
    val hearing = learnHearing()
    val basmala = ayah(1, 1).units
    val closing = "صَ دَ قَ للَ اا هُ ل عَ ظِ ۦۦۦۦ م سُ بڇ حَ اا نَ كَ للَ اا هُ ممممَ وَ بِ حَ م دِ كَ".split(" ")
    val opening = "ءَ عُ ۥۥ ذُ بِ للَ اا هِ مِ نَ ششَ ي طَ اا نِ ررَ جِ ۦۦۦۦ م".split(" ")
    val score = HashMap<Boolean, IntArray>()
    val lost = ArrayList<String>()
    for (spec in args.drop(2)) for (seed in 0 until args[1].toInt()) for (phrases in listOf(false, true)) for (after in listOf(false, true)) {
        val surahs = spec.split("+").map(String::toInt)
        val r = Random(77L * seed + spec.hashCode() + (if (phrases) 1 else 0) + if (after) 2 else 0)
        val vm = openApp()
        val sounds = ArrayList<Sound>()
        var t = Clock.now + 3000
        fun phrase(units: List<String>) {
            for (u in units) {
                hearing.of(u, r).takeIf { it.isNotEmpty() }?.let { sounds.add(Sound(t, it)) }
                t += ms
            }
            t += 500
        }
        if (phrases) phrase(opening)
        for (s in surahs) {
            if (phrases && s != 1) phrase(basmala)
            t = recite(s, 1..lastAyah(vm, s), t, hearing, r, ms, 0.0, sounds).last().to + 600
        }
        if (after) phrase(closing)
        Room.load(sounds)
        vm.startRecite(vm.pageOfVerse(surahs[0], 1)!!, surahs[0] to 1)
        Clock.runUntil(t + 5000)
        vm.stopRecite()
        Clock.run(500)
        val record = lastRecord()
        val end = record.getInt("surahNow") to record.getInt("lockNow")
        val good = end == surahs.last() to lastAyah(vm, surahs.last())
        val n = score.getOrPut(surahs.size > 1) { IntArray(2) }
        n[0]++
        if (good) n[1]++ else lost.add("$spec ended at ${end.first}:${end.second}")
        vm.clear()
    }
    score[true]?.let { println("chains followed to the end: ${it[1]} of ${it[0]}") }
    score[false]?.let { println("single surahs that stayed the end: ${it[1]} of ${it[0]}") }
    if (lost.isNotEmpty()) println("not: " + lost.joinToString(", "))
}
