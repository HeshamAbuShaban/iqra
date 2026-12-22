import android.app.Application
import com.iqra.quran.ml.PhonemeMapper
import com.iqra.quran.ui.PracticeViewModel
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import sim.Clock
import sim.Room
import sim.Sound

/** See README.md. */
fun main(args: Array<String>) {
    putFilesOnThePhone()
    when (args.firstOrNull()) {
        "check" -> check(args.drop(1))
        "score" -> score(args.drop(1))
        "chain" -> chain(args.drop(1))
        "records" -> records(args.drop(1))
        else -> println("check | score <ms per sound> <mistakes> <runs> <surah[:from-to]>... | " +
            "chain <ms per sound> <runs> <surah+surah>... | records <file or directory>...")
    }
    System.out.flush()
    Runtime.getRuntime().halt(if (failures > 0) 1 else 0)
}

val home get() = File(System.getProperty("sim.home"))
val phoneFolder get() = File(home, "sdcard/Iqra").also { it.mkdirs() }

/** What the reader copies to the phone by hand, and the phoneme table. */
fun putFilesOnThePhone() {
    val table = JSONObject(File(System.getProperty("sim.assets"), "word_aligned_phonemes.json").readText())
    val units = sortedSetOf<String>()
    for (ayah in table.keys()) {
        val words = table.getJSONArray(ayah)
        for (w in 0 until words.length()) {
            val word = words.getJSONArray(w)
            for (u in 0 until word.length()) units.add(word.getString(u))
        }
    }
    File(phoneFolder, "tokens.txt").writeText(units.withIndex().joinToString("\n") { "${it.value} ${it.index}" })
    File(phoneFolder, "model.int8.onnx").writeText("not needed here")
    if (System.getProperty("novad") == null) File(phoneFolder, "silero_vad.onnx").writeText("not needed here")
    PhonemeMapper.ensureWordTable(File(System.getProperty("sim.assets"), "word_aligned_phonemes.json").inputStream())
}

fun openApp(): PracticeViewModel {
    val vm = PracticeViewModel(Application())
    Clock.run(5_000)
    check(vm.mushaf.value != null) { "the mushaf did not load" }
    return vm
}

fun ayah(surah: Int, ayah: Int) = PhonemeMapper.expected(surah, ayah)!!
fun lastAyah(vm: PracticeViewModel, surah: Int) = com.iqra.quran.data.Mushaf
    .wordsForSurah(vm.mushaf.value!!, surah).maxOf { it.verse }

fun lastRecord(): JSONObject = JSONObject(
    File(home, "files/sessions").listFiles { _, n -> n.endsWith(".json") }!!
        .maxByOrNull { it.name.split("-")[1].toLong() }!!.readText())

/** "surah:ayah:word" -> verdict. */
fun verdicts(record: JSONObject): Map<String, String> {
    val words = record.getJSONArray("words")
    return (0 until words.length()).associate { i ->
        words.getJSONObject(i).let { it.getString("key") to it.getString("st") }
    }
}

/**
 * Play device records through this build of the engine.
 *
 * The sounds are the ones the phone's recognizer reported, at the times it
 * reported them. So the difference from the phone's own verdicts is the code, and
 * the difference between two builds is the change between them. The records carry no
 * labels: a verdict that differs is changed, not proven right.
 */
fun records(paths: List<String>) {
    Room.fromAudio = false
    val files = paths.map(::File).flatMap { f ->
        if (f.isDirectory) f.listFiles { _, n -> n.startsWith("s-") && n.endsWith(".json") }!!.sorted() else listOf(f)
    }
    val phone = HashMap<String, Int>()
    val here = HashMap<String, Int>()
    for (f in files) {
        val r = JSONObject(f.readText())
        val units = r.getJSONArray("emissions")
        if (units.length() == 0) continue
        val times = r.getJSONArray("emMs")
        val vm = openApp()
        val begun = beginning(r)
        val surah = begun.first
        val began = Clock.now
        Room.load((0 until units.length()).map { Sound(began + times.optLong(it), units.optString(it)) })
        Room.decodeMs = (r.getJSONObject("counters").optDouble("workPollSec", 0.045) * 1000).toLong()
        vm.startRecite(vm.pageOfVerse(surah, begun.second) ?: 1, begun)
        Clock.runUntil(began + times.optLong(times.length() - 1) + 6_000)
        vm.stopRecite()
        Clock.run(500)
        val now = verdicts(lastRecord())
        for (v in verdicts(r).values) phone.merge(v, 1, Int::plus)
        for (v in now.values) here.merge(v, 1, Int::plus)
        println("%-34s phone %-52s here %s".format(f.name.removeSuffix(".json"),
            tally(verdicts(r).values), tally(now.values)))
        vm.clear()
    }
    println("\nphone  ${phone.toSortedMap()}\nhere   ${here.toSortedMap()}")
}

fun tally(verdicts: Collection<String>) = verdicts.groupingBy { it }.eachCount().toSortedMap().toString()

/** Where the recitation began: the record's own log says, or its first frame. */
private fun beginning(r: JSONObject): Pair<Int, Int> {
    val frames = r.getJSONArray("frames")
    val first = if (frames.length() > 0) frames.getJSONObject(0) else null
    val log = r.optJSONArray("diagTail") ?: JSONArray()
    val said = (0 until log.length()).firstNotNullOfOrNull {
        Regex("session start s=(\\d+) lock=(\\d+)").find(log.optString(it))
    }
    // A reader who moved before reciting: the frames start where they went.
    val surah = first?.optInt("s")?.takeIf { it > 0 } ?: r.getInt("surahStart")
    val lock = said?.takeIf { it.groupValues[1].toInt() == surah }?.groupValues?.get(2)?.toInt()
    return surah to (lock ?: first?.optInt("lock") ?: 1)
}
