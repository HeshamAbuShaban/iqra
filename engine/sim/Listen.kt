import com.iqra.quran.ml.PhonemeMapper
import com.iqra.quran.ml.SpokenText
import com.iqra.quran.ml.VoiceModel
import com.iqra.quran.ui.ReaderPrefs
import com.k2fsa.sherpa.onnx.Ear
import java.io.File
import java.io.InputStream
import java.util.Random
import java.util.TreeMap
import org.json.JSONObject
import sim.Clock
import sim.Room

private val plainOf = Class.forName("com.iqra.quran.ml.SpokenTextKt")
    .getDeclaredMethod("plainOf", List::class.java).also { it.isAccessible = true }

private fun plainOf(units: List<String>) = plainOf.invoke(null, units) as String

/**
 * The text with some words misprinted. A right recitation of the Quran is then a wrong
 * one of this text, at places we know: real voices making known mistakes.
 */
class Misprint(private val of: SpokenText, private val share: Double, private val seed: Long) : SpokenText {
    /** "surah:ayah:word" -> what is wrong with it. */
    val what = HashMap<String, String>()
    private val ways = HashMap<String, List<List<List<String>>>>()

    override fun load(asset: (String) -> InputStream) = of.load(asset)

    override fun words(surah: Int, ayah: Int): List<List<String>>? {
        ways["$surah:$ayah"]?.let { w -> return w.map { it[0] } }
        val words = of.words(surah, ayah) ?: return null
        val others = of.otherWays(surah, ayah)
        val r = Random(seed * 1_000_003 + surah * 1000 + ayah)
        ways["$surah:$ayah"] = words.indices.map { w ->
            val all = listOf(words[w]) + others.getOrNull(w).orEmpty()
            if (r.nextDouble() >= share) return@map all
            val kind = KINDS[r.nextInt(KINDS.size)]
            val wrong = misprint(kind, words[w], r) ?: return@map all
            what["$surah:$ayah:${w + 1}"] = kind
            listOf(wrong)
        }
        return words(surah, ayah)
    }

    override fun otherWays(surah: Int, ayah: Int): List<List<List<String>>> {
        words(surah, ayah)
        return ways["$surah:$ayah"].orEmpty().map { it.drop(1) }
    }

    override fun plain(surah: Int, ayah: Int): List<List<String>>? {
        words(surah, ayah) ?: return null
        val right = of.plain(surah, ayah)!!
        // A misprinted word has one way, and it is the wrong one.
        return ways.getValue("$surah:$ayah").mapIndexed { w, all ->
            if ("$surah:$ayah:${w + 1}" in what) listOf(plainOf(all[0])) else right[w]
        }
    }

    private fun misprint(kind: String, word: List<String>, r: Random): List<String>? {
        // The last sound is left alone: a stop may change it, and that is no slip.
        val places = word.indices.filter { it < word.size - 1 }
        fun at(ok: (Int) -> Boolean) = places.filter(ok).takeIf { it.isNotEmpty() }?.let { it[r.nextInt(it.size)] }
        return when (kind) {
            "another letter" -> {
                val i = at { NEAR.containsKey(word[it][0]) && word[it].count { c -> c in 'ء'..'ي' } == 1 } ?: return null
                val near = NEAR.getValue(word[i][0])
                word.toMutableList().also { it[i] = near[r.nextInt(near.length)] + word[i].drop(1) }
            }
            "another vowel" -> {
                val i = at { word[it].last() in VOWELS && word[it + 1][0] !in LONG } ?: return null
                val v = VOWELS.filter { it != word[i].last() }[r.nextInt(2)]
                word.toMutableList().also { it[i] = word[i].dropLast(1) + v }
            }
            "a long vowel for a short one" -> {
                val i = at { word[it].length == 2 && word[it].last() in VOWELS && word[it + 1][0] !in LONG } ?: return null
                word.toMutableList().also { it.add(i + 1, LONG[VOWELS.indexOf(word[i].last())].toString().repeat(2)) }
            }
            "another word" -> {
                // Any word of the Quran that is not this one, and about as long.
                val pool = of.words(1 + r.nextInt(114), 1 + r.nextInt(3))!!
                pool.firstOrNull { it != word && kotlin.math.abs(it.size - word.size) <= 2 }
            }
            else -> {
                val i = at { word[it][0] !in LONG && word[it + 1][0] !in LONG } ?: return null
                val extra = "$EXTRA"[r.nextInt(EXTRA.length)] + "َ"
                word.toMutableList().also { it.add(i + 1, extra) }
            }
        }
    }

    companion object {
        val KINDS = listOf("another letter", "another vowel", "a long vowel for a short one", "a letter left out", "another word")
        private const val VOWELS = "\u064e\u0650\u064f"
        private const val LONG = "\u0627\u06e6\u06e5"
        private const val EXTRA = "بدرسفقكلمنه"
        /** Letters made near each other in the mouth, which readers really confuse. */
        private val NEAR = mapOf(
            'س' to "صث", 'ص' to "س", 'ث' to "س", 'ت' to "ط", 'ط' to "ت", 'د' to "ض", 'ض' to "دظ", 'ظ' to "ذض",
            'ذ' to "زظ", 'ز' to "ذس", 'ح' to "هخ", 'ه' to "ح", 'ع' to "ء", 'ء' to "ع", 'ق' to "ك", 'ك' to "ق",
            'غ' to "خ", 'خ' to "غح", 'ش' to "س", 'ج' to "ش",
        )
    }
}

/** Samples of silence after every ayah, as a reader who breathes leaves, and the loudness
 *  of the room: `-Dsim.pause=900 -Dsim.room=0.001`. A recording has neither. */
private val PAUSE = Integer.getInteger("sim.pause", 0) * 16
private val ROOM = (System.getProperty("sim.room") ?: "0").toFloat()

/**
 * listen <model> <share of words misprinted> <surah[:from-to]=audio file, or folder of SSSAAA.*>...
 */
fun listen(args: List<String>) {
    check(Ear.on) { "this needs the real recognizer: see README.md" }
    val model = VoiceModel.of(args[0])
    check(model.id == args[0]) { "no model ${args[0]}; there are ${VoiceModel.all.map { it.id }}" }
    val share = args[1].toDouble()
    val table = TreeMap<String, TreeMap<String, Int>>()
    val accused = ArrayList<String>()
    val dump = System.getProperty("sim.dump")?.let { java.io.PrintWriter(File(it).writer(), true) }
    var seconds = 0.0
    var followed = 0
    var passages = 0
    for ((n, spec) in args.drop(2).withIndex()) {
        val (what, where) = spec.split("=", limit = 2)
        val p = what.split(":", "-").map(String::toInt)
        val vm = openApp()
        ReaderPrefs.setVoiceModel(vm.getApplication(), model.id)
        val ayat = if (p.size == 3) p[1]..p[2] else 1..lastAyah(vm, p[0])
        val file = File(where)
        val audio = if (file.isFile) Ear.file(where) else ayat.map { a ->
            val name = "%03d%03d.".format(p[0], a)
            Ear.file(file.listFiles { _, f -> f.startsWith(name) }!!.single().path) + FloatArray(PAUSE)
        }.let { parts -> FloatArray(parts.sumOf { it.size }).also { all -> parts.fold(0) { i, a -> a.copyInto(all, i); i + a.size } } }
        Room.hiss = ROOM
        Room.play(FloatArray(1), Clock.now)
        vm.startRecite(vm.pageOfVerse(p[0], ayat.first)!!, p[0] to ayat.first)
        Clock.run(1500)
        val text = Misprint(model.text, share, n.toLong())
        PhonemeMapper.use(text) { File(System.getProperty("sim.assets"), it).inputStream() }
        Room.play(audio, Clock.now + 500)
        Clock.run(500 + audio.size / 16L + 2500)
        val stillOn = vm.recording.value
        vm.stopRecite()
        Clock.run(500)
        val record = lastRecord()
        val rows = record.getJSONArray("words").let { w -> (0 until w.length()).map(w::getJSONObject) }.associateBy { it.getString("key") }
        val said = ayat.flatMap { a -> (1..ayah(p[0], a).wordCount).map { "${p[0]}:$a:$it" } }
        for (key in said) {
            val verdict = rows[key]?.getString("st") ?: "NOT REACHED"
            val kind = text.what[key]
            table.getOrPut(kind ?: "said right") { TreeMap() }.merge(verdict, 1, Int::plus)
            if (kind == null && verdict == "WRONG") accused.add("$key  ${heardAt(record, rows.getValue(key), key)}")
        }
        dump?.println(JSONObject().put("spec", spec).put("record", record).put("misprinted", JSONObject().also { o -> text.what.forEach { (k, v) -> o.put(k, v) } }))
        val end = record.getInt("surahNow") to record.getInt("lockNow")
        passages++
        if (end == p[0] to ayat.last || end.first == p[0] + 1) followed++
        else println("$what: ended at ${end.first}:${end.second}" + if (stillOn) "" else ", session over early: ${vm.engineHint.value}")
        seconds += audio.size / 16000.0
        vm.clear()
    }
    dump?.close()
    val columns = listOf("CORRECT", "WRONG", "SKIPPED", "UNKNOWN", "NOT REACHED")
    println("%s, %.0f minutes of recitation in %d passages, followed to the end: %d".format(model.id, seconds / 60, passages, followed))
    println("%-30s %6s ".format("", "words") + columns.joinToString("") { "%12s".format(it) })
    for ((kind, m) in table.entries.sortedBy { it.key != "said right" }) {
        val all = m.values.sum()
        println("%-30s %6d ".format(kind, all) + columns.joinToString("") { "%11.2f%%".format(100.0 * (m[it] ?: 0) / all) })
    }
    if (accused.isNotEmpty()) println("accused though said right:\n  " + accused.joinToString("\n  "))
}

private fun heardAt(record: JSONObject, row: JSONObject, key: String): String {
    val (s, a, w) = key.split(":").map(String::toInt)
    val e = ayah(s, a)
    val expected = e.units.filterIndexed { i, _ -> e.unitWord[i] == w - 1 }.joinToString(" ")
    val units = record.getJSONArray("emissions")
    val times = record.getJSONArray("emMs")
    val at = row.optLong("wt")
    val heard = (0 until units.length()).filter { times.getLong(it) in at - 2500..at }.takeLast(14).joinToString(" ") { units.getString(it) }
    return "expected $expected   heard ... $heard"
}
