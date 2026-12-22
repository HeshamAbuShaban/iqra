package com.iqra.quran.ui

import android.app.Application
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.iqra.quran.audio.AudioRecorder
import com.iqra.quran.data.AudioFetcher
import com.iqra.quran.data.AudioPrefs
import com.iqra.quran.data.AudioStore
import com.iqra.quran.data.AyahTimings
import com.iqra.quran.data.Mushaf
import com.iqra.quran.data.MushafPage
import com.iqra.quran.data.MushafWord
import com.iqra.quran.data.QuranData
import com.iqra.quran.data.Reciters
import com.iqra.quran.data.GlyphCoords
import com.iqra.quran.data.WordStatus
import com.iqra.quran.ml.SherpaVad
import com.iqra.quran.ml.SherpaZipformer
import com.iqra.quran.ml.PhonemeMapper
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** One ayah of the surah in scope, for the progress strip. */
data class ScopeAyah(
    val ayah: Int,
    val words: Int,
    val heard: Int,
    val decided: Int,
    val isLocked: Boolean,
)

class PracticeViewModel(app: Application) : AndroidViewModel(app) {
    private val _loading = MutableStateFlow(true)
    val loading: StateFlow<Boolean> = _loading

    private val _data = MutableStateFlow<QuranData?>(null)
    val data: StateFlow<QuranData?> = _data

    private val _mushaf = MutableStateFlow<List<MushafPage>?>(null)
    val mushaf: StateFlow<List<MushafPage>?> = _mushaf

    private val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording

    /** True while the session's own audio is being written to disk. The
     *  capture is on by default and local only - the indicator is how the
     *  reciter knows the mic is being kept, not just heard. */
    private val _sessionSound = MutableStateFlow(false)
    val sessionSound: StateFlow<Boolean> = _sessionSound


    private val _preparing = MutableStateFlow(false)
    val preparing: StateFlow<Boolean> = _preparing

    private val _hideVerse = MutableStateFlow(ReaderPrefs.hideVerse(getApplication()))
    val hideVerse: StateFlow<Boolean> = _hideVerse

    private val _statusMap = MutableStateFlow<Map<String, WordStatus>>(emptyMap())
    val statusMap: StateFlow<Map<String, WordStatus>> = _statusMap

    /** Bumped wherever the retained verdicts are cleared - a new surah, a
     *  jump, an anchor, a new recitation - so the reader drops its own copy
     *  exactly when the engine drops its own. Teardown is deliberately not
     *  one of those: it clears the PAINT map only, and the verdicts the
     *  reciter earned must stay on the page until the next session starts. */
    private val _sessionEpoch = MutableStateFlow(0)
    val sessionEpoch: StateFlow<Int> = _sessionEpoch

    private val _advisoryMap = MutableStateFlow<Map<String, Advisory>>(emptyMap())
    val advisoryMap: StateFlow<Map<String, Advisory>> = _advisoryMap

    private val _currentKey = MutableStateFlow<String?>(null)
    val currentKey: StateFlow<String?> = _currentKey

    private val _currentPage = MutableStateFlow<Int?>(null)
    val currentPage: StateFlow<Int?> = _currentPage

    private val _activeVerse = MutableStateFlow<Int?>(null)
    val activeVerse: StateFlow<Int?> = _activeVerse

    /** The surah the engine's scope is built on. Published for the reader's
     *  paint path: the standing-window wash and the judged wash must qualify
     *  their ayah-number comparisons with it, because ayah numbers repeat in
     *  every surah - on a page holding three surahs (602: 106, 107, 108),
     *  standing on 106:2 lit 107:2 and 108:2 in sync, which read as colouring
     *  in surahs the reciter never recited. */
    private val _scopeSurah = MutableStateFlow(1)
    val scopeSurah: StateFlow<Int> = _scopeSurah


    /** Ayah search index, built once off the main thread. */
    @Volatile private var searchIndex: com.iqra.quran.data.AyahSearch? = null

    fun searchAyat(q: String): List<com.iqra.quran.data.AyahSearch.Hit> =
        searchIndex?.query(q) ?: emptyList()

    private val _engineLabel = MutableStateFlow("")
    val engineLabel: StateFlow<String> = _engineLabel

    private val _lastMatch = MutableStateFlow<Pair<Int, Double>?>(null)
    val lastMatch: StateFlow<Pair<Int, Double>?> = _lastMatch
    private val _wpmFlow = MutableStateFlow(70.0)
    val wpmFlow: StateFlow<Double> = _wpmFlow

    /**
     * How much of the voice currently being judged sits in the HIGH band, 0..1.
     *
     * This answers "is this a low voice or a high one", which amplitude cannot:
     * RMS is loudness, and two people saying the same ayah at the same volume
     * can sit at opposite ends of the range while reporting identical levels.
     * The crest was reading brightness off words-per-minute instead, which is a
     * stand-in for a quantity the app does not actually have - it moved with
     * reading speed, so a slow deliberate reciter and a low voice looked alike.
     *
     * Measured from the samples the poll loop is ALREADY feeding, not from a new
     * source. `docs/ASK_mic_bands.md` asked the engine for a `micBands()`
     * accessor because its sample buffers are private; that was the wrong
     * question. The buffers do not need to be reachable - the audio arrives as
     * `fresh` on the way to the recogniser, and a voice's spectral balance is a
     * property of those samples, not of who holds them. No native change, no
     * second read of the recorder, no extra copy of the capture ring.
     *
     * One-pole low-pass, so the split is a pair of accumulators rather than an
     * FFT: roughly four flops per sample, a few microseconds over a 0.25 s poll
     * against a 250 ms cadence. The alternative - windowing and transforming on
     * the poll thread - would have put its own cost into the loop that decides
     * how fast audio reaches a model.
     */
    private val _toneHigh = MutableStateFlow(0f)
    val toneHigh: StateFlow<Float> = _toneHigh

    // Smoothed across polls so the crest does not strobe at the gate rate.
    private var toneLowEma = 0f
    private var toneHighEma = 0f

    /**
     * Split one poll of audio into low and high band energy.
     *
     * The crossover is 700 Hz, inside the fundamental range of a recitation
     * voice: a hamza, a kaf and a sibilant all live above it, so the high band
     * rises when the articulation does and not merely when volume does.
     *
     * Reported as a RATIO rather than two levels. Absolute band energy tracks
     * how far the phone is from the mouth, which is exactly the thing the crest
     * should not be showing, while the ratio is a property of the voice alone.
     */
    private fun measureTone(x: FloatArray) {
        if (x.size < 64) return
        // One-pole coefficient for 700 Hz at 16 kHz, clamped so the filter stays
        // stable if the sample rate ever changes under this.
        val a = (TONE_CROSSOVER_HZ / RECORDER_SAMPLE_RATE).toFloat().coerceIn(0.001f, 0.9f)
        var lp = 0f
        var lowSq = 0.0
        var highSq = 0.0
        for (v in x) {
            lp += a * (v - lp)
            val low = lp
            val high = v - lp
            lowSq += (low * low).toDouble()
            highSq += (high * high).toDouble()
        }
        val n = x.size
        val low = kotlin.math.sqrt(lowSq / n).toFloat()
        val high = kotlin.math.sqrt(highSq / n).toFloat()
        toneLowEma += (low - toneLowEma) * 0.25f
        toneHighEma += (high - toneHighEma) * 0.25f
        val total = toneLowEma + toneHighEma
        // No opinion when there is no voice to have an opinion about. 0 here
        // means "silent", which the crest already has a reading for.
        _toneHigh.value = if (total > 1e-5f) (toneHighEma / total).coerceIn(0f, 1f) else 0f
    }
    private val _gateReason = MutableStateFlow("")
    val gateReason: StateFlow<String> = _gateReason

    /**
     * What the lock is actually deciding on, this frame.
     *
     *  The Diagnostics screen used to show only an ARGMAX over the locked ayah
     *  and the next one. That is close to useless for the question it is asked:
     *  "why did it not follow?" A value of `1 @ 0.95` can only mean the lock is
     *  on ayah 1 and is scoring it well - which says nothing about the number
     *  the policy actually advances on. So the three coverages are published
     *  alongside the thresholds they are compared against, and "held" is
     *  derived: the single most useful thing to see is that the gate was closed
     *  and nothing reached the decoder at all.
     */
    data class PolicyLive(
        val next: Float = -1f,
        val here: Float = -1f,
        val back: Float = -1f,
        val gateClosed: Long = 0,
        val held: String = "",
        val vadSpeech: Boolean? = null,
        // Seconds since the lock last moved, and why it has not moved.
        //
        // A frozen highlight is the one failure the user cannot diagnose for
        // themselves: the readout looked identical on a normal frame and on the
        // 86 seconds where a refrain kept the locked ayah scoring 1.00 while
        // the successor sat in the dead band. The corpus found that case
        // (Ar-Rahman 55) and the app had no way to show it.
        val stallSec: Float = 0f,
        val stallNote: String = "",
    )

    private val _policyLive = MutableStateFlow(PolicyLive())
    val policyLive: StateFlow<PolicyLive> = _policyLive

    /** The thresholds, as text, so a readout never disagrees with the policy. */
    fun policyNeeds(): Triple<Float, Float, Float> =
        Triple(ADVANCE_COVERAGE, STUCK_COVERAGE, BACK_COVERAGE)

    /**
     * The event ring, written by the recognition coroutine (IO) and by the
     *  main thread (jump/anchor/resume).
     *
     *  This was a plain java.util.ArrayDeque, which is not thread-safe: a
     *  resize during a concurrent add could silently drop or duplicate
     *  events - the failure mode where the log simply omits the one line that
     *  mattered. ConcurrentLinkedDeque makes the mutation safe from both
     *  threads.
     */
    private val diagBuffer = ConcurrentLinkedDeque<String>()
    private val _diagLog = MutableStateFlow<List<String>>(emptyList())
    val diagLog: StateFlow<List<String>> = _diagLog

    /**
     * Disk writes run on their own thread with a BOUNDED queue.
     *
     *  Every diag() used to open/write/close the file inline, on the same
     *  thread that feeds and decodes audio - so logging a lock move cost the
     *  recogniser a file round-trip, worst exactly at the moments worth
     *  logging. If the writer falls behind, lines are dropped and counted
     *  (diagDropped, reported in the session summary) rather than allowed to
     *  block the loop; diagnostics are not worth stalling recognition for.
     */
    private val diagDropped = java.util.concurrent.atomic.AtomicLong(0)
    private val diagIo = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS,
        LinkedBlockingQueue<Runnable>(256),
        { r -> Thread(r, "iqra-diag") },
        { _, _ -> diagDropped.incrementAndGet() },
    )

    /**
     * Ring-buffer diagnostic event: state changes + errors only, never
     * per-frame spam (per-frame evidence lives in [frameRingDump]). Powers
     * the diagnostics screen; no logcat needed.
     *
     *  The stamp keeps the wall-clock second for human reading and adds
     *  SystemClock.elapsedRealtime(). The old stamp alone was second
     *  resolution with no date and wrapped every ~27.8h, so a pulled log
     *  could not be ordered and could not be split into sessions; the
     *  monotonic component can. `g<sessionGen>` groups lines by session
     *  across a restart.
     *
     *  `gen` overrides the stamp for the one line that cannot use the live
     *  counter: `session end`. stopRecite bumps sessionGen to retire the
     *  polling loop BEFORE tearing down, so the live value there is the NEXT
     *  session's, and every end line was filed under the session that followed
     *  it. The end line is what a reader groups a session by.
     */
    fun diag(msg: String, gen: Int = sessionGen) {
        val line = "${(System.currentTimeMillis() / 1000) % 100000}" +
            ".${SystemClock.elapsedRealtime()} g$gen $msg"
        diagBuffer.addLast(line)
        while (diagBuffer.size > DIAG_RING) diagBuffer.pollFirst()
        _diagLog.value = ArrayList(diagBuffer)
        try {
            diagIo.execute { appendDiagFile(line) }
        } catch (_: RejectedExecutionException) {
            // Only reachable after onCleared() shut the writer down.
            diagDropped.incrementAndGet()
        }
    }

    private fun diagFile(name: String) = File(getApplication<Application>().filesDir, name)

    /**
     * Mirror the event ring to disk. The in-memory copy is lost on process
     * death, which is exactly when you most want to read why a session went
     * wrong - force-stopping the app used to erase the evidence.
     *
     *  The file used to be WIPED outright once it passed 512 KiB, which
     *  destroyed every prior session INCLUDING the one being debugged, with
     *  no marker that anything had been lost. It rotates into numbered
     *  archives instead, and stamps the build so two logs pulled from two
     *  builds are not silently compared.
     */
    private fun appendDiagFile(line: String) {
        try {
            val f = diagFile(DIAG_FILE)
            if (f.length() > DIAG_MAX_BYTES) rotateDiagFiles()
            if (!f.exists()) {
                val stamp = "# iqra-diag v1 build=${buildTag.ifEmpty { "?" }}" +
                    " start=${System.currentTimeMillis()} kept=${DIAG_KEEP - 1}"
                f.writeText("$stamp\n")
            }
            f.appendText(line + "\n")
        } catch (t2: Throwable) {
            // diagnostics must never break recognition
        }
    }

    /** diag.log -> diag.1.log -> ... -> diag.$DIAG_KEEP.log, oldest archive
     *  first, so the sessions surrounding the one being debugged survive. */
    private fun rotateDiagFiles() {
        val cur = diagFile(DIAG_FILE)
        if (!cur.exists()) return
        for (i in DIAG_KEEP downTo 1) {
            val a = diagFile("diag.$i.log")
            if (i == DIAG_KEEP) {
                a.delete()
                continue
            }
            if (a.exists()) a.renameTo(diagFile("diag.${i + 1}.log"))
        }
        cur.renameTo(diagFile("diag.1.log"))
    }

    /**
     * Earlier sessions' events, oldest first and newest last, for the
     * diagnostics screen: the current file plus every rotated archive, so a
     * process death still shows what the session that died was doing. This
     * had no caller at all - the file was written for exactly the case
     * (process death) that the screen then refused to show.
     */
    fun persistedDiag(): List<String> = try {
        val out = ArrayList<String>(DIAG_RING)
        for (i in DIAG_KEEP downTo 1) collectDiagLines(diagFile("diag.$i.log"), out)
        collectDiagLines(diagFile(DIAG_FILE), out)
        out.takeLast(DIAG_RING)
    } catch (t: Throwable) {
        emptyList()
    }

    private fun collectDiagLines(f: File, out: ArrayList<String>) {
        if (!f.isFile) return
        try {
            f.forEachLine(Charsets.UTF_8) { out.add(it) }
        } catch (_: Throwable) {
        }
    }

    /** Clears the current file AND the archives: the old version emptied
     *  only diag.log and left the rotated copies looking like live data. */
    fun clearPersistedDiag() {
        try {
            diagFile(DIAG_FILE).delete()
            for (i in 1..DIAG_KEEP) diagFile("diag.$i.log").delete()
        } catch (t: Throwable) {
        }
    }

    data class EngineFileInfo(val name: String, val present: Boolean, val detail: String, val fix: String?)

    /** Snapshot for the diagnostics screen: every gated file + engine state. */
    fun engineFilesInfo(): List<EngineFileInfo> {
        val app = getApplication<Application>()
        fun info(name: String, f: File, fix: String): EngineFileInfo {
            val ok = f.exists() && f.length() > 0
            val detail = if (!ok) "missing"
            else if (f.length() < 1048576) "${f.length() / 1024} KB"
            else java.lang.String.format(java.util.Locale.US, "%.1f MB", f.length() / 1048576.0)
            return EngineFileInfo(name, ok, detail, if (ok) null else fix)
        }
        return listOf(
            info("model.int8.onnx", com.iqra.quran.data.AssetPaths.file(app, "model.int8.onnx"), "copy model.int8.onnx → /sdcard/Iqra/"),
            info("tokens.txt", com.iqra.quran.data.AssetPaths.file(app, "tokens.txt"), "copy tokens.txt → /sdcard/Iqra/"),
            info("ordered_quran_phonemes.json", com.iqra.quran.data.AssetPaths.file(app, "ordered_quran_phonemes.json"), "fetched automatically, or copy → /sdcard/Iqra/"),
            info("silero_vad.onnx", com.iqra.quran.data.AssetPaths.file(app, "silero_vad.onnx"), "fetched automatically, or copy → /sdcard/Iqra/"),
        )
    }

    fun micLevel(): Float {
        // Half a second is all this reads. It used to copy the whole 30 s ring
        // (1.9 MB) for it, and the Live crest asks about 14 times a second.
        val tail = recorder.recentSamples(MIC_LEVEL_SAMPLES)
        if (tail.isEmpty()) return 0f
        // Mean over the samples actually present. Dividing by a fixed 8000
        // under-reported the level by the ratio of missing samples, so a
        // "near-silence" hint could fire on a perfectly healthy mic during the
        // first half-second of a session.
        var sum = 0.0
        for (v in tail) sum += v * v
        return kotlin.math.sqrt(sum / tail.size).toFloat()
    }

    fun micSampleCount(): Int = recorder.sampleCount()

    /**
     * One-line streaming counters for the diagnostics screen.
     *
     *  SherpaZipformer.acceptedSamples and decodeCalls are process-lifetime
     *  and never reset anywhere, so they were labelled `fed=` and kept
     *  climbing across sessions: a dead second session still showed a large
     *  rising number, which is the same "audio was flowing" illusion that
     *  hid the dead-stream bug, still live on the screen. The lifetime pair
     *  is now named `fedProc=` for what it is, and the honest session-scoped
     *  count `fedSess` leads the line. fedSess is NOT fedTotal: that is
     *  zeroed by every lock move (it is the clock of the current stream),
     *  so it can never stand for a session.
     */
    fun streamStats(): String =
        "fedSess=$sessionFed fedProc=${SherpaZipformer.acceptedSamples}" +
            " toks=$lastEmitCount decodes=${SherpaZipformer.decodeCalls}" +
            " fedStream=$fedTotal" +
            (SherpaZipformer.lastOpError?.let { " ERR=$it" } ?: "")

    // ---- Per-frame lock-decision ring (offline replay evidence) ----
    /**
     * Every frame's lock-decision inputs, in preallocated fixed storage.
     *
     *  These values were computed and discarded every frame, so a session
     *  could only be reconstructed from the event log - which records what
     *  happened and never why. `lock` is the lock the decision was taken
     *  ABOUT (not the post-move value), so nextCov/hereCov/backCov always
     *  mean coverage of lock+1, lock and lock-1 respectively, whatever the
     *  decision then did. A coverage of -1 means the column was not
     *  computed on that frame's path.
     */
    private val frameRing = FrameRing(FRAME_RING)

    /**
     * The whole ring as TSV, oldest frame first, for offline replay. The
     * header carries the policy that produced it - all seven lock
     * thresholds BY NAME, the mic floor, the counters - so an analysis
     * script never has to hard-code the tuning, and a dump from a retuned
     * build cannot be misread against the previous build's thresholds.
     */
    // ---- session record --------------------------------------------------
    //
    // A raw, per-session record of what the lock actually did, written on a
    // timer as well as at session end.
    //
    // On a timer, because Android kills backgrounded processes: a session that
    // was recording when the screen went off would otherwise leave NO file at
    // all, and the interesting failure - the one that happens when nobody is
    // watching - would be the one we cannot see. Same bug class as the 5.3%-fed
    // session and the first-session-only stream.
    //
    // Raw on purpose. PracticeLog is being reworked into a reader over these
    // files, so there must be exactly one on-disk format and it must not be
    // shaped around whatever a summary screen wants to show.
    private fun sessionsDir(): File =
        File(getApplication<Application>().filesDir, "sessions").apply { mkdirs() }

    /** Own prefs file, so this never collides with the reader's preferences. */
    private fun sessionPrefs() =
        getApplication<Application>().getSharedPreferences("iqra_sessions", 0)

    fun sessionCaptureEnabled(): Boolean = sessionPrefs().getBoolean("capture", true)

    fun sessionKeepCount(): Int = sessionPrefs().getInt("keep", 10).coerceIn(1, 100)

    private fun currentSessionName(): String =
        "s-${sessionStartedAtMs}-$startSurahToFile-${buildTag.ifEmpty { "dev" }.take(24)}.json"

    /** Evaluated polls this session. Counts what actually reached the policy. */
    private var sessionEvaluations = 0

    /**
     * Coverage of the NEXT surah's first ayah, measured while the lock sits on
     * the current surah's last one. At a surah end there is no `ayah+1`, so the
     * normal Next readout is a meaningless 0.00 for as long as the reciter takes
     * to move on - which is exactly when the reader most wants to know what the
     * app is waiting for.
     */
    private var handoffShowCov = 0f

    /**
     * Consecutive frames [handoffShowCov] has cleared [HANDOFF_SHOW_COV].
     *
     * One frame is not intent. The first version latched on a single frame at a
     * 0.25 threshold, and the measured 2 December session shows what that did:
     * the page moved to Al-Baqarah at t=43 s while 1:7 was still being recited,
     * the reciter swiped back, and the next poll put it back - twice.
     */
    private var handoffShowFrames = 0

    /**
     * Ayat seen this session whose words cannot be judged because the phoneme
     * table and the Mushaf disagree on word segmentation. Surfaced rather than
     * swallowed: a silent skip is indistinguishable from a working feature that
     * happened to find nothing.
     */
    private val unjudgeableKeys = linkedSetOf<String>()

    /**
     * Every word verdict this session has reached, kept for the RECORD.
     *
     * This exists because [sessionStatuses] was doing two incompatible jobs. It
     * is the live paint map, so it must forget: it is pruned to the lock's +-2
     * every frame, it drops UNKNOWN, and `loadSurah` clears it outright - which
     * meant a surah handoff, the one moment a session spans two surahs, wiped
     * every verdict the session had produced. The record was then written from
     * that map and came back nearly empty.
     *
     * Painting and archiving want opposite things. The record wants everything,
     * forever, in order; the screen wants only what is on screen now and nothing
     * stale. So they are separate stores. This one is cleared once per session
     * and never otherwise touched.
     *
     * First terminal verdict wins, and CORRECT is never downgraded - the same
     * rule the paint map uses, because the failure it prevents is real: a verse
     * said perfectly, re-judged from a slice that no longer contains it, came
     * back as a wall of errors. An archive that made that mistake would be
     * worse than an empty one, because it would be believed.
     */
    private val sessionArchive = LinkedHashMap<String, WordStatus>()

    // One advisory per word, merged on repetition. Advisories are never WRONG
    // and never advance the mistake streak - they are what the reciter is
    // told ONLY when the engine saw something it cannot decide. Painting them
    // red would turn "no verdict" into an accusation, so they keep their own
    // map and their own renderer weight.
    private val sessionAdvisories = LinkedHashMap<String, Advisory>()

    // Waqf junctions: keys of the word that STARTS right after a marked stop,
    // built once per mushaf load. A legal stop there makes the join's units
    // (idgham across the boundary, fresh vs wasl onset) unmodelable, so a
    // WRONG reported at that word's opening unit is indistinguishable from a
    // legal pause. waqfNeverAccuses=true keeps the engine from blaming that.
    private var waqfJunctionSet: Set<String>? = null
    private var waqfJunctionPages: Any? = null

    private val WAQF_MARKS = charArrayOf('ۖ', 'ۗ', 'ۚ', 'ۘ', 'ۙ', 'ۛ', 'ۜ')

    /** High marks that license a word's final letter to be left unsounded. */
    private val OPTIONAL_FINAL_MARKS = charArrayOf('۟', 'ۢ', 'ۭ', 'ۖ', 'ۗ', 'ۘ', 'ۙ', 'ۚ', 'ۛ', 'ۜ')

    private fun waqfJunctions(): Set<String> {
        val pages = _mushaf.value ?: return emptySet()
        if (waqfJunctionSet != null && waqfJunctionPages === pages) return waqfJunctionSet!!
        val marks = WAQF_MARKS
        val set = HashSet<String>()
        val flats = ArrayList<com.iqra.quran.data.MushafWord>(1200)
        for (p in pages) for (l in p.lines) if (l.type == "text") flats.addAll(l.words ?: emptyList())
        for (i in 0 until flats.size - 1) {
            val t = flats[i].text
            if (t.isNotEmpty() && t.last() in marks) {
                val n = flats[i + 1]
                if (n.surah == flats[i].surah && n.verse == flats[i].verse) {
                    set.add("${n.surah}:${n.verse}:${n.wordInVerse}")
                }
            }
        }
        waqfJunctionSet = set
        waqfJunctionPages = pages
        return set
    }

    private fun isWaqfJunction(key: String): Boolean = key in waqfJunctions()

    /**
     * Words whose text carries a high mark that licenses the final letter to go
     * unsounded: ۟ (3,559 words), ۢ (1,733), ۭ (1,667) and the waqf marks.
     *
     * This is not a preference. A word the register does not require you to
     * finish cannot be evidence that you finished it wrongly, and the expected
     * table asserts a sound the reciter is free not to make. Measured on the
     * user's own 6 July sessions: 5 of 16 WRONG verdicts sat on exactly these
     * words - أُلِيمٌۢ, تُفْسِدُوا۟, تَجْعَلُوا۟, أَندَادًاۭا, فَٱعْتَرَفُوا۟.
     *
     * Narrow on purpose: the mismatch must be at the word's LAST unit. Garble
     * the middle of the same word and it is still a verdict.
     */
    private var optionalFinalSet: Set<String>? = null
    private var optionalFinalPages: Any? = null

    private fun optionalFinalWords(): Set<String> {
        val pages = _mushaf.value ?: return emptySet()
        if (optionalFinalSet != null && optionalFinalPages === pages) return optionalFinalSet!!
        val set = HashSet<String>()
        for (p in pages) for (l in p.lines) {
            if (l.type != "text") continue
            for (w in l.words ?: emptyList()) {
                if (w.text.any { it in OPTIONAL_FINAL_MARKS }) {
                    set.add("${w.surah}:${w.verse}:${w.wordInVerse}")
                }
            }
        }
        optionalFinalSet = set
        optionalFinalPages = pages
        return set
    }

    private fun hasOptionalFinal(key: String): Boolean = key in optionalFinalWords()

    /** Record or merge an advisory for a word. Every call must carry a reason. */
    private fun addAdvisory(key: String, kind: AdvisoryKind) {
        // Hard-rule-only mode keeps the channel quiet about the reciter's
        // reading and reports only engine failures it can measure; notes that
        // depend on the reciter's intent (missed stop, low evidence) are kept
        // for the reciter who asked to see everything.
        val mode = ReaderPrefs.advisoryAlarm(getApplication())
        val isEngineFact = kind == AdvisoryKind.NO_AUDIO_WINDOW || kind == AdvisoryKind.DECODER_STARVATION
        if (mode == ReaderPrefs.AdvisoryAlarm.HARD_RULES_ONLY && !isEngineFact) return
        val prev = sessionAdvisories[key]
        sessionAdvisories[key] = if (prev == null) {
            Advisory(kind)
        } else if (kind.counting == AdvisoryCounting.ONCE_PER_WORD &&
            prev.kind == kind && prev.kind.counting == AdvisoryCounting.ONCE_PER_WORD
        ) {
            // A frame-shaped condition is a property of the word, not a tally of
            // how long the microphone stayed open. Count once per word per kind.
            prev
        } else if (prev.shouldCount(Advisory(kind))) {
            prev.merge(Advisory(kind))
        } else {
            prev
        }
        _advisoryMap.value = LinkedHashMap(sessionAdvisories)
    }

    /** Record a verdict permanently, if this is the first one for the word. */
    /** WRONG key -> where the mismatch began inside the word, 0..1, or -1. */
    private val wrongStartOf = HashMap<String, Float>()

    /**
     * WRONG key -> the kind split the charging alignment reported: units said
     * with a different sound, units never said, of the word's own units.
     * Report data; no verdict rule reads it. Captured per WRONG frame like
     * `wu`, so the record's last WRONG frame is what the row shows.
     */
    data class MistakeShape(val substituted: Int, val missed: Int, val units: Int)

    private val mistakeShapeOf = HashMap<String, MistakeShape>()

    /**
     * UNKNOWN key -> why there is no terminal verdict, plus the alignment
     * structure behind it. Report data; no verdict rule reads it; no-data is
     * not 0%; UNKNOWN/SKIPPED stay non-verdicts.
     */
    data class UnknownShape(
        val why: String,
        val coverage: Float,
        val substituted: Int,
        val missed: Int,
        val units: Int,
        val window: Boolean,
        val anchored: Boolean,
        val retained: Boolean,
    )

    private val unknownShapeOf = HashMap<String, UnknownShape>()

    /** Word key -> ms from session start at which it first earned a verdict. */
    private val sessionTerminalAt = HashMap<String, Long>()

    /**
     * Word key -> ms from session start at which a later CORRECT acquitted a
     * WRONG. Kept beside [sessionTerminalAt] rather than replacing it: `wt` is
     * the accusation's own time (and the WAV/replay anchor), `wa` is when the
     * colour actually turned green.
     */
    private val sessionAcquittedAt = HashMap<String, Long>()

    /**
     * The verdict timeline for the engine console: every decision at its own
     * instant, newest last. A word normally appears once; it appears twice
     * when a later CORRECT acquits a WRONG, because that is a second decision
     * with its own time. Published from the same latch that stamps `wt`/`wa`
     * into the record, so the console's timeline and the record's timeline are
     * one timeline.
     *
     * Console contract piece (see EngineConsoleScreen): a future engine keeps
     * this flow alive and the night view keeps working. Bounded by the
     * decisions on the same session archive the record writes.
     */
    data class VerdictPoint(
        val key: String,
        val status: WordStatus,
        /** ms since session start, the record's own `wt`/`wa` clock. */
        val atMs: Long,
    )

    private val _verdictTimeline = MutableStateFlow<List<VerdictPoint>>(emptyList())
    val verdictTimeline: StateFlow<List<VerdictPoint>> = _verdictTimeline

    private fun archiveVerdict(key: String, v: WordStatus) {
        val prev = sessionArchive[key]
        // A real verdict is sticky: an absence of evidence must not strip
        // it out. CORRECT is absolute. WRONG is acquitted by a live CORRECT
        // (the reciter proved the word right) but not by SKIPPED or UNKNOWN.
        val sticky = prev == WordStatus.CORRECT ||
            (prev == WordStatus.WRONG && v != WordStatus.CORRECT)
        if (!sticky) {
            sessionArchive[key] = v
        }
        if (v == WordStatus.CORRECT || v == WordStatus.WRONG) {
            val firstTerminal = prev != WordStatus.CORRECT && prev != WordStatus.WRONG
            // A WRONG the reciter has just answered with a full CORRECT is
            // acquitted. It was already counted, so the count does not move;
            // the acquittal gets its own timestamp and timeline point, because
            // the record otherwise said only when the red was earned and never
            // when the green replaced it.
            val acquittal = prev == WordStatus.WRONG && v == WordStatus.CORRECT
            if (firstTerminal || acquittal) {
                // WHEN the word was decided, in ms from the session start.
                //
                // The user reports that colour only appears once most of the
                // ayah is done, and that they want it "at the exact time I
                // finish a word". No record carried that time, so the claim
                // could not be checked - the same blindness that hid the
                // blame position until `wu` existed. This is that measurement:
                // `wt` is the latency between the session opening and the word
                // first earning a verdict, and reading it next to the word's own
                // arrival separates "the engine is slow" from "the engine
                // decided early and the PAINT was late". An acquittal is a
                // second decision, so it moves `wa` and appends its own point;
                // `wt` stays on the accusation the WAV/replay anchors to.
                val atMs = System.currentTimeMillis() - sessionStartedAtMs
                if (firstTerminal) {
                    sessionTerminalCount++
                    sessionTerminalAt[key] = atMs
                }
                if (acquittal) sessionAcquittedAt[key] = atMs
                _verdictTimeline.value = _verdictTimeline.value +
                    VerdictPoint(key, v, atMs)
            }
        }
    }

    /**
     * One ayah's judgment made visible, for the engine console: the expected
     * units from the word-aligned table, the heard units from the ayah's own
     * window, and the mapper's own per-unit and per-word results. Reads only
     * state the engine already computed - the console never triggers an
     * alignment the engine would not have run, and the read costs one DP over
     * the same window the poll just judged.
     *
     * Returns null when the ayah has no window (nothing arrived): the console
     * shows the honest empty state, never a guess.
     */
    data class AyahAlignment(
        /** The flat expected units, in mushaf order. */
        val expected: List<String>,
        /** expected[i] belongs to word wordOf[i] (0-based in the ayah). */
        val wordOf: IntArray,
        /** The window's heard units, in arrival order. */
        val heard: List<String>,
        /** heard[i] was charged to word emitWord[i] (-1 = unmatched). */
        val emitWord: IntArray,
        /** The alignment's own per-word verdicts for this ayah. */
        val statuses: List<WordStatus>,
        /** Per-word matched-unit share, -1 = no evidence. */
        val coverage: FloatArray,
    )

    fun ayahAlignmentFor(surah: Int, ayah: Int): AyahAlignment? {
        val exp = com.iqra.quran.ml.PhonemeMapper.expected(surah, ayah) ?: return null
        val obs = ayahObs(surah, ayah) ?: return null
        if (obs.isEmpty()) return null
        val res = com.iqra.quran.ml.PhonemeMapper.judge(obs, exp)
        // SNAPSHOTS, not views: `obs` is a window over the live emission log,
        // which the poll loop mutates on its own thread. The console reads
        // this alignment during composition and data-class equals walks the
        // lists element by element - a list changing under that walk is the
        // ConcurrentModificationException a live session threw mid-recitation
        // (11-01 05:58). Frozen at the boundary; the poll loop keeps its log.
        return AyahAlignment(
            expected = exp.units.toList(),
            wordOf = exp.unitWord.copyOf(),
            heard = obs.toList(),
            emitWord = res.emitWord,
            statuses = res.statuses,
            coverage = res.wordCoverage,
        )
    }

    /** The session clock the record's `wt` and the frame ring run on. 0 = no session. */
    fun sessionNowMs(): Long =
        if (!recording.value) 0L
        else SystemClock.elapsedRealtime() - sessionStartMono

    /**
     * Latch for the surah-end page advance. Set when the reader has been taken
     * to the next surah's opening, cleared when the lock actually moves there.
     * Without it the page follows a noisy coverage threshold and oscillates.
     */
    private var handoffPageShown = false

    private var sessionStartedAtMs = 0L
    private var startSurahToFile = 0
    private var pollsSinceFlush = 0

    // The session's own sound, written continuously beside the record
    // (filesDir/sessions/<record>.wav). `sessionTeeName` is null until the tee
    // opens and the flush omits the audio fields then; the frozen pair below
    // carries the closed counts into the final flush, which runs after
    // stopSessionTee() so `audioSamples` equals the WAV's frames exactly.
    private var sessionTeeName: String? = null
    private var sessionAudioStartMs = 0L
    private var sessionAudioSamples = 0L

    /** True between startRecite and stopRecite; gates the periodic flush. */
    private var sessionActive = false

    /**
     * True while the reader has asked the engine to stop listening.
     *
     * Deliberately neither `sessionActive` nor `!_recording.value`: both of those
     * mean the session is OVER. This is the third state - the session is live, the
     * lock is where it was, the archive holds every verdict earned so far, and
     * nothing new is being judged. Only [setPaused] writes it.
     */
    @Volatile private var listeningPaused = false

    private val _paused = MutableStateFlow(false)

    /** Mirrors [listeningPaused]: session live, nothing being judged. */
    val paused: StateFlow<Boolean> = _paused

    /**
     * Stop judging without ending the session.
     *
     * Pause used to call `stopRecite("paused")` - the same call as End - so
     * tapping it ended the recitation, flushed the record, released the
     * AudioRecord and closed the decoder, and the UI auto-finished 700 ms later
     * into the session report. It could not be undone: `startRecite` refuses to
     * run twice, and `sessionArchive` had already been cleared on the way in.
     *
     * There is no recorder-level pause to reach for instead. `AudioRecorder`
     * offers start/stop/reset and nothing between them; `stop()` RELEASES the
     * AudioRecord, and `start()` calls `reset()`, which rewinds the absolute
     * sample cursor to zero while `fedAbs` keeps the old value - so `readSince`
     * would return null on every poll for ever. A stop/start pause is not slow,
     * it is broken. The VAD cannot be deafened either: sherpa-onnx has no
     * SetThreshold, and `noiseFloor` cannot help because the gate is
     * `quiet && vadSilent != false` - a Silero speech detection opens it however
     * high the floor is.
     *
     * So the pause is enforced at the only seam that can be: the poll loop's
     * handoff to the recogniser. The loop keeps ticking, the ring keeps filling,
     * the session stays armed, and every poll while paused returns before the
     * decoder is touched.
     *
     * Read-only with respect to session state: `sessionActive`, `sessionGen`,
     * `lockedAyah`, `sessionArchive`, `sessionStatuses` and `frameRing` are all
     * left exactly as they were, so pausing cannot cost a verdict already
     * earned. Safe to call repeatedly - the early return means the state it
     * already holds writes nothing and logs nothing.
     */
    fun setPaused(paused: Boolean) {
        if (listeningPaused == paused) return
        listeningPaused = paused
        _paused.value = paused
        // One voice at a time. Resuming with the reference reciter still playing
        // would have the engine judge him.
        if (paused) recitingTurn.release() else {
            pausePlayback()
            recitingTurn.take(alone = true)
        }
        // The pause reaches under the surface: the capture itself is
        // suspended, so no audio is kept - ring or session WAV - for the
        // moments the reciter excluded. Judging was already held here; a
        // pause that kept recording while the screen stood still was a lie
        // about what the session would contain. Resumption reopens both from
        // the same session.
        recorder.setCapturePaused(paused)
        // The gate reason is left to the loop, which owns that flow and rewrites it
        // within 250 ms either way; two writers would race for no benefit.
        diag(if (paused) "listening paused (capture suspended)" else "listening resumed (capture live)")
    }

    /**
     * A pause belongs to the session it was made in.
     *
     * Nothing cleared it, so a session ended while paused handed the flag to
     * the next one: the screen said "listening", the recorder dropped every
     * sample and the loop judged nothing. Called on both sides of a session.
     */
    private fun clearPause() {
        recitingTurn.release()
        listeningPaused = false
        _paused.value = false
        recorder.setCapturePaused(false)
    }

    /** Force a write. Called on a timer, and on session end. */
    /**
     * Letters of the mushaf text over the session's CORRECT words, counted
     * silently. Only the verified reading counts: unheard and contradicted
     * words are not credited. Letters = base-letter codepoints of
     * MushafWord.text (U+0621-064A plus alef-wasla U+0671); every haraka,
     * waqf mark and superscript sign is stripped. 0 while no mushaf pages
     * are loaded - a silent zero, not a guessed one.
     */
    private fun sessionLetters(): Long {
        val pages = _mushaf.value ?: return 0L
        val bySurah = HashMap<Int, Map<Int, MushafWord>>()
        var total = 0L
        for ((key, st) in sessionArchive) {
            if (st != WordStatus.CORRECT) continue
            val p = key.split(":")
            val surah = p.getOrNull(0)?.toIntOrNull() ?: continue
            val ayah = p.getOrNull(1)?.toIntOrNull() ?: continue
            val wiv = p.getOrNull(2)?.toIntOrNull() ?: continue
            val words = bySurah.getOrPut(surah) {
                Mushaf.wordsForSurah(pages, surah)
                    .associate { ((it.verse shl 10) or it.wordInVerse) to it }
            }
            val mw = words[(ayah shl 10) or wiv] ?: continue
            for (ch in mw.text) {
                val cp = ch.code
                if (cp in 0x0621..0x064A || cp == 0x0671) total++
            }
        }
        return total
    }

    fun flushSessionRecord(ended: Boolean, reason: String? = null) {
        if (!sessionCaptureEnabled() && !ended) return
        // A tick that fires after the session was torn down would rewrite the
        // good final record with post-reset counters. Measured: the Al-Fatiha
        // session held 192 frames and reported moves=0, because exactly that
        // happened. Only an explicit end write may run once the session is over.
        if (!ended && !sessionActive) return
        val dir = sessionsDir()
        val f = File(dir, currentSessionName())
        val tmp = File(dir, currentSessionName() + ".tmp")
        val sb = StringBuilder(FRAME_RING * 96 + 4096)
        // "v":2 - `wu` is a fraction of the word's own units (first unit 0,
        // last 1000). The v1 writer's denominator was the charge's own
        // position, so its `wu` was only ever 0 or 1000; readers branch on
        // this field rather than guessing which normalisation wrote a value.
        sb.append("{\"v\":2,\"build\":\"").append(buildTag).append('"')
            .append(",\"startedAt\":").append(sessionStartedAtMs)
            .append(",\"flushedAt\":").append(System.currentTimeMillis())
            .append(",\"ended\":").append(ended)
            .append(",\"reason\":\"").append(reason ?: "").append('"')
            .append(",\"surahStart\":").append(startSurahToFile)
            .append(",\"surahNow\":").append(activeSurah)
            .append(",\"lockNow\":").append(lockedAyah)
            .append(",\"gen\":").append(sessionGen)
            .append(",\"wpmEma\":").append(f1(wpmEma))
            .append(",\"noiseFloor\":").append(f3(noiseFloor))
            .append(",\"vad\":").append(sessionVad)
            .append(",\"thresholds\":{")
            .append("\"advance\":").append(f3(ADVANCE_COVERAGE))
            .append(",\"strong\":").append(f3(STRONG_COVERAGE))
            .append(",\"weak\":").append(f3(WEAK_COVERAGE))
            .append(",\"follow\":").append(f3(FOLLOW_IDENTITY))
            .append(",\"back\":").append(f3(BACK_COVERAGE))
            .append(",\"handoff\":").append(f3(HANDOFF_COVERAGE))
            .append(",\"stuck\":").append(f3(STUCK_COVERAGE))
            .append(",\"wrongMinHeard\":").append(f3(PhonemeMapper.WRONG_MIN_HEARD))
            .append("}")
            .append(",\"counters\":{")
            .append("\"fedTotal\":").append(fedTotal)
            .append(",\"fedSess\":").append(sessionFed)
            .append(",\"gateClosed\":").append(gateClosedFrames)
            .append(",\"moves\":").append(sessionMoves)
            .append(",\"reversals\":").append(sessionReversals)
            .append(",\"evaluations\":").append(sessionEvaluations)
            // Three counts, because one number cannot answer the question.
            //
            // `judgedWords` used to be the archive SIZE, so it counted SKIPPED
            // and UNKNOWN as if they were verdicts. Over a 302 s recitation that
            // reported 389 judged words while recording 0 CORRECT and 0 WRONG,
            // and accuracy divided by words nobody attempted - a headline that
            // looked like a measurement and was an artefact of the denominator.
            .append(",\"evaluatedWords\":").append(sessionArchive.size)
            .append(",\"judgedWords\":").append(sessionTerminalCount)
            // The session's letter count over CORRECT words only, counted
            // silently into the record - a factual figure a reader may consult
            // (letter counting has its basis in Sunan al-Tirmidhi 2910), never
            // a reward score displayed at anyone. Letters are base-letter
            // codepoints of MushafWord.text; marks stripped.
            .append(",\"letters\":").append(sessionLetters())
            // The cadence the loop actually delivered, so the record can say
            // whether the timing constants were operating on the truth. The
            // declared interval is FEED_POLL_SEC = 250 ms; measured over the
            // Al-Kahf session the loop delivered a median of 563 ms.
            .append(",\"pollSec\":").append(f3(pollSec))
            .append(",\"workPollSec\":").append(f3(workPollSec))
            .append(",\"declaredPollSec\":").append(f3(SherpaVad.FEED_POLL_SEC))
            .append(",\"noWindowWords\":").append(sessionNoWindowWords)
            .append(",\"emptyWindows\":").append(sessionEmptyWindows)
            .append(",\"frameErrors\":").append(frameErrors)
            .append(",\"unjudgeableAyahs\":").append(unjudgeableKeys.size)
            // The keys, written with a first-flag like the arrivals object:
            // separators belong to the join, the brackets do not. A quoted
            // join inside always-open brackets printed [""] for an empty set,
            // which a reader counts as one unjudgeable ayah named "".
            .append(",\"unjudgeableKeys\":[")
            var firstUj = true
            for (k in unjudgeableKeys) {
                if (!firstUj) sb.append(',')
                firstUj = false
                sb.append('"').append(k).append('"')
            }
            sb.append(']')
            .append("}")
            .append(",\"frames\":")
        frameRing.appendJson(sb)
        // Only the words that carry a verdict. CORRECT for a whole surah is
        // thousands of entries and tells us nothing we cannot derive.
        // Every word the session judged, from the archive - not the paint map,
        // which forgets. Previously this loop read sessionStatuses and skipped
        // CORRECT, which made a perfectly clean session record as ZERO verdicts
        // and read like a wipe. An instrument that reports a filtered view as
        // though it were the whole is worse than one that reports nothing.
        // The phonemes the model actually emitted, in order, with the absolute
        // index the first of them occupies. `wu` already says WHERE in a word
        // the blame landed, and `wt` says WHEN it was decided, but neither says
        // WHAT was heard - and that absence is what stopped the residual blame
        // class from being named.
        //
        // Measured, 15 October: 10 of 14 false accusations on real noisy
        // recitation sat on a word's last unit, every one of them on a letter
        // inside FINAL_VOWELLESS where final_vowel_parity proves the rule fires.
        // The build contained the fix. So the emission is not the bare/vowelled
        // pair the rule covers, and nothing on the record could say what it was.
        //
        // With this, a replay reconstructs exactly the window the app judged an
        // ayah against - [arrival(N-1), arrival(N+1)) - re-runs the alignment,
        // and sees which emitted symbol was charged against which expected unit.
        // That distinguishes a table defect from an emission the rule does not
        // cover from a genuine mistake, which is the whole point.
        //
        // Bounded by the same cap that already bounds the live log, so a long
        // session cannot inflate the record. Arrivals are absolute indices into
        // this array's base, which is what makes them survive the trim.
        sb.append(",\"emissionBase\":").append(emissionBase)
        sb.append(",\"emissions\":[")
        var firstSym = true
        for (s in emissionLog) {
            if (!firstSym) sb.append(',')
            firstSym = false
            sb.append('"').append(s).append('"')
        }
        sb.append("]")
        // WHEN each retained symbol arrived, on `wt`'s clock, one entry per
        // retained emission and in the same order. With `wt` this is the split
        // "a slow engine" vs "a late paint" needed to argue the 2.65s floor:
        // verdict time minus the arrival of the last symbol in the judged
        // window is the engine's delay, the rest is paint and poll cadence.
        sb.append(",\"emMs\":[")
        var firstMs = true
        for (t in emissionMs) {
            if (!firstMs) sb.append(',')
            firstMs = false
            sb.append(t)
        }
        sb.append("]")
        // The absolute index at which the lock arrived on each ayah, so a
        // replay can rebuild the very window ayahObs() built.
        //
        // Only arrivals INSIDE the retained emission log are written. An arrival
        // below the base points at symbols that no longer exist, and writing it
        // made the replay fill the gap with a default - a window spanning the
        // whole session, which then "explained" 10 of 14 false accusations with
        // 1,200 symbols of the wrong ayah. A record that cannot rebuild its own
        // windows must say so, not invent them.
        sb.append(",\"arrivals\":{")
        var firstArr = true
        val logEnd = emissionBase + emissionLog.size
        for ((k, v) in ayahArrival) {
            if (v < emissionBase || v > logEnd) continue
            if (!firstArr) sb.append(',')
            firstArr = false
            sb.append('"').append(k).append("\":").append(v)
        }
        sb.append("}")
        // The span end each ayah's own alignment placed - the same map the
        // span-end trim reads. Arrivals alone can rebuild only the RAW window;
        // the app judges the TRIMMED one, so a charge the replay cannot
        // reproduce (blamed in an earlier poll, clean in the end-of-session
        // window) stayed unrecoverable. With spans the replay applies
        // applySpanEndTrim's exact arithmetic and rebuilds the window the app
        // actually judged against. Same retention filter as arrivals: a span
        // end outside the surviving log names a position that no longer
        // exists, and a record that cannot rebuild its own windows must say
        // so, not invent them.
        sb.append(",\"spans\":{")
        var firstSpan = true
        for ((k, v) in ayahSpanEnd) {
            if (v < emissionBase || v > logEnd) continue
            if (!firstSpan) sb.append(',')
            firstSpan = false
            sb.append('"').append(k).append("\":").append(v)
        }
        sb.append("}")
        // The session's own audio: a WAV beside this record, continuous (the
        // ring the recogniser reads keeps only the last 30 s), aligned to the
        // record's clock by the wall time of its FIRST sample. Strictly
        // additive: readers treat the absence of `audioFile` as "no audio
        // kept", which is every record before this build.
        if (sessionTeeName != null) {
            val live = recorder.teeWriter()
            sb.append(",\"audioFile\":\"").append(sessionTeeName).append('"')
                .append(",\"audioStartMs\":")
                .append(if (live != null && live.firstSampleAtMs > 0L) live.firstSampleAtMs else sessionAudioStartMs)
                .append(",\"audioSamples\":").append(live?.samples ?: sessionAudioSamples)
        }
        sb.append(",\"words\":[")
        var first = true
        for ((k, v) in sessionArchive) {
            if (!first) sb.append(',')
            first = false
            // WRONG words carry WHERE in the word the mismatch began, as a
            // 0..1000 fraction of its own units: 0 the first unit, 1000 the
            // last, fractions between ("v":2). A whole-corpus sweep and the
            // device disagreed about which words are accused - the first word of
            // an ayah, 42% in the harness and 10% on the phone - and neither
            // figure could say where the mismatch sat. `wu` answers that from
            // the device, offline, for every future session.
            val frac = when (v) {
                WordStatus.WRONG -> wrongStartOf[k] ?: -1f
                else -> -1f
            }
            sb.append("{\"key\":\"").append(k).append("\",\"st\":\"").append(v.name).append("\"")
            if (frac >= 0) {
                sb.append(",\"wu\":").append((frac * 1000f).toInt())
            }
            // The kind split, from the same alignment that charged the word:
            // units answered with a different sound, units never answered, of
            // the word's own units. Only a WRONG row carries it, and only when
            // the charging alignment reported one - older builds and demoted
            // rows write exactly what they always wrote.
            val shape = if (v == WordStatus.WRONG) mistakeShapeOf[k] else null
            if (shape != null) {
                sb.append(",\"wsub\":").append(shape.substituted)
                    .append(",\"wmiss\":").append(shape.missed)
                    .append(",\"wunits\":").append(shape.units)
            }
            sessionTerminalAt[k]?.let {
                sb.append(",\"wt\":").append(it)
            }
            sessionAcquittedAt[k]?.let {
                sb.append(",\"wa\":").append(it)
            }
            // UNKNOWN rows carry their own structure, never WRONG kind fields:
            // why no terminal verdict, unit coverage, sub/missed/total, window
            // and anchor availability. Report-only; not counted as verdict.
            if (v == WordStatus.UNKNOWN) {
                unknownShapeOf[k]?.let { u ->
                    sb.append(",\"uwhy\":\"").append(u.why).append('\"')
                        .append(",\"ucov\":").append(if (u.coverage < 0f) -1f else u.coverage)
                        .append(",\"usub\":").append(u.substituted)
                        .append(",\"umiss\":").append(u.missed)
                        .append(",\"utot\":").append(u.units)
                        .append(",\"uwin\":").append(u.window)
                        .append(",\"uanchor\":").append(u.anchored)
                        .append(",\"uret\":").append(u.retained)
                }
            }
            sb.append("}")
        }
        sb.append("]")
        // Advisories exist to be read by a person making a recitation plan,
        // not to be line-for-line matched against the words array. A compact
        // count per reason plus the words is enough in the record.
        sb.append(",\"advisories\":[")
        var firstAdv = true
        for ((k, a) in sessionAdvisories) {
            if (!firstAdv) sb.append(',')
            firstAdv = false
            sb.append("{\"key\":\"").append(k).append("\",\"kind\":\"").append(a.kind.name)
                .append("\",\"count\":").append(a.count).append('}')
        }
        sb.append("]")
        // Per-ayah status COUNTS, including SKIPPED and CORRECT.
        //
        // The words array above deliberately omits SKIPPED and CORRECT - a surah
        // of them is thousands of entries and derives from the rest. But the
        // user's report that "some ayat are not masked with colouring" is almost
        // certainly about SKIPPED, which is precisely what the mask renders as
        // untouched, and excluding it made that lead invisible. Counts per ayah
        // are O(ayat) and answer it: a fixed set of ayat would show up as the
        // same handful of keys with a low CORRECT count every session.
        sb.append(",\"ayahStatus\":[")
        val byAyah = LinkedHashMap<String, IntArray>()
        for ((k, v) in sessionArchive) {
            val parts = k.split(":")
            if (parts.size < 3) continue
            val a = byAyah.getOrPut("${parts[0]}:${parts[1]}") { IntArray(4) }
            val idx = when (v) {
                WordStatus.CORRECT -> 0
                WordStatus.WRONG -> 1
                WordStatus.SKIPPED -> 2
                else -> 3
            }
            a[idx]++
        }
        var firstA = true
        for ((k, a) in byAyah) {
            if (!firstA) sb.append(',')
            firstA = false
            // "surah:ayah" -> expected word count, so the record carries its own
            // denominator. Zero is written rather than omitted when the surah was
            // never loaded, which the report already treats as "this record does
            // not say" instead of "a scope of zero words".
            val sn = k.substringBefore(':').toIntOrNull() ?: 0
            val an = k.substringAfter(':').toIntOrNull() ?: 0
            val expected = surahAyahWordCount[sn]?.get(an) ?: 0
            sb.append("{\"ayah\":\"").append(k).append("\",\"correct\":").append(a[0])
                .append(",\"wrong\":").append(a[1])
                .append(",\"skipped\":").append(a[2])
                .append(",\"unknown\":").append(a[3])
                .append(",\"words\":").append(expected).append('}')
        }
        sb.append("]")
        // Ayat fully decided - every word the mushaf gives the ayah carries a
        // verdict (CORRECT or WRONG; SKIPPED and UNKNOWN are absence). A
        // factual completion count, written silently like the letter count.
        val ayatDone = byAyah.count { (k, a) ->
            val sn = k.substringBefore(':').toIntOrNull() ?: 0
            val an = k.substringAfter(':').toIntOrNull() ?: 0
            val expected = surahAyahWordCount[sn]?.get(an) ?: 0
            expected > 0 && a[0] + a[1] >= expected
        }
        sb.append(",\"ayatDone\":").append(ayatDone)
        // The diag tail carries the lock moves, handoffs and any diag() the
        // policy emitted - in order, with the reason each move happened.
        sb.append(",\"diagTail\":[")
        // The event ring spans the view-model's whole lifetime, so a raw copy
        // gave every record the tail of the session BEFORE it: a surah-106
        // record's first 24 of 41 rows were a surah-4 session's moves and its
        // pinned-escape diag. A record owns one session, and its story is
        // written between the previous session's end row and its own end -
        // the end row is what the fence hooks onto because it carries the
        // jump that led in. A periodic flush mid-session, and a session that
        // was cancelled before its poll loop ever wrote "session start", both
        // keep the fence pointing at the last end row so their own rows stay.
        val diagStory = diagBuffer.toList()
        val startIdx = diagStory.indexOfLast { it.contains("session start s=") }
        val fenceIdx = if (startIdx >= 0) {
            val prevEnd = diagStory.subList(0, startIdx)
                .indexOfLast { it.contains("session end reason=") }
            if (prevEnd >= 0) prevEnd else startIdx
        } else {
            diagStory.indexOfLast { it.contains("session end reason=") }
        }
        val tail = if (fenceIdx >= 0) diagStory.subList(fenceIdx, diagStory.size).takeLast(300)
        else diagStory.takeLast(300)
        for ((i, line) in tail.withIndex()) {
            if (i > 0) sb.append(',')
            sb.append('"').append(line.replace('\\', '/').replace('"', '\'')).append('"')
        }
        sb.append("]}")
        runCatching {
            tmp.writeText(sb.toString())
            // rename is atomic within a directory, so a process death mid-write
            // leaves the previous good file rather than a truncated one.
            if (!tmp.renameTo(f)) { f.writeText(sb.toString()); tmp.delete() }
        }
        if (ended) pruneSessions()
    }

    private fun pruneSessions() {
        val keep = sessionKeepCount()
        val files = sessionsDir().listFiles { _, n -> n.endsWith(".json") } ?: return
        if (files.size <= keep) return
        files.sortedBy { it.lastModified() }
            .take(files.size - keep)
            .forEach { f ->
                runCatching { f.delete() }
                // The session's audio goes with its record: a WAV that
                // outlives the record it belongs to is evidence nobody can
                // align or delete from the UI.
                runCatching {
                    File(f.parentFile, f.name.removeSuffix(".json") + ".wav").delete()
                }
            }
    }

    /**
     * Open the session's WAV and sweep the orphans a crash leaves behind: a
     * WAV whose record never landed (process death before the first flush) is
     * evidence of nothing and must not accumulate beside real sessions. A WAV
     * whose record EXISTS is never touched here - deleting audio a record
     * still names would make `audioSamples` a lie.
     */
    private fun startSessionTee() {
        sessionTeeName = null
        sessionAudioStartMs = 0L
        sessionAudioSamples = 0L
        _sessionSound.value = false
        if (!sessionCaptureEnabled()) return
        val dir = sessionsDir()
        val wavName = currentSessionName().removeSuffix(".json") + ".wav"
        val wavs = dir.listFiles { _, n -> n.endsWith(".wav") } ?: return
        for (w in wavs) {
            if (w.name == wavName) continue
            if (File(dir, w.name.removeSuffix(".wav") + ".json").exists()) continue
            runCatching { w.delete() }
        }
        runCatching {
            recorder.startTee(File(dir, wavName))
            sessionTeeName = wavName
        }
        _sessionSound.value = sessionTeeName != null
        diag(if (sessionTeeName != null) "session sound → $wavName (kept on this device only)"
             else "session sound: WAV open failed - record will carry no audio")
    }

    /**
     * Close the session WAV and freeze the counts the final flush will name.
     * Must run BEFORE that flush: samples can still land between the flush and
     * `recorder.stop()`, and the record's `audioSamples` must equal the WAV's
     * frames exactly.
     */
    private fun stopSessionTee() {
        val closed = runCatching { recorder.stopTee() }.getOrNull()
        if (closed != null) {
            sessionAudioSamples = closed.samples
            if (closed.firstSampleAtMs > 0L) sessionAudioStartMs = closed.firstSampleAtMs
        }
        _sessionSound.value = false
    }

    fun frameRingDump(): String {
        val sb = StringBuilder(FRAME_RING * 64 + 1024)
        sb.append("#iqra-frame-ring v1")
            .append(" build=").append(buildTag.ifEmpty { "?" })
            .append(" surah=").append(activeSurah)
            .append(" wpmEma=").append(f1(wpmEma))
            .append(" noiseFloor=").append(f3(noiseFloor))
            .append(" gateClosedFrames=").append(gateClosedFrames)
            .append(" fedTotal=").append(fedTotal)
            .append(" fedSess=").append(sessionFed)
            .append(" sessionGen=").append(sessionGen)
            .append(" ADVANCE_COVERAGE=").append(f3(ADVANCE_COVERAGE))
            .append(" STRONG_COVERAGE=").append(f3(STRONG_COVERAGE))
            .append(" WEAK_COVERAGE=").append(f3(WEAK_COVERAGE))
            .append(" FOLLOW_IDENTITY=").append(f3(FOLLOW_IDENTITY))
            .append(" BACK_COVERAGE=").append(f3(BACK_COVERAGE))
            .append(" HANDOFF_COVERAGE=").append(f3(HANDOFF_COVERAGE))
            .append(" STUCK_COVERAGE=").append(f3(STUCK_COVERAGE))
            .append(" tags=0:decided,1:empty_slice,2:handoff,3:escape")
            .append(" tag2_nextCov_is=handoff_coverage")
            .append(" tag3_nextCov_is=escape_coverage")
            .append(" rows=").append(frameRing.rowCount())
            .append('/').append(FRAME_RING)
            .append(" oldest_first tRel_ms=since_session_start")
            .append('\n')
        sb.append("#tRel\tsurah\tlock\tnextCov\thereCov\tbackCov\tjumpTo\tjumpCov")
            .append("\tsyms\tobsN\tgen\ttag\n")
        frameRing.appendRows(sb)
        return sb.toString()
    }

    /**
     * What stopped the engine, as a name rather than a sentence.
     *
     * It used to be an English string written here, so an Arabic reader was
     * told in English - and the two failures that matter most, a microphone
     * that will not open and an exception while loading, set nothing at all.
     * The screen owns the wording; this owns the fact.
     */
    enum class EngineHint {
        FILES_MISSING, START_FAILED, MIC_DENIED, MIC_UNAVAILABLE, MIC_LOST, DECODER_STOPPED,
        WORD_BOXES_MISSING,
    }

    fun clearEngineHint() {
        _engineHint.value = null
    }

    /** The reader declined the microphone. Nothing started, and the screen has to
     *  say so: it used to go on reading "Listening". */
    fun microphoneRefused() {
        _engineHint.value = EngineHint.MIC_DENIED
    }

    private val _engineHint = MutableStateFlow<EngineHint?>(null)
    val engineHint: StateFlow<EngineHint?> = _engineHint

    /** Installed build tag (CI run number) so builds are verifiable on-device. */
    val buildTag: String by lazy {
        try {
            val app = getApplication<Application>()
            val code = if (android.os.Build.VERSION.SDK_INT >= 33) {
                app.packageManager.getPackageInfo(
                    app.packageName,
                    android.content.pm.PackageManager.PackageInfoFlags.of(0),
                ).versionCode
            } else {
                @Suppress("DEPRECATION") app.packageManager.getPackageInfo(app.packageName, 0).versionCode
            }
            "#$code"
        } catch (_: Exception) {
            ""
        }
    }

    private val prefs = app.getSharedPreferences("iqra", Context.MODE_PRIVATE)
    private val _lastRead = MutableStateFlow(loadLast())
    val lastRead: StateFlow<Pair<Int, Int>?> = _lastRead

    private fun loadLast(): Pair<Int, Int>? {
        val s = prefs.getInt("last_surah", -1)
        val p = prefs.getInt("last_page", -1)
        return if (s > 0 && p > 0) s to p else null
    }

    /**
     * Records the last page read. The surah is derived FROM the page, not
     * passed in: the reader screen's surah parameter is frozen at open time, so
     * passing it stored nonsense like (Al-Fatiha, page 6) after swiping into
     * Al-Baqarah.
     */
    fun saveLastRead(page: Int) {
        val (s, _) = anchorForPage(page) ?: return
        prefs.edit().putInt("last_surah", s).putInt("last_page", page).apply()
        _lastRead.value = s to page
    }

    private val _bookmarks = MutableStateFlow(loadBookmarks())
    val bookmarks: StateFlow<Set<Int>> = _bookmarks

    private fun loadBookmarks(): Set<Int> {
        val raw = prefs.getStringSet("bookmarks", emptySet()) ?: emptySet()
        return raw.mapNotNull { it.toIntOrNull() }.toSet()
    }

    fun toggleBookmark(page: Int) {
        val cur = _bookmarks.value.toMutableSet()
        if (!cur.add(page)) cur.remove(page)
        prefs.edit().putStringSet("bookmarks", cur.map { it.toString() }.toSet()).apply()
        _bookmarks.value = cur
    }

    private val recorder = AudioRecorder(16000)
    private var activeSurah: Int = 1
    private var lockedAyah: Int = 1
    @Volatile private var pageNumber: Int = 1
    private var verseWords: Map<Int, List<MushafWord>> = emptyMap()

    /**
     * Bumped whenever [verseWords] is rebuilt, so observers recompute instead of
     * holding words from the surah they were on when they first composed.
     *
     * The control-bar preview used to build its word list itself:
     * `remember(activeVerse, mushaf) { allWords.filter { it.surah == surah ... } }`
     * — `surah` read in the body but absent from the keys, so travelling between
     * two surahs that sat on the same ayah number never invalidated it and the
     * bar kept showing the previous surah while the colouring tracked the new
     * one correctly. The identical bug had already been fixed once, for the
     * header. Rather than add the missing key, the lookup now lives here where
     * the map is rebuilt, and this counter makes it observable — so there is no
     * remembered value left to go stale.
     */
    private val _wordsVersion = MutableStateFlow(0)
    val wordsVersion: StateFlow<Int> = _wordsVersion

    /** Words of [ayah] in the active surah, in reading order. O(ayah). */
    fun standWordsFor(ayah: Int): List<MushafWord> =
        verseWords[ayah].orEmpty().sortedBy { it.wordInVerse }
    private var versePage: Map<Int, Int> = emptyMap()

    /**
     * Expected words per ayah, per surah, for the ayat this process has loaded.
     *
     * This exists so a session record can say what the denominator WAS, and it
     * did not: the writer emitted `correct/wrong/skipped/unknown` per ayah and
     * nothing else, while the reader was already looking for a `words` field.
     * A sum of zero is what the report then had to print, so a session of 23
     * words correctly judged from a 29-word scope rendered as a bare "23" with
     * no denominator - honest, and useless, because the one number that tells a
     * reciter whether they finished is the one that was missing.
     *
     * Keyed by surah as well as ayah, and deliberately NOT cleared on handoff: a
     * session that walks into the next surah still has to be able to report the
     * ayat it left behind.
     *
     * The count is the whole word list, matching the live denominator in
     * `LiveMode` and `scopeProgress`. It must NOT drop the verse-ending word:
     * `isVerseEnd` marks a real word that merely carries the ayah number after
     * it, and excluding it loses one word per ayah - 29 counted as 22 for Al-
     * Fatiha. Three numbers called "words" must agree, and the only way they do
     * is if none of them quietly subtracts a word somebody actually recited.
     */
    private val surahAyahWordCount = HashMap<Int, Map<Int, Int>>()

    private var pendingNextAyah: Int? = null
    private var pendingBackAyah: Int? = null
    private var pendingBackFrames: Int = 0
    private var pendingNextFrames: Int = 0
    private var zipformerOn = false
    /**
     * Bumped whenever a session starts or is torn down. The polling loop
     * captures the value it started with and exits if it changes, so a loop
     * left over from a previous session can never feed the stream that a newer
     * session just created.
     */
    @Volatile private var sessionGen = 0
    /**
     * Session accounting for the end-of-session summary. fedTotal is NOT one
     * of these: advanceLockTo zeroes it on every move (it is the clock of the
     * current stream), so a session total needs its own counter fed from the
     * same place fedTotal is fed. gateClosedFrames is the time the silence
     * gate rejected, which used to be time the decoder never saw - silent,
     * and therefore indistinguishable from a decoder that had nothing.
     */
    private var sessionStartMono = SystemClock.elapsedRealtime()
    private var sessionRan = false
    private var sessionFed = 0L
    private var gateClosedFrames = 0L
    private var sessionMoves = 0
    private var sessionReversals = 0
    private var sessionBackMoves = 0
    private var sessionJumps = 0
    private var lastMoveDir = 0
    /** Absolute samples consumed from the recorder's cumulative buffer. Long,
     *  because that counter is Long and it keeps climbing for the life of the
     *  session. */
    private var fedAbs = 0L
    private val _decoderState = MutableStateFlow("idle")
    val decoderState: StateFlow<String> = _decoderState
    private var noiseFloor = SILENCE_RMS

    /**
     * Whether this session had a working voice-activity detector.
     *
     * The gate admits audio when EITHER the level clears the floor OR the VAD
     * hears speech, so the VAD is what rescues a quiet reciter: without it, a
     * whisper is judged by RMS alone and sits under the calibrated floor. That
     * is the whole difference between "whispering was not heard" and "the app
     * was deaf for that session", and the record could not tell them apart -
     * `noiseFloor` was written, the VAD's availability was not, and it existed
     * only in a live label that was gone by the time anyone read the record.
     *
     * So it is evidence now. A session that judged badly and ran without a VAD
     * is diagnosable; the same session with one is a different question, and
     * they no longer look alike.
     */
    private var sessionVad = false
    private var lastTokenTime = 0L
    private var lastRecoveryTime = 0L
    /** Consecutive zero-token recovery attempts; escalates to a real error
     *  instead of looping a reset that can never succeed. */
    private var starvedRecoveries = 0
    private var lastFrameError: String? = null

    /** Frames that threw this session. Written to the record; zero is the claim. */
    private var frameErrors = 0
    // Tail replay: bounds emission history without losing rolling context on
    // advance. fedTotal counts every sample fed to the current stream.
    private var fedTotal = 0L
    private var tailBuf = FloatArray(0)
    // Tokens at or below this stream-clock timestamp belong to the re-fed
    // tail, not new audio. Zero unless the current stream was seeded by
    // replays of the previous stream's tail.
    private var streamDropBeforeSec = 0f
    private var lastEmitCount = 0
    // Per-ayah emission slice: window ayat align against emissions heard
    // since the lock last moved — never against other ayat's history.
    // Kills cross-ayah ghost matches (partial reveals of unrecited text).
    /**
     * Where the lock's own evidence begins, as an ABSOLUTE index in
     * [emissionLog] - the same coordinate every ayah window uses.
     *
     * It used to be a cursor into the current stream, set to "now" at the first
     * poll after a move. Two things were lost that way. Whatever the reciter
     * had already said of the NEXT ayah when the lock moved was discarded, so on
     * short ayat - where the lock is routinely a word or two late - the next one
     * could no longer reach the coverage it needs and the lock stood still,
     * then leapt. And the first batch of sounds after every reset was skipped,
     * because it might have been the replayed tail; the tail is now dropped by
     * its timestamps, so that batch is new speech.
     */
    private var sliceFrom = 0

    /** Consecutive frames the next surah's opening has looked like the target. */
    private var handoffFrames = 0

    /**
     * The sibling-surah escape streak (see the escape block in the poll loop):
     * which sibling has qualified and for how many consecutive frames.
     */
    private var escapeSurah = 0
    private var escapeFrames = 0

    /** CORRECT + WRONG words recorded this session. What "judged" has to mean. */
    private var sessionTerminalCount = 0

    /**
     * Words abandoned because their window was empty although the lock had been
     * there. Non-zero means the stale-index failure is back, and every one of
     * these words reaches the reader as UNKNOWN - invisible, which is why it
     * needs its own counter rather than being inferred from the totals.
     */
    private var sessionNoWindowWords = 0

    /** How many times that happened, so a repeated trigger is distinguishable. */
    private var sessionEmptyWindows = 0

    // ---- session-scoped emission log ------------------------------------
    //
    // THE BUG THAT MADE EVERY WORD UNKNOWN, found on the device.
    //
    // `sherpa-onnx`'s `rec.getResult()` returns the tokens emitted SINCE THE
    // LAST `reset()`. `resetAudioPipeline()` calls `resetStream()` on EVERY lock
    // move - 19 times in one recorded session, 29 in another - so
    // `res.symbols` restarts near zero roughly once per ayah.
    //
    // The per-ayah window indexed `res.symbols` and stored absolute arrival
    // indices. After the first reset those indices pointed into a list that had
    // been discarded, so `end <= from` and `ayahObs` returned EMPTY for every
    // ayah. The paint loop correctly reads an empty window as "no evidence", so
    // every word became UNKNOWN. Six sessions recorded:
    //
    //     0 CORRECT, 0 WRONG, 0 SKIPPED, 29-333 UNKNOWN
    //
    // and the report showed no data at all. Reproduced offline: CORRECT yield
    // collapses from 29.5% to 0.0% when symbols reset on lock moves.
    //
    // The stream still has to be reset on every lock move - that is what keeps
    // the lock responsive, and it is not the bug. The bug was indexing a
    // per-stream list with session-scoped indices. So keep the session's own
    // log, append only what each poll NEWLY produced, and let the windows index
    // that. Stream resets stop mattering, because a reset no longer changes
    // where anything lives.
    private val emissionLog = ArrayList<String>()

    /**
     * The live tail of [emissionLog], for the engine console.
     *
     * This is the additive piece of the console's contract: the recogniser
     * publishes what it heard and the console renders it, so a future engine
     * only has to keep this flow alive to keep the whole surface working. The
     * copy is the last [48] symbols - a bounded, per-poll snapshot -
     * and it is emitted only when a poll actually appended something, so a
     * quiet microphone costs nothing. The hot path itself is untouched: the
     * log, its arrivals and the base stay exactly as the windows index them.
     */
    data class HeardUnits(
        val units: List<String>,
        /** Absolute index of units[0] in the session log (post-trim base). */
        val base: Int,
        /** Size of the full session log, not just the tail. */
        val total: Int,
        /** Session clock (ms since sessionStartedAtMs) of the newest unit. */
        val newestMs: Long,
    )

    private val _heardUnits = MutableStateFlow(HeardUnits(emptyList(), 0, 0, 0L))
    val heardUnits: StateFlow<HeardUnits> = _heardUnits

    /**
     * Arrival time of each symbol in [emissionLog], on `wt`'s clock (ms since
     * [sessionStartedAtMs]). Poll-granular by construction: every symbol a poll
     * newly produced is stamped with that poll's clock reading, because the
     * batch is all the engine knows - inventing sub-poll spread would be
     * invention, not measurement.
     *
     * Without this the record said WHEN a word was decided (`wt`) but not when
     * the audio that decided it arrived, so a late colour could not be split
     * into a slow engine (symbols arriving late) and a late paint (verdicts
     * decided in time, drawn late) - the ambiguity behind the 2.65s floor.
     * Trimmed and cleared in lockstep with [emissionLog].
     */
    private val emissionMs = ArrayList<Long>()

    /** Index in [emissionLog] of the first symbol, so arrivals are absolute. */
    private var emissionBase = 0

    /**
     * Absolute log position corresponding to index 0 of the CURRENT stream.
     *
     * Distinct from [emissionBase], which moves only when the log is TRIMMED. A
     * stream reset rewrites the meaning of index 0, so it needs its own record -
     * without it, a stream that restarts would map its first symbol onto whatever
     * the log happened to hold at position 0.
     */


    /**
     * Highest index already appended **within the current stream**, or -1.
     *
     * This MUST be reset whenever the stream resets. Measured from the user's
     * own recording (613 polls, 28 stream resets): with a global high-water the
     * guard `since < emissionHighWater` became permanently true after the first
     * reset that followed a poll which had reached 26 symbols, so **529 of 613
     * polls appended nothing** and the log stopped growing at 202 symbols. Every
     * later ayah therefore had a shorter window than the last, until arrivals
     * ran past the end of the log and `ayahObs` returned nothing - which reads
     * as UNKNOWN on every word.
     *
     * That is `noWindowWords=11408` and `emptyWindows=922` in that session, and
     * the reason the screen showed no colouring at all.
     *
     * The hazard is specific and worth stating: sherpa's `getResult()` returns
     * tokens since the last `reset()`, so index 5 means "the 6th token of THIS
     * stream". A high-water mark that survives a reset is comparing indices from
     * two different streams, and it will always compare against the longer of
     * the two.
     */
    /**
     * How many symbols of the CURRENT stream have already been appended to the
     * session log. Reset to 0 whenever the stream is recreated, so a fresh stream
     * is logged in full rather than judged against the length of the previous
     * one.
     *
     * WHY THIS IS NEEDED, from the user's own session (613 polls, 28 stream
     * restarts): the previous attempt used a single global high-water mark, but
     * `getResult()` returns tokens SINCE THE LAST reset(). Index 5 means "the
     * 6th token of THIS stream", so a global mark compares indices from two
     * different streams - always against the longer. After the first restart the
     * guard `since < highWater` stayed true forever, the log stopped growing, and
     * every later ayah's window was shorter than the last until arrivals ran past
     * the log and `ayahObs` returned nothing. That is `noWindowWords=11408`.
     *
     * The stream resets whenever the lock moves or the watchdog starves, so the
     * counter is zeroed from the same place that resets the stream - it cannot
     * drift from the list it indexes.
     */
    private var streamConsumed = 0

    /**
     * Append tokens this poll produced for the first time.
     *
     * `since` is the index within the CURRENT stream, so it restarts at zero
     * whenever the stream was reset. Anything at or below the high-water mark is
     * already in the log and is skipped, which is what makes a stream reset
     * harmless.
     */
    private fun appendEmissions(symbols: List<String>) {
        // A stream restart is VISIBLE TO US: resetAudioPipeline() zeroes
        // streamConsumed at the same moment, so we never compare this stream's
        // indices against the last one's length. Each symbol is logged once.
        if (symbols.size < streamConsumed) {
            // New stream we were not shown the start of - begin at what it has.
            streamConsumed = 0
        }
        val nowMs = System.currentTimeMillis() - sessionStartedAtMs
        for (i in streamConsumed until symbols.size) {
            emissionLog.add(symbols[i])
            emissionMs.add(nowMs)
        }
        streamConsumed = symbols.size

        // Bounded: a long session must not grow without limit. Trimming shifts
        // the base, and arrivals are stored as ABSOLUTE indices, so a stale
        // arrival below the base is clamped by ayahObs rather than silently
        // pointing at the wrong audio.
        val cap = EMISSION_LOG_CAP
        if (emissionLog.size > cap) {
            // Dropped from the FRONT, in place. The first form took a `subList`
            // of the tail, cleared the list and added the view back - but a
            // view of a cleared list throws, so the trim emptied the log, never
            // moved the base, and left every arrival pointing past the end. It
            // only runs beyond the cap, which is why no short session showed
            // it: Al-Baqarah whole is 24,529 symbols and lost its log at 12,000.
            val drop = emissionLog.size - cap
            emissionLog.subList(0, drop).clear()
            emissionMs.subList(0, drop).clear()
            emissionBase += drop
        }
        _heardUnits.value = HeardUnits(
            emissionLog.subList(maxOf(0, emissionLog.size - 48), emissionLog.size).toList(),
            emissionBase,
            emissionLog.size,
            nowMs,
        )
    }

    /** What the lock is decided on: everything heard since [sliceFrom]. */
    private fun lockEvidence(): List<String> {
        val end = emissionBase + emissionLog.size
        val from = sliceFrom.coerceIn(emissionBase, end)
        return emissionLog.subList(from - emissionBase, emissionLog.size).toList()
    }

    /**
     * Where [ayah]'s own sounds end in what was heard since [from], as an
     * absolute log index: the earliest point that explains the whole ayah best.
     * The end of the log when nothing of it was heard.
     */
    private fun evidenceEnd(surah: Int, ayah: Int, from: Int): Int {
        val end = emissionBase + emissionLog.size
        val exp = PhonemeMapper.expected(surah, ayah) ?: return end
        val start = from.coerceIn(emissionBase, end)
        val heard = PhonemeMapper.heardThrough(
            emissionLog.subList(start - emissionBase, emissionLog.size), exp)
        return if (heard > 0) start + heard else end
    }

    /**
     * Where the last [tail] sounds sit in ayat [from]..[to], or null while fewer
     * than [atLeast] have been heard in this passage.
     */
    private fun locateVoice(tail: Int, atLeast: Int, from: Int, to: Int): PhonemeMapper.Place? {
        val end = emissionBase + emissionLog.size
        val start = maxOf(end - tail, evidenceFloor, emissionBase)
        if (end - start < atLeast) return null
        val last = verseWords.keys.maxOrNull() ?: return null
        return PhonemeMapper.locate(
            emissionLog.subList(start - emissionBase, emissionLog.size),
            activeSurah, maxOf(1, from), minOf(last, to),
        )
    }

    /**
     * How much of the next surah's opening has been heard AFTER this one ended.
     *
     * The last ayah and the opening are aligned together, so each takes its own
     * sounds. Measured against everything heard since the last lock move, the
     * opening was credited with the last ayah's own words: on two of the 25
     * device records the lock left for a surah nobody had begun, once on the end
     * of 67:30 and once on the phrase that closes a recitation.
     */
    private fun openingHeard(next: PhonemeMapper.Expected): Float {
        val here = PhonemeMapper.expected(activeSurah, lockedAyah) ?: return 0f
        val end = emissionBase + emissionLog.size
        val raw = ayahWindowStartOf(activeSurah, lockedAyah)
        val from = maxOf(if (raw >= 0) raw else sliceFrom, end - OPENING_WINDOW, emissionBase)
        if (from >= end) return 0f
        val both = PhonemeMapper.Expected(
            here.wordCount + next.wordCount,
            here.units + next.units,
            here.unitWord + IntArray(next.unitWord.size) { next.unitWord[it] + here.wordCount },
        )
        val al = PhonemeMapper.judge(emissionLog.subList(from - emissionBase, emissionLog.size), both)
        var heard = 0f
        for (w in here.wordCount until both.wordCount) {
            heard += al.wordCoverage[w].coerceAtLeast(0f) * al.wordUnitsTotal[w]
        }
        return heard / next.units.size
    }

    /**
     * Open a surah the reciter has already begun: its evidence starts at [floor],
     * and the lock's own restarts where its first ayah was last heard.
     */
    private fun beginScopeFrom(floor: Int) {
        evidenceFloor = floor
        val heardTo = evidenceEnd(activeSurah, 1, floor)
        ayahArrival["$activeSurah:1"] = heardTo
        pendingArrivalKey = null
        sliceFrom = heardTo
    }

    /**
     * Drop tokens whose stream clock still sits inside the re-fed tail.
     * Blame removed from the log, never added: these are a second decode of
     * audio the old stream already produced under its own clock.
     */
    private fun withoutReplayedTail(r: SherpaZipformer.PhonemeResult): SherpaZipformer.PhonemeResult {
        if (streamDropBeforeSec <= 0f || r.symbols.isEmpty() ||
            r.timestamps.size != r.symbols.size
        ) return r
        val keep = r.symbols.indices.filter { i -> r.timestamps[i] >= streamDropBeforeSec }
        if (keep.size == r.symbols.size) return r
        val syms = keep.map { r.symbols[it] }
        val ts = FloatArray(keep.size) { r.timestamps[keep[it]] }
        val pr = if (r.probs.size == r.symbols.size)
            FloatArray(keep.size) { r.probs[keep[it]] } else FloatArray(0)
        return SherpaZipformer.PhonemeResult(syms, ts, pr, syms.joinToString(" "))
    }

    private fun clearEmissionLog() {
        emissionLog.clear()
        emissionMs.clear()
        emissionBase = 0
        streamConsumed = 0
        streamDropBeforeSec = 0f
        // The console must not show the previous session's tail while the new
        // one has not spoken yet.
        _heardUnits.value = HeardUnits(emptyList(), 0, 0, 0L)
        clearAyahAnchors()
    }

    /**
     * Drops every per-ayah anchor that indexes the emission log: arrivals,
     * span ends, served starts, and the tracker's heard word and time. They
     * describe positions in audio that no longer exists, and a stale start is
     * worse than none - the window it shapes is still presented as evidence.
     */
    private fun clearAyahAnchors() {
        ayahArrival.clear()
        ayahSpanEnd.clear()
        ayahObsStart.clear()
        standingKey = null
        strayAyah = 0
        strayFrames = 0
        lockedSpeechEnd = 0
        lockedSpeechEndKey = ""
        lockedObsStart = -1
        evidenceFloor = 0
    }

    /**
     * Log index before which nothing can belong to the passage being recited.
     *
     * An ayah's window opens at the previous ayah's arrival. The first ayah of
     * a passage has none, and used to fall back to the start of the log - so
     * after a tap, or a move to another surah, it was judged against whatever
     * had been recited before it. Zero until something sets it.
     */
    private var evidenceFloor = 0

    // ---- per-ayah evidence windows -------------------------------------
    //
    // Why this exists, measured on the device. The lock advances when the
    // reciter is ADVANCE_COVERAGE (0.60) through the target ayah, so the last
    // ~40% of every ayah is still being spoken when the lock leaves it. The
    // old code judged words against `obs`, which is rebased to zero on every
    // lock move, so the moment the lock left an ayah the audio that would judge
    // its trailing words was gone - and behind-lock words were re-aligned
    // against the NEXT ayah's audio instead. Result over a 302 s recitation of
    // 2:59-2:76 that the lock followed correctly to 0.933 coverage:
    // 365 SKIPPED, 24 UNKNOWN, 0 CORRECT, 0 WRONG, every word painted red.
    //
    // The lock itself is fine and stays exactly as it is. What was broken is
    // WHICH AUDIO each ayah is judged against.
    private val ayahArrival = LinkedHashMap<String, Int>()

    /** Set by a lock move, consumed at the next poll where the slice rebases. */
    private var pendingArrivalKey: String? = null

    /**
     * Page-turn scenario 3: an explicit swipe onto a page that opens a NEW
     * surah is a statement of intent, so the lock follows it without demanding
     * that the surah being left be finished.
     *
     * Zero means "no intent pending". Set by [onUserPageTurn], consumed by the
     * handoff gate. Scenario 1 (mid-surah swipe) never sets it, so navigating
     * within a surah still cannot move the lock.
     */
    private var intentHandoffAyah = 0

    /** Wall clock when the reciter armed the next surah by turning the page. */
    private var intentArmedAt = 0L

    /**
     * "surah:ayah" -> the log index just past that ayah's last MATCHED emission.
     *
     * Written from the alignment's own `refToQuery`: the end of the ayah's
     * speech, as the DP placed it. Read by `ayahObs` to trim the leading edge of
     * the NEXT ayah's window, so the previous ayah's tail no longer sits at the
     * boundary where it is blamed for the next ayah's first word.
     *
     * Bounded and cleared with the rest of the session state - see
     * `clearEmissionLog` and `pruneAyahWindows`.
     */
    private val ayahSpanEnd = HashMap<String, Int>()

    /**
     * "surah:ayah" -> the log index the served `ayahObs()` window started at.
     *
     * `emitWord` indexes the SERVED window, so the timestamp array handed to
     * `timedWord` must start there too. The pointer used the ayah's arrival,
     * which is one interval into the window whenever the window reaches back
     * for the previous ayah's tail - and it always does, because the lock
     * arrives 60% through the target. The timestamps were therefore shifted
     * forward by that lead and the pointer landed past the word it described.
     */
    private val ayahObsStart = HashMap<String, Int>()

    /**
     * "surah:ayah" -> the word the reciter's latest emission landed on, and
     * that emission's timestamp.
     *
     * This is the position tracker's cursor, kept apart from the verdicts:
     * the marker follows the reciter's voice, not the last word judged. A
     * repeat moves it backwards; a pause leaves it on the last word heard;
     * the next ayah's voice moves it forward even before the lock does.
     */
    /** The word the voice was last found on. Survives a pause. */
    private var standingKey: String? = null

    /** An ayah the voice was heard in while the lock stood elsewhere, and for
     *  how many frames in a row. */
    private var strayAyah = 0
    private var strayFrames = 0

    /**
     * Log index the LOCKED ayah's most recent `ayahObs()` window started at,
     * after every guard.
     *
     * `emitWord` indices are relative to the SERVED window - the trimmed
     * subList - so the locked ayah's speech end can only be measured from
     * here. A raw start would be short of the served one by the trim.
     */
    private var lockedObsStart = -1

    /**
     * The log index just past the last emission the LOCKED ayah's alignment
     * has matched, measured from the served window's own start.
     *
     * The floor for the next ayah's window while the lock is still on this
     * one: the reciter's voice at that moment is in the NEXT ayah, and a
     * window that reaches behind this floor judges it against speech that
     * belongs to the ayah being finished. The device report: "words ahead
     * flash to my current recitation".
     *
     * Keyed by the ayah it belongs to, so a lock move invalidates it - a
     * stale end names a boundary in an ayah the lock has already left.
     *
     * Deliberately NOT `ayahSpanEnd`: that map feeds `applySpanEndTrim` and
     * is measured from a raw start on purpose (see `ayahWindowStartOf`) -
     * feeding the trim an exact origin is what ratcheted it into losing 332
     * decided words. This value only ever raises the AHEAD window's left
     * edge; it never touches the trim.
     */
    private var lockedSpeechEnd = 0
    private var lockedSpeechEndKey = ""

    /** Last diag's intent flag, so the gate logs only when the reason changes. */
    private var intentWasHonoured = false

    /** Bound on one window, so a long ayah cannot make the DP per-frame cost blow up. */
    private fun ayahWindowLimit() = 480

    /**
     * The log index `ayahObs` would START [ayah]'s window at, WITHOUT the
     * span-end trim.
     *
     * This is the only origin a stored span end may be measured from, and that
     * is the whole point: it returns the RAW window start, so an end recorded
     * against it denotes a real position in the audio.
     *
     * The trim is deliberately absent here. Recording `ayahSpanEnd[N]` from a
     * start that already had N-1's trim applied is what made the trim ratchet:
     * each ayah's end was then measured slightly short of its true audio, the
     * next ayah was trimmed to it, and because a stored end only ever moves
     * forward the shortfall never recovered. Over a 28-ayah session the windows
     * starved until 219 decided words became 19 and 95.9% correct fell to 84.2%.
     */
    private fun ayahWindowStartOf(surah: Int, ayah: Int): Int {
        val start = maxOf(ayahArrival["$surah:${ayah - 1}"] ?: evidenceFloor, emissionBase)
        val end = minOf(
            ayahArrival["$surah:${ayah + 1}"] ?: (emissionBase + emissionLog.size),
            emissionBase + emissionLog.size,
        )
        if (end <= start) return -1
        return maxOf(start, end - ayahWindowLimit())
    }

    /**
     * The audio to judge [ayah] of [surah] against.
     *
     * Returns NULL - not an empty list - only when the lock has never been
     * there AND the ayah is not the one being recited now, because "never
     * visited" and "visited but the window degenerated" are different claims
     * and the second one is a bug. An empty window used to be the silent form
     * of that bug: it read as UNKNOWN on every word, so the failure looked
     * like the reciter was silent rather than like the index was stale.
     */
    private fun ayahObs(surah: Int, ayah: Int, allowTrim: Boolean = true): List<String>? {
        val key = "$surah:$ayah"
        // The next ayah is being recited while the lock is still on this one.
        // The lock only advances at ADVANCE_COVERAGE (0.60) into its target, so
        // ayah N+1's first words are spoken while nothing watches them: its own
        // arrival is not stamped until the lock moves. Refusing it here - the
        // "never visited" rule applied literally - kept every word of the ayah
        // under the reciter's voice UNKNOWN from its first word to its last,
        // and the colour arrived in one batch at the lock move: the "colour
        // only appears once most of the ayah is done". The window below does
        // not need N+1's arrival - it anchors on arrival(N), the lock's own
        // ayah - so only an ayah that is neither visited nor being recited is
        // refused.
        val recitedNow = surah == activeSurah && ayah == lockedAyah + 1
        if (ayahArrival[key] == null && !recitedNow) return null
        // THE AHEAD AYAH'S WINDOW IS ITS OWN AUDIO, AND ONLY ITS OWN.
        //
        // The window below opens on the locked ayah's arrival, and while the
        // reciter is still inside that ayah, what follows that arrival is the
        // reciter's CURRENT speech - the locked ayah's own words. Judged
        // against it, the next ayah's words match, are retained as terminal,
        // and the user sees "words ahead flash to my current recitation" on
        // device. So the window may not reach behind the end of the locked
        // ayah's own matched speech.
        //
        // Until that end is known there is no honest window here, and the
        // answer is NULL, not a sliver: an ayah judged before its own audio
        // exists is exactly the flash. This floor only ever DELAYS the ahead
        // window; it never moves a visited ayah's window and never touches
        // the trim (`lockedSpeechEnd` is deliberately its own value - see its
        // declaration for why).
        val ahead = ayahArrival[key] == null
        if (ahead && lockedSpeechEndKey != "$surah:${ayah - 1}") return null
        // START AT THE PREVIOUS AYAH'S ARRIVAL, not at our own.
        //
        // The lock advances when the reciter is ADVANCE_COVERAGE (0.60) through
        // the target, so on ARRIVING at ayah N you are already 60% of the way
        // through it: N's first 60% is still in the PREVIOUS slice. Measured over
        // 1,045 real words, judging N against [arrival(N), arrival(N+1)):
        //
        //     reached the CORRECT bar    5.3%
        //     under the SKIPPED bar    89.5%   <- the red wall
        //
        // and against [arrival(N-1), arrival(N+1)), which does contain all of
        // N's speech:
        //
        //     reached the CORRECT bar   93.4%
        //
        // So the window is three ayat wide: from when the lock arrived at N-1 to
        // when it arrives at N+1. The overlap is deliberate - it is N-1's tail
        // and N+1's opening, and the DP aligns N's expected units inside it.
        //
        // Arrivals are ABSOLUTE emissionLog indices, so trim them into the
        // surviving range. Clamping is what keeps a long session honest once the
        // log has rolled: without it, an arrival below the base yields
        // end <= from and the window collapses to nothing.
        val lo = maxOf(ayahArrival["$surah:${ayah - 1}"] ?: evidenceFloor, emissionBase)
        val hi = minOf(
            ayahArrival["$surah:${ayah + 1}"] ?: (emissionBase + emissionLog.size),
            emissionBase + emissionLog.size,
        )
        if (hi <= lo) return emptyList()            // clamped to nothing: genuinely no audio yet
        // No range guard below: `from` and `hi` are both clamped to
        // [emissionBase, emissionBase + emissionLog.size] two lines up and the
        // `hi <= lo` test above has already returned, so `a >= 0`,
        // `b <= emissionLog.size` and `b > a` hold by construction. All three
        // disjuncts of the guard that was here were unreachable, and an
        // unreachable guard implies the caller believes the impossible is
        // possible.
        var from = maxOf(lo, hi - ayahWindowLimit())
        // Where the locked ayah's own speech ends, as the DP itself placed it.
        // The ahead window starts after it or not at all - see `ahead` above.
        if (ahead) {
            from = maxOf(from, lockedSpeechEnd)
            if (from >= hi) return null
        }
        // The window starts at arrival(N-1) because the lock arrives mid-ayah:
        // the previous ayah's tail is real audio that ayah N needs. But it is
        // ALSO the boundary artefact that remains the largest source of false
        // accusation.
        //
        // Read off the user's own sessions of 16 October: of 12 WRONG verdicts,
        // 11 sat on an ayah's FIRST or LAST word, and the two windows the record
        // could rebuild proved the cause - `100:8:1` expected `وَلِلَّهِ` while
        // its window opened on a different ayah's text, and `2:2:2` expected
        // `بِالْكَافِرِينَ` while its window held Al-Fatiha's.
        //
        // So the leading edge is trimmed past where ayah N-1's speech actually
        // ended, when that is known. `ayahSpanEnd` records, for each ayah, the
        // log index just past the last emission its own alignment matched - the
        // end of that ayah's audio, from the DP's own mouth. Starting N after
        // that removes the artefact while keeping every symbol of N's own
        // speech, which the 5.3%-vs-93.4% measurement is about.
        //
        // This can only ever MOVE THE LEFT EDGE RIGHT and only past a boundary
        // the alignment has already placed, so it can remove blamed prefix and
        // cannot invent new blame. Guarded by window_anchor_parity.
        // Span-end trimming, with the two guards the first attempt lacked.
        //
        // The boundary defect is real - 11 of 12 WRONG verdicts in the user's
        // sessions of 16 October sat on an ayah's first or last word, and two
        // rebuilt windows proved why: `100:8:1` expected `وَلِلَّهِ` over
        // another ayah's text, `2:2:2` expected `بِالْكَافِرِينَ` over Al-Fatiha's.
        //
        // The first fix of it cost a third of every decided verdict, 332 to 27
        // and 95.9% correct to 84.2%, because its end was measured from an
        // already-trimmed window and so ratcheted. This one is bounded from
        // both sides: the trim may never leave a window shorter than
        // MIN_WINDOW_SYMBOLS (an ayah spans ~30-40 symbols; a healthy session
        // shows arrivals 36-82 apart and a starved one 15-36), and the recorded
        // end comes from a RAW window start so it names a real position.
        //
        // Guarded by window_anchor_parity, which fails if either guard goes.
        // `allowTrim = false` serves the first-word guard in the verdict loop:
        // the same window without the trim, so a word the trim unseated can be
        // judged against the validated wide window instead.
        val trimmed = if (allowTrim) applySpanEndTrim(from, hi, surah, ayah) else from
        // Remember where the SERVED window began. `emitWord` indexes this
        // list, so a speech end measured against any other origin is wrong by
        // the difference - which is how the trim ratcheted once already.
        if (surah == activeSurah && ayah == lockedAyah) lockedObsStart = trimmed
        ayahObsStart[key] = trimmed
        return emissionLog.subList(trimmed - emissionBase, hi - emissionBase)
    }

    /**
     * The window's left edge after span-end trimming, or [from] unchanged.
     *
     * Two guards, both learned from a failure. The first version of this trim
     * took 332 decided words to 27 and 95.9% correct to 84.2%, so both bounds
     * exist to make that impossible:
     *
     *  1. the trim may never leave a window shorter than [MIN_WINDOW_SYMBOLS].
     *     An ayah spans ~30-40 symbols of audio; a healthy session shows
     *     consecutive arrivals 36-82 symbols apart, a starved one 15-36. A
     *     window below the floor is starved by definition, and a starved window
     *     returns UNKNOWN for every word - the exact shape of the regression.
     *  2. the recorded end is trimmed to, never a position past it, and only
     *     within the window.
     *
     * Also, `hi - candidate` must stay positive: the caller's `from` is already
     * clamped to `hi`, so a candidate at or beyond `hi` is refused rather than
     * truncating the window to nothing.
     */
    private fun applySpanEndTrim(from: Int, hi: Int, surah: Int, ayah: Int): Int {
        val prevEnd = ayahSpanEnd["$surah:${ayah - 1}"] ?: return from
        if (prevEnd <= from) return from                 // never moves the edge left
        val candidate = minOf(prevEnd, hi - MIN_WINDOW_SYMBOLS)
        return from.coerceAtLeast(candidate)
    }

    /**
     * How complete [ayah] of [surah] looks in its OWN window, or -1 if the lock
     * has not been there. Used by the handoff so a surah change cannot happen
     * while the surah being left is still being recited.
     */
    private fun lastAyahObsCoverage(surah: Int, ayah: Int): Float {
        val w = ayahObs(surah, ayah) ?: return -1f
        if (w.isEmpty()) return -1f
        val exp = PhonemeMapper.expected(surah, ayah) ?: return -1f
        return PhonemeMapper.align(w, exp).coverage
    }

    /**
     * True when every word the mushaf gives [ayah] reached a terminal verdict
     * this session - the same completion the record counts as `ayatDone`.
     *
     * Coverage alone is the wrong instrument for "is this surah finished".
     * Measured in the 2 December session: all of 1:7 carried a verdict by 41 s,
     * while `lastAyahObsCoverage` stayed near 0.41 because the window no longer
     * held the ayah's opening. A 0.85 coverage gate could therefore never hand
     * off, and the lock was stranded on the surah's last ayah while the next
     * surah sat on screen.
     */
    private fun lastAyahJudged(surah: Int, ayah: Int): Boolean {
        val expected = surahAyahWordCount[surah]?.get(ayah) ?: return false
        val words = verseWords[ayah] ?: return false
        if (expected <= 0 || words.size != expected) return false
        for (w in words) {
            val v = sessionArchive[keyOf(w)]
            if (v != WordStatus.CORRECT && v != WordStatus.WRONG) return false
        }
        return true
    }

    /**
     * Drops windows the lock has left well behind, so the map cannot grow forever.
     *
     * The retention window must agree with the emission log's, or the record
     * cannot rebuild the windows it describes. It did not: this kept
     * `around ± 3` while `emissionLog` kept 4,000 symbols, so a replay reading
     * a WRONG word from early in a session found no neighbour arrival, filled
     * the gap with a default, and got a window spanning the whole session -
     * 1,200 symbols of the wrong ayah, presented as data.
     *
     * Measured over the user's four noisy sessions: 26 WRONG verdicts, and 10 of
     * them were "explained" by a window the app never used. The fixing change
     * was to make the retention match, not to make the fallback cleverer.
     *
     * Kept on the same footing as the trim below: an ayah is droppable once the
     * audio its window starts from has left the log. `EMISSION_LOG_CAP` bounds
     * the symbols, and a surah's ayat are close enough in symbol count that a
     * generous multiple still only holds a handful of entries.
     */
    private fun pruneAyahWindows(surah: Int, around: Int) {
        val keepFrom = maxOf(1, around - RETENTION_AYAH_SPAN)
        val keepTo = around + RETENTION_AYAH_SPAN
        fun keep(k: String): Boolean {
            val parts = k.split(":")
            val s = parts.getOrNull(0)?.toIntOrNull()
            val a = parts.getOrNull(1)?.toIntOrNull()
            return s == surah && a != null && a in keepFrom..keepTo
        }
        ayahArrival.keys.removeAll { !keep(it) }
        // These index the same windows. A served start, a heard word or an
        // emission time that outlives its arrival describes audio the log no
        // longer holds.
        ayahSpanEnd.keys.removeAll { !keep(it) }
        ayahObsStart.keys.removeAll { !keep(it) }
    }

    /**
     * A backward lock move means the reciter is repeating an ayah. The anchors
     * recorded for that ayah and the ones after it describe the pass being
     * abandoned: `ayahArrival` would end the re-entered ayah's window before
     * its new speech, `ayahSpanEnd` would trim the next ayah against the old
     * pass, and `lockedSpeechEnd` would raise the ahead window's floor past the
     * new speech. Clear them from the re-entered ayah forward. The archive is
     * untouched - a verdict already earned stays earned; only the evidence
     * anchors are rebuilt.
     */
    private fun pruneEvidenceFrom(surah: Int, fromAyah: Int) {
        fun ayahOf(k: String): Int? {
            val p = k.split(':')
            if (p.size != 2 || p[0].toIntOrNull() != surah) return null
            return p[1].toIntOrNull()
        }
        ayahArrival.keys.removeAll { (ayahOf(it) ?: -1) >= fromAyah }
        ayahSpanEnd.keys.removeAll { (ayahOf(it) ?: -1) >= fromAyah }
        ayahObsStart.keys.removeAll { (ayahOf(it) ?: -1) >= fromAyah }
        val speechAyah = ayahOf(lockedSpeechEndKey)
        if (speechAyah != null && speechAyah >= fromAyah) {
            lockedSpeechEnd = 0
            lockedSpeechEndKey = ""
        }
        // The WRONG latch is per pass. A streak armed on the abandoned pass
        // must not paint the re-read word red before the new pass earns it.
        wrongStreak.keys.removeAll { k ->
            val p = k.split(':')
            p.size == 3 && p[0].toIntOrNull() == surah &&
                (p[1].toIntOrNull() ?: -1) >= fromAyah
        }
    }

    // When the lock last moved, on the wall clock. Used ONLY by the pinned-lock
    // escape below; nothing else reads it.
    private var lastLockMoveMs = 0L

    private val _activeWindow = MutableStateFlow<List<Int>>(emptyList())
    val activeWindow: StateFlow<List<Int>> = _activeWindow

    /** Narrow 2–3 ayah active window (locked±1) that matching, statuses and
     *  the hide overlay all consume, so attention stays on what the reciter
     *  is actually saying instead of the whole surah. */
private fun computeWindow(): List<Int> {
        if (verseWords.isEmpty()) return emptyList()
        val keys = verseWords.keys
        val w = listOf(lockedAyah - 1, lockedAyah, lockedAyah + 1).filter { keys.contains(it) }
        if (w.isNotEmpty()) return w
        val nearest = keys.minOrNull() ?: return keys.take(1)
        return listOf(nearest)
    }

    private val _scopeProgress = MutableStateFlow<List<ScopeAyah>>(emptyList())
    /**
     * Every ayah of the surah in scope, with how many of its words were heard.
     *
     * The reader showed the locked ayah only, so a memoriser working from a
     * hidden page could see neither how far through the surah they were nor
     * which ayat were still unreached. That is the "same relation of the
     * unhidden one" the user asked for: the progress of the RECITATION, drawn
     * over the scope the user is working in, whether or not the words are
     * masked. A surah is at most 286 ayat, so one list rebuild per ayah is
     * cheap; a 3-page scope is a strict subset of it.
     */
    val scopeProgress: StateFlow<List<ScopeAyah>> = _scopeProgress

    private fun rebuildScopeProgress() {
        if (verseWords.isEmpty()) {
            _scopeProgress.value = emptyList()
            return
        }
        val out = ArrayList<ScopeAyah>(verseWords.size)
        for (a in verseWords.keys.sorted()) {
            var heard = 0
            var decided = 0
            val base = "$activeSurah:$a:"
            for (k in sessionArchive.keys) {
                if (!k.startsWith(base)) continue
                when (sessionArchive[k]) {
                    WordStatus.CORRECT -> { heard++; decided++ }
                    WordStatus.WRONG -> decided++
                    else -> {}
                }
            }
            out.add(ScopeAyah(a, verseWords[a]?.size ?: 0, heard, decided, a == lockedAyah))
        }
        _scopeProgress.value = out
    }

    private fun refreshWindow() {
        _activeWindow.value = computeWindow()
        rebuildScopeProgress()
    }

    /**
     * Drop the scope progress, so a finished session cannot be inherited.
     *
     * LiveMode ends a test when its scope's last ayah reads `decided >= words`.
     * That value lived on in this StateFlow after the session ended, so the next
     * screen to open read a complete scope belonging to a recitation that had
     * already finished - and ended its own test immediately. Reported as "after
     * a successful session, LiveTest ends fast".
     *
     * Cleared here, where the rest of the session state is torn down, rather
     * than only rebuilt at the next start: the next screen may compose before
     * the next start.
     */
    private fun clearScopeProgress() {
        _scopeProgress.value = emptyList()
    }

    /**
     * The last ayah of the surah being recited. The handoff boundary is this,
     * never a page boundary: leaving a surah mid-way is what produced the
     * 18:27 -> 19:1 excursion in the Al-Kahf session.
     */
    private fun surahEndAyah(): Int = verseWords.keys.maxOrNull() ?: lockedAyah

    // ---- Recognition state ----
    private var wpmEma = 70.0
    private var lastAdvanceAt = 0L
    /** Consecutive backward moves; reset by any forward move. Read by retreatAllowed. */
    private var consecutiveRetreats = 0
    private val wrongStreak = mutableMapOf<String, Int>()
    /** Session verdicts per word key, retained when ayahs leave the active
     *  window so completed recitation stays visible (and stays revealed in
     *  hide mode) instead of reverting to untouched. Cleared on surah load,
     *  jump, anchor and new recitation sessions. */
    private val sessionStatuses = LinkedHashMap<String, WordStatus>()

    /** Advance the lock, measuring reciter speed from SPEECH-ACTIVE time on
     *  the finished ayah (wall silence excluded) so frame patience adapts
     *  to slow/fast reciters instead of fixed counts.
     *
     *  `kind` labels the caller (advance / back / jump) purely for the move
     *  counters the session summary reports. Every move in this file funnels
     *  through here - forward, backward recovery and gated long jump alike -
     *  so counting here is the only way the counters can agree with what the
     *  lock actually did. */
    /**
     * A retreat needs a budget, not just evidence. Two guards: it may not happen
     * within [MIN_RETREAT_GAP_MS] of the last lock move, and after
     * [MAX_CONSECUTIVE_RETREATS] in a row the lock must move forward again.
     *
     * Without these the lock can shuffle 4 -> 3 -> 4 indefinitely. The replay
     * harness reproduces exactly that on a real repetition
     * (engine/replay/hesitation_policy.py, scenario `repeat`), and because each
     * move rebases the emission slice the post-move `hereCov` is near-guaranteed
     * to fall below STUCK_COVERAGE - so the gate is at its weakest exactly when
     * the lock is most able to ping-pong.
     */
    private fun retreatAllowed(): Boolean {
        if (System.currentTimeMillis() - lastAdvanceAt < MIN_RETREAT_GAP_MS) return false
        return consecutiveRetreats < MAX_CONSECUTIVE_RETREATS
    }

    /** The ayah the lock should hold when the voice is at [place]. */
    private fun lockFor(place: PhonemeMapper.Place): Int = when {
        // Re-reading the locked ayah from its start is still the locked ayah.
        place.ayah <= lockedAyah -> place.ayah
        // The lock's own rule: an ayah is reached once most of it was heard.
        // Until then the reciter is inside it and the lock belongs one behind.
        place.into >= ADVANCE_COVERAGE -> place.ayah
        else -> place.ayah - 1
    }

    /** Move the lock to where the voice is, and settle what it passed over. */
    private fun followVoiceTo(target: Int) {
        val from = lockedAyah
        strayAyah = 0
        strayFrames = 0
        if (target < from) {
            advanceLockTo(target, measureSpeed = false, kind = "back")
            return
        }
        stampPassedAyat(from, target)
        advanceLockTo(target, measureSpeed = false, kind = "jump")
        rejudgeJumpedAyat(from, target)
    }

    /**
     * Give each ayah between [from] and [to] its arrival: where its own sounds
     * ended, if it was recited at all.
     *
     * An ayah the reciter skipped takes no audio, so the next one starts where
     * the last heard one ended and keeps its opening words. One the lock merely
     * failed to follow takes its own, and can be judged after all. They used to
     * share a single stamp - the end of the log - which left the first with
     * everybody's audio and the rest with none.
     */
    private fun stampPassedAyat(from: Int, to: Int) {
        val end = emissionBase + emissionLog.size
        var at = sliceFrom.coerceIn(emissionBase, end)
        for (a in from + 1 until to) {
            val exp = PhonemeMapper.expected(activeSurah, a)
            if (exp != null && at < end) {
                val al = PhonemeMapper.judge(
                    emissionLog.subList(at - emissionBase, emissionLog.size), exp)
                if (al.coverage >= PASSED_AYAH_HEARD) {
                    at += al.emitWord.indexOfLast { it >= 0 } + 1
                }
            }
            ayahArrival["$activeSurah:$a"] = at
        }
        sliceFrom = at
    }

    /**
     * Credit what was recited in the ayat the lock passed over.
     *
     * Only ever CORRECT. The lock was not there to hear a mistake persist, so a
     * word that did not come through whole stays undecided rather than accused.
     */
    private fun rejudgeJumpedAyat(from: Int, to: Int) {
        for (a in from + 1 until to) {
            val ws = verseWords[a] ?: continue
            val pw = PhonemeMapper.expected(activeSurah, a) ?: continue
            if (pw.wordCount != ws.size) continue
            val heard = ayahObs(activeSurah, a) ?: continue
            if (heard.isEmpty()) continue
            val al = PhonemeMapper.judge(heard, pw)
            var judged = 0
            for (i in ws.indices) {
                if (al.statuses.getOrNull(i) != WordStatus.CORRECT) continue
                val key = keyOf(ws[i])
                sessionStatuses[key] = WordStatus.CORRECT
                archiveVerdict(key, WordStatus.CORRECT)
                judged++
            }
            if (judged > 0) diag("jump rejudge: $activeSurah:$a judged $judged/${ws.size}")
        }
    }

    private fun advanceLockTo(next: Int, measureSpeed: Boolean = true, kind: String = "advance") {
        val prev = lockedAyah
        val now = System.currentTimeMillis()
        val heardTo = evidenceEnd(activeSurah, next, sliceFrom)
        if (measureSpeed) {
            val dtSec = speechFramesSinceAdvance * pollSec
            val prevWords = verseWords[prev]?.size ?: 0
            if (dtSec in 2.0..180.0 && prevWords > 0) {
                val inst = prevWords / dtSec * 60.0
                wpmEma = (0.7 * wpmEma + 0.3 * inst).coerceIn(25.0, 160.0)
            }
        }
        lastAdvanceAt = now
        speechFramesSinceAdvance = 0
        // Do NOT clear the page latch on an ordinary ayah move. At the surah's
        // last ayah a noisy lock can step back and forward; clearing here made
        // the next poll re-latch the next surah's page, so the reader saw the
        // page turn and return repeatedly. The latch is cleared where the
        // surah actually changes: loadSurah(), the handoff, and session start.
        lockedAyah = next
        // A backward move is a new pass over the re-entered ayah. The evidence
        // anchors for that ayah and the ones after it describe the pass being
        // abandoned; left in place they end the new window before its speech.
        if (next < prev) pruneEvidenceFrom(activeSurah, next)
        // A reversal is a move whose direction differs from the previous
        // move's: ping-ponging is exactly what the back-coverage gate exists
        // to prevent, so the count is the evidence for whether it does.
        val dir = if (next > prev) 1 else if (next < prev) -1 else 0
        if (dir != 0) {
            sessionMoves++
            if (lastMoveDir != 0 && dir != lastMoveDir) sessionReversals++
            lastMoveDir = dir
        }
        consecutiveRetreats = if (dir < 0) consecutiveRetreats + 1 else 0
        if (kind == "back") sessionBackMoves++
        if (kind == "jump") sessionJumps++
        _wpmFlow.value = wpmEma
        diag("lock $prev → $next")
        // Everything up to `heardTo` is this ayah, or came before it; everything
        // after belongs to the rest of it and to the next one. Both cursors take
        // that position: the next ayah's window opens there, and the lock's own
        // evidence restarts there. They used to take the end of the log at the
        // first poll after the move, so an ayah already begun while the lock was
        // still catching up lost its opening words from both.
        ayahArrival["$activeSurah:$next"] = heardTo
        pendingArrivalKey = null
        pendingNextAyah = null; pendingNextFrames = 0
        pendingBackAyah = null; pendingBackFrames = 0
        lastLockMoveMs = System.currentTimeMillis()
        sliceFrom = heardTo
        // The stream is recycled below, so its token count restarts from zero
        // while the growth test compares against the PRE-move count. A fresh
        // stream that happened to reach exactly the old count was therefore
        // read as "no new tokens" and treated as starvation. Harmless on the
        // recorded clips - the pre-move counts are 145/75/55/59/85/83 and a
        // short fresh stream never matches one - but it is a real collision
        // waiting for the right utterance length.
        lastEmitCount = 0
        // Both reset paths recycle the token list. The session log is indexed by
        // per-stream position, so its cursor has to restart here too - otherwise
        // the next stream's indices would be judged against the previous one's
        // length and the log would silently stop growing.
        streamConsumed = 0
        // And restart the idle clock. The starvation watchdog measures silence
        // from lastTokenTime, which a move does not touch - so a move late in a
        // pause inherited the pre-move idle count and could trip the recovery on
        // its very next frame. resetAudioPipeline() refreshes it; a plain move
        // recycles the stream just as surely and has to as well.
        lastTokenTime = now
        // Recycle the stream with tail replay: bounds emission history
        // (flat per-frame cost forever) while keeping rolling context, so
        // there is no dead zone after an advance.
        //
        // `reset()` keeps the audio the old stream had not decoded yet
        // (online-stream.cc: "we don't reset the feature extractor"), so the new
        // stream hears it twice, once on its own and once at the end of the
        // tail. The cutoff below drops the first copy and keeps the second,
        // which has the context: nothing the reciter said is lost here.
        SherpaZipformer.resetStream()
        streamDropBeforeSec = 0f
        var refed = 0L
        if (tailBuf.isNotEmpty() && SherpaZipformer.accept(tailBuf)) {
            refed = tailBuf.size.toLong()
            // Tokens from the re-fed tail are not new evidence. Draining
            // them here only catches the ones ready at this instant; the
            // streaming encoder emits the trailing ones on later polls as
            // fresh audio feeds its lookahead. Measured on the #393 record:
            // 29 moves re-logged duplicate fragments (273 symbols in the 212 s
            // #384 record before the drain; 154 device-only symbols still
            // after it). Keep tokens whose timestamp is outside the tail. The
            // encoder's frame grid is 40 ms, so the one-frame tolerance keeps
            // the first fresh-audio token stamped just before the boundary.
            streamDropBeforeSec = (refed / 16000f - 0.04f).coerceAtLeast(0f)
            // The result is not kept: a chunk of silence decodes to nothing and
            // is not the end of the tail, and a sound past the cutoff is new
            // speech, which the next poll must find still unlogged.
            SherpaZipformer.decodeReady()
        }
        fedTotal = refed
    }

    /** Frames a WRONG flag must persist before it latches, scaled by measured
     *  words-per-minute so slow reciters' mid-word frames don't flash red. */
    private fun wrongLatchFrames(): Int =
        (1.2 * (60.0 / wpmEma) / pollSec).roundToInt().coerceIn(2, 8)

    private var speechFramesSinceAdvance = 0L

    /**
     * Poll cadence actually delivered. The declared one is
     * [SherpaVad.FEED_POLL_SEC], and every derived constant used to be built
     * from it. Measured over a 1,428 s session that is a fiction: the loop
     * asks for 250 ms and delivers a median of 563 ms, because each poll also
     * accepts, decodes, aligns, repaints and writes Compose state. So the
     * "1.2 seconds" of persistence a WRONG flag must hold really lasted 2.7 s,
     * and words-per-minute was computed against an interval 2.25x too short -
     * which inflated it, then had [wpmEma] clamp hide the inflation.
     *
     * Everything that thinks in seconds now reads this instead. It is an EMA
     * so one long GC pause cannot swing it, and it starts at the declared
     * value so the first ayah behaves exactly as before.
     */
    private var pollMsEma = SherpaVad.FEED_POLL_SEC * 1000f

    /**
     * Seconds of WORK per feeding poll - delay excluded.
     *
     * [pollSec] includes the 250 ms `delay` the caller itself imposed, so it
     * measures the iteration the timing constants think in, and cannot answer
     * "what did noise actually cost?" - under loud ambient audio its measured
     * polls ran 0.52 s against 0.29 s in a quiet room and the two numbers were
     * indistinguishable from "the cadence is wrong". This EMA is fed only by
     * the polls that reach the recogniser, subtracting the delay the whole
     * loop pays whether it decodes or not.
     */
    private var workPollMsEma = 0f

    /** Seconds of recogniser work per poll, for anything that must think in real time. */
    private val workPollSec: Float
        get() = (workPollMsEma / 1000f).coerceIn(0f, 2f)

    /** Seconds per poll, for anything that must think in real time. */
    private val pollSec: Float
        get() = (pollMsEma / 1000f).coerceIn(0.05f, 2f)

    /** Called once per poll with the wall-clock duration of that poll. */
    private fun notePollDuration(ms: Long) {
        if (ms <= 0L || ms > 10_000L) return
        pollMsEma = 0.8f * pollMsEma + 0.2f * ms
    }

    /** Called for the poll's work only, once the delay has been paid. */
    private fun notePollWork(ms: Long) {
        if (ms <= 0L || ms > 10_000L) return
        workPollMsEma = 0.8f * workPollMsEma + 0.2f * ms
    }

    /**
     * Replays the recent audio tail into a FRESH stream after the lock moves,
     * preserving rolling context while bounding emission history (flat
     * per-frame cost no matter how long the session runs). Stream clock
     * times come from the session log.
     */
    /**
     * Full audio pipeline reset: recorder buffer + stream + cursors + tail.
     * Call everywhere recorder.reset() is called while recording, so heard
     * audio is never re-fed as new and clocks never skew.
     */
    private fun resetAudioPipeline() {
        recorder.reset()
        SherpaZipformer.resetStream()
        streamConsumed = 0
        fedAbs = 0
        fedTotal = 0
        streamDropBeforeSec = 0f
        tailBuf = FloatArray(0)
        // The cursor briefly loses everything the old stream knew mid-verse. That
        // says something about the engine state at that word, even when the
        // verdict it produces later is correct.
        _currentKey.value?.let { addAdvisory(it, AdvisoryKind.DECODER_STARVATION) }
        lastEmitCount = 0
        // The watchdog measures idle time from lastTokenTime. Without this the
        // clock kept running across resets, so idleSec grew without bound and
        // "starved 101s" was really "starved 1s after the fourth reset".
        lastTokenTime = System.currentTimeMillis()
        lastRecoveryTime = lastTokenTime
        // NOTE: starvedRecoveries is deliberately NOT cleared here. This
        // function is itself one of the recovery attempts, so clearing the
        // counter inside it would restart the escalation every time and restore
        // the endless reset loop. It is cleared when tokens actually arrive, and
        // at session start.
        diag("audio pipeline reset")
    }

    /**
     * Per-session UI state, cleared at both ends of a session.
     *
     *  _lastMatch is written in exactly one place and was never cleared, so
     *  after the first match of the process lifetime the "no ayah matched
     *  yet" hint could never fire again and a stale pair from an earlier
     *  session read as current evidence. _decoderState, _gateReason and
     *  _wpmFlow had the same problem: they kept displaying the previous
     *  session's "starved 42s" / "silence" / measured speed while a new
     *  session was just starting.
     */
    private fun resetSessionUi() {
        _lastMatch.value = null
        _decoderState.value = "idle"
        _gateReason.value = ""
        _policyLive.value = PolicyLive()
        _wpmFlow.value = SEED_WPM
        // The paint map's seed is the retained verdicts, so on teardown it goes
        // too - otherwise a finished recitation keeps its colours on screen
        // until the next one begins. The verdicts themselves are cleared by
        // resetSessionCounters, which every end path reaches.
        _statusMap.value = emptyMap()
        // And the scope progress, for the same reason as the paint map, but with
        // a nastier symptom: LiveMode ends a test the moment the scope's last
        // ayah reads decided >= words, so a stale complete scope made the NEXT
        // screen end its own test before the reciter had said a word.
        clearScopeProgress()
    }

    /** Zero the per-session counters so a summary can never report a
     *  previous session's moves. */
    private fun resetSessionCounters() {
        sessionFed = 0
        gateClosedFrames = 0
        sessionMoves = 0
        sessionReversals = 0
        sessionBackMoves = 0
        sessionJumps = 0
        lastMoveDir = 0
        // Counted, not just cleared: a session that reports judged words must
        // not have inherited the previous session's total.
        sessionTerminalCount = 0
        // Siblings of the counters above, cleared here for the same reason: a
        // field that survives a session boundary is a field the NEXT session
        // inherits by accident.
        //
        // consecutiveRetreats only ever resets on a FORWARD move, so a session
        // that ended mid-retreat opened the next one holding it at 2, and
        // retreatAllowed() then silently refused every backward move until the
        // reciter happened to advance first.
        consecutiveRetreats = 0
        // noiseFloor is calibrated per session from the room. A session whose
        // mic yields nothing in the first 400 ms left the previous session's
        // loud-room floor in force and gated itself shut, with _gateReason
        // reading "silence" - the engine appearing deaf for a reason that
        // belongs to an earlier session.
        noiseFloor = SILENCE_RMS
        sessionVad = false
        toneLowEma = 0f
        toneHighEma = 0f
        _toneHigh.value = 0f
        // Restart the measured cadence at the declared one, so a session that
        // opens with a fast poll is not judged by the previous session's slow
        // one, and so the very first ayah behaves exactly as before.
        pollMsEma = SherpaVad.FEED_POLL_SEC * 1000f
        // The retained verdicts seed the paint map. They are session state -
        // "as long as the user is active on the recitation and he carries on" -
        // so they die here, with the rest of the session's counters. endSession
        // reaches this on every stop path, which is the only way a finished
        // recitation's colours can be kept off the next one's screen.
        sessionStatuses.clear()
        // Counts of the two failure modes this round exists for, so a session
        // record can distinguish them without needing the phone back:
        //   noWindowWords - words whose window was empty although the lock had
        //     been there. This is the stale-index bug; it should be ZERO.
        //   emptyWindows - how often it happened.
        sessionNoWindowWords = 0
        sessionEmptyWindows = 0
        sessionAdvisories.clear()
        _advisoryMap.value = emptyMap()
        // The handoff streak is per surah change. Carried across sessions it let
        // the FIRST qualifying frame after a restart complete a handoff, which
        // is how a surah could change without the surah being finished.
        handoffFrames = 0
        intentHandoffAyah = 0
        intentArmedAt = 0L
        escapeSurah = 0; escapeFrames = 0
        frameErrors = 0
        lastFrameError = null
    }

    /**
     * End-of-session summary, emitted from BOTH stopRecite paths - the
     * preparing path only when a session was actually preparing.
     *
     *  stopRecite used to emit no diag() at all, and returned before
     *  anything else when the session had not reached the recording state -
     *  so a session cancelled while still preparing was completely silent,
     *  and a truncated session and a complete one produced structurally
     *  identical logs. `ran=no` is what tells the two apart, and `reason`
     *  is always one of: user stop, jump, preparing-cancelled.
     */
    private fun endSession(reason: String, via: String, ranGen: Int) {
        val dur = if (sessionRan) SystemClock.elapsedRealtime() - sessionStartMono else 0L
        diag(
            "session end reason=$reason via=$via ran=${if (sessionRan) "yes" else "no"}" +
                " durMs=$dur moves=$sessionMoves reversals=$sessionReversals" +
                " back=$sessionBackMoves jumps=$sessionJumps" +
                " lock=${activeSurah}:${lockedAyah}" +
                " fed=$sessionFed fedStream=$fedTotal" +
                " gateClosed=$gateClosedFrames frames=${frameRing.rowCount()}" +
                " diagDropped=${diagDropped.get()}",
            gen = ranGen,
        )
        sessionRan = false
        // Deliberately NOT resetSessionCounters() here.
        //
        // startRecite already resets every counter and clears the archive, so
        // this call was redundant. Worse than redundant: endSession also runs
        // when a jump cancels a session that was still preparing
        // (`reason=preparing-cancelled`, `ran=no`, `durMs=0`), and it used to
        // run for jumps with no session at all - so browsing after a
        // recitation wiped the counters of the record still being written.
        // Because sessionArchive and
        // sessionEvaluations are NOT in that reset, the record survived with a
        // self-contradictory body:
        //
        //   333 words evaluated, 322 CORRECT, 0 judged words, 0 moves, fed 0
        //
        // on a 406 s recitation of Al-Mulk at 105 wpm that moved its lock
        // twenty-odd times. The headline numbers were destroyed by browsing,
        // and the verdicts underneath them were intact - which is the worst
        // possible order of failure, because the record still looks real.
        // Counters now live from startRecite to the next startRecite.
    }

    /** Build per-ayah word + page maps for a surah. The page always follows the
     *  locked verse (derived from it), so it can never jump to a wrong page. */
    private fun loadSurah(surah: Int) {
        val pages = _mushaf.value ?: return
        sessionStatuses.clear()
        _sessionEpoch.value = _sessionEpoch.value + 1
        // The page latch is a statement about the surah being left. Entering a
        // different surah invalidates it. This is its single reset point for
        // navigation; session start and handoff also clear it for their own
        // reasons.
        handoffPageShown = false
        handoffShowFrames = 0
        activeSurah = surah
        _scopeSurah.value = surah
        val all = Mushaf.wordsForSurah(pages, surah)
        val byAyah = all.groupBy { it.verse }
        verseWords = byAyah.mapValues { (_, ws) -> ws.sortedBy { it.wordInVerse } }
        versePage = byAyah.mapValues { (_, ws) -> ws.minOf { it.page } }
        // `ws.size`, with no `isVerseEnd` filter. That flag marks the last REAL
        // word of the ayah - the one the ayah number is printed after - and
        // `stripVerseNumber` has already removed the number from its text. Al-
        // Fatiha is 29 words; filtering here made the report say 22, losing one
        // genuine word per ayah, and disagreeing with the live counter and with
        // `scopeProgress`, both of which count the whole list.
        surahAyahWordCount[surah] = byAyah.mapValues { (_, ws) -> ws.size }
        _wordsVersion.value = _wordsVersion.value + 1
    }

    /**
     * The anchor for a Mushaf page: the first ayah that BEGINS on it, as
     * (surah, ayah).
     *
     * "Begins on" is the important part. An ayah that continues from the
     * previous page has its opening words already scrolled past, so anchoring
     * there caps that ayah's achievable coverage below 1.0 and the lock could
     * never advance off it. If a page somehow starts no new ayah, fall back to
     * the last ayah that overlaps it.
     *
     * This is the single source of truth for "where is the reader". jumpToPage
     * and startRecite both call it, so the two can never drift apart again -
     * they did once, which is how a session could anchor to 1:1 while the
     * screen showed page 50 of another surah.
     */
    fun anchorForPage(page: Int): Pair<Int, Int>? {
        val pages = _mushaf.value ?: return null
        if (page < 1 || page > pages.size) return null
        val words = pages[page - 1].lines
            .filter { it.type == "text" }
            .flatMap { it.words ?: emptyList() }
        if (words.isEmpty()) return null
        // first ayah whose FIRST word is on this page
        words.firstOrNull { it.wordInVerse == 1 }
            ?.let { return it.surah to it.verse }
        // otherwise the last ayah that has any presence here
        return words.lastOrNull()?.let { it.surah to it.verse }
    }

    /**
     * The first Mushaf page carrying [surah]'s first ayah, or null.
     *
     * Used only to unblock handoff: at a page that ends exactly on a surah's
     * final ayah the lock cannot advance until the NEXT surah's opening is
     * recited, but the page only turns when the lock moves. So the text handoff
     * is waiting for is never on screen, and the user can neither read it nor
     * produce it. The only ways out were to swipe manually or recite from memory
     * - which is worse for a memoriser, since the words they would be reciting
     * from memory are precisely the ones they cannot see.
     */
    private fun firstPageOfSurah(surah: Int): Int? {
        val pages = _mushaf.value ?: return null
        for ((i, pg) in pages.withIndex()) {
            val hit = pg.lines.asSequence()
                .filter { it.type == "text" }
                .flatMap { it.words?.asSequence() ?: emptySequence() }
                .any { it.surah == surah && it.verse == 1 }
            if (hit) return i + 1
        }
        return null
    }

    /**
     * The other surahs visibly present on the page the lock currently stands
     * on. This is what makes the sibling escape page-scoped: an escape is only
     * ever considered to a surah the reader can actually see. Text lines carry
     * words of exactly one surah (a page's leading line can continue the
     * previous surah), so the word tags are authoritative.
     */
    private fun siblingScopeSurahs(): List<Int> {
        val pages = _mushaf.value ?: return emptyList()
        val pageNum = versePage[lockedAyah] ?: return emptyList()
        if (pageNum < 1 || pageNum > pages.size) return emptyList()
        val other = HashSet<Int>()
        for (l in pages[pageNum - 1].lines) {
            if (l.type != "text") continue
            for (w in l.words ?: emptyList()) {
                if (w.surah != activeSurah) other.add(w.surah)
            }
        }
        return other.sorted()
    }

    /** Jump to an arbitrary Mushaf page and resync the tracker to its anchor. */
    fun jumpToPage(page: Int) {
        // Unconditional: navigating away must also cancel a session that is
        // still preparing, not just one that is already recording.
        stopRecite("jump")
        val (s, a) = anchorForPage(page) ?: return
        loadSurah(s)
        lockedAyah = a
        lastLockMoveMs = System.currentTimeMillis()
        sliceFrom = emissionBase + emissionLog.size
        diag("jump → s=$s:$a p=$page")
        wrongStreak.clear()
        sessionStatuses.clear()
        _sessionEpoch.value = _sessionEpoch.value + 1
        pendingAnchor = null
        refreshWindow()
        _activeVerse.value = null
        _currentKey.value = null
        _statusMap.value = emptyMap()
        setCurrentPage(page)
    }

    // ---- Ayah selection + repeat practice (long-press sheet) ----
    private val _selectedAyah = MutableStateFlow<String?>(null)
    val selectedAyah: StateFlow<String?> = _selectedAyah

    private val _repeatAyahKey = MutableStateFlow<String?>(null)
    val repeatAyahKey: StateFlow<String?> = _repeatAyahKey
    private val _repeatLeft = MutableStateFlow(0)
    val repeatLeft: StateFlow<Int> = _repeatLeft
    private var repeatAyah: Pair<Int, Int>? = null
    private var repeatLeftCount = 0
    // A repeat pass is measured on the CURRENT slice, not on the ayah's own
    // window: that window deliberately spans from the previous arrival and
    // still holds the pass just finished. This flag says the new pass has
    // begun, so coverage left over from the pass just counted cannot count a
    // second time before the reciter has said anything.

    /** The ayah the reader tapped, as (surah, ayah). A bare ayah number named
     *  a different ayah on the pages that carry two or three surahs: tapping
     *  113:2 and pressing Recite started at 112:2. */
    private var pendingAnchor: Pair<Int, Int>? = null


    fun selectAyah(surah: Int, ayah: Int) {
        if (surah in 1..114 && ayah >= 1) _selectedAyah.value = "$surah:$ayah"
    }

    private val _selectedRange = MutableStateFlow<Pair<String, String>?>(null)
    /** First and last selected ayah, when the user has extended a selection. */
    val selectedRange: StateFlow<Pair<String, String>?> = _selectedRange

    /**
     * Long-press selection, modelled on the reference reader's AyahSelection.
     *
     * The reference does three things and this now does the same:
     *  - long-press with nothing selected starts a selection on that ayah;
     *  - long-press again EXTENDS the selection into a range (the range keeps
     *    its order whichever end you press next);
     *  - a plain tap inside the current selection collapses it to that ayah, and
     *    a tap on the page chrome (not an ayah) clears it.
     *
     * The range is what makes a single ayah selectable AND a passage selectable
     * with the same gesture, which is the "smart" part: the mode is explicit
     * state, not a guess from gesture length.
     */
    fun toggleSelectAyah(surah: Int, ayah: Int) {
        if (surah !in 1..114 || ayah < 1) return
        val key = "$surah:$ayah"
        // The range anchors on the currently SELECTED ayah, not on the range.
        // It used to anchor on `_selectedRange`, which the previous press had
        // just set to null - so the branch that opens a range could never be
        // reached and long-press could only ever select one ayah. The same
        // shape as the checks that could never fire: it looked like a range
        // selector and was a single-ayah selector wearing one.
        val anchor = _selectedAyah.value
        _selectedAyah.value = key
        _selectedRange.value = if (anchor == null || anchor == key) {
            null
        } else {
            // Order the range whichever end is pressed next: a range is read
            // left to right, and a reversed one would select the wrong passage.
            // By (surah, ayah): the keys are "2:255", which is not a number -
            // parsing them as one threw on the first range anyone opened - and
            // comparing them as text would put 2:10 before 2:9.
            if (ayahOrder(key) < ayahOrder(anchor)) key to anchor else anchor to key
        }
    }

    /** Position of a "surah:ayah" key in reading order. */
    private fun ayahOrder(key: String): Long {
        val s = key.substringBefore(':').toIntOrNull() ?: return 0L
        return verseKey(s, key.substringAfter(':').toIntOrNull() ?: 0)
    }

    fun clearSelection() {
        _selectedAyah.value = null
        _selectedRange.value = null
    }

    // Every ayah lookup used to walk the whole mushaf: ayahText flattened all
    // 604 pages and pageOfVerse scanned them, so one bookmark row cost a full
    // pass and a screen of rows cost one pass each. The index is built once per
    // loaded mushaf (the loader is a singleton, so identity is a safe key) and
    // both functions read it.
    private var verseIndexSource: List<MushafPage>? = null
    private var verseIndex: Map<Long, List<MushafWord>> = emptyMap()

    private fun verseKey(surah: Int, ayah: Int): Long =
        (surah.toLong() shl 32) or (ayah.toLong() and 0xffffffffL)

    private fun verseWords(): Map<Long, List<MushafWord>> {
        val pages = _mushaf.value ?: return emptyMap()
        if (verseIndexSource === pages) return verseIndex
        val index = HashMap<Long, MutableList<MushafWord>>()
        for (pg in pages) {
            for (ln in pg.lines) {
                for (w in ln.words ?: emptyList()) {
                    index.getOrPut(verseKey(w.surah, w.verse)) { ArrayList() }.add(w)
                }
            }
        }
        val out = index.mapValues { (_, ws) -> ws.sortedBy { it.wordInVerse } }
        verseIndex = out
        verseIndexSource = pages
        return out
    }

    fun pageOfVerse(surah: Int, ayah: Int): Int? =
        verseWords()[verseKey(surah, ayah)]?.minOfOrNull { it.page }

    fun ayahText(surah: Int, ayah: Int): String {
        val ws = verseWords()[verseKey(surah, ayah)] ?: return ""
        return ws.joinToString(" ") { it.text } + " ($surah:$ayah)"
    }

    fun startRepeat(surah: Int, ayah: Int, count: Int) {
        anchorToVerse(surah, ayah)
        if (verseWords[ayah].isNullOrEmpty() || activeSurah != surah) return
        repeatAyah = surah to ayah
        repeatLeftCount = count.coerceIn(1, 50)
        _repeatAyahKey.value = "$surah:$ayah"
        _repeatLeft.value = repeatLeftCount
    }

    fun cancelRepeat() {
        repeatAyah = null
        repeatLeftCount = 0
        _repeatAyahKey.value = null
        _repeatLeft.value = 0
    }

    /** Tap-an-ayah: move the practice anchor to a tapped verse. Keeps the
     *  recognition tuning untouched — only reseats lock/page like a swipe. */
    fun anchorToVerse(surah: Int, ayah: Int) {
        if (surah !in 1..114 || ayah < 1) return
        if (_mushaf.value == null) return
        if (surah != activeSurah) loadSurah(surah)
        if (verseWords[ayah].isNullOrEmpty()) return
        cancelRepeat()
        pendingAnchor = surah to ayah
        pendingNextAyah = null; pendingNextFrames = 0
        pendingBackAyah = null; pendingBackFrames = 0
        handoffFrames = 0
        escapeSurah = 0; escapeFrames = 0
        // The passage starts here, so its evidence does too. Without an
        // arrival this ayah had no window at all - it was recited, followed,
        // and never judged - and the arrivals of the passage left behind
        // framed windows across the jump. What was heard before the tap
        // belongs to that passage and may not speak for this one.
        clearAyahAnchors()
        evidenceFloor = emissionBase + emissionLog.size
        pendingArrivalKey = "$surah:$ayah"
        lastMoveDir = 0
        wrongStreak.clear()
        sessionStatuses.clear()
        _sessionEpoch.value = _sessionEpoch.value + 1
        _statusMap.value = emptyMap()
        _currentKey.value = null
        val targetPage = versePage[ayah]
        if (targetPage != null && targetPage != pageNumber) {
            pageNumber = targetPage
            _currentPage.value = targetPage
        }
        lockedAyah = ayah
        lastLockMoveMs = System.currentTimeMillis()
        // An explicit anchor outranks a handoff armed before it, and its
        // pace/retreat budgets must not inherit the pre-anchor recitation.
        handoffPageShown = false
        handoffShowFrames = 0
        intentHandoffAyah = 0
        intentArmedAt = 0L
        lastAdvanceAt = System.currentTimeMillis()
        speechFramesSinceAdvance = 0
        sliceFrom = emissionBase + emissionLog.size
        _activeVerse.value = ayah
        refreshWindow()
        publishAnchor()
        diag("anchor → $surah:$ayah")
        if (_recording.value) resetAudioPipeline()
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val d = QuranData.load(getApplication())
            // Release the first frame as soon as scripture is ready. Search
            // index, Mushaf pages, and glyph copy are not home prerequisites;
            // blocking splash on them wastes startup time. No fake progress.
            withContext(Dispatchers.Main) {
                _data.value = d
                _loading.value = false
            }
            // Build search independently; publish it when done. `searchIndex`
            // has a safe default; home can paint first.
            com.iqra.quran.data.AyahSearch.build(d.verses).also { searchIndex = it }
            // Reader pages + glyph copy finish in background after first
            // frame. Home is already up. No recognition index anymore.
            val m = Mushaf.load(getApplication())
            // The glyph DB is heavy data the user may not have copied yet. It
            // used to be loaded unguarded, so a fresh install with nothing
            // staged died with an unhandled FileNotFoundException on an IO
            // dispatcher before the UI could offer to fetch it. Word boxes only
            // affect highlighting and hide mode, so the reader is still useful
            // without them.
            val glyphs = runCatching { GlyphCoords.ensure(getApplication()) }
                .onFailure { _engineHint.value = EngineHint.WORD_BOXES_MISSING }
                .isSuccess
            withContext(Dispatchers.Main) {
                _mushaf.value = m
            }
        }
    }

    /**
     * Page-turn scenario 1 and 3, decided HERE so the three cases stay legible
     * in one place instead of being spread across the pager and the lock.
     *
     * - mid-surah swipe, still reciting: **pure navigation.** The lock does not
     *   move and no intent is recorded. If the lock's ayah ends up off-screen
     *   the reader can scroll back to it; that is a rendering concern and must
     *   not be solved by moving the lock, which would teleport it off a word
     *   mid-recitation.
     * - a swipe onto a page that opens the next surah: **intent.** Recorded,
     *   and the handoff gate honours it. Without this, deliberately choosing
     *   the next surah meant finishing the current one first, which is what you
     *   described as having to fight.
     */
    fun onUserPageTurn(toPage: Int) {
        if (!sessionActive) return
        val pages = _mushaf.value ?: return
        if (toPage < 1 || toPage > pages.size) return
        val wordsOnPage = pages[toPage - 1].lines
            .filter { it.type == "text" }
            .flatMap { it.words ?: emptyList() }
        val surahsOnPage = wordsOnPage.map { it.surah }.distinct()
        // A page "opens a new surah" only when it starts one.
        //
        // The old test was `surahsOnPage.any { it > activeSurah }`, and 51 of the
        // 604 pages carry two surahs: page 106 holds 4:176 AND 5:1, page 293
        // holds 17:105 AND 18:1. So a reciter finishing surah 4 swipes forward,
        // lands on a page that CONTINUES surah 4, and the app arms a handoff to
        // 5:1 - skipping the rest of surah 4. The user's words: "you'd see
        // jumping unwanted... glitching in page swiping."
        //
        // Measured over a full forward and backward walk of Al-Baqarah: zero
        // false arms, because no mid-surah page ever holds a later surah. The
        // defect is confined to these 51 boundary pages, which is exactly where
        // the user met it - at the end of a surah.
        //
        // So the page must hold NO word of the surah being recited - and it must
        // be the page that OPENS the next one. "No word of this surah" alone is
        // also true of every page behind it, so looking back at an earlier
        // surah armed a move FORWARD, and the idle follow then carried the lock
        // to a surah the reader had turned away from.
        val currentSurah = activeSurah
        val opensNewSurah = currentSurah !in surahsOnPage &&
            wordsOnPage.any { it.surah == currentSurah + 1 && it.verse == 1 }
        if (opensNewSurah) {
            intentHandoffAyah = activeSurah + 1
            // When the intent was armed. The lock used to wait for recitation
            // evidence for the next surah's opening, which is right while the
            // reciter is speaking and wrong while they are not.
            //
            // Measured on the user's own 10 October session: they finished 1:7
            // and turned the page onto Al-Baqarah at t=15981. The intent armed
            // immediately. The handoff fired at t=16002 - TWENTY-ONE SECONDS
            // later - so for 21 s the reader showed Al-Baqarah while the
            // highlighted ayah stayed on a surah that was no longer on screen.
            // That is the "page turn is still corrupt" report, and it is a
            // navigation fault, not a recognition one: nothing was misjudged,
            // the app simply did not follow the reader.
            //
            // So: if the reciter goes quiet after choosing the next surah, the
            // lock follows the PAGE, not the audio. Nothing is credited - the
            // new ayah starts unjudged - so this cannot accuse anyone.
            intentArmedAt = System.currentTimeMillis()
            diag("page turn onto s=${currentSurah + 1}: intent handoff armed")
        } else {
            // The finger came back to a page of the surah being recited.
            // An armed intent points at the NEXT surah, so a swipe back is the
            // reader withdrawing it. Left armed, the idle-follow moved the lock
            // to a surah the reader had just declined - the other half of the
            // page fight at a surah end.
            if (intentHandoffAyah != 0) {
                intentHandoffAyah = 0
                intentArmedAt = 0L
                diag("page turn back within s=$activeSurah: intent cancelled")
            }
            diag("page turn within s=$activeSurah: navigation only, lock untouched")
        }
    }

    /**
     * Follow an explicit page choice when the reciter is not speaking.
     *
     * The intent handoff otherwise needs the next surah's opening to reach
     * [HANDOFF_COVERAGE]. That is the correct test DURING recitation and the
     * wrong one when there is no recitation: the page has already moved, so
     * holding the lock on the old surah leaves the reader showing text the lock
     * is not on, and the reciter has to say something to make the page make
     * sense.
     *
     * [INTENT_FOLLOW_IDLE_MS] is long enough that a natural pause between ayat
     * does not count, and short enough that turning a page and thinking is not
     * 21 seconds of wrong page.
     */
    private fun followArmedIntentIfIdle() {
        val armedAt = intentArmedAt
        if (armedAt == 0L) return
        val nextSurah = intentHandoffAyah
        if (nextSurah <= 0 || nextSurah != activeSurah + 1) return
        if (surahEndAyah() != lockedAyah) return
        val idleMs = System.currentTimeMillis() - lastTokenTime
        if (idleMs < INTENT_FOLLOW_IDLE_MS) return
        val floor = emissionBase + emissionLog.size
        loadSurah(nextSurah)
        lockedAyah = 1
        pendingArrivalKey = "$activeSurah:1"
        lastLockMoveMs = System.currentTimeMillis()
        sliceFrom = emissionBase + emissionLog.size
        lastAdvanceAt = System.currentTimeMillis()
        pendingNextAyah = null; pendingNextFrames = 0
        pendingBackAyah = null; pendingBackFrames = 0
        clearAyahAnchors()
        evidenceFloor = floor
        intentHandoffAyah = 0
        intentArmedAt = 0L
        handoffFrames = 0
        escapeSurah = 0; escapeFrames = 0
        pendingAnchor = null
        resetAudioPipeline()
        refreshWindow()
        diag("page turn follow: silent for ${idleMs}ms, lock moved to " +
            "$activeSurah:1 with no verdict credited")
    }

    fun toggleHide() {
        val v = !_hideVerse.value
        _hideVerse.value = v
        ReaderPrefs.setHideVerse(getApplication(), v)
    }

    /** Pager bookkeeping only: records which page the user is viewing.
     *  Never touches the lock — the lock follows the reciter (or an
     *  explicit anchor/jump), never the eyes. This kills the phantom
     *  highlight that painted an ayah active on every page open. */
    fun setCurrentPage(page: Int) {
        if (page == pageNumber) return
        pageNumber = page
        _currentPage.value = page
        // A pending anchor names one ayah on one page. Swiping away must
        // drop it, or a later Recite starts on the old ayah while the page
        // header names the new one.
        pendingAnchor?.let { (s, a) -> if (pageOfVerse(s, a) != page) pendingAnchor = null }
    }

    private fun keyOf(w: MushafWord) = "${w.surah}:${w.verse}:${w.wordInVerse}"

    /** Publish the anchor instantly: active verse set, standing word = its
     *  first word, everything else UNSTARTED (clean). The opening frame must
     *  invite recitation, never pre-accuse it. */
    private fun publishAnchor() {
        _currentKey.value = verseWords[lockedAyah]?.firstOrNull()?.let { keyOf(it) }
    }

    /** Voice engine readiness: gated zipformer files + phoneme table +
     *  stream start. Files are user-supplied via adb push (never bundled,
     *  never downloaded); when absent we refuse to start rather than
     *  silently running nothing.
     *
     *  Returns what went wrong, or null when a stream is ready. Every way out
     *  names its reason: an exception here used to return a bare false, and the
     *  reader saw a button that did nothing. */
    private fun ensureVoice(): EngineHint? {
        // Short-circuit ONLY when a live stream exists. Asking merely "is the
        // recognizer loaded" was the bug: stopRecite() releases the stream (and
        // any page swipe calls stopRecite), so from the second session onwards
        // this returned true for a stream that no longer existed. accept() then
        // failed silently, fedTotal was incremented anyway, and every session
        // after the first produced zero tokens forever.
        if (zipformerOn && SherpaZipformer.hasStream()) return null
        return try {
            val app = getApplication<Application>()
            if (!SherpaZipformer.filesPresent(app)) {
                diag("engine files missing: ${SherpaZipformer.fileReport(app)}")
                return EngineHint.FILES_MISSING
            }
            // Once per session, before any verdict is produced. See
            // PhonemeMapper.setHeardCoverageFloor: never mid-session, or two
            // frames of one session would be judged by different rules.
            PhonemeMapper.setHeardCoverageFloor(ReaderPrefs.heardFloor(app))
            PhonemeMapper.setMaddEquivalence(ReaderPrefs.maddNeverAccuses(app))
            // The bundled word table covers all 6,236 ayat and is what
            // `expected()` reads first. The phrase-segmented file is only its
            // fallback, so it is asked for only when the bundled table cannot
            // be read. Requiring both refused to start a session over a file
            // that would never have been consulted.
            val tableReady = runCatching {
                PhonemeMapper.ensureWordTable(app.assets.open("word_aligned_phonemes.json"))
            }.getOrDefault(false) || PhonemeMapper.ensureTable(
                com.iqra.quran.data.AssetPaths.file(app, "ordered_quran_phonemes.json"))
            val ok = tableReady && SherpaZipformer.ensure(app) &&
                // The expected side must be expressed in the MODEL's unit
                // inventory, otherwise coverage is identically zero.
                PhonemeMapper.ensureUnits(com.iqra.quran.data.AssetPaths.file(app, "tokens.txt")) &&
                SherpaZipformer.startStream()
            zipformerOn = ok
            if (ok) {
                fedAbs = 0
                fedTotal = 0
                streamDropBeforeSec = 0f
                tailBuf = FloatArray(0)
                speechFramesSinceAdvance = 0
                null
            } else {
                diag("engine did not start: table=$tableReady " +
                    "err=${SherpaZipformer.lastError ?: "-"}")
                EngineHint.START_FAILED
            }
        } catch (e: Exception) {
            diag("engine start threw: ${e::class.simpleName}: ${e.message ?: "-"}")
            EngineHint.START_FAILED
        }
    }

    /** One start at a time: a start cancelled while the model loads and a
     *  second one behind it would otherwise load the model twice. */
    private val startLock = kotlinx.coroutines.sync.Mutex()

    /**
     * Undo a start that never became a session.
     *
     * The WAV, the header record and `sessionActive` are all set before the
     * engine or the microphone is known to work, so that a crash still leaves a
     * file. A start that merely FAILS must take them back: they used to stay,
     * leaving an open WAV, an empty session in the history, and a view-model
     * that believed a recitation was running.
     */
    private fun abandonStart(gen: Int, hint: EngineHint) {
        if (gen != sessionGen) return
        sessionGen++
        stopSessionTee()
        SherpaZipformer.closeStream()
        discardSessionFiles()
        sessionActive = false
        _preparing.value = false
        _activeVerse.value = null
        _currentKey.value = null
        resetSessionUi()
        _engineHint.value = hint
        endSession("start-failed", hint.name, gen)
    }

    /** Remove the header record and the empty WAV of a session that never ran. */
    private fun discardSessionFiles() {
        val name = currentSessionName()
        val dir = sessionsDir()
        for (n in listOf(name, "$name.tmp", name.removeSuffix(".json") + ".wav")) {
            runCatching { File(dir, n).delete() }
        }
        sessionTeeName = null
    }

    /**
     * Start a session on the page the reader is actually showing.
     *
     * `page` is the truth. The surah used to be passed in from the reader
     * screen's entry parameter, which is frozen at open time - so swiping
     * ahead and starting a session loaded the ORIGINAL surah and anchored to
     * its first ayah while a different surah was on screen. The surah now comes
     * from the page.
     */
    fun startRecite(page: Int, explicitAnchor: Pair<Int, Int>? = null) {
        if (_recording.value || _preparing.value) return
        val pages = _mushaf.value ?: return
        // An explicit selection (the ayah sheet's Practice action) wins; then
        // the ayah the reader tapped, if it is on this page - after a swipe it
        // can name an ayah that is not here - and the page is the default truth
        // for the Recite button.
        //
        // The order matters. The tapped ayah used to be applied LAST, over an
        // explicit choice on the same page, so "practise 2:9" started on
        // whichever ayah had been tapped before it.
        val tapped = pendingAnchor?.takeIf { (ps, pa) -> pageOfVerse(ps, pa) == page }
        val (s, anchor) = explicitAnchor ?: tapped ?: anchorForPage(page) ?: return
        if (Mushaf.wordsForSurah(pages, s).isEmpty()) return
        loadSurah(s)
        if (verseWords.isEmpty()) return
        lockedAyah = anchor
        clearPause()
        // The microphone hears the phone's own speaker. Starting to recite over
        // the reference recitation had the engine follow, and credit, the reciter
        // on the recording.
        stopPlayback()
        // Armed here, not left at 0: the pinned-lock escape measures elapsed time
        // since the lock last moved, and an un-armed timer reads as "motionless
        // since 1970", which would let the escape fire on the very first frame.
        lastLockMoveMs = System.currentTimeMillis()
        sessionStartedAtMs = System.currentTimeMillis()
        startSurahToFile = s
        // The WAV opens before the crash-window header flush below, so even a
        // record written one tick later already names its audio.
        startSessionTee()
        pollsSinceFlush = 0
        sessionEvaluations = 0
        unjudgeableKeys.clear()
        sessionArchive.clear()
        sessionAdvisories.clear()
        wrongStartOf.clear()
        mistakeShapeOf.clear()
        unknownShapeOf.clear()
        sessionTerminalAt.clear()
        sessionAcquittedAt.clear()
        _verdictTimeline.value = emptyList()
        _advisoryMap.value = emptyMap()
        // Arrivals and the emission log are SESSION state: an arrival index from
        // the previous session points into a log that no longer holds those
        // symbols, which is the same stale-index failure that made every word
        // UNKNOWN. Cleared together, before the first poll of the new session.
        clearEmissionLog()
        handoffPageShown = false
        handoffShowFrames = 0
        sessionActive = true
        // The very first ayah never passes through advanceLockTo, and pendingArrivalKey
        // is a single one-shot slot - so without this, arrival["<s>:<ayah>"] was never
        // stamped for the starting ayah and its window was empty for the whole
        // session, leaving every word of it UNKNOWN with no colouring.
        pendingArrivalKey = "$s:${lockedAyah}"
        diag("session starts p=$page → s=$s:${lockedAyah}")
        sliceFrom = emissionBase + emissionLog.size
        pendingAnchor = null
        pageNumber = page
        refreshWindow()
        pendingNextAyah = null
        pendingNextFrames = 0
        wpmEma = SEED_WPM
        lastAdvanceAt = System.currentTimeMillis()
        resetSessionUi()
        resetSessionCounters()
        // The frame ring is emptied per session: frameRingDump() has no
        // session argument, so a dump taken after a cancelled session would
        // otherwise present that session's frames under the NEW
        // sessionGen in the header - stale evidence wearing a current
        // header, the exact illusion this work exists to remove.
        frameRing.clear()
            wrongStreak.clear()
            sessionStatuses.clear()
            _sessionEpoch.value = _sessionEpoch.value + 1
            _statusMap.value = emptyMap()
        publishAnchor()
        _engineHint.value = null
        _currentPage.value = page
        _activeVerse.value = lockedAyah
        // A new session invalidates any loop still winding down from the last
        // one, so it cannot feed the stream this session is about to create.
        val gen = ++sessionGen
        // Write the header LAST. If the process dies before the first timer
        // tick there is still a file naming the session that died - but the
        // write used to happen before the counters, the frame ring and the
        // generation were reset, so the crash-window file held the PREVIOUS
        // session's frame tail and counters under the NEW session's name and
        // timestamp: a franken-record whose every field looked plausible.
        flushSessionRecord(ended = false)
        // Set here, not inside the engine start: the model takes seconds to
        // load, and until this is true the screen has nothing honest to say.
        _preparing.value = true
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            // The speech gate is optional, so a missing gate model may not hold
            // the start: it is fetched beside the session and used by the next
            // one, and this one falls back to the loudness gate.
            if (!SherpaVad.filePresent(app)) launch { SherpaVad.fetch(app) }
            var vadReady = false
            val problem = startLock.withLock {
                if (gen != sessionGen) return@withLock null
                vadReady = SherpaVad.ensure(app)
                ensureVoice()
            }
            // Cancelled while loading: stopRecite has already tidied up.
            if (gen != sessionGen) return@launch
            if (problem != null) {
                withContext(Dispatchers.Main) { abandonStart(gen, problem) }
                return@launch
            }
            SherpaZipformer.resetCounters()
            // The session exists from here on, and a failure in the floor probe
            // or the loop still has to leave a record. A microphone that never
            // opened is not a session: the reader is told, the log keeps the
            // reason, and the history does not fill with recitations of nothing.
            sessionStartMono = SystemClock.elapsedRealtime()
            sessionRan = true
            fedAbs = 0
            fedTotal = 0
            streamDropBeforeSec = 0f
            tailBuf = FloatArray(0)
            starvedRecoveries = 0
            speechFramesSinceAdvance = 0
            _engineLabel.value = "zipformer/" + (if (vadReady) "VAD" else "RMS")
            sessionVad = vadReady
            // A pulled log cannot otherwise be attributed to the gate that
            // produced it, and the gate is a prime suspect when recognition
            // stalls.
            diag("gate poll=${SherpaVad.FEED_POLL_SEC}s vad=$vadReady")
            // build= in the first line of every session: a log pulled off a
            // device is otherwise unattributable to a build.
            diag("session start s=$activeSurah lock=$lockedAyah build=$buildTag engine=${_engineLabel.value}")
            val listening = withContext(Dispatchers.Main) {
                if (gen != sessionGen) return@withContext false
                try {
                    recorder.start()
                    recitingTurn.take(alone = true)
                    _recording.value = true
                    _preparing.value = false
                    true
                } catch (e: Exception) {
                    diag("microphone did not open: ${e::class.simpleName}: ${e.message ?: "-"}")
                    sessionRan = false
                    abandonStart(gen, EngineHint.MIC_UNAVAILABLE)
                    false
                }
            }
            if (!listening) return@launch
            // Calibrate the silence gate to THIS mic: sample ambient floor
            // once, then require 3x floor (bounded below by the constant).
            // A fixed threshold deafens quiet mics and starves the decoder.
            delay(400)
            val floorProbe = recorder.recentSamples(MIC_LEVEL_SAMPLES)
            if (floorProbe.isNotEmpty()) {
                noiseFloor = maxOf(SILENCE_RMS, rms(floorProbe) * 3f)
            }
            lastTokenTime = System.currentTimeMillis()
            lastRecoveryTime = System.currentTimeMillis()
            var closedSamples = 0
            diag("mic floor calibrated: ${"%.4f".format(noiseFloor)}")
            while (_recording.value && gen == sessionGen) {
                val loopStart = SystemClock.elapsedRealtime()
                // The poll cadence is a single declared constant, shared with the
                // VAD so the gate's hangover cannot drift away from it.
                delay((SherpaVad.FEED_POLL_SEC * 1000).toLong())
                // Another app can take the microphone mid-recitation. End the
                // session with what was earned and say why; the reader must not
                // go on reciting to a screen that stopped hearing.
                recorder.failure?.let { why ->
                    diag("microphone lost: $why")
                    withContext(Dispatchers.Main) {
                        if (gen == sessionGen) {
                            stopRecite("mic lost")
                            _engineHint.value = EngineHint.MIC_LOST
                        }
                    }
                    return@launch
                }
                // Warm-up: let ~0.3s accumulate before feeding anything, as
                // before. This used to be tested against the size of the whole
                // captured buffer; with a delta-based read that would compare
                // ~4000 samples per poll against 4800 and skip every frame.
                if (recorder.totalCount() < 4800) continue
                // Everything from here to notePollDuration is work: the delay
                // above is already paid, so the work EMA measures only what the
                // engine itself spends.
                var workStart = SystemClock.elapsedRealtime()
                // Read only what has not been fed yet, by absolute index.
                //
                // The delta used to be computed against a 3s SLIDING window
                // whose cursor was itself window-relative: once the captured
                // buffer passed 3s the window was always exactly 3s long, so
                // the cursor sat at the end and the delta was permanently
                // empty. The model then received audio only for the first 3
                // seconds of a session and starved - which is what the
                // "decoder starved 50s/92s" reports actually were.
                val fresh = recorder.readSince(fedAbs)
                if (fresh == null) {
                    // Ring overwrote audio we never consumed (a pause longer
                    // than the ring). Resync to now rather than feed a gap of
                    // unrelated audio as if it were contiguous speech.
                    fedAbs = recorder.totalCount()
                    diag("recorder ring overflow — resynced to sample $fedAbs")
                    continue
                }
                if (fresh.isEmpty()) continue
                fedAbs += fresh.size
                // PAUSE - suspend judging without ending the session.
                //
                // Deliberately placed here, before anything reads `fresh` into the
                // recogniser, and deliberately placed ABOVE the starvation watchdog
                // at the end of runZipformerFrame (which is gated on fedThisFrame).
                // A pause that fed one frame before returning would let a long pause
                // trip the idleSec >= 4 reset loop, stamp DECODER_STARVATION, and
                // escalate to "Voice decoder stopped responding - tap Recite to start
                // a new session", manufacturing an engine fault out of the reader's
                // own thumb.
                //
                // The VAD is still fed, because it answers "is there speech NOW" and a
                // hole in its input is a wrong answer rather than a neutral one.
                // gateClosedFrames is NOT incremented: endSession reports that as
                // `gateClosed`, where it means "the room was too quiet and the engine
                // dropped it", and counting a deliberate pause there makes a report
                // read as a fault the reader did not cause.
                if (listeningPaused) {
                    if (vadReady) SherpaVad.feedAndDetect(fresh)
                    _gateReason.value = "paused"
                    continue
                }
                // Gate the audio actually being fed, not a window that is mostly
                // already-seen audio. Diluting 0.25s of speech into 3s of
                // history dropped it below the noise floor and closed the gate on
                // speech the user was still making.
                val quiet = rms(fresh) < noiseFloor
                val vadSilent = if (vadReady) SherpaVad.feedAndDetect(fresh)?.not() else null
                val closed = quiet && vadSilent != false
                // The recogniser reports a sound only once it has heard more than
                // half a second past it. Silero's own hangover nearly covers that;
                // without it - a phone that has not fetched the detector yet - the
                // loudness gate shuts the moment the voice stops, and the last
                // sounds before a pause wait until the reciter speaks again. At
                // the end of a session they were lost. So close one look-ahead late.
                val flushing = closed && closedSamples < LOOKAHEAD_SAMPLES
                closedSamples = if (closed) closedSamples + fresh.size else 0
                if (closed && !flushing) {
                    // Time with the gate closed is time the recogniser never
                    // saw, and it used to leave no trace at all: a session
                    // that spent 90s in silence-gate rejection and one that
                    // spent 90s feeding a decoder produced the same log.
                    gateClosedFrames++
                    // Silent, and the reader may already have turned the page.
                    // This is the only place the reciter is not speaking, so it
                    // is the only place a page choice can be followed without
                    // arguing with the audio.
                    followArmedIntentIfIdle()
                    _gateReason.value = "silence"
                    _policyLive.value = _policyLive.value.copy(
                        gateClosed = gateClosedFrames,
                        held = "gate closed: nothing reached the decoder",
                        // The gate closed because nobody is speaking. This passed on
                        // "is it silent" as "is there speech", so the screen's "I
                        // can't hear you" was the one line that could never show.
                        vadSpeech = false,
                    )
                    continue
                }
                _gateReason.value = if (flushing) "silence" else "decoding"
                if (!flushing) speechFramesSinceAdvance++
                // Measured here, on the branch where audio is really going to the
                // recogniser. Not while the gate is shut and not while paused: the
                // crest shows the voice being judged, and audio the app has
                // declined to judge has no say in how that voice is drawn.
                if (!flushing) measureTone(fresh)
                try {
                    runZipformerFrame(fresh)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    noteFrameError(e)
                }
                // Close the poll's own timing, so the derived constants below
                // are built from what the loop really does rather than what it
                // asked for. Excludes the delay, because that is the part the
                // caller controls: the work time is what stretches the cadence.
                notePollDuration(SystemClock.elapsedRealtime() - loopStart)
                notePollWork(SystemClock.elapsedRealtime() - workStart)
            }
        }
    }

    /** Zipformer streaming frame. Streaming discipline, enforced:
     *  - deltas fed every non-silent frame; stream NEVER reset on advance
     *    (only handoff / anchor / swipe / session / stop);
     *  - tail replay on advance bounds emission history (flat per-frame
     *    cost) while keeping rolling context;
     *  - stream-relative clock for word timing (never recorder-cumulative);
     *  - WRONG requires confident model disagreement (mean chosen-prob),
     *    low-confidence positions stay neutral — the lab's own doctrine. */
    private suspend fun runZipformerFrame(fresh: FloatArray) {
        try {
            // Count only audio the recogniser really took. accept() reports
            // whether it succeeded, because a released stream used to drop
            // every sample silently while fedTotal still climbed - the log
            // then claimed 10s of audio was flowing to a model that had
            // received nothing at all.
            val fedThisFrame = SherpaZipformer.accept(fresh)
            if (fedThisFrame) {
                fedTotal += fresh.size
                // Session-scoped twin of fedTotal. fedTotal is zeroed by every
                // lock move, so it cannot answer "how much audio did THIS
                // session feed" - which is the question the diagnostics
                // screen was really asking while showing fedTotal's stale
                // process-lifetime number instead.
                sessionFed += fresh.size
                pollsSinceFlush++
                if (pollsSinceFlush >= SESSION_FLUSH_POLLS) {
                    pollsSinceFlush = 0
                    flushSessionRecord(ended = false)
                }
                tailBuf = lastSamples(tailBuf, fresh, TAIL_SAMPLES)
            }
            // Decode ONLY when sherpa reports ready: forcing decode with
            // insufficient buffered frames trips a native CHECK abort
            // (features.cc GetFrames) and kills the process instantly.
            val res = SherpaZipformer.decodeReady()?.let { withoutReplayedTail(it) }
            if (res == null || res.symbols.isEmpty() || res.symbols.size == lastEmitCount) {
                // Starvation watch: audio flows but tokens never grow. Recover
                // with ONE attempt per 10s (lock untouched); report it.
                val idleSec = (System.currentTimeMillis() - lastTokenTime) / 1000
                _decoderState.value = "starved ${idleSec}s"
                if (fedThisFrame && idleSec >= 4 && fedTotal > 0 &&
                    System.currentTimeMillis() - lastRecoveryTime > 10000
                ) {
                    lastRecoveryTime = System.currentTimeMillis()
                    val live = SherpaZipformer.hasStream()
                    starvedRecoveries++
                    diag("decoder starved ${idleSec}s: fed=$fedTotal toks=$lastEmitCount " +
                        "stream=${if (live) "live" else "MISSING"} " +
                        "try=$starvedRecoveries " +
                        "opErr=${SherpaZipformer.lastOpError ?: "-"} — " +
                        if (live) "resetting stream (lock untouched)" else "recreating stream (lock untouched)")
                    if (starvedRecoveries >= MAX_STARVATION_RECOVERIES) {
                        // Looping a recovery that cannot succeed just hides the
                        // fault: the old build reset the stream every 10s for
                        // minutes and the session looked like a silent model.
                        // Say what is actually wrong and stop.
                        _decoderState.value = "failed"
                        _engineHint.value = EngineHint.DECODER_STOPPED
                        diag("decoder gave up: no tokens after $starvedRecoveries recoveries, " +
                            "stream=${if (live) "live" else "MISSING"}")
                        return
                    }
                    if (!live) {
                        // resetStream() on a released stream is a no-op, so the
                        // old recovery path could never fix this case - it only
                        // ever re-ran reset() on null and spun. Rebuild it.
                        resetAudioPipeline()
                        if (!SherpaZipformer.startStream()) {
                            diag("stream recreate failed")
                        }
                    } else {
                        resetAudioPipeline()
                    }
                }
                return
            }
            lastEmitCount = res.symbols.size
            lastTokenTime = System.currentTimeMillis()
            _decoderState.value = "active"
            starvedRecoveries = 0
            if (_engineHint.value == EngineHint.DECODER_STOPPED) _engineHint.value = null
            // Everything this stream has produced, logged ONCE against the
            // session log. `base` is the per-stream cursor, so a stream reset
            // (lower `base`) is recognised by appendEmissions and skipped rather
            // than re-appended or lost.
            appendEmissions(res.symbols)
            // A passage that begins here - session start, a tapped ayah, the
            // next surah - has no evidence yet, so its arrival is the end of the
            // log. A lock MOVE is different: it happens because the ayah was
            // heard, and `advanceLockTo` records where that evidence ended.
            pendingArrivalKey?.let {
                ayahArrival[it] = emissionBase + emissionLog.size
                pendingArrivalKey = null
            }
            val obs = lockEvidence()
            if (obs.isEmpty()) {
                // The evidence a pending streak was armed on is gone: every
                // symbol is behind the slice. Leaving the counters armed let a
                // streak survive the rebase and complete on a later, unrelated
                // frame - which is how "2 consecutive frames" stopped meaning
                // 2 consecutive frames.
                pendingNextAyah = null; pendingNextFrames = 0
                pendingBackAyah = null; pendingBackFrames = 0
                // Recorded rather than skipped. The decoder produced
                // symbols, but every one of them was behind the slice, so
                // the lock policy never ran. This frame bypasses the
                // decision block below, and a silent gap would be
                // indistinguishable in a dump from the policy declining to
                // move - a different fault with a different fix.
                frameRing.add(
                    SystemClock.elapsedRealtime() - sessionStartMono,
                    activeSurah, lockedAyah,
                    -1f, -1f, -1f, 0, -1f,
                    res.symbols.size, 0, sessionGen, TAG_EMPTY_SLICE,
                )
                return
            }

            // Handoff: at the end of what is IN SCOPE, check whether the next
            // thing is the next surah's opening.
            //
            // The scope is the SURAH, not the visible page.
            //
            // This used to be `scopeEndAyah()` - the last ayah present on the
            // current page - with the stated worry that a session starting on
            // page 50 of Al-Baqarah "must not run on to 2:286 before it will
            // ever consider a surah change". The consequence was the opposite
            // of careful: the app offered a surah change at every page
            // boundary, mid-surah.
            //
            // Measured on the user's own 1,428 s Al-Isra/Al-Kahf session:
            // the lock left surah 18 at 18:27 into 19:1 while the reciter was
            // mid-surah, then had to be fought back to 18:28 twenty seconds
            // later. An earlier Al-Baqarah session did the same: 2:164 -> 3:2
            // -> 3:3 -> 2:165. Every ayah between the page boundary and the
            // surah's real end was skipped, and no word from Al-Isra was ever
            // judged in that session at all - zero words, because the lock
            // jumped the whole surah.
            //
            // The page follows the lock (`versePage[lockedAyah]`), so a surah
            // scope still turns the page as recitation advances. What it stops
            // is the lock leaving the surah at a page break, and the user's
            // report that a surah change was offered while their own flow of
            // ayat was still going.
            val lastAyah = surahEndAyah()
            var openingCov = 0f
            if (lockedAyah < lastAyah) handoffFrames = 0
            if (lockedAyah >= lastAyah && activeSurah < 114) {
                val next = PhonemeMapper.expected(activeSurah + 1, 1)
                // The surah you are leaving has to be FINISHED first.
                //
                // Measured: `handoff -> s=2:1 coverage=0.63` fired 35 s into
                // Al-Fatiha, while 1:7 was still being recited, because the only
                // test was the next surah's opening against whatever was in the
                // slice. Al-Fatiha's opening and Al-Baqarah's share units, so
                // that coverage climbed on Fatiha audio. The reciter then had to
                // fight the lock back ("it does not care, I fight nothing still,
                // once I almost finish an ayah it might allow me").
                //
                // So require the surah being left to be judged complete in its
                // OWN audio window, and require it to hold for a few
                // consecutive frames - the same discipline the forward advance
                // uses, because a single frame is not evidence of intent.
                val hereDone = lastAyahObsCoverage(activeSurah, lastAyah)
                // Two independent statements of "finished": the phoneme window
                // says the audio is complete, and every judged word says the
                // reciter actually earned the ayah. Either is sufficient. The
                // second exists because the measured 1:7 sat at full verdicts
                // with 0.41 window coverage, so the first alone stranded the
                // lock on the last ayah of the surah.
                val hereJudged = lastAyahJudged(activeSurah, lastAyah)
                // Scenario 3: an explicit swipe onto the next surah. The reciter
                // has said "I am moving on", so requiring the surah being left to
                // be finished is the wrong gate - it is what made choosing a new
                // surah feel like having to earn it first. Intent needs only the
                // next surah's opening to be heard, over the same frame streak.
                val byIntent = intentHandoffAyah == activeSurah + 1
                val surahDone = byIntent || hereDone >= HANDOFF_SURAH_DONE || hereJudged
                // Logged every time the boundary is reached, so a session record
                // can say WHY a handoff did or did not happen.
                if (handoffFrames == 0 || byIntent != intentWasHonoured) {
                    diag("handoff gate: hereDone=${"%.2f".format(hereDone)} " +
                        "judged=$hereJudged intent=$byIntent streak=$handoffFrames")
                }
                intentWasHonoured = byIntent
                if (next != null) openingCov = openingHeard(next)
                if (next != null && surahDone) {
                    val cov = openingCov
                    if (cov >= HANDOFF_COVERAGE) handoffFrames++ else handoffFrames = 0
                    if (handoffFrames >= if (byIntent) INTENT_FRAMES else HANDOFF_FRAMES) {
                        // The opening that earned this was heard after the lock
                        // reached the last ayah of the surah being left.
                        val floor = ayahArrival["$activeSurah:$lockedAyah"] ?: evidenceFloor
                        loadSurah(activeSurah + 1)
                        handoffPageShown = false
                        lockedAyah = 1
                        lastLockMoveMs = System.currentTimeMillis()
                        lastAdvanceAt = System.currentTimeMillis()
                        // The pending counters are keyed on an ayah NUMBER, not
                        // (surah, ayah), and the handoff changed the surah. A
                        // stale pendingNextFrames=1 for ayah 2 of the OLD surah
                        // therefore matched ayah 2 of the NEW one and a single
                        // qualifying frame advanced the lock.
                        pendingNextAyah = null; pendingNextFrames = 0
                        pendingBackAyah = null; pendingBackFrames = 0
                        // Arrivals belong to the surah being LEFT; the new surah
                        // starts a fresh window rather than inheriting indices
                        // that were recorded against a different ayah sequence.
                        clearAyahAnchors()
                        beginScopeFrom(floor)
                        intentHandoffAyah = 0
                        intentArmedAt = 0L
                        handoffFrames = 0
                        // A pending anchor names an ayah in the surah being
                        // LEFT. After loadSurah it would be applied to the new
                        // surah, so finishing Al-Fatiha could pin the entry point
                        // of Al-Baqarah and make the second surah awkward to
                        // reach. Reported as "if I finished another surah,
                        // resuming hinders the second one".
                        pendingAnchor = null
                        resetAudioPipeline()
                        refreshWindow()
                        diag("handoff → s=${activeSurah}:1 coverage=${"%.2f".format(cov)} " +
                            (if (byIntent) "via=page-turn-intent" else "via=evidence"))
                        // Second early return around the decision block, and
                        // the one that changes the world. surah and lock in
                        // this row are already the NEW surah's, and nextCov
                        // carries the handoff coverage that triggered it (see
                        // the frameRingDump header).
                        frameRing.add(
                            SystemClock.elapsedRealtime() - sessionStartMono,
                            activeSurah, lockedAyah,
                            cov, -1f, -1f, 0, -1f,
                            res.symbols.size, obs.size, sessionGen, TAG_HANDOFF,
                        )
                        return
                    }
                }
            }

            // Lock policy: direct coverage of the NEXT ayah, not an argmax
            // over a window. Argmax was fragile because a partially recited
            // locked ayah often outscores the next one (coverage is relative
            // to each ayah's own length), and ties resolved to the LOWEST
            // index, so advancing stalled and could drift backwards. Coverage
            // of lock+1 alone is monotone in real progress - this is the
            // policy measured at 28/28 in engine/replay/lock_policy.py.
            val nextAyah = lockedAyah + 1
            val nextExp = PhonemeMapper.expected(activeSurah, nextAyah)
            val nextCov = if (nextExp != null) PhonemeMapper.align(obs, nextExp).coverage else 0f
            val hereExp = PhonemeMapper.expected(activeSurah, lockedAyah)
            val hereAl = hereExp?.let { PhonemeMapper.align(obs, it) }
            val hereCov = hereAl?.coverage ?: 0f
            // How long the lock has been sitting still. Computed here, at the
            // top of the decision, because both the stall-recovery path and the
            // published readout need it and the readout comes later.
            val stallSec = (System.currentTimeMillis() - lastAdvanceAt) / 1000f
            val best = listOfNotNull(
                nextExp?.let { nextAyah to nextCov },
                hereExp?.let { lockedAyah to hereCov },
            ).maxByOrNull { it.second }
            if (best != null) _lastMatch.value = best.first to best.second.toDouble()
            val needFrames = if (wpmEma < 50) 3 else 2
            // The lock this frame's coverages were measured against. Captured
            // before anything can move it, because the forward/back blocks
            // below do: recording lockedAyah afterwards would file a frame's
            // coverages under an ayah the policy never saw.
            val lockAtDecision = lockedAyah

            // ---- sibling escape -------------------------------------
            // The gates above and below can only move the lock WITHIN the
            // surah; the handoff only fires at a surah's END. The page-602
            // walk (17 October) exposed the state neither can leave: the
            // reciter stood on a multi-surah page (106/107/108), began with a
            // sibling (107:1->108:2), and the lock - keyed to the standing
            // surah - sat on 106:1 for 35 s, then walked 1->2->3->4 on stale
            // windows while the fresh slice held only 107:1's opening
            // re-recited. The mask did not follow their flow because the
            // scope was the surah, not the page, and no gate moved the scope.
            //
            // Ported verbatim from engine/replay/page_scope_escape.py, which
            // measured the rule on that walk's record and found ZERO false
            // escapes on the ten other records pulled that day (sibling peaks
            // <= 0.35 on sequential sessions). The sibling whose OPENING ayah
            // scores >= ESCAPE_COVERAGE over the last ESCAPE_TAIL symbols -
            // precisely "the audio just heard", not a log that keeps an old
            // recited surah saturated forever - and leads the standing ayah's
            // own coverage by >= ESCAPE_LEAD, held for ESCAPE_FRAMES
            // consecutive polls, becomes the scope. Verdicts are not touched;
            // only the surah the lock stands in moves.
            val escapeTail = if (obs.size > ESCAPE_TAIL) obs.takeLast(ESCAPE_TAIL) else obs
            var pickSurah = 0
            var pickCoverage = 0f
            for (sib in siblingScopeSurahs()) {
                val sibExp = PhonemeMapper.expected(sib, 1) ?: continue
                val sibCov = PhonemeMapper.align(escapeTail, sibExp).coverage
                if (sibCov > pickCoverage) { pickCoverage = sibCov; pickSurah = sib }
            }
            if (pickSurah != 0 && pickCoverage >= ESCAPE_COVERAGE &&
                pickCoverage - hereCov >= ESCAPE_LEAD
            ) {
                // The streak must name the SAME sibling as the frame before it:
                // three frames each for a DIFFERENT surah are not 3 frames of
                // anything.
                if (escapeSurah == pickSurah) escapeFrames++ else {
                    escapeSurah = pickSurah; escapeFrames = 1
                }
                if (escapeFrames >= ESCAPE_FRAMES) {
                    val from = activeSurah
                    // The sibling's opening is inside the tail it was found in.
                    val floor = emissionBase + emissionLog.size - escapeTail.size
                    loadSurah(pickSurah)
                    lockedAyah = 1
                    lastLockMoveMs = System.currentTimeMillis()
                    lastAdvanceAt = System.currentTimeMillis()
                    pendingNextAyah = null; pendingNextFrames = 0
                    pendingBackAyah = null; pendingBackFrames = 0
                    clearAyahAnchors()
                    beginScopeFrom(floor)
                    intentHandoffAyah = 0
                    intentArmedAt = 0L
                    handoffFrames = 0
                    pendingAnchor = null
                    escapeSurah = 0; escapeFrames = 0
                    resetAudioPipeline()
                    refreshWindow()
                    diag("escape → s=${activeSurah}:1 coverage=${"%.2f".format(pickCoverage)} " +
                        "from=$from here=${pct(hereCov)}")
                    frameRing.add(
                        SystemClock.elapsedRealtime() - sessionStartMono,
                        activeSurah, lockedAyah,
                        pickCoverage, hereCov, -1f, 0, -1f,
                        res.symbols.size, obs.size, sessionGen, TAG_ESCAPE,
                    )
                    return
                }
            } else {
                escapeSurah = 0; escapeFrames = 0
            }

            // Where the last sounds sit in the text, when that is beyond doubt: the
            // place explains them well and leads every other place clearly.
            val voice = locateVoice(
                FOLLOW_TAIL, FOLLOW_TAIL * 3 / 4,
                lockedAyah - FOLLOW_BACK, lockedAyah + FOLLOW_AHEAD,
            )?.takeIf { it.identity >= FOLLOW_IDENTITY && it.lead >= FOLLOW_LEAD }
            // Nobody leaves an ayah they are still reciting. Coverage of the next
            // one is a count of its sounds, wherever they came from, and a long
            // ayah contains most of a short one. The timer below is worse: it moved
            // the lock off 2:20 before its last word, because 2:20 takes longer to
            // say than the timer allows.
            val stillHere = voice != null && voice.ayah == lockedAyah

            // Forward: the next ayah is sufficiently covered.
            if (nextCov >= ADVANCE_COVERAGE && !stillHere) {
                if (nextCov >= STRONG_COVERAGE) {
                    advanceLockTo(nextAyah)
                } else if (pendingNextAyah == nextAyah) {
                    pendingNextFrames++
                    if (pendingNextFrames >= needFrames) advanceLockTo(nextAyah)
                } else {
                    pendingNextAyah = nextAyah
                    pendingNextFrames = 1
                }
            } else if (nextCov < WEAK_COVERAGE) {
                // Decay, but the key goes with it. The counter alone was left
                // armed against the old ayah, so if coverage climbed back into
                // the middling band the hard reset below cleared the counter but
                // a later band-1 frame re-armed it against a stale target.
                if (pendingNextFrames > 0) pendingNextFrames--
                if (pendingNextFrames == 0) pendingNextAyah = null
            } else {
                pendingNextAyah = null; pendingNextFrames = 0
            }

            // ---- pinned-lock escape ---------------------------------
            // The three gates above cannot cover every state. Forward needs
            // nextCov >= ADVANCE (0.60); decay needs nextCov < WEAK (0.40); the
            // jump needs hereCov < STUCK (0.35). So a frame with nextCov in the
            // dead band [0.40, 0.60) AND hereCov high is one where NO branch can
            // ever fire, and the lock is stuck for good.
            //
            // That is not hypothetical. Scoring 114 surahs (6236 ayat, 26 h of
            // Al-Dosari audio) found surah 55 sitting exactly there: hereCov
            // pinned at 1.00, nextCov frozen at 0.50, for 118 consecutive
            // polls - about 30 seconds and then the rest of the surah. The
            // locked ayah was fully covered, which is precisely why it could
            // never recover: a high hereCov is what keeps the jump gate shut.
            //
            // Lowering ADVANCE would fix that by accident and break the gates
            // everywhere else - ADVANCE exists to stop the lock crediting an
            // ayah on a phrase it has not finished. So this only fires from a
            // state that is already unrecoverable, and only after the lock has
            // demonstrably been motionless for PINNED_ESCAPE_MS. In normal
            // recitation the lock moves every few seconds and this never runs.
            val pinnedFor = System.currentTimeMillis() - lastLockMoveMs
            if (!stillHere &&
                nextCov < ADVANCE_COVERAGE &&
                nextCov >= WEAK_COVERAGE &&
                hereCov >= STRONG_COVERAGE &&
                pinnedFor >= PINNED_ESCAPE_MS
            ) {
                diag("pinned escape: here ${pct(hereCov)} next ${pct(nextCov)} " +
                    "after ${pinnedFor}ms motionless")
                advanceLockTo(nextAyah)
            }

            // Follow the voice when it is somewhere else in the text.
            //
            // Every gate above asks how much of the NEXT ayah has been heard. A
            // lock that is already behind can never answer that: the sounds it
            // needs were spent, and it stood ayat behind the reciter for the rest
            // of the session while nothing recited was judged. The old long jump
            // was meant for this. It needed 92% of one later ayah in a single
            // frame - more than a real recitation scores on a long ayah, and
            // little enough for a short one that a long stretch of other text
            // contains it, which is how it skipped 18:66 and 18:92.
            //
            // So go where the last sounds are, once that has held for a few frames.
            // A phrase the passage repeats leads nothing, so it moves nothing. While
            // a single ayah is being repeated the reader has already said where the
            // voice is, and the lock stays with it.
            var jumpAyah = 0
            var jumpCov = -1f
            if (lockedAyah == lockAtDecision && repeatAyah == null) {
                if (voice != null) {
                    jumpAyah = voice.ayah
                    jumpCov = voice.identity
                }
                val target = voice?.let { lockFor(it) } ?: lockedAyah
                if (target == lockedAyah) {
                    strayAyah = 0
                    strayFrames = 0
                } else {
                    // The voice moves on while it is being confirmed, so the
                    // next ayah continues the same streak.
                    val same = strayAyah != 0 && target - strayAyah in 0..1
                    strayFrames = if (same) strayFrames + 1 else 1
                    strayAyah = target
                    if (strayFrames >= FOLLOW_FRAMES) followVoiceTo(target)
                }
            }

            // Backward recovery, but ONLY when the lock is clearly not what is
            // being recited. Requiring hereCov to be low stops the lock
            // ping-ponging: previously any ayat behind the lock scoring well
            // could drag it backwards mid-session.
            val backAyah = lockedAyah - 1
            val backExp = PhonemeMapper.expected(activeSurah, backAyah)
            val backCov = if (backExp != null) PhonemeMapper.align(obs, backExp).coverage else 0f
            // hereCov describes the lock as it stood when the frame began. If the
            // forward or jump block has already moved it, "is the lock stuck?" is
            // being asked about an ayah the policy has already left, so the
            // retreat is not evaluated at all. This also makes a same-frame
            // reversal structurally impossible.
            val lockHeld = lockedAyah == lockAtDecision
            val wantRetreat = lockHeld && backCov >= BACK_COVERAGE && hereCov < STUCK_COVERAGE
            if (wantRetreat) {
                // Speed-scaled like the forward path, which asks for more
                // evidence from a slow reciter rather than a fixed count.
                val needBack = if (wpmEma < 50) 3 else 2
                if (pendingBackAyah == backAyah) {
                    pendingBackFrames++
                    if (pendingBackFrames >= needBack && retreatAllowed()) {
                        advanceLockTo(backAyah, measureSpeed = false, kind = "back")
                        pendingBackAyah = null; pendingBackFrames = 0
                    }
                } else {
                    pendingBackAyah = backAyah
                    pendingBackFrames = 1
                }
            } else if (backCov >= BACK_COVERAGE) {
                // Contradictory: the ayah behind scores well AND so does the
                // locked one, so nothing is being decided. Hard reset, matching
                // how the forward path treats middling evidence. A leaky
                // decrement let a single good frame two polls later complete a
                // streak that was armed before the slice rebased.
                pendingBackAyah = null; pendingBackFrames = 0
            } else if (pendingBackFrames > 0) {
                pendingBackFrames--
            }

            // The lock decision is complete: record its inputs and the state
            // they produced. Placed after the backward block and before the
            // repeat hook, the last point at which every column is in scope
            // and nothing has yet moved the lock for an unrelated reason.
            sessionEvaluations++
            frameRing.add(
                SystemClock.elapsedRealtime() - sessionStartMono,
                activeSurah, lockAtDecision,
                nextCov, hereCov, backCov,
                jumpAyah, jumpCov,
                res.symbols.size, obs.size, sessionGen, TAG_DECIDED,
            )
            // Published beside the ring, from the same values, so what the screen
            // shows and what a dump contains cannot disagree.
            // The stall, in seconds, and its cause. Each branch names a
            // situation the whole-corpus run actually produced, and each says
            // whether a threshold change could help - because in two of the three
            // it cannot, and pretending otherwise is what would send someone
            // off to retune a number that was never wrong.
            val stallNote = when {
                stallSec < STALL_NOTE_SEC -> ""
                nextExp == null && activeSurah < 114 ->
                    "at the end of surah $activeSurah: waiting for surah ${activeSurah + 1} to open " +
                        "(${pct(handoffShowCov)} heard, hands off at ${pct(HANDOFF_COVERAGE)})"
                nextCov < WEAK_COVERAGE ->
                    "stalled ${stallSec.toInt()}s: the next ayah is not being heard " +
                        "at all (${pct(nextCov)}). Retuning will not help."
                nextCov < ADVANCE_COVERAGE && hereCov >= STUCK_COVERAGE ->
                    "stalled ${stallSec.toInt()}s: next is close (${pct(nextCov)}) but " +
                        "not past ${pct(ADVANCE_COVERAGE)}, and this ayah still looks " +
                        "recited (${pct(hereCov)}), so neither gate can open."
                nextCov < ADVANCE_COVERAGE ->
                    "stalled ${stallSec.toInt()}s: next is close (${pct(nextCov)}) but " +
                        "not past ${pct(ADVANCE_COVERAGE)}."
                else -> "stalled ${stallSec.toInt()}s: waiting for a confirming frame."
            }
            _policyLive.value = PolicyLive(
                next = nextCov,
                here = hereCov,
                back = backCov,
                gateClosed = gateClosedFrames,
                held = when {
                    nextCov >= STRONG_COVERAGE -> "next covers it outright"
                    nextCov >= ADVANCE_COVERAGE -> "next qualifies, waiting for a 2nd frame"
                    nextCov >= WEAK_COVERAGE -> "next is close but not yet"
                    else -> "next is nowhere near it"
                },
                vadSpeech = null,
                stallSec = stallSec,
                stallNote = stallNote,
            )

            // Repeat practice: count the passes.
            //
            // A pass is one recitation of the ayah to its end - or a lock that has
            // moved past it, which happens when the reciter reads on. Neither can
            // be lock ATTENDANCE: `startRepeat` puts the lock on the ayah, so the
            // count drained a repetition a poll before anything was said.
            //
            // The ayah must have been heard to its last word SINCE the last count,
            // not be at its end at this instant. Someone repeating without a pause
            // is already in the next pass when the poll arrives, and an ayah of a
            // few sounds is half said by the first poll that hears it: `112:2`
            // never counted, however often it was repeated.
            //
            // The next pass starts where this one ended, so it has to earn its own
            // coverage and loses nothing already said of it. Resetting the stream
            // here, as this once did, dropped the opening of every repetition.
            val rep = repeatAyah
            if (rep != null) {
                val readOn = activeSurah == rep.first && lockedAyah > rep.second
                val recited = activeSurah == rep.first && lockedAyah == rep.second &&
                    hereExp != null && hereCov >= ADVANCE_COVERAGE &&
                    PhonemeMapper.judge(obs, hereExp).wordCoverage.last() >= REPEAT_LAST_WORD
                if ((readOn || recited) && repeatLeftCount > 0) {
                    repeatLeftCount--
                    _repeatLeft.value = repeatLeftCount
                    if (readOn) {
                        lockedAyah = rep.second
                        // Coming back is a new pass: what framed the ayah's window
                        // would end it before anything new is said.
                        pruneEvidenceFrom(activeSurah, rep.second)
                        sliceFrom = emissionBase + emissionLog.size
                    } else {
                        sliceFrom = evidenceEnd(activeSurah, rep.second, sliceFrom)
                    }
                    ayahArrival["$activeSurah:${rep.second}"] = sliceFrom
                    lastLockMoveMs = System.currentTimeMillis()
                    pendingNextAyah = null; pendingNextFrames = 0
                    pendingBackAyah = null; pendingBackFrames = 0
                    wrongStreak.clear()
                    diag("repeat loop → ${rep.second} (${repeatLeftCount} left)")
                }
                if (repeatLeftCount <= 0) {
                    repeatAyah = null
                    _repeatAyahKey.value = null
                }
            }

            refreshWindow()
            val window = _activeWindow.value
            val needWrong = wrongLatchFrames()
            // The paint map is the SESSION's verdicts, not the current window's.
            //
            // It used to be rebuilt from `window` - lockedAyah ± 1 - every poll,
            // so a word lost its colour the moment the lock advanced past it and
            // the reader scrolled. The user's report: "they just stay shortly
            // and on a short scope, which is super telling".
            //
            // Seeding from sessionStatuses carries every verdict the reciter has
            // EARNED forward. sessionStatuses holds exactly those: a word with
            // no terminal verdict is removed rather than retained, so nothing
            // not-yet-recited sticks - including ahead of the lock, which is
            // judged live now and retained the moment a word there earns its
            // verdict. The loop below re-judges the window every frame; the
            // retention rule decides what a re-judgment may change, which is
            // what makes the colour move as the reciter speaks.
            //
            // Decision, from the user: "as long as the user is active on the
            // recitation and he carries on". sessionStatuses is cleared on
            // loadSurah, jump, anchor and a new recite - which is exactly that.
            val newMap = LinkedHashMap(sessionStatuses)
            for (a in window) {
                val ws = verseWords[a] ?: emptyList()
                if (ws.isEmpty()) continue
                val pw = PhonemeMapper.expected(activeSurah, a) ?: continue
                // THIS ayah's audio, not the lock's slice. Judging a
                // behind-the-lock ayah against `obs` is what re-aligned its
                // words against the next ayah's speech and produced SKIPPED
                // for a word the reciter had said perfectly.
                var aObs = ayahObs(activeSurah, a)
                if (pw.wordCount != ws.size) {
                    // The recognition phoneme table segments an ayah into words
                    // on phoneme-pHRASE boundaries and the Mushaf on
                    // orthographic words. Where they disagree - and they disagree
                    // for 4116 of 6236 ayat, 66 % of the Quran - pairing table
                    // word i with Mushaf word i would put a verdict on the WRONG
                    // WORD, which is the exact harm this feature exists to
                    // prevent. So do not judge, and say so.
                    //
                    // This used to `continue`, which dropped the ayah entirely:
                    // no status for any word, so every word rendered UNSTARTED
                    // and the ayah showed no highlight, no colouring and no
                    // sign that anything was wrong. Reported on device as "some
                    // ayat are not masked with colouring ... ayat 7, 8 and 10
                    // from al-Baqarah" - reproducible from any starting page,
                    // because it is a property of the data, not of timing.
                    //
                    // UNKNOWN rather than SKIPPED because both are non-verdicts,
                    // but UNKNOWN reaches the renderer as a non-null status, so
                    // resolveLayer still gives the ayah its RECITATION_AYAH
                    // highlight. The reader sees where the lock is; nothing is
                    // accused.
                    unjudgeableKeys.add("$activeSurah:$a")
                    for (i in ws.indices) {
                        // Even here the retention rule holds. A word that has
                        // earned a terminal verdict keeps it, or an ayah the
                        // word-count mapping cannot judge would blank colours
                        // it has already earned - "the right shown kept word
                        // go disappear for a second".
                        val k = keyOf(ws[i])
                        val kept = sessionStatuses[k]
                        newMap[k] = if (kept == WordStatus.CORRECT || kept == WordStatus.WRONG)
                            kept else WordStatus.UNKNOWN
                    }
                    continue
                }
                // Empty window (ahead of the lock, or not yet visited): no
                // evidence at all, which is UNKNOWN - not an accusation and
                // not SKIPPED, which paints as a red strike.
                // null means never visited; empty means visited with no audio
                // yet. Both are "no verdict", but only the second can be a bug,
                // so they are kept apart deliberately.
                var al = if (aObs == null || aObs.isEmpty()) null
                    else PhonemeMapper.judge(aObs, pw)
                // THE FIRST-WORD GUARD: a trim that unseats the ayah's opening
                // word must not stand.
                //
                // The span-end trim removes the previous ayah's tail from this
                // window's leading edge. When it removes too much - the recorded
                // end overshot into this ayah's opening - the DP has nothing of
                // word 0 to match, and the word is blamed for audio that was
                // taken away from it. Measured on the user's 16 October
                // sessions: words blamed on the first unit while their windows
                // held another ayah's text.
                //
                // So when word 0 has zero matched units, judge it again against
                // the untrimmed window - the validated wide window the 93.4%
                // measurement covers - and use whichever alignment seats it. The
                // size gate matters: when no trim applied, the two windows are
                // identical and re-aligning would only burn a DP per poll for
                // the ayahs whose first word genuinely has no audio yet. With
                // it, the fallback fires only where trimmed-out audio exists to
                // recover.
                //
                // The wide window reaches back into the PREVIOUS ayah's own
                // audio, and the DP will seat this ayah's opening words there
                // when they fit better than the truth. The comment here used to
                // deny that this could invent an accusation; the phone's own
                // sessions of 19 October showed it does.
                //
                // Measured over the three build-#249 sessions, with the app's own
                // alignment re-run over each record (545 recorded verdicts
                // reproduced, the arrival and span maps reproduced exactly):
                // in Al-Imran the wide window for 3:118 was 136 symbols of
                // which 80 (58.8%) were 3:117's own audio, and 40 of those
                // were charged to 3:118's words 0-9. Four of that session's 16
                // WRONG verdicts were pure borrow charges.
                //
                // A whole-window borrow test was written and measured, and it
                // was REJECTED: it fired in 621 of 621 guard firings - the
                // guard can only fire when the trim moved the left edge, which
                // is exactly when the wide window reaches back - so it turned
                // the fallback off, and it removed 4 to 6 accusations while
                // costing 25 sound CORRECT verdicts across the three sessions.
                //
                // The wide window therefore stays as it is, and the next shape
                // to try is the borrow test PER WORD: does the emission
                // charged to THIS word lie before the previous ayah's recorded
                // span end? That would keep the 300 opening words the wide
                // window rescues and drop only the words charged on somebody
                // else's audio.
                //
                // The handoff (`lastAyahObsCoverage`) keeps the trimmed
                // window: the lock policy does not move on this change. The
                // fallback belongs to VISITED ayat only. For the ahead ayah
                // the wide window IS the flash - it reaches back into the
                // audio of the ayah being recited - so an unseated opening
                // there stays unseated and the word stays UNKNOWN.
                // An honest gap beats a borrowed match.
                if (al != null && ayahArrival["$activeSurah:$a"] != null &&
                    al.wordCoverage.getOrElse(0) { 0f } <= 0f
                ) {
                    val wideObs = ayahObs(activeSurah, a, allowTrim = false)
                    if (wideObs != null && wideObs.size > (aObs?.size ?: 0)) {
                        aObs = wideObs
                        al = PhonemeMapper.judge(wideObs, pw)
                    }
                }
                // Remember where THIS ayah's speech ended, so the next ayah's
                // window can start after it instead of holding its tail at the
                // boundary. `emitWord` labels every emission the alignment
                // consumed with the word it was charged to; the last one so
                // labelled is the end of this ayah's speech. Only ever advances
                // the NEXT ayah's left edge, so it can remove blamed prefix and
                // cannot add blame. See ayahObs.
                if (al != null && aObs != null && ayahArrival["$activeSurah:$a"] != null) {
                    val lastHit = al.emitWord.indices.lastOrNull { al.emitWord[it] >= 0 }
                    if (lastHit != null) {
                        val spanBase = ayahWindowStartOf(activeSurah, a)
                        if (spanBase >= 0) {
                            val end = spanBase + lastHit + 1
                            val prev = ayahSpanEnd["$activeSurah:$a"]
                            if (prev == null || end > prev) {
                                ayahSpanEnd["$activeSurah:$a"] = end
                            }
                        }
                        // The LOCKED ayah also records where its own speech
                        // ends, measured from the window actually served -
                        // `emitWord` indices are relative to it, not to the
                        // raw start. The ahead window uses this as its floor;
                        // a raw-start origin here would sit short by the trim
                        // and let the flash back in through the floor itself.
                        if (a == lockedAyah && lockedObsStart >= 0) {
                            val key = "$activeSurah:$a"
                            val end = lockedObsStart + lastHit + 1
                            if (lockedSpeechEndKey != key || end > lockedSpeechEnd) {
                                lockedSpeechEndKey = key
                                lockedSpeechEnd = end
                            }
                        }
                    }
                }
                if (al == null && aObs != null && ayahArrival["$activeSurah:$a"] != null) {
                    // Visited, yet no usable audio. That is not "the reciter was
                    // quiet" - it is an index that no longer points at anything.
                    // An ayah being recited ahead of the lock has no arrival
                    // yet, and its not-yet-audio is not a stale index.
                    sessionEmptyWindows++
                    sessionNoWindowWords += ws.size
                    for (i in ws.indices) addAdvisory(keyOf(ws[i]), AdvisoryKind.NO_AUDIO_WINDOW)
                }
                for (i in ws.indices) {
                    if (al == null) {
                        // No usable window this poll: no evidence, so no NEW
                        // verdict - and no ERASURE either. Writing UNKNOWN
                        // over a retained terminal is what made a green word
                        // blink off for a poll whenever a window degenerated
                        // (the live map wins over the reader's record, so the
                        // blank was what got painted): "the right shown kept
                        // word go disappear for a second". The seed's value
                        // stands.
                        val k = keyOf(ws[i])
                        val kept = sessionStatuses[k]
                        newMap[k] = if (kept == WordStatus.CORRECT || kept == WordStatus.WRONG)
                            kept else WordStatus.UNKNOWN
                        archiveVerdict(k, WordStatus.UNKNOWN)
                        continue
                    }
                    val key = keyOf(ws[i])
                    var s = al.statuses.getOrElse(i) { WordStatus.SKIPPED }
                    if (s == WordStatus.UNKNOWN && al.unitsMatched > 0) {
                        // The window held audio, yet phrasing came back unclear:
                        // the engine heard the word either way, and cannot
                        // claim perfection for it. A verdict the engine did
                        // NOT produce is an advisory, never an accusation.
                        addAdvisory(key, AdvisoryKind.LOW_EVIDENCE)
                    }
                    // Waqf stop at a marked junction: stopping is a second
                    // legal reading, and the expected table encodes only the
                    // join. When the mismatch sits at the next word's first
                    // unit, "stopped on the mark" and "read it wrongly" are
                    // the same observation, so the blame must stop too - and
                    // the alarm must start. Never escalates.
                    if (s == WordStatus.WRONG &&
                        ReaderPrefs.waqfNeverAccuses(getApplication()) &&
                        isWaqfJunction(key) &&
                        al.wrongAtWordStart.getOrElse(i) { false }
                    ) {
                        s = WordStatus.UNKNOWN
                        addAdvisory(key, AdvisoryKind.MISSED_RULING_POSSIBLE)
                    }
                    // The word ends in a letter the register does not require
                    // to be sounded, and the mismatch is at that last letter.
                    // The table asserts a sound the reciter is free not to make,
                    // so it cannot be evidence of an error - only of a difference
                    // the engine cannot represent. Same shape as the waqf guard
                    // above: blame is removed, never added.
                    if (s == WordStatus.WRONG &&
                        hasOptionalFinal(key) &&
                        al.wrongAtWordEnd.getOrElse(i) { false }
                    ) {
                        s = WordStatus.UNKNOWN
                        addAdvisory(key, AdvisoryKind.UNMODELLED_FINAL)
                    }
                    // The word's first contradiction is on a free-choice madd.
                    // The register lists several legal lengths at ~19% of madd
                    // sites and the table asserts one, so a reciter who chose a
                    // different legal realisation is charged on a sound the
                    // engine cannot represent - madd length must never decide a
                    // verdict. Same shape as the optional-final guard above:
                    // blame removed, never added.
                    if (s == WordStatus.WRONG &&
                        al.wrongAtMadd.getOrElse(i) { false }
                    ) {
                        s = WordStatus.UNKNOWN
                        addAdvisory(key, AdvisoryKind.MADD_FREE)
                    }
                    // Qalqalah form: every contradiction is a charged unit
                    // whose expectation is a MARKED qalqalah unit (U+0687)
                    // answered by the same letter body WITHOUT the mark. The
                    // table asserts the bounce; the recogniser cannot always
                    // hear it inside an otherwise-passing word. Measured: 59 of
                    // 2,115 corpus charges removed, zero added. Blame removed,
                    // never added; any other substitution still accuses; a
                    // different letter body still accuses. Behind a consumed
                    // setting. Same shape as the madd guard above.
                    if (s == WordStatus.WRONG &&
                        ReaderPrefs.qalqalahFormNeverAccuses(getApplication()) &&
                        al.wrongAtQalqalahForm.getOrElse(i) { false }
                    ) {
                        s = WordStatus.UNKNOWN
                        addAdvisory(key, AdvisoryKind.QALQALAH_FORM)
                    }
                    // An ayah whose previous ayah has no arrival has no
                    // anchor: its window's left edge is the log's start,
                    // where any earlier audio can sit - another surah's
                    // recitation, the tail of talk before the session.
                    // Measured twice: the circling experiment (17 October)
                    // charged 106:1:1 against 107's audio, and the page-602
                    // walk on the guard build itself charged 106:1:1 at
                    // wu=1000 - the DP misplaced the word's LAST unit after
                    // matching four units at the window's tail, so a guard
                    // requiring wrongAtWordStart would not have fired. The
                    // window is unattributable at its leading edge, and a DP
                    // over a contaminated window can place a mismatch
                    // anywhere: any wrong from it is removed, not just the
                    // opening unit. Same shape as the waqf guard: blame
                    // removed, never added.
                    if (s == WordStatus.WRONG &&
                        ReaderPrefs.unanchoredNeverAccuses(getApplication()) &&
                        ayahArrival["$activeSurah:${a - 1}"] == null
                    ) {
                        s = WordStatus.UNKNOWN
                        addAdvisory(key, AdvisoryKind.UNANCHORED_AUDIO)
                    }
                    // The only contradiction is the word's OPENING unit, and
                    // every other unit matched. A lone onset disagreement is
                    // the shape the recogniser produces when the first sound
                    // is weak, clipped or carried over from the previous word:
                    // on `67:15:9` three sessions charged the onset with three
                    // different heard tokens while six of seven units matched
                    // every time, and the reciter confirmed the word was said
                    // correctly. A later contradiction still accuses; a second
                    // substitution or a missed unit in the same word is not
                    // this class. Blame removed, never added; no setting,
                    // because the class itself is unrepresentable.
                    if (s == WordStatus.WRONG &&
                        al.wrongAtWordStart.getOrElse(i) { false } &&
                        al.wordSubstituted.getOrElse(i) { 0 } == 1 &&
                        al.wordMissed.getOrElse(i) { 0 } == 0
                    ) {
                        s = WordStatus.UNKNOWN
                        addAdvisory(key, AdvisoryKind.ONSET_ONLY)
                    }
                    // Remember WHERE the mismatch began, before the streak
                    // below can demote this frame's WRONG to SKIPPED. Written
                    // per verdict, so the record can say it after the fact.
                    if (s == WordStatus.WRONG) {
                        al.wrongStartFrac.getOrNull(i)?.let { wrongStartOf[key] = it }
                        al.wordSubstituted.getOrNull(i)?.let { sub ->
                            al.wordMissed.getOrNull(i)?.let { miss ->
                                al.wordUnitsTotal.getOrNull(i)?.let { tot ->
                                    mistakeShapeOf[key] = MistakeShape(sub, miss, tot)
                                }
                            }
                        }
                    }
                    if (s == WordStatus.WRONG) {
                        // WRONG is only claimed for the ayah the lock is on, and
                        // only for as long as it persists (see the streak below).
                        //
                        // There is deliberately no model-confidence test here
                        // any more. sherpa-onnx returns an EMPTY ys_probs for
                        // streaming CTC with greedy_search - the beam decoders
                        // that populate it are unreachable for this model - so
                        // the old `conf < 0.5f` was permanently true and the
                        // whole WRONG verdict was silently dead code on device.
                        // A gate that can never pass is worse than no gate: it
                        // looks like a safety measure while disabling a
                        // feature. The replacement is the streak plus an
                        // alignment that word_rule_sweep.py measures at zero
                        // collateral over 154 real word observations.
                        if (a != lockedAyah) s = WordStatus.SKIPPED
                    }
                    if (a == lockedAyah && s == WordStatus.WRONG) {
                        val streak = (wrongStreak[key] ?: 0) + 1
                        wrongStreak[key] = streak
                        if (streak < needWrong) s = WordStatus.SKIPPED
                    } else {
                        wrongStreak.remove(key)
                    }
                // Retain a verdict the reciter has already earned.
                //
                // Behind the lock, `align` is being asked to score these words
                // against the NEXT ayah's audio: the ring no longer holds their
                // units. So SKIPPED there means "the evidence has moved on", not
                // "the reciter skipped this" - and the old chain deleted the
                // retained verdict on exactly that reading (the final `else`).
                // The retention window was therefore precisely the window in
                // which it was not needed, and it evaporated the moment it was.
                // Every word of every recited ayah ended SKIPPED: 365 SKIPPED,
                // 0 CORRECT, 0 WRONG over a 302 s recitation of 2:59-2:76 that
                // reached 0.933 coverage. Recognition was never the problem.
                //
                // CORRECT is final; WRONG is acquitted by a live CORRECT
                // (ok == total — every unit matched, the strongest evidence
                // the engine can produce) but not by SKIPPED or UNKNOWN.
                // Position-independent: behind, on and ahead of the lock.
                // The locked ayah used to be provisional, with a live SKIPPED or
                // UNKNOWN deleting the retained verdict on the reasoning that
                // the ayah could be re-judged while the lock sat on it. But the
                // painter prefers the engine's live map over the reader's own
                // record ("the live map first ... never the other way round",
                // MushafPageView), so every deletion was a green word going grey
                // again mid-ayah - the "paint and unpaint" reported on the
                // phone. The acquittal avoids that defect because only CORRECT
                // - a terminal verdict with proof - can override WRONG.
                // Ahead of the lock the same rule lets the next ayah colour
                // while it is being recited (ayahObs serves it) instead of the
                // batch arriving with the lock move.
                val retained = sessionStatuses[key]
                if (retained == WordStatus.CORRECT) {
                    s = retained
                } else if (retained == WordStatus.WRONG && s == WordStatus.CORRECT) {
                    sessionStatuses[key] = s
                } else if (retained == WordStatus.WRONG) {
                    s = retained
                } else if (s == WordStatus.CORRECT || s == WordStatus.WRONG) {
                    sessionStatuses[key] = s
                } else {
                    sessionStatuses.remove(key)
                }
                if (s == WordStatus.UNKNOWN) {
                    val total = al.wordUnitsTotal.getOrElse(i) { 0 }
                    val substituted = al.wordSubstituted.getOrElse(i) { 0 }
                    val missed = al.wordMissed.getOrElse(i) { 0 }
                    val cov = al.wordCoverage.getOrElse(i) { -1f }
                    val why = when {
                        substituted > 0 && cov < 1f -> "not-enough-heard"
                        substituted > 0 -> "no-terminal"
                        missed > 0 -> "nothing-matched"
                        total == 0 -> "no-data"
                        cov >= 1f -> "no-terminal"
                        else -> "no-evidence"
                    }
                    unknownShapeOf[key] = UnknownShape(
                        why = why,
                        coverage = if (total == 0) -1f else cov,
                        substituted = substituted,
                        missed = missed,
                        units = total,
                        window = aObs?.isNotEmpty() == true,
                        anchored = ayahArrival["$activeSurah:$a"] != null,
                        retained = retained != null,
                    )
                } else {
                    unknownShapeOf.remove(key)
                }
                newMap[key] = s
                    // Archive every verdict as it is reached, including SKIPPED.
                    // The paint map will discard most of these within a second;
                    // the record must not, or a clean session reads as an empty
                    // one and a busy one is indistinguishable from a broken one.
                    archiveVerdict(key, s)
                }
            }
            pruneAyahWindows(activeSurah, lockedAyah)
            // Expire retained verdicts outside lock±2 so the map cannot grow
            // without bound. Only this map forgets: the record keeps every
            // verdict and the reader's own earned map covers the ayat the
            // prune drops.
            val keep = (lockedAyah - 2)..(lockedAyah + 2)
            sessionStatuses.keys.removeAll { k ->
                val v = k.split(":").getOrNull(1)?.toIntOrNull()
                v == null || v !in keep
            }
            for ((k, v) in sessionStatuses) newMap.putIfAbsent(k, v)
            wrongStreak.keys.removeAll { k -> !k.startsWith("$activeSurah:$lockedAyah:") }

            // The standing word is where the voice is, found in the text.
            //
            // It used to be pieced together from verdicts, from which ayah had
            // the newest sound, and from a walk to the first word not yet correct.
            // Each could be right while the marker was not: a missed word held it
            // back, and an ayah half recited left it on the one before. In
            // simulated sessions it was within a word of the voice a quarter of
            // the time. A short tail around the lock answers directly.
            //
            // A pause, or a passage too unclear to place, is not an absence of a
            // position: the marker stays on the last word it was sure of.
            val spot = locateVoice(STAND_TAIL, STAND_MIN, lockedAyah - 1, lockedAyah + 2)
            if (spot != null && spot.identity >= STAND_IDENTITY) {
                val ws = verseWords[spot.ayah] ?: emptyList()
                // Where the table and the mushaf divide an ayah differently, the
                // distance into it still names the right part.
                val same = PhonemeMapper.expected(activeSurah, spot.ayah)?.wordCount == ws.size
                val at = if (same) spot.word else (spot.into * ws.size).toInt()
                ws.getOrNull(at.coerceAtMost(ws.size - 1))?.let { standingKey = keyOf(it) }
            }
            val currentKey = standingKey
                ?: verseWords[lockedAyah]?.firstOrNull()?.let { keyOf(it) }

            // The page normally follows the lock. The one exception is the last
            // ayah of a surah, where following the lock is a deadlock: handoff
            // waits for the next surah's first ayah to be recited, and the reader
            // will not turn to it until handoff fires. So at exactly that
            // boundary, show the next surah's opening - the lock stays where it
            // is, so nothing is credited to an ayah the reciter has not reached,
            // and handoff stays armed and keeps being evaluated.
            var page = versePage[lockedAyah] ?: pageNumber
            val atSurahEnd = verseWords.isNotEmpty() && lockedAyah >= verseWords.size
            // The dead conjunct this replaces - `val atScopeEnd = atSurahEnd` then
            // `atSurahEnd && atScopeEnd` - could never add information. It read
            // as if a second, different boundary were being checked, which is
            // the confusion that made the page-boundary handoff survive for so
            // long: two boundaries were named and only one was ever evaluated.
            if (atSurahEnd && activeSurah < 114) {
                // Advance the page only once there is EVIDENCE the reciter has
                // moved on - not the moment the lock reaches the last ayah.
                //
                // Doing it immediately was worse than not doing it. Measured on
                // device: at Al-Fatiha 1:7 the lock reached the last ayah at 33 s
                // and could not advance for another 42 s, because there is no
                // 1:8 and handoff needs the next surah actually recited. The page
                // had already jumped to Al-Baqarah, so for 42 seconds the
                // highlighted ayah sat on a page the reader was no longer
                // looking at - reported as "crazy switching between fatiha and
                // baqara right when reaching the final aya".
                //
                // Showing what the reciter is doing while crediting nothing until
                // it is certain: the bar is below HANDOFF_COVERAGE, so the page
                // turns as soon as the next surah is audibly under way and the
                // lock still waits for the full threshold.
                //
                // "Audibly under way" is not 0.25. The measured 2 December
                // session turned the page at t=43 s with the last ayah only 51%
                // covered and the next opening at 25% - the two share phonemes,
                // so a quarter match is noise, not evidence. The reciter swiped
                // back to the ayah still being recited and the next poll put the
                // page forward again. The bar now sits one step below the
                // handoff's own 0.60 and must hold for three frames, the same
                // discipline the lock uses.
                val candCov = openingCov
                handoffShowCov = candCov
                // LATCH, and HOLD. Coverage is noisy frame to frame, so gating
                // the page on a coverage threshold alone makes it flap: the
                // reader sees the page jump to the next surah and back, once
                // per few frames, which is the "fast pace page switching"
                // reported on device.
                //
                // Holding matters as much as latching. `page` starts as
                // versePage[lockedAyah], which is still THIS surah's page while
                // the lock sits on its last ayah. A latched flag that only
                // suppressed the forward assignment therefore reverted the page
                // on the very next poll: diag.log 50714 shows
                // `page publish 1 → 2 (scope=1:7)` followed in the same
                // millisecond by `page publish 2 → 1`, and the pager animated
                // both ways. Once the next surah's opening is on screen, keep
                // it there until the handoff lands or the session restarts.
                if (handoffPageShown) {
                    firstPageOfSurah(activeSurah + 1)?.let { page = it }
                } else {
                    if (candCov >= HANDOFF_SHOW_COV) handoffShowFrames++ else handoffShowFrames = 0
                    if (handoffShowFrames >= HANDOFF_SHOW_FRAMES) {
                        firstPageOfSurah(activeSurah + 1)?.let {
                            page = it
                            handoffPageShown = true
                        }
                    }
                }
            } else {
                // A stale streak from an earlier visit to the last ayah must
                // not latch on the first frame after the lock moves back into
                // the surah.
                handoffShowFrames = 0
            }
            withContext(Dispatchers.Main) {
                // Publishes are frame-rate; a diag would drown the tail. Name
                // only the CHANGES: the walk-back session of 17 October could
                // not explain from its record why the reader sat on the page
                // ahead while the lock stood on 106:1, because no page hop was
                // ever recorded. A diag here names every scope-driven hop the
                // engine itself makes, so the next record can be argued with.
                if (pageNumber != page) {
                    diag("page publish %d → %d (scope=%s:%d)".format(
                        pageNumber, page, activeSurah, lockedAyah))
                }
                pageNumber = page
                _statusMap.value = newMap
                _currentKey.value = currentKey
                _currentPage.value = page
                _activeVerse.value = lockedAyah
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Never silent. A frame that throws loses its verdicts, and an
            // empty catch here hid the log-trim fault above: the session looked
            // healthy and simply stopped judging.
            noteFrameError(e)
        }
    }

    /**
     * Name a failed frame once per distinct fault, with where it happened.
     *
     * Counted in the record as `frameErrors`, because a diag line can roll out
     * of the ring while the damage it describes stays in the verdicts.
     */
    private fun noteFrameError(e: Exception) {
        frameErrors++
        val at = e.stackTrace.firstOrNull { it.className.startsWith("com.iqra.quran") }
        val m = "${e::class.simpleName}: ${e.message ?: "-"} at ${at?.methodName}:${at?.lineNumber}"
        if (m == lastFrameError) return
        lastFrameError = m
        diag("frame error: $m")
    }

    /**
     * End a session. `reason` is the caller's intent ("user stop", "jump");
     * a session that was still preparing when it was cancelled reports
     * "preparing-cancelled" and names the caller in `via`.
     *
     *  Both paths emit the session summary and both clear the per-session
     *  UI state. The old version emitted nothing and returned early, so a
     *  session cancelled while preparing left no record at all and a
     *  truncated session was indistinguishable from a complete one.
     */
    fun stopRecite(reason: String = "user stop") {
        // Retire the session even if it never reached the recording state: a
        // session that is still preparing would otherwise carry on and start
        // recording after the user had already moved on.
        val endedGen = sessionGen
        sessionGen++
        // Whether there is anything to end at all. jumpToPage calls this
        // unconditionally - a jump must cancel a session that is still
        // preparing - but most jumps happen with NO session (the reader open,
        // a resume, a Go to page). Those used to reach
        // endSession too and log `preparing-cancelled via=jump ran=no`, and
        // because endSession deliberately no longer resets counters, the
        // phantom line echoed the PREVIOUS session's moves and lock beside
        // `ran=no` - the contradictory shape that cost two evenings of
        // record forensics on 18 October.
        val hadSession = sessionActive
        // Final write BEFORE the session state is torn down, so the record keeps
        // the moves and verdicts this session produced - but only once the
        // session actually ran. `endSession` resets `sessionRan` at the end of
        // every session, so this is false both before the first session of a
        // VM and after the last one ended.
        //
        // It used to be unconditional, and `flushSessionRecord`'s guards
        // (`!ended && ...`) can never stop an ended=true write - so a page jump
        // with no session running flushed a corpse: a record named
        // `s-0-0-#<code>.json`, `startedAt` 0, `surahStart` 0, empty rings,
        // `ended:true`, with `surahNow`/`lockNow` reporting wherever the reader
        // happened to stand. Picked up on the device 17 October: nine real
        // sessions and one zero-identity file, which the session list then
        // counted as a session. A preparing-cancelled session (nothing recorded
        // yet) was the same case under a real name.
        // Close the WAV BEFORE the final flush: a few more samples can land
        // between the flush and `recorder.stop()` below, and the record's
        // `audioSamples` must equal the WAV's frames exactly.
        stopSessionTee()
        if (sessionRan) runCatching { flushSessionRecord(ended = true, reason = reason) }
        sessionActive = false
        cancelRepeat()
        clearPause()
        _preparing.value = false
        SherpaZipformer.closeStream()
        if (!_recording.value) {
            // Never reached the microphone: its header and empty WAV would sit
            // in the history as a session in which nothing was recited.
            if (hadSession) discardSessionFiles()
            resetSessionUi()
            // Only a session that actually existed can be cancelled. A jump
            // with nothing running has nothing to end, and saying otherwise
            // would be this file lying about the microphone.
            if (hadSession) endSession("preparing-cancelled", reason, endedGen)
            return
        }
        _recording.value = false
        recorder.stop()
        _activeVerse.value = null
        resetSessionUi()
        endSession(reason, "recite", endedGen)
    }

    // ---- Reference recitation audio (streamed once, then kept) ----
    // Mirrors quran_android's gapless scheme: download.quranicaudio.com/quran/<reciter>/<NNN>.mp3
    // The first listen streams while the file saves in the background (on by
    // default), so every replay after it reads the local copy. The reciter is
    // a Settings choice, not the constant it used to be.
    private var mediaPlayer: MediaPlayer? = null
    private val playingTurn = com.iqra.quran.audio.AudioTurn(app) { pausePlayback() }

    /** The recitation's turn: a call or another player pauses it, so that nothing
     *  heard in between is judged. */
    private val recitingTurn = com.iqra.quran.audio.AudioTurn(app) {
        if (_recording.value) setPaused(true)
    }
    private val _playingSurah = MutableStateFlow(-1)
    val playingSurah: StateFlow<Int> = _playingSurah
    private val _playLoading = MutableStateFlow(false)
    val playLoading: StateFlow<Boolean> = _playLoading
    private val _playError = MutableStateFlow<String?>(null)
    val playError: StateFlow<String?> = _playError
    private val _playPaused = MutableStateFlow(false)
    val playPaused: StateFlow<Boolean> = _playPaused
    private val _playPosMs = MutableStateFlow(0)
    val playPosMs: StateFlow<Int> = _playPosMs
    private val _playDurMs = MutableStateFlow(0)
    val playDurMs: StateFlow<Int> = _playDurMs

    // Background offline save of the streamed surah.
    private var cacheJob: Job? = null
    private val _cacheProgress = MutableStateFlow<Float?>(null)
    val cacheProgress: StateFlow<Float?> = _cacheProgress
    private val _cacheNote = MutableStateFlow<String?>(null)
    val cacheNote: StateFlow<String?> = _cacheNote

    // Ayah seek: timings loaded per (reciter, surah), a pending seek aim for a
    // start that has not prepared yet, and an honest note when the reciter
    // has no timings rather than a seek that silently goes nowhere.
    private val timingsCache = HashMap<Pair<String, Int>, LongArray>()
    private var pendingSeekMs: Int? = null
    private val _seekNote = MutableStateFlow<String?>(null)
    val seekNote: StateFlow<String?> = _seekNote

    // Word-by-word follow-along: maps each word key of the playing surah to a
    // global index, and tracks the index currently being recited by the audio.
    private var playWords: List<MushafWord> = emptyList()
    private val _playIndex = MutableStateFlow<Map<String, Int>>(emptyMap())
    val playIndex: StateFlow<Map<String, Int>> = _playIndex

    /** The page the reciter is currently on, so the reader can follow. */
    private val _playPage = MutableStateFlow(0)
    val playPage: StateFlow<Int> = _playPage
    private var playWordPages: Map<String, Int> = emptyMap()
    private val _playHead = MutableStateFlow(-1)
    val playHead: StateFlow<Int> = _playHead
    private var playPoll: Job? = null

    fun togglePlaySurah(surah: Int) {
        if (_playingSurah.value == surah) {
            stopPlayback()
            return
        }
        stopPlayback()
        if (_recording.value) setPaused(true)
        playingTurn.take(alone = false)
        _playError.value = null
        val app = getApplication<Application>()
        val reciter = Reciters.byId(AudioPrefs.reciter(app))
        val local = AudioStore.file(app, reciter.id, surah)
        val source = if (local.isFile) local.absolutePath else Reciters.url(reciter, surah)
        try {
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(source)
                setOnPreparedListener { mp ->
                    mp.start()
                    applyPlaySpeed(mp)
                    _playLoading.value = false
                    _playingSurah.value = surah
                    _playPaused.value = false
                    val pages = _mushaf.value
                    if (pages != null) {
                        playWords = Mushaf.wordsForSurah(pages, surah)
                        val map = mutableMapOf<String, Int>()
                        playWords.forEachIndexed { i, w -> map[keyOf(w)] = i }
                        _playIndex.value = map
                        // The page each word lives on, so the reader can turn
                        // with the recitation instead of being left behind -
                        // the coherence the listening flow never had.
                        val kp = mutableMapOf<String, Int>()
                        pages.forEach { pg ->
                            pg.lines.forEach { l ->
                                (l.words ?: emptyList()).forEach { w -> kp[keyOf(w)] = pg.page }
                            }
                        }
                        playWordPages = kp
                        startPlayPoll(mp, playWords.size)
                    }
                    pendingSeekMs?.let { ms ->
                        mp.seekTo(ms)
                        _playPosMs.value = ms
                        pendingSeekMs = null
                    }
                }
                setOnCompletionListener {
                    if (AudioPrefs.autoNext(app) && surah < 114) togglePlaySurah(surah + 1)
                    else stopPlayback()
                }
                // This used to be swallowed whole: playback stopped and nothing
                // on screen said why, which reads exactly like "no sound, no
                // reason". Name the failure instead.
                setOnErrorListener { _, what, extra ->
                    stopPlayback()
                    pendingSeekMs = null
                    _playError.value = "reference audio failed (media error $what/$extra)"
                    true
                }
                _playLoading.value = true
                prepareAsync()
            }
        } catch (e: Exception) {
            stopPlayback()
            _playError.value = "reference audio failed (${e.javaClass.simpleName})"
        }
        if (!local.isFile) cacheSurah(surah)
        if (AyahTimings.isSupported(reciter.id)) {
            viewModelScope.launch(Dispatchers.IO) {
                AyahTimings.ensure(app, reciter.id)
                AyahTimings.startsFor(app, reciter.id, surah)?.let {
                    timingsCache[reciter.id to surah] = it
                }
            }
        }
    }

    fun clearPlayError() {
        _playError.value = null
    }

    fun clearCacheNote() {
        _cacheNote.value = null
    }

    /**
     * Play the reference audio from a chosen ayah: seek if that surah is
     * already up, start-then-seek if it is not. The ayah-1 rule mirrors the
     * reference app: seek to the basmala key where the dataset has one, else
     * to the file start, so tapping ayah 1 does not skip the opening.
     */
    fun playFromAyah(surah: Int, ayah: Int) {
        val app = getApplication<Application>()
        val reciter = Reciters.byId(AudioPrefs.reciter(app))
        if (!AyahTimings.isSupported(reciter.id)) {
            _seekNote.value = "Ayah seek has no timings for ${reciter.name}; " +
                "Al-Husary and al-Minshawi are the reciters that have them"
            autoClearSeekNote()
            return
        }
        viewModelScope.launch {
            val key = reciter.id to surah
            val starts = timingsCache[key] ?: withContext(Dispatchers.IO) {
                AyahTimings.ensure(app, reciter.id)
                AyahTimings.startsFor(app, reciter.id, surah)
            }?.also { timingsCache[key] = it }
            val ms = starts?.let { ts ->
                if (ayah == 1) {
                    ts.getOrElse(0) { -1L }.takeIf { it >= 0 } ?: 0L
                } else {
                    ts.getOrElse(ayah) { -1L }.takeIf { it >= 0 }
                }
            }
            if (ms == null) {
                diag("seek ayah s=$surah a=$ayah no timing for ${reciter.id}")
                _seekNote.value = "No ayah timing exists for surah $surah on " +
                    "${reciter.name}; the tap does nothing rather than guess"
                autoClearSeekNote()
                return@launch
            }
            _seekNote.value = null
            if (_playingSurah.value == surah) {
                seekPlay(ms.toInt())
                diag("seek ayah s=$surah a=$ayah → ${ms}ms (seeked)")
            } else {
                togglePlaySurah(surah)
                pendingSeekMs = ms.toInt()
                diag("seek ayah s=$surah a=$ayah → ${ms}ms (start then seek)")
            }
        }
    }

    fun clearSeekNote() {
        _seekNote.value = null
    }

    private fun autoClearSeekNote() {
        val note = _seekNote.value ?: return
        viewModelScope.launch {
            delay(6000)
            if (_seekNote.value == note) _seekNote.value = null
        }
    }

    /** Pause/resume the reference audio without losing the surah or position. */
    fun togglePlayPause() {
        val mp = mediaPlayer ?: return
        if (_playLoading.value) return
        try {
            if (_playPaused.value) {
                if (_recording.value) setPaused(true)
                playingTurn.take(alone = false)
                mp.start()
                _playPaused.value = false
            } else pausePlayback()
        } catch (_: IllegalStateException) {
        }
    }

    /** Pause the reference audio if it is sounding; the place is kept. */
    private fun pausePlayback() {
        try {
            mediaPlayer?.takeIf { it.isPlaying }?.let {
                it.pause()
                _playPaused.value = true
            }
        } catch (_: IllegalStateException) {
        }
    }

    /**
     * The app is no longer on screen. A recitation in progress is paused.
     *
     * Android silences the microphone of an app nobody can see, so the engine
     * would go on judging silence - and where it does not, it would go on
     * recording behind a screen the reader has left.
     */
    fun leftTheScreen() {
        if (_recording.value) setPaused(true)
    }

    fun seekPlay(ms: Int) {
        val mp = mediaPlayer ?: return
        val d = _playDurMs.value
        if (d <= 0) return
        val to = ms.coerceIn(0, d)
        try {
            mp.seekTo(to)
            _playPosMs.value = to
        } catch (_: IllegalStateException) {
        }
    }

    /** Jump to the neighbouring surah (delta -1 / +1). */
    fun playAdjacent(delta: Int) {
        val cur = _playingSurah.value
        val target = if (cur < 0) 1 else (cur + delta).coerceIn(1, 114)
        if (target != cur) togglePlaySurah(target)
    }

    fun setPlaySpeed(percent: Int) {
        AudioPrefs.setSpeedPercent(getApplication(), percent)
        mediaPlayer?.let { applyPlaySpeed(it) }
    }

    private fun applyPlaySpeed(mp: MediaPlayer) {
        val pct = AudioPrefs.speedPercent(getApplication())
        try {
            mp.playbackParams = mp.playbackParams.setSpeed(pct / 100f)
        } catch (_: Exception) {
        }
    }

    /**
     * Saves a streamed surah for replay. Runs behind playback; a second
     * request while one is in flight is dropped rather than queued — the only
     * caller is "the user started another surah", and that one will ask for
     * its own save.
     */
    fun cacheSurah(surah: Int) {
        val app = getApplication<Application>()
        if (!AudioPrefs.keepOffline(app)) return
        val reciter = Reciters.byId(AudioPrefs.reciter(app))
        val target = AudioStore.file(app, reciter.id, surah)
        if (target.isFile) return
        if (AudioPrefs.wifiOnly(app) && !onWifi(app)) return
        if (cacheJob?.isActive == true) return
        cacheJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                _cacheProgress.value = 0f
                AudioFetcher.download(target, Reciters.url(reciter, surah)) { got, total ->
                    if (total > 0) _cacheProgress.value = (got.toFloat() / total).coerceIn(0f, 1f)
                }
                diag("audio saved s=$surah reciter=${reciter.id} bytes=${target.length()}")
            } catch (t: Throwable) {
                val msg = t.message ?: t.javaClass.simpleName
                diag("audio save failed s=$surah reciter=${reciter.id} ($msg)")
                _cacheNote.value = "not saved for offline replay ($msg)"
                launch {
                    delay(6000)
                    if (_cacheNote.value == "not saved for offline replay ($msg)") {
                        _cacheNote.value = null
                    }
                }
            } finally {
                _cacheProgress.value = null
            }
        }
    }

    private fun onWifi(app: Application): Boolean {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private fun startPlayPoll(mp: MediaPlayer, total: Int) {
        playPoll?.cancel()
        playPoll = viewModelScope.launch(Dispatchers.Main) {
            // Paused playback still reports its position; the loop ends when
            // this player stops being the current one, not when it pauses.
            while (mediaPlayer === mp) {
                val d = mp.duration
                val p = if (d > 0) mp.currentPosition else -1
                if (d > 0 && p >= 0) {
                    _playDurMs.value = d
                    _playPosMs.value = p
                    if (total > 0) {
                        val head = ((p.toFloat() / d) * total).toInt().coerceIn(0, total - 1)
                        _playHead.value = head
                        playWords.getOrNull(head)?.let { w ->
                            val pg = playWordPages[keyOf(w)] ?: 0
                            if (pg > 0 && pg != _playPage.value) _playPage.value = pg
                        }
                    }
                }
                delay(80)
            }
            _playHead.value = -1
        }
    }

    fun stopPlayback() {
        playingTurn.release()
        playPoll?.cancel()
        playPoll = null
        mediaPlayer?.stop()
        mediaPlayer?.release()
        mediaPlayer = null
        _playLoading.value = false
        _playingSurah.value = -1
        _playIndex.value = emptyMap()
        _playPage.value = 0
        playWordPages = emptyMap()
        _playHead.value = -1
        _playPaused.value = false
        _playPosMs.value = 0
        _playDurMs.value = 0
    }

    override fun onCleared() {
        stopPlayback()
        // Queued lines still flush (shutdown() is not shutdownNow()), then
        // diag() starts counting rejections instead of writing.
        diagIo.shutdown()
        SherpaZipformer.close()
        SherpaVad.close()
        super.onCleared()
    }

    companion object {
        /** Audio the model needs beyond a sound before it reports it: 61 frames
         *  of 10 ms, the `T` in the model's own metadata. */
        private const val LOOKAHEAD_SAMPLES = 9760

        /** Audio the level meter and the noise-floor probe look at: 0.5 s. */
        private const val MIC_LEVEL_SAMPLES = 8000

        /** Rolling context replayed after a lock move: 1.5s at 16kHz. */
        private const val TAIL_SAMPLES = 24000

        /**
         * Session emission log capacity, in symbols.
         *
         * A surah's worth of symbols is a few hundred; this holds several surahs
         * of history, which is far more than the lock+/-3 window the paint loop
         * ever asks for. Bounded so a long session cannot grow without limit.
         */
        private const val EMISSION_LOG_CAP = 12000

        /**
         * How many ayat of arrival history to keep, so a replay can rebuild the
         * window each ayah was judged against.
         *
         * `EMISSION_LOG_CAP` bounds the symbols and an ayah averages well under
         * 40 of them, so 12,000 symbols is 300 ayat: the longest surah
         * (Al-Baqarah, 286 ayat, ~8,600 symbols) fits with margin, and every
         * ayah whose audio is still present still has its neighbours. The old
         * value of 3 matched nothing, and a replay reading a WRONG word back
         * filled the resulting gap with a default - a window spanning the whole
         * session, presented as data.
         *
         * Raised from 110 alongside the cap (4,000 -> 12,000) after the user's
         * 57-minute session showed `noWindowWords=3889`: the log was rolling
         * past audio the session still needed. Costs 300 map entries.
         *
         * Guarded by arrival_retention_parity, which requires
         * `span * 40 >= EMISSION_LOG_CAP`.
         */
        private const val RETENTION_AYAH_SPAN = 300

        /**
         * The shortest window span-end trimming may produce, in symbols.
         *
         * Measured from the user's sessions: a healthy recitation puts
         * consecutive arrivals 36-82 symbols apart, and the first version of the
         * trim - which had no floor - produced 15-36 and took 332 decided words
         * to 27 and 95.9% correct to 84.2%. An ayah's own audio is roughly 30-40
         * symbols, so 32 still leaves the DP the beginning of the ayah to find.
         * Guarded by window_anchor_parity.
         */
        private const val MIN_WINDOW_SYMBOLS = 32
        /** Consecutive zero-token recoveries before we stop and report failure
         *  rather than looping a recovery that cannot succeed. */
        private const val MAX_STARVATION_RECOVERIES = 3
        // Below this RMS the rolling window is effectively silence -> skip decoding.
        private const val SILENCE_RMS = 0.0025f
        /** Recorder rate. One place, because measureTone derives a filter from it. */
        private const val RECORDER_SAMPLE_RATE = 16000
        /** Where the recitation voice is split into "body" and "articulation". */
        private const val TONE_CROSSOVER_HZ = 700.0
        /** Neutral speed estimate a session starts from, and the value the
         *  wpm readout returns to between sessions. */
        private const val SEED_WPM = 70.0
        /** In-memory diagnostic events kept for the screen. */
        private const val DIAG_RING = 200
        private const val DIAG_FILE = "diag.log"
        /** Rotation size for the diag log. Sessions are no longer destroyed
         *  wholesale at this point; the newest DIAG_KEEP-1 archives survive. */
        private const val DIAG_MAX_BYTES = 512L * 1024
        private const val DIAG_KEEP = 3
        /**
         * Per-frame lock-decision rows retained. The poll is 250ms, so 4000
         * rows is ~16 minutes of a continuous session - long enough to cover
         * the point where a lock stopped following the reciter, in about
         * 250KB of text.
         */
        private const val FRAME_RING = 4000

        // Lock thresholds are COVERAGE: the fraction of a candidate ayah's
        // phoneme units that the emission slice accounts for. Calibrated by
        // replaying engine/audio/001.raw (Al-Fatiha, Husary) through the real
        // pipeline - see engine/replay/. On that clip the lock advanced 7/7
        // ayat sequentially at 0.60, with per-advance coverage 0.64-0.78.
        /** Below this a stall is not worth reporting; normal confirmations take
         *  a few seconds and a readout that cries wolf is worse than none. */
        private const val STALL_NOTE_SEC = 8f

        /**
         * Polls between session-record flushes. At the 0.25 s poll period this
         * is about 25 s: often enough that a process death loses at most half a
         * minute, rare enough that the write is not competing with the decoder.
         */
        private const val SESSION_FLUSH_POLLS = 100

        /**
         * Coverage of the next surah's opening at which the READER turns the
         * page to it. One step below [HANDOFF_COVERAGE]: the page should show
         * what the reciter is saying as soon as it is audibly under way, while
         * the lock still refuses to credit an ayah on partial evidence.
         *
         * It used to be 0.25, and that is below the noise floor between
         * neighbouring surahs: Al-Fatiha audio scored 0.25 against Al-Baqarah
         * 1:1 while 1:7 was still being recited, and the page moved 42 s early.
         */
        private const val HANDOFF_SHOW_COV = 0.50f

        /** Consecutive frames [HANDOFF_SHOW_COV] must hold before the page turns. */
        private const val HANDOFF_SHOW_FRAMES = 3

        /** Coverages are published as 0-1; the readout says percent. */
        private fun pct(v: Float) = "${(v * 100).toInt()}%"

        private const val ADVANCE_COVERAGE = 0.60f
        private const val STRONG_COVERAGE = 0.85f
        private const val WEAK_COVERAGE = 0.40f
        /** How much of a repeated ayah's last word must be heard to end a pass. */
        private const val REPEAT_LAST_WORD = 0.5f
        // How long the lock must be motionless, in a state no gate can leave,
        // before the escape above advances it. Measured deadlock in surah 55 ran
        // ~30 s; 12 s is well clear of that and well above the 3-5 s a healthy
        // lock takes between moves at 100 wpm.
        private const val PINNED_ESCAPE_MS = 12_000L

        // Following the voice (see `locateVoice`). 32 sounds are about five
        // seconds: long enough that an unrelated place explains well under half
        // of them, short enough to be past the point where the reciter moved. The
        // recogniser gets about nine sounds in ten, so 0.70 is a poor hearing of
        // the right place and still far above a good one of the wrong place.
        // Three frames, like the hand-off: one lucky frame moves nothing.
        private const val FOLLOW_TAIL = 32
        private const val FOLLOW_IDENTITY = 0.70f
        private const val FOLLOW_LEAD = 0.12f
        private const val FOLLOW_FRAMES = 3
        private const val FOLLOW_BACK = 6
        private const val FOLLOW_AHEAD = 14

        /** An ayah passed over counts as recited when this much of it was heard. */
        private const val PASSED_AYAH_HEARD = 0.50f

        // The standing word uses a shorter tail, so it keeps up with the voice.
        // It decides nothing, and it looks only around the lock, so it can accept
        // a rougher match.
        private const val STAND_TAIL = 14
        private const val STAND_MIN = 4
        private const val STAND_IDENTITY = 0.50f

        /** How far back the last ayah and the next surah's opening are read. */
        private const val OPENING_WINDOW = 700
        private const val BACK_COVERAGE = 0.80f
        private const val HANDOFF_COVERAGE = 0.60f

        /**
         * How complete the surah being LEFT must look before a handoff is even
         * considered. The next surah's opening is not sufficient evidence on its
         * own: neighbouring surahs share units, so its coverage can climb on
         * audio from the surah the reciter is still in.
         */
        private const val HANDOFF_SURAH_DONE = 0.85f

        /** Frames the whole handoff case must hold, so one lucky frame cannot move it. */
        private const val HANDOFF_FRAMES = 3

        // Sibling escape thresholds, ported from engine/replay/page_scope_escape.py:
        // 0.85 is the strong-advance standard; the lead 0.35 keeps a sibling
        // from winning while the reciter's own text still scores; ESCAPE_FRAMES
        // mirrors the handoff's streak discipline. ESCAPE_TAIL is the "audio
        // just heard" window in symbols (~7 s of recitation); a longer window
        // keeps an earlier recited sibling saturated and re-fires on the walk
        // back, which the analyzer measured on the page-602 record.
        private const val ESCAPE_COVERAGE = 0.85f
        private const val ESCAPE_LEAD = 0.35f
        private const val ESCAPE_FRAMES = 3
        private const val ESCAPE_TAIL = 120

        /**
         * Frames an INTENT handoff needs, versus HANDOFF_FRAMES for the
         * evidence gate. Lower because the user already stated the intent by
         * swiping: the remaining question is only whether they have begun, and
         * one frame of the next surah's opening is a real signal. Still not one
         * frame, because a single frame of noise can score coverage.
         */
        private const val INTENT_FRAMES = 2

        /**
         * How long the reciter must be silent after choosing the next surah
         * before the lock follows the PAGE instead of waiting for audio.
         *
         * Measured: the same choice took 21 s when the lock waited for the
         * next surah's opening to be recited. A pause between ayat is 2-4 s, so
         * anything above that cannot be confused with thinking.
         */
        private const val INTENT_FOLLOW_IDLE_MS = 6_000L
        // The lock only yields BACKWARDS when the ayah it holds is clearly not
        // what is being recited. Without this the lock ping-pongs mid-session.
        // It doubles as the long jump's "the lock is not being recited" test,
        // which is what stops the jump from firing on a NESTED ayah: Al-Fatiha
        // 1:3 is a subsequence of 1:1, so its coverage saturates at 1.00 while
        // the reciter is still on 1:1.
        private const val STUCK_COVERAGE = 0.35f
        /** Minimum gap between a lock move and a retreat. At ~1 ayah per 4s of
         *  recitation this only bites on oscillation, never on a real pause. */
        private const val MIN_RETREAT_GAP_MS = 1500L
        /** Consecutive retreats allowed before the lock must move forward. */
        private const val MAX_CONSECUTIVE_RETREATS = 2
    }
}

/** The last [max] samples of [a] followed by [b], without boxing a float. */
private fun lastSamples(a: FloatArray, b: FloatArray, max: Int): FloatArray {
    if (b.size >= max) return b.copyOfRange(b.size - max, b.size)
    val keep = minOf(a.size, max - b.size)
    val out = FloatArray(keep + b.size)
    a.copyInto(out, 0, a.size - keep, a.size)
    b.copyInto(out, keep)
    return out
}

private fun rms(samples: FloatArray): Float {
    if (samples.isEmpty()) return 0f
    var sum = 0.0
    for (v in samples) sum += v * v.toDouble()
    return Math.sqrt(sum / samples.size).toFloat()
}

/** Locale.US on every conversion: the dump is TSV, and a comma decimal
 *  separator in a locale like de-DE would put a delimiter inside a field. */
private fun f1(v: Double): String = String.format(Locale.US, "%.1f", v)
private fun f3(v: Float): String = String.format(Locale.US, "%.3f", v)

// FrameRing row tags. Only tag 0 is a frame the lock policy actually judged;
// the others mark the frames that bypass it, which are exactly the frames
// whose absence from a dump would be read as "the policy did nothing". The
// sibling escape (tag 3) also changes the surah.
private const val TAG_DECIDED = 0
private const val TAG_EMPTY_SLICE = 1
private const val TAG_HANDOFF = 2
private const val TAG_ESCAPE = 3

/**
 * Fixed-capacity circular store of the per-frame lock decision.
 *
 *  Preallocated primitive arrays and index-only writes: this is written from
 *  the recognition loop 4x a second, and a row object per frame is exactly
 *  the per-frame allocation the emission slice was rebuilt to avoid. The
 *  writer is the recognition coroutine and the reader is the UI thread
 *  taking a dump, so every method is synchronized; the window is far too
 *  short for that to matter next to a decode.
 */
private class FrameRing(private val cap: Int) {
    /** tRel: ms since session start. */
    private val tRelMs = LongArray(cap)

    /** Packed ints, 7 per row: surah, lock, jumpTo, syms, obsN, gen, tag. */
    private val ints = IntArray(cap * 7)

    /** Coverages, 4 per row: nextCov, hereCov, backCov, jumpCov. */
    private val cov = FloatArray(cap * 4)

    /** Next write slot; the oldest row is (head - rows) mod cap. */
    private var head = 0
    private var rows = 0

    @Synchronized
    fun clear() {
        head = 0
        rows = 0
    }

    @Synchronized
    fun rowCount(): Int = rows

    @Synchronized
    fun add(
        tRel: Long,
        surah: Int, lock: Int,
        nextCov: Float, hereCov: Float, backCov: Float,
        jumpTo: Int, jumpCov: Float,
        syms: Int, obsN: Int,
        gen: Int, tag: Int,
    ) {
        val i = head
        tRelMs[i] = tRel
        val b = i * 7
        ints[b] = surah
        ints[b + 1] = lock
        ints[b + 2] = jumpTo
        ints[b + 3] = syms
        ints[b + 4] = obsN
        ints[b + 5] = gen
        ints[b + 6] = tag
        val c = i * 4
        cov[c] = nextCov
        cov[c + 1] = hereCov
        cov[c + 2] = backCov
        cov[c + 3] = jumpCov
        head = if (head + 1 == cap) 0 else head + 1
        if (rows < cap) rows++
    }

    /**
     * Oldest row first, as one JSON array of objects.
     *
     * The session record needs the ring structurally, not as the TSV the
     * clipboard dump uses, so a reader does not have to re-parse it. Written by
     * hand rather than through org.json: this runs every flush over up to
     * FRAME_RING rows, and allocating that many JSONObject instances to encode
     * fixed columns is wasteful for no benefit.
     */
    @Synchronized
    fun appendJson(sb: StringBuilder) {
        val start = if (head >= rows) head - rows else head + cap - rows
        sb.append('[')
        for (k in 0 until rows) {
            val i = if (start + k < cap) start + k else start + k - cap
            val b = i * 7
            val c = i * 4
            if (k > 0) sb.append(',')
            sb.append("{\"t\":").append(tRelMs[i])
                .append(",\"s\":").append(ints[b])
                .append(",\"lock\":").append(ints[b + 1])
                .append(",\"next\":").append(f3(cov[c]))
                .append(",\"here\":").append(f3(cov[c + 1]))
                .append(",\"back\":").append(f3(cov[c + 2]))
                .append(",\"jumpTo\":").append(ints[b + 2])
                .append(",\"jumpCov\":").append(f3(cov[c + 3]))
                .append(",\"syms\":").append(ints[b + 3])
                .append(",\"obs\":").append(ints[b + 4])
                .append(",\"gen\":").append(ints[b + 5])
                .append(",\"tag\":").append(ints[b + 6])
                .append('}')
        }
        sb.append(']')
    }

    /** Oldest row first, so the dump reads in the order it happened. */
    @Synchronized
    fun appendRows(sb: StringBuilder) {
        // head - rows can go negative once the ring has wrapped, and a
        // negative index here would be an ArrayIndexOutOfBounds rather than
        // the oldest row.
        val start = if (head >= rows) head - rows else head + cap - rows
        for (k in 0 until rows) {
            val i = if (start + k < cap) start + k else start + k - cap
            val b = i * 7
            val c = i * 4
            sb.append(tRelMs[i]).append('\t')
            sb.append(ints[b]).append('\t')
            sb.append(ints[b + 1]).append('\t')
            sb.append(f3(cov[c])).append('\t')
            sb.append(f3(cov[c + 1])).append('\t')
            sb.append(f3(cov[c + 2])).append('\t')
            sb.append(ints[b + 2]).append('\t')
            sb.append(f3(cov[c + 3])).append('\t')
            sb.append(ints[b + 3]).append('\t')
            sb.append(ints[b + 4]).append('\t')
            sb.append(ints[b + 5]).append('\t')
            sb.append(ints[b + 6]).append('\n')
        }
    }
}
