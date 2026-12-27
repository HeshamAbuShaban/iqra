import com.iqra.quran.audio.AudioRecorder
import com.iqra.quran.audio.AudioTurn
import com.iqra.quran.data.Mushaf
import com.iqra.quran.ml.Recogniser
import com.iqra.quran.ml.RecogniserFactory
import com.iqra.quran.ml.SherpaRecogniserFactory
import com.iqra.quran.ml.SherpaStream
import com.iqra.quran.ml.Voice
import com.iqra.quran.ui.PracticeViewModel
import java.io.File
import org.json.JSONObject
import sim.Clock
import sim.Room
import sim.Sound

var failures = 0

private fun expect(what: String, holds: Boolean, found: Any? = null) {
    if (!holds) failures++
    println((if (holds) "  ok    " else "  FAIL  ") + what + if (holds || found == null) "" else "   found: $found")
}

@Suppress("UNCHECKED_CAST")
private fun <T> PracticeViewModel.hidden(name: String): T =
    javaClass.getDeclaredField(name).also { it.isAccessible = true }.get(this) as T

/** Runs a hook just before the engine loads or resets its counters. */
private class HookedRecogniser(
    private val inner: Recogniser,
    private val beforeEnsure: (() -> Unit)? = null,
    private val beforeResetCounters: (() -> Unit)? = null,
) : Recogniser by inner {
    override fun ensure(context: android.content.Context): Boolean {
        beforeEnsure?.invoke()
        return inner.ensure(context)
    }

    override fun resetCounters() {
        beforeResetCounters?.invoke()
        inner.resetCounters()
    }
}

/** A recitation without a fault, heard without one. Returns when it ends. */
private fun MutableList<Sound>.say(from: Long, surah: Int, ayat: Iterable<Int>, pause: Long = 500): Long {
    var t = from
    for (a in ayat) {
        for (u in ayah(surah, a).units) {
            add(Sound(t, u))
            t += 140
        }
        t += pause
    }
    return t
}

private fun PracticeViewModel.reciteAt(surah: Int, ayah: Int) = startRecite(pageOfVerse(surah, ayah)!!, surah to ayah)

private fun PracticeViewModel.finishAt(time: Long): JSONObject {
    Clock.runUntil(time)
    stopRecite()
    Clock.run(500)
    return lastRecord()
}

private fun JSONObject.correct(surah: Int, ayat: Iterable<Int>) =
    verdicts(this).let { v -> ayat.sumOf { a -> v.count { (k, s) -> k.startsWith("$surah:$a:") && s == "CORRECT" } } }

/** Words the app can judge: 31 ayat are divided one way in the phoneme table and
 *  another in the mushaf, and it refuses those rather than colour the wrong word. */
private fun words(surah: Int, ayat: Iterable<Int>) = ayat.sumOf { a ->
    ayah(surah, a).wordCount.takeIf { it == Mushaf.ayahWords(surah, a).size } ?: 0
}

private fun sessionFiles() = File(home, "files/sessions").listFiles().orEmpty().toList()

/** One recitation of Al-Ikhlas must be judged whole: the engine works. */
private fun works(vm: PracticeViewModel, what: String) {
    val said = ArrayList<Sound>()
    val end = said.say(Clock.now + 3000, 112, 1..4)
    Room.load(said)
    vm.reciteAt(112, 1)
    val got = vm.finishAt(end + 3000).correct(112, 1..4)
    expect(what, got == words(112, 1..4), "$got of ${words(112, 1..4)} words")
}

private val cases = linkedMapOf<String, (PracticeViewModel) -> Unit>(
    "a flawless recitation is judged whole" to { vm ->
        for ((surah, ayat) in listOf(112 to 1..4, 55 to 1..78, 78 to 1..40, 67 to 1..30)) {
            val said = ArrayList<Sound>()
            val end = said.say(Clock.now + 3000, surah, ayat)
            Room.load(said)
            vm.reciteAt(surah, 1)
            val got = vm.finishAt(end + 3000).correct(surah, ayat)
            expect("surah $surah", got == words(surah, ayat), "$got of ${words(surah, ayat)} words")
        }
    },
    "a recitation longer than the emission log" to { vm ->
        // Al-Baqarah is 24,529 sounds and the log keeps 12,000. This takes a minute.
        val said = ArrayList<Sound>()
        val end = said.say(Clock.now + 3000, 2, 1..286)
        Room.load(said)
        vm.reciteAt(2, 1)
        val record = vm.finishAt(end + 3000)
        val got = record.correct(2, 2..286)
        expect("Al-Baqarah from 2:2 to its end", got == words(2, 2..286), "$got of ${words(2, 2..286)} words")
        expect("no frame failed", record.getJSONObject("counters").getInt("frameErrors") == 0)
    },
    "tapping an ayah in the middle of a session" to { vm ->
        val said = ArrayList<Sound>()
        val tap = said.say(Clock.now + 3000, 2, 2..4)
        val end = said.say(tap + 2500, 2, 20..23)
        Room.load(said)
        vm.reciteAt(2, 2)
        Clock.at(tap + 800) { vm.anchorToVerse(2, 20) }
        val got = vm.finishAt(end + 3000).correct(2, 20..23)
        expect("the new passage is judged", got == words(2, 20..23), "$got of ${words(2, 20..23)} words")
    },
    "an ayah longer than the lock's patience" to { vm ->
        // Reached from outside, so the lock has never moved and its timer runs from
        // the first word. 2:20 and 2:282 take longer to say than it allows.
        for (a in listOf(20, 282)) {
            val said = ArrayList<Sound>()
            val end = said.say(Clock.now + 3000, 2, a..a + 1)
            Room.load(said)
            vm.reciteAt(2, a)
            val got = vm.finishAt(end + 3000).correct(2, a..a + 1)
            expect("2:$a and the ayah after it", got == words(2, a..a + 1), "$got of ${words(2, a..a + 1)} words")
        }
    },
    "repeating an ayah" to { vm ->
        for ((surah, ayah, pause) in listOf(Triple(112, 2, 0L), Triple(112, 1, 300L), Triple(67, 2, 0L), Triple(108, 1, 2500L))) {
            val said = ArrayList<Sound>()
            val lead = said.say(Clock.now + 3000, surah, maxOf(1, ayah - 1) until ayah) + 800
            var t = lead
            repeat(3) { t = said.say(t, surah, listOf(ayah), pause) }
            val end = said.say(t + 700, surah, listOf(ayah + 1))
            Room.load(said)
            vm.reciteAt(surah, maxOf(1, ayah - 1))
            Clock.at(lead - 300) { vm.startRepeat(surah, ayah, 3) }
            Clock.runUntil(t + 1300)
            expect("$surah:$ayah three times, $pause ms apart", vm.repeatLeft.value == 0, "${vm.repeatLeft.value} left")
            val got = vm.finishAt(end + 3000).correct(surah, listOf(ayah + 1))
            expect("  and the ayah after it", got == words(surah, listOf(ayah + 1)))
        }
    },
    "whether somebody is speaking" to { vm ->
        val said = ArrayList<Sound>()
        val quiet = said.say(Clock.now + 3000, 67, 1..2)
        val again = quiet + 6000
        val end = said.say(again, 67, 3..4)
        Room.load(said)
        vm.reciteAt(67, 1)
        fun voice() = vm.policyLive.value.vadSpeech
        Clock.runUntil(quiet - 1500)
        expect("in an ayah the screen says so", voice() == true, voice())
        Clock.runUntil(again - 500)
        expect("in a silence it says that nobody is", voice() == false, voice())
        Clock.runUntil(again + 600)
        expect("and it knows the next word before it is over", voice() == true, voice())
        vm.finishAt(end + 3000)
    },
    "how far the surah has come" to { vm ->
        val said = ArrayList<Sound>()
        val end = said.say(Clock.now + 3000, 112, 1..2)
        Room.load(said)
        vm.reciteAt(112, 1)
        Clock.runUntil(end + 2000)
        val heard = vm.scopeProgress.value.map { it.heard }
        expect("two ayat of Al-Ikhlas, word for word", heard == listOf(4, 2, 0, 0), heard)
        vm.finishAt(end + 3000)
    },
    "where a session starts" to { vm ->
        vm.anchorToVerse(2, 7)
        vm.startRecite(vm.pageOfVerse(2, 9)!!, 2 to 9)
        expect("an ayah asked for wins over one tapped before", vm.hidden<Int>("lockedAyah") == 9)
        vm.stopRecite()
    },
    "ending while paused" to { vm ->
        vm.reciteAt(112, 1)
        Clock.run(3000)
        vm.setPaused(true)
        Clock.run(1000)
        vm.stopRecite()
        Clock.run(1000)
        expect("the pause ends with its session", !vm.paused.value && !vm.hidden<AudioRecorder>("recorder").isPaused)
        works(vm, "the next session hears the reciter")
    },
    "ending right after the last word" to { vm ->
        // The recognizer reports a sound half a second after it. The reader does not wait.
        for ((surah, ayat) in listOf(112 to 1..4, 1 to 1..7, 103 to 1..3)) {
            val said = ArrayList<Sound>()
            said.say(Clock.now + 3000, surah, ayat)
            Room.load(said)
            vm.reciteAt(surah, 1)
            val got = vm.finishAt(said.last().at + 150).correct(surah, ayat)
            expect("surah $surah to its last word", got == words(surah, ayat), "$got of ${words(surah, ayat)} words")
        }
    },
    "ending while a poll is at work" to { vm ->
        // The finger that ends a session is on another thread than the session.
        val r = java.util.Random(7)
        var whole = 0
        var failed = 0
        val times = 600     // the old code lost one ending in eighty
        repeat(times) {
            val said = ArrayList<Sound>()
            val end = said.say(Clock.now + 3000, 67, 1..30)
            Room.load(said)
            vm.reciteAt(67, 1)
            val finger = kotlin.concurrent.thread {
                while (!vm.recording.value) Thread.sleep(1)
                Thread.sleep(1L + r.nextInt(40))
                runCatching { vm.stopRecite() }.onFailure { failed++ }
            }
            Clock.runUntil(end)
            finger.join()
            Clock.run(500)
            if (lastRecord().optBoolean("ended")) whole++
        }
        expect("nothing is thrown", failed == 0, "$failed times")
        expect("every record is finished", whole == times, "$whole of $times")
    },
    "cancelling while the engine loads" to { vm ->
        val model = simulatedModel
        Voice.install(RecogniserFactory { m -> HookedRecogniser(SherpaStream(m), beforeEnsure = { vm.stopRecite("user stop") }) })
        try {
            vm.reciteAt(112, 1)
            Clock.run(3000)
            expect("the cancelled start leaves no session", !vm.recording.value && !vm.preparing.value && !vm.hidden<Boolean>("sessionActive"))
            expect("and closes the stream the load opened", !Voice.ear.hasStream())
            expect("and leaves no file behind", sessionFiles().isEmpty(), sessionFiles().map { it.name })
        } finally {
            Voice.install(SherpaRecogniserFactory)
            Voice.choose(model)
        }
        works(vm, "it works after a cancelled start")
    },
    "cancelling after the engine is ready" to { vm ->
        val model = simulatedModel
        var cancelNextReset = true
        Voice.install(RecogniserFactory { m ->
            HookedRecogniser(
                SherpaStream(m),
                beforeResetCounters = {
                    if (cancelNextReset) {
                        cancelNextReset = false
                        vm.stopRecite("user stop")
                    }
                },
            )
        })
        try {
            vm.reciteAt(112, 1)
            Clock.run(3000)
            expect("the cancelled start leaves no session", !vm.recording.value && !vm.preparing.value && !vm.hidden<Boolean>("sessionActive"))
            expect("and is not marked as having run", !vm.hidden<Boolean>("sessionRan"))
            vm.stopRecite("user stop")
            Clock.run(100)
            expect("a later stop writes no record", sessionFiles().isEmpty(), sessionFiles().map { it.name })
            expect("and leaves no stream open", !Voice.ear.hasStream())
        } finally {
            Voice.install(SherpaRecogniserFactory)
            Voice.choose(model)
        }
        works(vm, "it works after that cancellation")
    },
    "no voice model on the phone" to { vm ->
        val model = File(phoneFolder, simulatedModel.modelFile)
        val link = if (java.nio.file.Files.isSymbolicLink(model.toPath())) java.nio.file.Files.readSymbolicLink(model.toPath()) else null
        model.delete()
        vm.reciteAt(1, 1)
        Clock.run(3000)
        expect("the reader is told", vm.engineHint.value == PracticeViewModel.EngineHint.FILES_MISSING, vm.engineHint.value)
        expect("no session is left open", !vm.recording.value && !vm.preparing.value && !vm.hidden<Boolean>("sessionActive"))
        expect("nothing is left behind", sessionFiles().isEmpty(), sessionFiles().map { it.name })
        if (link != null) java.nio.file.Files.createSymbolicLink(model.toPath(), link)
        else model.writeText("not needed here")
        works(vm, "it works once the model is there")
    },
    "the microphone will not open" to { vm ->
        Room.microphoneFails = true
        vm.reciteAt(1, 1)
        Clock.run(3000)
        Room.microphoneFails = false
        expect("the reader is told", vm.engineHint.value == PracticeViewModel.EngineHint.MIC_UNAVAILABLE, vm.engineHint.value)
        expect("no session is left open", !vm.recording.value && !vm.hidden<Boolean>("sessionActive") && !Voice.ear.hasStream())
        expect("nothing is left behind", sessionFiles().isEmpty(), sessionFiles().map { it.name })
        works(vm, "it works once the microphone is free")
    },
    "the microphone is taken in mid-session" to { vm ->
        val said = ArrayList<Sound>()
        val end = said.say(Clock.now + 3000, 112, 1..4)
        Room.load(said)
        vm.reciteAt(112, 1)
        Clock.runUntil(end - 2000)
        vm.hidden<AudioRecorder>("recorder").failure = "read error -6"
        Clock.run(2000)
        expect("the session ends and says why", !vm.recording.value && vm.engineHint.value == PracticeViewModel.EngineHint.MIC_LOST)
        expect("what was recited is kept", lastRecord().correct(112, 1..2) == words(112, 1..2))
        works(vm, "the next session works")
    },
    "one voice at a time" to { vm ->
        val said = ArrayList<Sound>()
        said.say(Clock.now + 3000, 67, 1..6)
        Room.load(said)
        vm.togglePlaySurah(67)
        Clock.run(500)
        vm.reciteAt(67, 1)
        expect("reciting stops the reference reciter", vm.playingSurah.value < 0)
        Clock.run(9000)
        expect("and quiets the phone", AudioTurn.all.any { it.held && it.alone })
        AudioTurn.interrupt()
        val judged = vm.hidden<Map<*, *>>("sessionArchive").size
        Clock.run(4000)
        expect("a phone call pauses the recitation", vm.paused.value && vm.recording.value)
        expect("and nothing is judged meanwhile", vm.hidden<Map<*, *>>("sessionArchive").size == judged)
        vm.setPaused(false)
        vm.leftTheScreen()
        expect("so does leaving the screen", vm.paused.value)
        vm.setPaused(false)
        vm.togglePlaySurah(1)
        expect("and playing the reference reciter", vm.paused.value)
        vm.stopRecite()
        expect("ending gives the phone back", AudioTurn.all.none { it.held && it.alone })
    },
    "turning pages while reciting" to { vm ->
        vm.reciteAt(3, 50)
        Clock.run(1500)
        fun armed() = vm.hidden<Int>("intentHandoffAyah")
        vm.onUserPageTurn(vm.pageOfVerse(2, 200)!!)
        expect("looking back a surah arms nothing", armed() == 0, armed())
        vm.onUserPageTurn(vm.pageOfVerse(5, 60)!!)
        expect("nor two surahs on", armed() == 0, armed())
        vm.onUserPageTurn(vm.pageOfVerse(4, 1)!!)
        expect("the page that opens the next surah does", armed() == 4, armed())
        vm.stopRecite()
    },
    "selecting ayat" to { vm ->
        vm.toggleSelectAyah(2, 255)
        vm.toggleSelectAyah(2, 9)
        expect("a range runs in reading order", vm.selectedRange.value == ("2:9" to "2:255"), vm.selectedRange.value)
    },
)

/** What must hold whatever the numbers say. Names of cases, or all of them. */
fun check(only: List<String>) {
    for ((name, case) in cases) {
        if (only.isNotEmpty() && only.none { it in name }) continue
        println(name)
        val vm = openApp()
        AudioTurn.all.clear()
        val fresh = openApp()
        vm.clear()
        sessionFiles().forEach { it.delete() }
        try {
            case(fresh)
        } catch (e: Throwable) {
            expect("ran to its end", false, e.also { if (System.getProperty("log") != null) it.printStackTrace() })
        }
        fresh.clear()
    }
    println(if (failures == 0) "\nall hold" else "\n$failures do not hold")
}
