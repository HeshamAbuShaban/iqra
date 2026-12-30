package com.iqra.quran.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iqra.quran.R
import com.iqra.quran.data.WordStatus
import com.iqra.quran.ui.theme.IqraColors
import com.iqra.quran.ui.theme.IqraShape
import com.iqra.quran.ui.theme.LocalIqraColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min

private const val NIGHT_CAP = 1400
private const val NIGHT_SAMPLE_MS = 250L

/**
 * The engine console v2 — the confirmed design: the reciter's view first.
 *
 * ليل الجلسة is the timeline: the recitation's own envelope as a breathing
 * wave, each verdict a star lit at its true decision instant, the lock's walk
 * a dotted moon-path, gate-closed stretches red mist. Everything is
 * interactive against the data that actually exists: the scrubber replays the
 * accumulated session, the envelope and lock trace are sampled by THIS screen
 * from published state, the stars come from the engine's own verdict timeline.
 *
 * The judgment hero reads one ayah's real alignment (expected units from the
 * word-aligned table, heard units from the ayah's window, the mapper's own
 * per-unit charge) — the DP made visible, with the honest empty state when no
 * window exists. The transcript stitches the same heard units into words as
 * they are matched, so the segmented stream reads as recitation.
 *
 * Engine contract: every value here is published state or a read-only
 * accessor (`verdictTimeline`, `heardUnits`, `ayahAlignmentFor`,
 * `policyLive`, `gateReason`, `decoderState`, `diagLog`). Nothing here can
 * block the poll loop, and a future engine that keeps this narrow surface
 * keeps the whole dashboard.
 */
/**
 * The night's data, from whichever truth is open: the running session's
 * samples and verdict flow, or a finished session's own record. What the
 * record does not carry (mic envelope, lock walk, gate history) is absent in
 * record mode; its envelope is the model's own emission density - what it
 * actually received per second, which is the truer activity anyway.
 */
@Immutable
private data class NightData(
    val spanMs: Long,
    val env: List<Pair<Long, Float>>,
    val walk: List<Pair<Long, Int>>?,
    val mist: List<Pair<Long, Boolean>>?,
    val stars: List<Triple<Long, WordStatus, String>>,
    /** Highest ayah the lock walk reached, so the canvas does not rescan per draw. */
    val maxAyah: Int,
)

@Composable
fun EngineConsoleScreen(
    vm: PracticeViewModel,
    recordName: String? = null,
    onBack: () -> Unit,
) {
    val lcG = LocalIqraColors.current
    val ctx = LocalContext.current
    // TWO modes, one screen. LIVE watches the running session's published
    // state; RECORD replays a finished session from its own record - the
    // console is reachable from the report, and a report's session is over:
    // its live state is cleared, its record is the truth. What the record
    // cannot replay (the lock walk, the gate history) is honestly absent
    // rather than invented.
    //
    // The record is parsed off the main thread (SessionReport's pattern): a
    // long session's JSON is not frame work. `rec` stays a plain val so every
    // smart cast below keeps working, and it is derived against the route's
    // own name - a previous record never shows while another one loads, and
    // going back to LIVE drops the record in the same frame, not one effect
    // later.
    var loadedName by remember { mutableStateOf<String?>(null) }
    var loadedRec by remember { mutableStateOf<com.iqra.quran.data.PracticeLog.Record?>(null) }
    LaunchedEffect(recordName) {
        val name = recordName
        if (name == null) {
            loadedName = null
            loadedRec = null
        } else {
            val r = withContext(Dispatchers.IO) {
                com.iqra.quran.data.PracticeLog.record(ctx, name)
            }
            loadedRec = r
            loadedName = name
        }
    }
    val recReady = recordName != null && loadedName == recordName
    val rec = if (recReady) loadedRec else null
    val recordLoading = recordName != null && !recReady
    // The record's hero reads the phoneme table on a word's first tap; a
    // process that opened a record without running a session first would
    // parse the 2.7 MB table (and the forms) on the main thread at that
    // tap. Warm them here, off the main thread, the moment a record is open.
    // Both loads are idempotent, so a session that already ran them makes
    // this a no-op, and the hero's own load stays as the honest fallback.
    LaunchedEffect(rec) {
        val r = rec ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val app = ctx.applicationContext
            val text = com.iqra.quran.ml.VoiceModel.of(r.model).text
            runCatching { text.load { app.assets.open(it) } }
        }
    }
    val statusMapR = remember(rec) {
        rec?.wordRows?.filter { it.st != "SKIPPED" }?.associate { it.key to it.st } ?: emptyMap()
    }
    val advisoryMapR = remember(rec) {
        rec?.advisories?.associate { it.key to it } ?: emptyMap()
    }
    // Word rows by key, once per record: the hero and the transcript both look
    // rows up by key, and a firstOrNull scan per composition re-walked the
    // whole standings list on every recomposition.
    val wordRowByKey = remember(rec) { rec?.wordRows?.associateBy { it.key } ?: emptyMap() }

    val recording by vm.recording.collectAsStateWithLifecycle()
    val sessionSound by vm.sessionSound.collectAsStateWithLifecycle()
    val heard by vm.heardUnits.collectAsStateWithLifecycle()
    val liveStatus by vm.statusMap.collectAsStateWithLifecycle()
    val liveAdvisory by vm.advisoryMap.collectAsStateWithLifecycle()
    val recordStatus = remember(statusMapR) {
        statusMapR.mapValues {
            runCatching { WordStatus.valueOf(it.value) }.getOrDefault(WordStatus.UNKNOWN)
        }
    }
    val statusOf: Map<String, WordStatus> = if (rec != null) recordStatus else liveStatus
    val spots: Set<String> = if (rec != null) advisoryMapR.keys else liveAdvisory.keys
    val scopeProgress by vm.scopeProgress.collectAsStateWithLifecycle()
    val currentKey by vm.currentKey.collectAsStateWithLifecycle()
    val activeVerse by vm.activeVerse.collectAsStateWithLifecycle()
    val scopeSurah by vm.scopeSurah.collectAsStateWithLifecycle()
    val policy by vm.policyLive.collectAsStateWithLifecycle()
    val gateReason by vm.gateReason.collectAsStateWithLifecycle()
    val decoderState by vm.decoderState.collectAsStateWithLifecycle()
    val engineLabel by vm.engineLabel.collectAsStateWithLifecycle()
    val wpm by vm.wpmFlow.collectAsStateWithLifecycle()
    val verdicts by vm.verdictTimeline.collectAsStateWithLifecycle()
    val wordsVersion by vm.wordsVersion.collectAsStateWithLifecycle()
    val needs = remember { vm.policyNeeds() }

    val counts = remember(statusOf, scopeProgress) {
        var correct = 0
        var wrong = 0
        var unknown = 0
        statusOf.values.forEach {
            when (it) {
                WordStatus.CORRECT -> correct++
                WordStatus.WRONG -> wrong++
                else -> unknown++
            }
        }
        var heardTotal = 0
        var wordsTotal = 0
        scopeProgress.forEach { heardTotal += it.heard; wordsTotal += it.words }
        ConsoleCounts(correct, wrong, unknown, heardTotal, wordsTotal)
    }

    // ---- console-side session sampling: the night's own instrument ----
    // Raw traces are plain ArrayDeques, not Compose state: only the immutable
    // snapshot below is published, once per 250 ms, so the screen recomposes
    // at 4 Hz instead of on every clock tick while recording.
    val envQ = remember { ArrayDeque<Pair<Long, Float>>() }
    val lockQ = remember { ArrayDeque<Pair<Long, Int>>() }
    val gateQ = remember { ArrayDeque<Pair<Long, Boolean>>() }
    // The lock walk is capped, so its scale cannot be re-derived from the
    // retained tail: the highest ayah seen this session is kept separately or
    // the path would rescale mid-recitation.
    val lockMax = remember { intArrayOf(1) }
    var liveNight by remember {
        mutableStateOf(NightData(1L, emptyList(), emptyList(), emptyList(), emptyList(), 1))
    }
    LaunchedEffect(Unit) {
        // The sample loop exists only while a session is recording: an idle
        // console (no session, or one that ended) does not wake at all.
        snapshotFlow { recording }.collectLatest { live ->
            if (!live) return@collectLatest
            // A new session restarts the clock; old samples would run
            // backwards and break the ordered prefix scans.
            envQ.clear(); lockQ.clear(); gateQ.clear()
            lockMax[0] = 1
            while (true) {
                val t = vm.sessionNowMs()
                if (envQ.isEmpty() || t - envQ.last().first >= NIGHT_SAMPLE_MS) {
                    val mic = vm.micLevel()
                    envQ.addLast(t to mic)
                    if (envQ.size > NIGHT_CAP) envQ.removeFirst()
                    val verse = activeVerse ?: 0
                    if (verse > lockMax[0]) lockMax[0] = verse
                    lockQ.addLast(t to verse)
                    if (lockQ.size > NIGHT_CAP) lockQ.removeFirst()
                    gateQ.addLast(t to gateReason.isNotEmpty())
                    if (gateQ.size > NIGHT_CAP) gateQ.removeFirst()
                    liveNight = NightData(
                        spanMs = maxOf(1L, envQ.last().first),
                        env = envQ.toList(),
                        walk = lockQ.toList(),
                        mist = gateQ.toList(),
                        stars = verdicts.map { Triple(it.atMs, it.status, it.key) },
                        maxAyah = lockMax[0].coerceAtLeast(1),
                    )
                }
                delay(NIGHT_SAMPLE_MS)
            }
        }
    }

    val night: NightData = if (rec != null) {
        remember(rec) {
            val ems = rec.emMs
            val span = ems.lastOrNull() ?: 1L
            val bins = IntArray(((span / 250) + 1).toInt().coerceAtLeast(1))
            ems.forEach { ms ->
                val b = (ms / 250).toInt()
                if (b in bins.indices) bins[b]++
            }
            val maxB = (bins.maxOrNull() ?: 1).coerceAtLeast(1)
            NightData(
                spanMs = span,
                env = bins.mapIndexed { i, n -> Pair(i * 250L, n.toFloat() / maxB) },
                walk = null, mist = null,
                stars = rec.wordRows.mapNotNull { r ->
                    r.wt?.let { Triple(it.toLong(),
                        runCatching { WordStatus.valueOf(r.st) }.getOrDefault(WordStatus.UNKNOWN), r.key) }
                },
                maxAyah = 1,
            )
        }
    } else if (recordLoading) {
        // While the record reads, the night is empty - not the previous
        // live session's samples wearing the record's label.
        remember { NightData(1L, emptyList(), emptyList(), emptyList(), emptyList(), 1) }
    } else liveNight
    val nightSrc = if (rec != null) "record emissions" else "live mic and verdicts"

    var selKey by remember { mutableStateOf<String?>(null) }
    // A selection belongs to one record: switching records (or back to LIVE)
    // must not leave the hero pointed at another session's word key.
    LaunchedEffect(recordName) { selKey = null }
    val mushaf by vm.mushaf.collectAsStateWithLifecycle()
    val recordSurah = rec?.surahNow ?: 0
    val scopeAyahs: List<Int> = if (rec != null) {
        remember(rec) {
            rec.wordRows.mapNotNull { it.key.split(":").getOrNull(1)?.toIntOrNull() }.distinct()
        }
    } else scopeProgress.map { it.ayah }
    val wordsByAyah: Map<Int, List<com.iqra.quran.data.MushafWord>> = if (rec != null) {
        // The engine's active word list is empty when idle; the record mode
        // reads its words straight off the mushaf pages of the record's surah.
        remember(rec, mushaf, recordSurah) {
            val pages = mushaf.orEmpty()
            if (pages.isEmpty()) emptyMap()
            else com.iqra.quran.data.Mushaf.wordsForSurah(pages, recordSurah)
                .groupBy { it.verse }
        }
    } else {
        remember(scopeProgress, wordsVersion) {
            scopeProgress.associate { it.ayah to vm.standWordsFor(it.ayah) }
        }
    }

    // The hear-it player, record mode only: the session WAV anchored by the
    // record's own clock - WAV position = t - (audioStartMs - startedAt) - the
    // same mapping the report's audio card uses. One player; the hero's
    // button plays the seconds around the selected word's decision.
    val wavFile = remember(rec) {
        rec?.audioFile?.let { java.io.File(ctx.filesDir, "sessions/$it") }
            ?.takeIf { it.isFile }
    }
    val player = remember(wavFile) {
        wavFile?.let { android.media.MediaPlayer() }
    }
    DisposableEffect(player) {
        onDispose { runCatching { player?.release() } }
    }
    var hearPlaying by remember { mutableStateOf(false) }
    val hearScope = rememberCoroutineScope()
    fun hearAround(startRecMs: Long, durMs: Int = 6000) {
        val p = player ?: return
        if (hearPlaying) {
            runCatching { p.stop() }
            hearPlaying = false
            return
        }
        val wav = wavFile ?: return
        val offset = (rec?.audioStartMs ?: 0L) - (rec?.startedAt ?: 0L)
        val maxMs = ((rec?.audioSamples ?: 0L) / 16L).toInt()
        hearScope.launch(Dispatchers.IO) {
            runCatching {
                p.reset()
                p.setDataSource(wav.absolutePath)
                p.prepare()
                p.seekTo((startRecMs - offset).toInt().coerceIn(0, maxMs.coerceAtLeast(0)))
                p.start()
                hearPlaying = true
                delay(durMs.toLong())
                runCatching { p.pause() }
                hearPlaying = false
            }
        }
    }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scrollScope = rememberCoroutineScope()
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { pad ->
        LazyColumn(
            modifier = Modifier.padding(pad).fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // ---- header ----
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back),
                            tint = lcG.ink)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            when {
                                !recording -> stringResource(R.string.console_idle_state)
                                gateReason.isNotEmpty() -> stringResource(R.string.console_state_gate)
                                else -> stringResource(R.string.console_state_listening)
                            },
                            fontSize = 16.sp, color = if (recording) lcG.ink else lcG.inkMuted,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            engineLabel.ifEmpty { stringResource(R.string.lens_idle) } +
                                if (sessionSound) "  ·  " + stringResource(R.string.console_rec) else "",
                            fontSize = 12.sp,
                            color = if (sessionSound) lcG.gold else lcG.inkFaint,
                        )
                    }
                    BreathingDot(lcG, recording)
                    Spacer(Modifier.width(12.dp))
                }
            }

            // ---- the reading: words landing ----
            item {
                ConsoleBand(lcG, stringResource(R.string.console_reading_title), "session verdicts") {
                    if (recordLoading) {
                        // The record is still being read: say so rather than
                        // flashing the idle live state or a stale one.
                        EmptyNote(lcG, stringResource(R.string.console_record_loading))
                    } else if (scopeAyahs.isEmpty()) {
                        EmptyNote(lcG, stringResource(R.string.console_no_session))
                    } else {
                        val lineSurah = if (rec != null) recordSurah else scopeSurah
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            scopeAyahs.takeLast(5).forEach { ayah ->
                                val ws = wordsByAyah[ayah].orEmpty()
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "$ayah",
                                        fontSize = 10.sp, fontFamily = FontFamily.Monospace,
                                        color = if (ayah == activeVerse) lcG.gold else lcG.inkFaint,
                                        modifier = Modifier.width(26.dp),
                                    )
                                    ws.forEach { w ->
                                        val key = "$lineSurah:$ayah:${w.wordInVerse}"
                                        val st = statusOf[key]
                                        val spot = key in spots
                                        val sel = key == selKey
                                        Text(
                                            w.text,
                                            fontFamily = quranFont,
                                            fontSize = 22.sp,
                                            color = when {
                                                spot -> lcG.gold
                                                st == WordStatus.WRONG -> lcG.wordBad
                                                st == WordStatus.CORRECT -> lcG.ink
                                                key == currentKey -> lcG.goldBright
                                                else -> lcG.inkMuted.copy(alpha = 0.55f)
                                            },
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(9.dp))
                                                .clickable { selKey = if (sel) null else key }
                                                .background(
                                                    when {
                                                        sel -> lcG.gold.copy(alpha = 0.14f)
                                                        key == currentKey -> lcG.gold.copy(alpha = 0.06f)
                                                        else -> Color.Transparent
                                                    },
                                                )
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                            }
                        }
                        LegendRow(lcG)
                    }
                }
            }

            // ---- the judgment hero ----
            item {
                val sel = selKey
                ConsoleBand(lcG, stringResource(R.string.console_judge_title), "expected vs heard phonemes") {
                    if (sel == null) {
                        EmptyNote(lcG, stringResource(R.string.console_pick_word))
                    } else {
                        val parts = sel.split(":")
                        if (rec != null) {
                            // RECORD: the window is the stream as of the word's
                            // own decision instant; the stitch is the console's
                            // light prefix walk, labelled as such.
                            val row = wordRowByKey[sel]
                            val alR = remember(sel) {
                                runCatching {
                                    // The table loads with the engine's first
                                    // session; a console opened straight from a
                                    // report (fresh process) loads it here. All
                                    // idempotent, none start a stream.
                                    val app = ctx.applicationContext
                                    val text = com.iqra.quran.ml.VoiceModel.of(rec.model).text
                                    if (!text.load { app.assets.open(it) }) return@runCatching null
                                    val exp = com.iqra.quran.ml.PhonemeMapper.expected(
                                        parts[0].toInt(), parts[1].toInt(), text)
                                    if (exp == null) null else {
                                        val wtMs = (row?.wt ?: 0).toLong()
                                        val heardSlice = rec.emissions
                                            .zip(rec.emMs)
                                            .filter { it.second <= wtMs }
                                            .map { it.first }
                                        val matched = BooleanArray(heardSlice.size)
                                        var ei = 0
                                        for (j in heardSlice.indices) {
                                            if (ei < exp.units.size && heardSlice[j] == exp.units[ei]) {
                                                matched[j] = true; ei++
                                            }
                                        }
                                        PracticeViewModel.AyahAlignment(
                                            exp.units, exp.unitWord, heardSlice,
                                            IntArray(heardSlice.size) { -1 },
                                            emptyList(), FloatArray(0),
                                        )
                                    }
                                }.getOrNull()
                            }
                            JudgementHeroRecord(
                                lcG, sel, row, alR,
                                hasAudio = wavFile != null,
                                hearPlaying = hearPlaying,
                                onHear = {
                                    row?.wt?.let { hearAround((it - 3000L).coerceAtLeast(0L)) }
                                },
                            )
                        } else {
                            val al = remember(sel, heard, scopeProgress) {
                                runCatching {
                                    vm.ayahAlignmentFor(parts[0].toInt(), parts[1].toInt())
                                }.getOrNull()
                            }
                            val wordIdx = parts.getOrNull(2)?.toIntOrNull() ?: 0
                            JudgementHero(lcG, sel, al, wordIdx)
                        }
                    }
                }
            }

            // ---- pulse: ring + trio + lanterns + counts ----
            item {
                ConsoleBand(lcG, stringResource(R.string.console_pulse_title), "scope and policy") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AccuracyRing(lcG, counts, Modifier.size(88.dp))
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            CoverageBar(lcG, stringResource(R.string.lens_next), policy.next, needs.first, true)
                            CoverageBar(lcG, stringResource(R.string.lens_here), policy.here, needs.second, false)
                            CoverageBar(lcG, stringResource(R.string.lens_back), policy.back, needs.third, true)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.lens_policy_note,
                            f("%.0f%%", needs.first * 100f),
                            f("%.0f%%", needs.third * 100f)),
                        fontSize = 10.sp, color = lcG.inkFaint,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Lantern(lcG, stringResource(R.string.lens_gate),
                            gateReason.ifEmpty { stringResource(R.string.lens_open) },
                            gateReason.isEmpty(), lcG.wordGood, lcG.wordBad)
                        Lantern(lcG, stringResource(R.string.lens_vad),
                            when (policy.vadSpeech) {
                                true -> stringResource(R.string.lens_speech)
                                false -> stringResource(R.string.lens_silence)
                                null -> stringResource(R.string.lens_idle)
                            },
                            policy.vadSpeech == true, lcG.wordGood, lcG.inkMuted)
                        Lantern(lcG, stringResource(R.string.lens_decoder),
                            decoderState.ifEmpty { stringResource(R.string.lens_idle) },
                            decoderState.isEmpty(), lcG.inkMuted, lcG.inkMuted)
                        Lantern(
                            lcG, stringResource(R.string.practice_wpm_short),
                            f("%.0f", wpm), recording, lcG.inkMuted, lcG.inkMuted,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    CountsRow(lcG, counts)
                }
            }

            // ---- breath + transcript ----
            item {
                ConsoleBand(lcG, stringResource(R.string.console_breath_title), "heard units") {
                    Row(
                        // Capped at the newest 48 units: this Row composed the
                        // whole retained emission stream on every recomposition.
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val tail = heard.units.takeLast(48)
                        tail.forEachIndexed { i, u ->
                            val newest = i == tail.lastIndex
                            Text(
                                u,
                                fontFamily = quranFont,
                                fontSize = 16.sp,
                                color = if (newest) lcG.goldBright else lcG.inkMuted.copy(alpha = 0.7f),
                                modifier = Modifier
                                    .background(
                                        if (newest) lcG.gold.copy(alpha = 0.12f) else Color.Transparent,
                                        RoundedCornerShape(8.dp),
                                    )
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                        if (heard.units.isEmpty()) {
                            Text(stringResource(R.string.console_heard_empty),
                                fontSize = 12.sp, color = lcG.inkFaint)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (rec != null) {
                        // RECORD: the raw tail is the record's own last units,
                        // and the transcript is every word the session landed,
                        // in recitation order.
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            rec.emissions.takeLast(24).forEach { u ->
                                Text(u, fontFamily = quranFont, fontSize = 16.sp,
                                    color = lcG.inkMuted.copy(alpha = 0.7f))
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            // The tail only: the whole standings list in one
                            // unwindowed Row recomposed every word on every
                            // tick, whether or not it was on screen.
                            rec.wordRows.takeLast(48).forEach { r ->
                                val st = runCatching { WordStatus.valueOf(r.st) }.getOrDefault(WordStatus.UNKNOWN)
                                Text(
                                    // the expected word, from the table when it can be
                                    vmTextOf(vm, r.key, st, wordsByAyah),
                                    fontFamily = quranFont,
                                    fontSize = 22.sp,
                                    color = when (st) {
                                        WordStatus.CORRECT -> lcG.ink
                                        WordStatus.WRONG -> lcG.wordBad
                                        else -> lcG.inkMuted.copy(alpha = 0.5f)
                                    },
                                )
                            }
                        }
                    } else {
                        val activeAyah = activeVerse
                        if (activeAyah != null && recording) {
                            val al = remember(activeAyah, heard, scopeProgress) {
                                runCatching { vm.ayahAlignmentFor(scopeSurah, activeAyah) }.getOrNull()
                            }
                            if (al != null) {
                                TranscriptRow(lcG, al)
                            } else {
                                EmptyNote(lcG, stringResource(R.string.console_heard_empty))
                            }
                        } else {
                            EmptyNote(lcG, stringResource(R.string.console_heard_empty))
                        }
                    }
                }
            }

            // ---- the night ----
            item {
                ConsoleBand(lcG, stringResource(R.string.console_night_title), nightSrc) {
                    var scrubT by remember { mutableLongStateOf(0L) }
                    var playing by remember { mutableStateOf(false) }
                    LaunchedEffect(playing) {
                        while (playing) {
                            scrubT = (scrubT + 700).coerceAtMost(night.spanMs)
                            if (scrubT >= night.spanMs && rec != null) playing = false
                            delay(250)
                        }
                    }
                    val viewT = if (scrubT in 1..(night.spanMs - 1)) scrubT else night.spanMs
                    NightCanvas(lcG, night, viewT, Modifier.fillMaxWidth().height(150.dp))
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { playing = !playing }, Modifier.size(48.dp)) {
                            Icon(
                                if (playing) Icons.Filled.Close else Icons.Filled.PlayArrow,
                                stringResource(R.string.live_resume),
                                tint = lcG.inkMuted,
                            )
                        }
                        Slider(
                            value = if (night.spanMs > 0) (viewT.toFloat() / night.spanMs) else 0f,
                            onValueChange = { scrubT = (it * night.spanMs).toLong() },
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            f("%.1f s", viewT / 1000f),
                            fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                            color = lcG.gold,
                        )
                    }
                    // The scrub-to-inspect loop: the verdict nearest the
                    // cursor, one tap from its own alignment.
                    // The stars nearest the cursor, by binary search over their
                    // decision instants (the timeline is appended in order, so
                    // the times are non-decreasing) instead of a full scan on
                    // every scrub tick.
                    val nearStar = remember(night.stars, viewT) {
                        val stars = night.stars
                        if (stars.isEmpty()) null else {
                            var lo = 0
                            var hi = stars.size
                            while (lo < hi) {
                                val mid = (lo + hi) ushr 1
                                if (stars[mid].first <= viewT) lo = mid + 1 else hi = mid
                            }
                            val after = lo.takeIf { it < stars.size }
                            val before = (lo - 1).takeIf { it >= 0 }
                            when {
                                before == null -> stars[after!!]
                                after == null -> stars[before]
                                else -> {
                                    val b = stars[before]
                                    val a = stars[after]
                                    if (viewT - b.first <= a.first - viewT) b else a
                                }
                            }
                        }
                    }
                    nearStar?.let { near ->
                        Spacer(Modifier.height(4.dp))
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
                                .background(lcG.surfaceHigh)
                                .clickable {
                                    selKey = near.third
                                    // The hero lives above the night; the tap
                                    // must land the reader on the answer.
                                    scrollScope.launch { listState.animateScrollToItem(2) }
                                }
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                when (near.second) {
                                    WordStatus.CORRECT -> "✓"
                                    WordStatus.WRONG -> "✕"
                                    else -> "؟"
                                },
                                fontSize = 12.sp,
                                color = when (near.second) {
                                    WordStatus.CORRECT -> lcG.wordGood
                                    WordStatus.WRONG -> lcG.wordBad
                                    else -> lcG.inkMuted
                                },
                            )
                            Text(near.third, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                                color = lcG.ink)
                            Text(
                                stringResource(R.string.console_show_alignment),
                                fontSize = 10.sp, color = lcG.accent,
                                modifier = Modifier.padding(start = 2.dp),
                            )
                        }
                    }
                    if (rec != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(stringResource(R.string.console_record_note),
                            fontSize = 10.sp, color = lcG.inkFaint)
                    }
                }
            }
        }
    }
}

// ---- hero ----

@Composable
private fun JudgementHero(
    c: IqraColors,
    key: String,
    al: PracticeViewModel.AyahAlignment?,
    wordIdx: Int,
) {
    if (al == null) {
        EmptyNote(c, stringResource(R.string.console_heard_empty))
        return
    }
    // The key's word index is 1-based; the table's wordOf and the mapper's
    // emitWord are 0-based.
    val wi = (wordIdx - 1).coerceAtLeast(0)
    val st = al.statuses.getOrElse(wi) { WordStatus.UNKNOWN }
    val cov = al.coverage.getOrElse(wi) { -1f }
    val ringC = when (st) {
        WordStatus.CORRECT -> c.wordGood
        WordStatus.WRONG -> c.wordBad
        else -> c.inkMuted
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val frac by animateFloatAsState(
            if (cov < 0f) 0.45f else cov.coerceIn(0f, 1f),
            tween(900), label = "seal",
        )
        Canvas(Modifier.size(74.dp)) {
            drawArc(Color.White.copy(alpha = 0.08f), 0f, 360f, false,
                style = Stroke(6f, cap = StrokeCap.Round))
            drawArc(ringC, 0f, 360f * frac, false,
                style = Stroke(6f, cap = StrokeCap.Round))
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(key, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = c.inkFaint)
            Spacer(Modifier.height(4.dp))
            Text(
                when (st) {
                    WordStatus.CORRECT -> "✓ " + stringResource(R.string.console_v_ok)
                    WordStatus.WRONG -> "✕ " + stringResource(R.string.console_v_bad)
                    else -> "؟ " + stringResource(R.string.console_v_unknown)
                },
                fontSize = 12.sp, fontWeight = FontWeight.Medium, color = ringC,
                modifier = Modifier.background(ringC.copy(alpha = 0.12f), RoundedCornerShape(9.dp))
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            )
            if (cov >= 0f) {
                Spacer(Modifier.height(3.dp))
                Text(
                    stringResource(R.string.console_units_share, f("%.0f", cov * 100f)),
                    fontSize = 10.sp, color = c.inkMuted,
                )
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    val lo = al.wordOf.indexOf(wi).takeIf { it >= 0 } ?: 0
    var hi = al.wordOf.size
    for (i in lo until al.wordOf.size) {
        if (al.wordOf[i] != wi) { hi = i; break }
    }
    val expUnits = al.expected.subList(lo, min(hi, al.wordOf.size))
    val heardIdx = al.emitWord.indices.filter { al.emitWord.getOrNull(it) == wi }
    val heardUnits = heardIdx.map { al.heard[it] }
    BeadRow(c, stringResource(R.string.console_expected), expUnits, c.ink, false)
    Spacer(Modifier.height(7.dp))
    BeadRow(c, stringResource(R.string.console_heard_lbl), heardUnits, c.inkMuted, true)
}

@Composable
private fun BeadRow(c: IqraColors, label: String, units: List<String>, tint: Color, muted: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label, fontSize = 10.sp, color = c.inkFaint,
            modifier = Modifier.width(66.dp),
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (units.isEmpty()) Text("—", fontSize = 16.sp, color = c.inkFaint)
            units.forEach { u ->
                Text(
                    u,
                    fontFamily = quranFont,
                    fontSize = 16.sp,
                    color = tint.copy(alpha = if (muted) 0.8f else 1f),
                    modifier = Modifier
                        .background(c.surfaceHigh, RoundedCornerShape(10.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

/**
 * The record-mode hero: expected units from the word-aligned table, the
 * heard tail as of the word's own decision instant, and the console's light
 * prefix stitch - labelled as an approximation, because the engine's own
 * traceback lives in the replay tools, not in the record.
 */
@Composable
private fun JudgementHeroRecord(
    c: IqraColors,
    key: String,
    row: com.iqra.quran.data.PracticeLog.Record.WordRow?,
    al: PracticeViewModel.AyahAlignment?,
    hasAudio: Boolean,
    hearPlaying: Boolean,
    onHear: () -> Unit,
) {
    if (al == null) {
        EmptyNote(c, stringResource(R.string.console_heard_empty))
        return
    }
    val st: WordStatus = if (row == null) WordStatus.UNKNOWN
    else runCatching { WordStatus.valueOf(row.st) }.getOrDefault(WordStatus.UNKNOWN)
    val ringC = when (st) {
        WordStatus.CORRECT -> c.wordGood
        WordStatus.WRONG -> c.wordBad
        else -> c.inkMuted
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val frac by animateFloatAsState(
            if (st == WordStatus.CORRECT) 1f else if (st == WordStatus.WRONG) 0.8f else 0.45f,
            tween(900), label = "sealR",
        )
        Canvas(Modifier.size(74.dp)) {
            drawArc(Color.White.copy(alpha = 0.08f), 0f, 360f, false,
                style = Stroke(6f, cap = StrokeCap.Round))
            drawArc(ringC, 0f, 360f * frac, false,
                style = Stroke(6f, cap = StrokeCap.Round))
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(key, fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = c.inkFaint)
            Spacer(Modifier.height(4.dp))
            Text(
                when (st) {
                    WordStatus.CORRECT -> "✓ " + stringResource(R.string.console_v_ok)
                    WordStatus.WRONG -> "✕ " + stringResource(R.string.console_v_bad)
                    else -> "؟ " + stringResource(R.string.console_v_unknown)
                },
                fontSize = 12.sp, fontWeight = FontWeight.Medium, color = ringC,
                modifier = Modifier.background(ringC.copy(alpha = 0.12f), RoundedCornerShape(9.dp))
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            )
            row?.wu?.let { wu ->
                Spacer(Modifier.height(3.dp))
                Text(
                    stringResource(R.string.console_blame_unit, if (wu == 0) 1 else 2),
                    fontSize = 10.sp, color = c.inkMuted,
                )
            }
            // The kind split, when the record carries it - the report's own
            // line, so both surfaces name the same mistake. Refuses a
            // zero-substitution split, which cannot belong to a WRONG verdict.
            val sub = row?.wsub ?: -1
            val miss = row?.wmiss ?: 0
            val units = row?.wunits ?: 0
            if (st == WordStatus.WRONG && sub > 0 && units > 0) {
                Spacer(Modifier.height(3.dp))
                Text(
                    if (miss > 0) stringResource(R.string.report_mistake_shape, sub, units, miss)
                    else stringResource(R.string.report_mistake_shape_clean, sub, units),
                    fontSize = 10.sp, color = c.inkMuted,
                )
            }
            row?.wt?.let { wt ->
                Spacer(Modifier.height(3.dp))
                Text(
                    stringResource(R.string.console_decided_at, wt / 1000f),
                    fontSize = 10.sp, color = c.gold,
                )
                if (hasAudio) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        if (hearPlaying) stringResource(R.string.console_hearing)
                        else stringResource(R.string.console_hear_around),
                        fontSize = 12.sp, color = c.accent,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp))
                            .background(c.accent.copy(alpha = 0.1f))
                            .clickable { onHear() }
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    // expected run: the word's own units via wordOf ownership (0-based)
    val wi = ((key.split(":").getOrNull(2)?.toIntOrNull() ?: 1) - 1).coerceAtLeast(0)
    val lo = al.wordOf.indexOf(wi).takeIf { it >= 0 } ?: 0
    var hi = al.wordOf.size
    for (i in lo until al.wordOf.size) {
        if (al.wordOf[i] != wi) { hi = i; break }
    }
    val expUnits = al.expected.subList(lo, min(hi, al.wordOf.size))
    // The heard neighbourhood: the record has no ayah window, so find the
    // word's own first unit in the stream (last occurrence) and show around
    // it - the sounds the word came out of, not the whole session's tail.
    val heardShown = if (expUnits.isEmpty() || al.heard.isEmpty()) al.heard.takeLast(8)
    else {
        val first = expUnits.first()
        val j = al.heard.indexOfLast { it == first }
        if (j < 0) al.heard.takeLast(8)
        else al.heard.subList(
            maxOf(0, j - 1),
            minOf(al.heard.size, j + expUnits.size + 1),
        )
    }
    BeadRow(c, stringResource(R.string.console_expected), expUnits, c.ink, false)
    Spacer(Modifier.height(7.dp))
    BeadRow(c, stringResource(R.string.console_heard_lbl), heardShown, c.inkMuted, true)
    Spacer(Modifier.height(6.dp))
    Text(stringResource(R.string.console_stitch_note), fontSize = 10.sp, color = c.inkFaint)
}

@Composable
private fun vmTextOf(vm: PracticeViewModel, key: String, st: WordStatus, wordsByAyahForRec: Map<Int, List<com.iqra.quran.data.MushafWord>>? = null): String {
    val p = key.split(":")
    val surah = p.getOrNull(0)?.toIntOrNull() ?: 0
    val ayah = p.getOrNull(1)?.toIntOrNull() ?: 0
    val wiv = p.getOrNull(2)?.toIntOrNull() ?: 0
    // Record mode supplies the already-grouped mushaf words (wordsByAyah); the
    // fallback loads the engine's list for the ayah, remembered per key. Keep
    // the remember call unconditional: this helper is @Composable, and a
    // branch around it would forget the value when the mode changes.
    val engineWords = remember(key, ayah, wordsByAyahForRec == null) {
        if (surah > 0 && ayah > 0 && wordsByAyahForRec == null)
            runCatching { vm.standWordsFor(ayah) }.getOrNull()
        else null
    }
    val text = when {
        surah <= 0 || ayah <= 0 || wiv <= 0 -> null
        wordsByAyahForRec != null -> wordsByAyahForRec[ayah]
            ?.firstOrNull { it.wordInVerse == wiv && it.surah == surah }?.text
        else -> engineWords?.firstOrNull { it.wordInVerse == wiv && it.surah == surah }?.text
    }
    return text ?: st.let { "…" }
}

// ---- transcript ----

@Composable
private fun TranscriptRow(c: IqraColors, al: PracticeViewModel.AyahAlignment) {
    val words = remember(al) {
        val byWord = LinkedHashMap<Int, StringBuilder>()
        al.expected.forEachIndexed { i, u ->
            val w = al.wordOf.getOrElse(i) { -1 }
            byWord.getOrPut(w) { StringBuilder() }.append(u)
        }
        byWord
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        words.forEach { (wi, sb) ->
            val st = al.statuses.getOrElse(wi) { WordStatus.UNKNOWN }
            Text(
                sb.toString(),
                fontFamily = quranFont,
                fontSize = 22.sp,
                color = when (st) {
                    WordStatus.CORRECT -> c.ink
                    WordStatus.WRONG -> c.wordBad
                    else -> c.inkMuted.copy(alpha = 0.5f)
                },
            )
        }
    }
}

// ---- meters ----

private data class ConsoleCounts(
    val correct: Int,
    val wrong: Int,
    val unknown: Int,
    val heard: Int,
    val words: Int,
) {
    val decided: Int get() = correct + wrong
}

@Composable
private fun AccuracyRing(c: IqraColors, counts: ConsoleCounts, size: Modifier) {
    val decided = counts.decided
    val frac = if (decided == 0) 0f else counts.correct.toFloat() / decided
    val anim by animateFloatAsState(frac, tween(900), label = "acc")
    Box(size, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val sw = 7f
            // The track has to read on the ivory ground too, so it is the
            // palette's high surface, not white.
            drawArc(c.surfaceHigh, 0f, 360f, false, style = Stroke(sw, cap = StrokeCap.Round))
            if (decided > 0) {
                drawArc(c.accent, 0f, 360f * anim, false, style = Stroke(sw, cap = StrokeCap.Round))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                // Nothing decided is not 0%: it is "no accuracy". The ring's
                // own explain string promises the dash.
                if (decided == 0) "—" else f("%.0f%%", frac * 100f),
                fontSize = 16.sp, color = c.ink, fontFamily = FontFamily.Monospace,
            )
            Text(stringResource(R.string.metric_accuracy), fontSize = 10.sp, color = c.inkFaint)
        }
    }
}

@Composable
private fun CoverageBar(c: IqraColors, label: String, coverage: Float, threshold: Float?, tick: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 10.sp, color = c.inkFaint, modifier = Modifier.width(52.dp))
        Box(Modifier.weight(1f).height(7.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                drawRoundRect(c.surfaceHigh, Offset.Zero, size, CornerRadius(3.5f, 3.5f))
                if (coverage >= 0f) {
                    drawRoundRect(
                        c.accent, Offset.Zero,
                        Size(size.width * coverage.coerceIn(0f, 1f), size.height),
                        CornerRadius(3.5f, 3.5f),
                    )
                }
                if (tick && threshold != null) {
                    drawRoundRect(
                        c.gold, Offset(size.width * threshold - 1f, -2f),
                        Size(2f, size.height + 4f), CornerRadius(1f, 1f),
                    )
                }
            }
        }
        Text(
            if (coverage < 0f) "—" else f("%.0f%%", coverage * 100f),
            fontSize = 10.sp, fontFamily = FontFamily.Monospace,
            color = if (threshold != null && coverage >= threshold) c.gold else c.ink,
            modifier = Modifier.width(38.dp),
        )
    }
}

@Composable
private fun Lantern(
    c: IqraColors, label: String, value: String, healthy: Boolean,
    good: Color, dim: Color, modifier: Modifier = Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(10.dp)
                .then(if (healthy) Modifier.border(2.dp, good.copy(alpha = 0.25f), CircleShape) else Modifier)
                .background(if (healthy) good else dim, CircleShape),
        )
        Spacer(Modifier.height(4.dp))
        Text(value, fontSize = 12.sp, color = c.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label, fontSize = 10.sp, color = c.inkFaint, maxLines = 1)
    }
}

@Composable
private fun CountsRow(c: IqraColors, counts: ConsoleCounts) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LensCount(c, "✓", "${counts.correct}", c.wordGood, Modifier.weight(1f))
        LensCount(c, "✕", "${counts.wrong}", c.wordBad, Modifier.weight(1f))
        LensCount(c, "؟", "${counts.unknown}", c.inkMuted, Modifier.weight(1f))
        LensCount(
            c, stringResource(R.string.lens_heard),
            "${counts.heard}/${counts.words}",
            c.ink, Modifier.weight(1.4f),
        )
    }
}

// ---- the night ----

/** Index just past the last entry whose time is <= [t]; lists are append-ordered. */
private inline fun <T> List<T>.prefixEnd(t: Long, timeOf: (T) -> Long): Int {
    var lo = 0
    var hi = size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (timeOf(this[mid]) <= t) lo = mid + 1 else hi = mid
    }
    return lo
}

@Composable
private fun NightCanvas(
    c: IqraColors,
    night: NightData,
    viewT: Long,
    modifier: Modifier = Modifier,
) {
    val env = night.env
    val span = night.spanMs.coerceAtLeast(1L)
    val groundBrush = remember(c.accent) {
        Brush.verticalGradient(
            0f to Color.Transparent,
            0.5f to c.accent.copy(alpha = 0.05f),
            1f to c.accent.copy(alpha = 0.12f),
        )
    }
    Canvas(modifier) {
        val h = size.height
        val w = size.width
        val xOf = { t: Long -> (t.toFloat() / span) * w }
        drawRect(
            groundBrush,
            topLeft = Offset(0f, h * 0.45f), size = Size(w, h * 0.55f),
        )
        // gate mist (live only; a record carries no gate history)
        night.mist?.let { mist ->
            var mistStart = -1L
            val end = mist.prefixEnd(viewT) { it.first }
            for (i in 0 until end) {
                val (t, closed) = mist[i]
                if (closed && mistStart < 0) mistStart = t
                if (!closed && mistStart >= 0) {
                    drawRect(
                        c.wordBad.copy(alpha = 0.07f),
                        topLeft = Offset(xOf(mistStart), 0f),
                        size = Size(xOf(t) - xOf(mistStart), h),
                    )
                    mistStart = -1L
                }
            }
        }
        // envelope wave up to viewT
        val envEnd = env.prefixEnd(viewT) { it.first }
        if (envEnd > 0) {
            val fill = androidx.compose.ui.graphics.Path()
            fill.moveTo(0f, h)
            for (i in 0 until envEnd) {
                val (t, lv) = env[i]
                fill.lineTo(xOf(t), h * 0.74f - lv * h * 0.3f)
            }
            fill.lineTo(xOf(env[envEnd - 1].first), h); fill.close()
            drawPath(fill, c.accent.copy(alpha = 0.14f))
            val crest = androidx.compose.ui.graphics.Path()
            for (i in 0 until envEnd) {
                val (t, lv) = env[i]
                val p = Offset(xOf(t), h * 0.74f - lv * h * 0.3f)
                if (i == 0) crest.moveTo(p.x, p.y) else crest.lineTo(p.x, p.y)
            }
            drawPath(crest, c.accent.copy(alpha = 0.5f), style = Stroke(1.5f))
        }
        // lock path (live only; the record carries no frame walk)
        night.walk?.let { walk ->
            val end = walk.prefixEnd(viewT) { it.first }
            val maxAyah = night.maxAyah.coerceAtLeast(1)
            var prev: Offset? = null
            for (i in 0 until end) {
                val (t, ayah) = walk[i]
                val p = Offset(xOf(t), h * 0.5f - (ayah.toFloat() / maxAyah) * h * 0.26f)
                prev?.let { drawLine(c.gold.copy(alpha = 0.4f), it, p, strokeWidth = 1.2f) }
                drawCircle(c.gold.copy(alpha = 0.7f), 1.8f, p)
                prev = p
            }
        }
        // verdict stars
        night.stars.forEach { (at, status, _) ->
            if (at > viewT) return@forEach
            val x = xOf(at)
            val y = h * 0.24f
            drawCircle(
                when (status) {
                    WordStatus.CORRECT -> c.goldBright.copy(alpha = 0.9f)
                    WordStatus.WRONG -> c.wordBad
                    else -> c.inkMuted.copy(alpha = 0.6f)
                },
                if (status == WordStatus.WRONG) 3.4f else 2f,
                Offset(x, y),
            )
        }
        // now cursor
        val nx = xOf(viewT)
        drawLine(c.goldBright.copy(alpha = 0.8f), Offset(nx, 0f), Offset(nx, h), strokeWidth = 1f)
        drawCircle(c.goldBright, 3f, Offset(nx, h * 0.74f))
    }
}

// ---- furniture ----

@Composable
private fun ConsoleBand(c: IqraColors, title: String, src: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(IqraShape.card).background(c.surface).padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, fontSize = 10.sp, color = c.inkFaint)
            Text(src, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = c.inkFaint.copy(alpha = 0.6f))
        }
        Spacer(Modifier.height(9.dp))
        content()
    }
}

@Composable
private fun EmptyNote(c: IqraColors, text: String) {
    Text(text, fontSize = 12.sp, color = c.inkFaint)
}

@Composable
private fun LegendRow(c: IqraColors) {
    Spacer(Modifier.height(6.dp))
    Text(stringResource(R.string.console_legend), fontSize = 10.sp, color = c.inkFaint)
}

@Composable
private fun BreathingDot(c: IqraColors, active: Boolean) {
    val a by animateFloatAsState(if (active) 1f else 0.35f, tween(600), label = "dot")
    Box(
        Modifier
            .size(11.dp)
            .graphicsLayer { alpha = a }
            .background(
                if (active) c.accent else c.inkMuted,
                CircleShape,
            )
            .border(2.dp, if (active) c.accentSoft else Color.Transparent, CircleShape),
    )
}
