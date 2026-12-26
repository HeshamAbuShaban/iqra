import android.app.Application
import com.iqra.quran.ml.PhonemeMapper
import com.iqra.quran.ml.plainUnitToTokens
import com.iqra.quran.ml.VoiceModel
import com.iqra.quran.ui.PracticeViewModel
import com.iqra.quran.ui.ReaderPrefs
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import sim.Clock
import sim.Room
import sim.Sound

/** See README.md. */
fun main(args: Array<String>) {
    val done = runCatching { command(args) }.onFailure { it.printStackTrace() }.isSuccess
    System.out.flush()
    // The recognizer's process and the view-model's threads would keep this one alive.
    Runtime.getRuntime().halt(if (done && failures == 0) 0 else 1)
}

private fun command(args: Array<String>) {
    putFilesOnThePhone()
    when (args.firstOrNull()) {
        "check" -> check(args.drop(1))
        "score" -> score(args.drop(1))
        "chain" -> chain(args.drop(1))
        "records" -> records(args.drop(1))
        "listen" -> listen(args.drop(1))
        "pack" -> pack(args.drop(1))
        else -> println("check | score <ms per sound> <mistakes> <runs> <surah[:from-to]>... | " +
            "chain <ms per sound> <runs> <surah+surah>... | records <file or directory>... | " +
            "listen <model> <share of words misprinted> <surah[:from-to]=audio>... | " +
            "pack <model> <file as published> <folder>")
    }
}

/** What the app does to a model it has fetched, so that the two files can be made here. */
private fun pack(args: List<String>) {
    val model = VoiceModel.find(args[0])
        ?: error("no model ${args[0]}; there are ${VoiceModel.all.map { it.id }}")
    val folder = File(args[2]).also { it.mkdirs() }
    model.install(File(args[1]), File(folder, model.modelFile), File(folder, model.tokensFile))
    println("${model.modelFile} and ${model.tokensFile} are in $folder")
}

val home get() = File(System.getProperty("sim.home"))
val phoneFolder get() = File(home, "sdcard/Iqra").also { it.mkdirs() }

/** The model for check/score/chain. records and listen override it per passage. */
private val simulatedModel: VoiceModel
    get() = System.getProperty("sim.model")?.let { id ->
        VoiceModel.find(id) ?: error("unknown simulation model $id; choose from ${VoiceModel.all.map { it.id }}")
    } ?: VoiceModel.QURAN_LAB

/** The files of every model: the real ones, or for want of them something to find. */
fun putFilesOnThePhone() {
    val real = System.getProperty("sim.models")?.let(::File)
    // The fake recognizer is compiled without the app's model classes. Register the
    // selected models' timing here, after both sides are available, so it cannot
    // silently use Quran-Lab's chunk for Tilawa (or vice versa).
    for (model in VoiceModel.all) {
        val tokenize: ((String) -> List<String>)? = if (model.separateVowels) {
            { unit -> plainUnitToTokens(unit) }
        } else null
        OnlineRecognizer.registerModel(
            File(phoneFolder, model.modelFile).absolutePath,
            model.decodeChunkSamples,
            model.requiredSamples,
            tokenize,
        )
    }
    for (name in VoiceModel.all.flatMap { listOf(it.modelFile, it.tokensFile) } + "silero_vad.onnx") {
        val file = real?.let { File(it, name) }
        if (file != null && file.exists()) java.nio.file.Files.createSymbolicLink(File(phoneFolder, name).toPath(), file.absoluteFile.toPath())
        else if (real == null && !(name == "silero_vad.onnx" && System.getProperty("novad") != null)) File(phoneFolder, name).writeText("not needed here")
    }
    PhonemeMapper.use(simulatedModel.text) { File(System.getProperty("sim.assets"), it).inputStream() }
}

fun openApp(): PracticeViewModel {
    com.iqra.quran.audio.AudioTurn.all.clear()  // or every finished session stays in memory
    val vm = PracticeViewModel(Application())
    // Do not overwrite a per-passage choice made by listen/records. Only the
    // explicit sim.model option establishes the default for check/score/chain.
    if (System.getProperty("sim.model") != null) {
        ReaderPrefs.setVoiceModel(vm.getApplication(), simulatedModel.id)
    }
    Clock.run(5_000)
    check(vm.mushaf.value != null) { "the mushaf did not load" }
    return vm
}

fun ayah(surah: Int, ayah: Int) = PhonemeMapper.expected(surah, ayah)!!
fun lastAyah(vm: PracticeViewModel, surah: Int) = com.iqra.quran.data.Mushaf
    .wordsForSurah(vm.mushaf.value!!, surah).maxOf { it.verse }

/** What the last session wrote. A poll that threw did none of its work and left only a
 *  count: whatever else a run finds, that is a fault of the app, and the run has failed. */
fun lastRecord(): JSONObject = JSONObject(
    File(home, "files/sessions").listFiles { _, n -> n.endsWith(".json") }!!
        .maxByOrNull { it.name.split("-")[1].toLong() }!!.readText()).also { record ->
    val broken = record.getJSONObject("counters").getInt("frameErrors")
    if (broken > 0) {
        failures++
        val log = record.getJSONArray("diagTail").let { l -> (0 until l.length()).map(l::getString) }
        println("$broken POLLS FAILED in ${record.getInt("surahStart")}: ${log.filter { "frame error" in it }.joinToString("; ")}")
    }
}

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
        val modelId = r.optString("model").ifEmpty { VoiceModel.QURAN_LAB.id }
        val model = VoiceModel.find(modelId)
            ?: error("record ${f.name} names unknown model $modelId; refusing to replay it as Quran-Lab")
        val units = r.getJSONArray("emissions")
        if (units.length() == 0) continue
        val times = r.getJSONArray("emMs")
        val vm = openApp()
        // The record's emissions were produced by this model. Select it before the
        // session starts so ensureVoice() binds both the engine and its text to it.
        ReaderPrefs.setVoiceModel(vm.getApplication(), model.id)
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
