package com.iqra.quran.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.res.stringResource
import com.iqra.quran.R
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.iqra.quran.ui.theme.IqraShape
import androidx.compose.foundation.border
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqra.quran.data.PracticeLog
import com.iqra.quran.data.QuranData
import com.iqra.quran.ml.slips
import com.iqra.quran.ui.theme.AccuracyRing
import com.iqra.quran.ui.theme.AyahStrip
import com.iqra.quran.ui.theme.CompareBars
import com.iqra.quran.ui.theme.IqraColors
import com.iqra.quran.ui.theme.LocalIqraColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * One session, in full.
 *
 * Most of this screen could not be drawn before, which is worth stating because it
 * is the reason the data layer was reworked:
 *
 *  - `Record` kept only `frames.length()` from the frame ring and discarded every
 *    timestamp, so there was no pace, no consistency and nothing to plot.
 *  - `ayahStatus` was collapsed into four session totals and the `surah:ayah` key
 *    thrown away, so a flawless session and one with three bad ayat in a row
 *    produced identical numbers. [AyahStrip] needs that key, so the parser now
 *    keeps it.
 *  - `words` holds every verdict, and [PracticeLog.Record.missed] only the wrong
 *    ones. "Words that slipped" has listed the words said right, and later the
 *    words not heard; neither is a slip.
 *
 * UNKNOWN is reported separately everywhere it appears, and never counted against
 * the reciter. A word the model failed to produce a phoneme for is a fact about the
 * model.
 */
@Composable
fun SessionReportScreen(
    data: QuranData,
    recordName: String,
    onOpenObserver: () -> Unit,
    onOpenConsole: () -> Unit = {},
    onBack: () -> Unit,
) {
    val c = LocalIqraColors.current
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var rec by remember { mutableStateOf<PracticeLog.Record?>(null) }
    // The route name is part of the loading identity. A Boolean alone lets the
    // previous record's header remain visible while another record is read.
    var loadedName by remember { mutableStateOf<String?>(null) }
    // ayah -> consecutive clean sessions across the durable history, read
    // beside the record so the report can name the ayat that have consolidated
    // and those still counting. See PracticeShares.cleanPasses.
    var streaks by remember { mutableStateOf(emptyMap<String, Int>()) }
    // The Recognition "diagnostics" switch promises to show engine state in the
    // report; make it true by default there. A pref that nothing reads is a
    // silent no-op, and the report is the promised place for it.
    var showDetail by remember { mutableStateOf(ReaderPrefs.diagnostics(ctx)) }
    var copied by remember { mutableStateOf(false) }

    // The session's own audio, when the record names it and the WAV is still
    // on this device. One player for the whole screen - two rows sounding at
    // once would be noise, not review. `hear` plays a window of the WAV whose
    // position is computed from the record's own clock: the WAV's first
    // sample sits at `audioStartMs`, so record-time t sounds at
    // t - (audioStartMs - startedAt) into the file.
    val wavFile = remember(rec) {
        val f = rec?.audioFile?.let { File(ctx.filesDir, "sessions/$it") }
        if (f != null && f.isFile) f else null
    }
    val player = remember { android.media.MediaPlayer() }
    var playingKey by remember { mutableStateOf<String?>(null) }
    var sessionPaused by remember { mutableStateOf(false) }
    var sessionSpeed by remember { mutableStateOf(1f) }
    var sessionVolume by remember { mutableStateOf(1f) }
    var sessionMuted by remember { mutableStateOf(false) }
    var sessionLoop by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val hear: (String, Int, Int) -> Unit = hear@{ key, startMs, durMs ->
        // Only one-shot word clips toggle. Full-session transport uses the
        // explicit pause/stop/seek API below; it must not die at end of WAV.
        if (playingKey == key && key != "session") {
            runCatching { player.stop() }
            playingKey = null
            return@hear
        }
        val f = wavFile ?: return@hear
        val maxMs = ((rec?.audioSamples ?: 0L) / 16L).toInt()
        scope.launch(Dispatchers.IO) {
            runCatching {
                player.reset()
                player.setDataSource(f.absolutePath)
                player.prepare()
                player.seekTo(startMs.coerceIn(0, maxMs.coerceAtLeast(0)))
                applyPlayerSettings(player, sessionSpeed, if (sessionMuted) 0f else sessionVolume, sessionLoop)
                sessionPaused = false
                player.start()
            }.onSuccess {
                playingKey = key
                if (key != "session") {
                    delay(durMs.toLong())
                    if (playingKey == key) {
                        runCatching { player.stop() }
                        playingKey = null
                    }
                }
            }.onFailure {
                playingKey = null
                sessionPaused = false
            }
        }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }
    // The dashboard's live position, polled only while the whole session
    // plays. A clip ("hear it") does not move the session scrubber: it is a
    // window into the middle of the recording, not the transport.
    var sessionPosMs by remember { mutableStateOf(0) }
    LaunchedEffect(playingKey, sessionPaused) {
        if (playingKey == "session" && !sessionPaused) {
            while (isActive) {
                sessionPosMs = runCatching { player.currentPosition }.getOrDefault(sessionPosMs)
                delay(200)
            }
        }
    }
    val sessionDurMs = ((rec?.audioSamples ?: 0L) / 16L).toInt()
    // Separate full-page session sound dashboard, not a small card inside the
    // long report. `remember`, not `rememberSaveable`.
    var showAudio by remember { mutableStateOf(false) }

    LaunchedEffect(recordName) {
        // A route change is a new report, not a continuation of the old
        // report's audio dashboard. Do not carry its open page, clip selection
        // or transport position into the new record. On process recreation
        // loadedName is null and the non-saveable audio state is fresh anyway.
        if (loadedName != null && loadedName != recordName) {
            showAudio = false
            playingKey = null
            sessionPaused = false
            sessionPosMs = 0
            copied = false
        }
        rec = null
        streaks = emptyMap()
        loadedName = null
        val pair = withContext(Dispatchers.IO) {
            // The words are named from the mushaf's own index; see ayahWords.
            com.iqra.quran.data.Mushaf.load(ctx)
            PracticeLog.record(ctx, recordName) to PracticeLog.cleanPasses(ctx)
        }
        rec = pair.first
        streaks = pair.second
        loadedName = recordName
    }
    val loaded = loadedName == recordName

    // Scrub from the dashboard: seek the running transport, or start one from
    // the chosen moment - a control that does nothing when stopped is a lie.
    val seekSession: (Int) -> Unit = { ms ->
        val target = ms.coerceIn(0, sessionDurMs)
        sessionPosMs = target
        if (playingKey == "session") {
            runCatching { player.seekTo(target) }
        } else {
            hear("session", target, (sessionDurMs - target).coerceAtLeast(0) + 500)
        }
    }

    fun toggleSessionPause() {
        if (playingKey != "session") {
            seekSession(sessionPosMs.coerceIn(0, sessionDurMs))
            return
        }
        sessionPosMs = runCatching { player.currentPosition }.getOrDefault(sessionPosMs)
        if (sessionPaused) {
            runCatching { player.start() }
            sessionPaused = false
        } else {
            runCatching { player.pause() }
            sessionPaused = true
        }
    }

    fun stopSession() {
        runCatching { player.stop() }
        playingKey = null
        sessionPaused = false
        sessionPosMs = 0
    }

    fun setSessionSpeed(v: Float) {
        sessionSpeed = v
        applyPlayerSettings(player, sessionSpeed, if (sessionMuted) 0f else sessionVolume, sessionLoop)
    }

    fun setSessionVolume(v: Float) {
        sessionVolume = v.coerceIn(0f, 1f)
        sessionMuted = false
        applyPlayerSettings(player, sessionSpeed, sessionVolume, sessionLoop)
    }

    fun toggleSessionMute() {
        sessionMuted = !sessionMuted
        applyPlayerSettings(player, sessionSpeed, if (sessionMuted) 0f else sessionVolume, sessionLoop)
    }

    fun toggleSessionLoop() {
        sessionLoop = !sessionLoop
        applyPlayerSettings(player, sessionSpeed, if (sessionMuted) 0f else sessionVolume, sessionLoop)
    }

    Scaffold(
        containerColor = c.ground,
        topBar = {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = c.inkMuted)
                }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.report_title), fontSize = 17.sp, color = c.ink,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    val r0 = if (loaded) rec else null
                    if (r0 != null) {
                        val pos = r0.safePosition
                        Text(
                            pos?.let {
                                val nm = data.surahInfo(it.first)?.displayName(LocalConfiguration.current)
                                    ?: stringResource(R.string.report_surah_fallback, n(it.first))
                                stringResource(R.string.report_position, nm, n(it.second))
                            } ?: stringResource(R.string.report_spanned_boundary),
                            fontSize = 11.sp, color = c.inkFaint,
                        )
                    }
                }
            }
        },
    ) { pad ->
        val r = if (loaded) rec else null
        if (showAudio && r != null && r.audioFile != null) {
            SessionAudioDashboardScreen(
                r = r,
                data = data,
                c = c,
                wavFile = wavFile,
                playingKey = playingKey,
                hear = hear,
                sessionPosMs = sessionPosMs,
                sessionDurMs = sessionDurMs,
                seekSession = seekSession,
                onBack = { showAudio = false },
                onOpenConsole = onOpenConsole,
                isPaused = sessionPaused,
                isPlaying = playingKey == "session" && !sessionPaused,
                speed = sessionSpeed,
                volume = sessionVolume,
                muted = sessionMuted,
                loop = sessionLoop,
                onTogglePause = ::toggleSessionPause,
                onStop = ::stopSession,
                onSetSpeed = ::setSessionSpeed,
                onSetVolume = ::setSessionVolume,
                onToggleMute = ::toggleSessionMute,
                onToggleLoop = ::toggleSessionLoop,
                modifier = Modifier.padding(pad),
            )
            return@Scaffold
        }
        when {
            !loaded -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text(stringResource(R.string.report_loading), color = c.inkFaint, fontSize = 13.sp)
            }

            r == null -> Box(Modifier.fillMaxSize().padding(36.dp), Alignment.Center) {
                Text(
                    stringResource(R.string.report_gone),
                    color = c.inkMuted, fontSize = 13.sp, textAlign = TextAlign.Center,
                )
            }

            else -> LazyColumn(
                Modifier.fillMaxSize().padding(pad),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item { VerdictCard(r, c) }
                item { AyahTraceCard(r, data, c, wavFile != null, playingKey, hear, onOpenConsole) }
                // Full session-sound dashboard. Keep the long report short;
                // audio + recitation log move to their own page.
                if (r.audioFile != null) {
                    item {
                        Panel(c, onClick = { showAudio = true }) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.report_audio_title),
                                    fontSize = 13.sp, color = c.ink,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(stringResource(R.string.report_open), color = c.accent, fontSize = 14.sp)
                            }
                        }
                    }
                }
                if (r.frames > 0 || r.wordRows.any { it.wt != null }) {
                    item { ObserverCard(c, onOpenObserver) }
                    item { ConsoleCard(c, onOpenConsole) }
                }
                if (r.perAyah.isNotEmpty()) item { AyahCard(r, c, streaks) }
                item { BreakdownCard(r, c) }
                item { MissesCard(r, data, c) }
                if (r.v >= 2 && r.wordRows.any { it.st == "WRONG" && it.wu != null }) {
                    item { BlameBandsCard(r, c) }
                }
                if (r.wordRows.isNotEmpty()) item { RecitationLogCard(r, data, c, wavFile != null, playingKey, hear, onOpenConsole) }
                item {
                    Panel(c) {
                        TextButton(onClick = {
                            clip.setText(AnnotatedString(reportText(r, data)))
                            copied = true
                        }) {
                            Text(
                                if (copied) stringResource(R.string.report_copied)
                                else stringResource(R.string.report_copy_summary),
                                color = c.accent, fontSize = 14.sp,
                            )
                        }
                    }
                }
                item {
                    Panel(c) {
                        Row(
                            Modifier.fillMaxWidth().clickable { showDetail = !showDetail },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                stringResource(R.string.report_engine_detail),
                                fontSize = 11.sp, color = c.inkMuted,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (showDetail) stringResource(R.string.report_hide)
                                else stringResource(R.string.report_show),
                                fontSize = 11.sp, color = c.accent,
                            )
                        }
                        if (showDetail) {
                            Spacer(Modifier.height(10.dp))
                            DetailLine(
                                c, stringResource(R.string.report_detail_ended),
                                if (r.ended) stringResource(R.string.report_yes)
                                else stringResource(R.string.report_no_ended_early),
                            )
                            DetailLine(c, stringResource(R.string.report_detail_reason), r.reason.ifEmpty { "-" })
                            DetailLine(c, stringResource(R.string.report_detail_advances), "${r.moves}")
                            DetailLine(c, stringResource(R.string.report_detail_reversals), "${r.reversals}")
                            DetailLine(c, stringResource(R.string.report_detail_polls), "${r.evaluations}")
                            DetailLine(c, stringResource(R.string.report_detail_unjudgeable), "${r.unjudgeable}")
                            // The failure that presents as silence. Every one of
                            // these words renders UNKNOWN - muted, no highlight -
                            // which looks exactly like a word the reciter has not
                            // reached. Saying so is the whole point of the panel.
                            if (r.noWindowWords > 0) {
                                DetailLine(
                                    c,
                                    stringResource(R.string.report_detail_no_window),
                                    stringResource(
                                        R.string.report_no_window_value,
                                        r.noWindowWords, r.emptyWindows,
                                    ),
                                )
                            }
                            DetailLine(c, stringResource(R.string.report_detail_frames), "${r.frames}")
                            // Two different numbers, deliberately not merged:
                            // `recorded` is every word the engine gave a status
                            // to (including "no verdict"), `judged` is how many it
                            // actually decided. Labelling the first as "judged"
                            // is what made a session that tested nothing report a
                            // large score.
                            DetailLine(c, stringResource(R.string.report_detail_recorded), "${r.recorded}")
                            DetailLine(c, stringResource(R.string.report_stat_decided), "${r.judged}")
                            // An advisory is the engine saying "I noticed this but
                            // cannot judge it" - information for the reciter, never
                            // an accusation, so it lists apart from the score.
                            //
                            // OFF hides them here too. QUIET and IN_FLOW differ
                            // only in whether the mushaf also shows a mark; a
                            // value of this enum that behaved the same as
                            // another would be a switch that does nothing.
                            val showNotes = ReaderPrefs.advisoryDisplay(ctx) !=
                                ReaderPrefs.AdvisoryDisplay.OFF
                            if (showNotes && r.advisories.isNotEmpty()) {
                                val byKind = r.advisories.groupingBy { it.kind }.eachCount()
                                byKind.keys.sorted().forEach { kind ->
                                    val n = r.advisories.filter { it.kind == kind }.sumOf { it.count }
                                    val label = AdvisoryKind.entries.firstOrNull { it.name == kind }
                                        ?.let { stringResource(it.labelRes) } ?: kind
                                    DetailLine(c, label, "$n")
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(R.string.report_audio_polls_note),
                                fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The door to the observer seat.
 *
 * Separate from the report's own cards because it is a different mode of
 * reading the same record: the cards answer "how did it go", the observer
 * replays "what happened, in order, at what time".
 */
@Composable
private fun ObserverCard(c: IqraColors, onOpen: () -> Unit) {
    Panel(c, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.report_watch_again), fontSize = 13.sp, color = c.ink,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
                Text(
                    stringResource(R.string.report_watch_again_blurb),
                    fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
                )
            }
            Text(stringResource(R.string.report_open), color = c.accent, fontSize = 14.sp)
        }
    }
}

/**
 * The session console, reached where the session just ended: the scrubbed
 * night, the alignment of any word, the session's own timeline - over THIS
 * record's data while it is still the freshest thing on the screen. Back
 * from the console returns here.
 */
@Composable
private fun ConsoleCard(c: IqraColors, onOpen: () -> Unit) {
    Panel(c, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.console_report_card), fontSize = 13.sp, color = c.ink,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
                Text(
                    stringResource(R.string.console_report_card_blurb),
                    fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
                )
            }
            Text(stringResource(R.string.report_open), color = c.accent, fontSize = 14.sp)
        }
    }
}

@Composable
private fun DetailLine(c: IqraColors, k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(k, fontSize = 11.sp, color = c.inkFaint, modifier = Modifier.weight(1f))
        Text(v, fontSize = 11.sp, color = c.inkMuted, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun Panel(c: IqraColors, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    // A non-door panel must look exactly as it did before doors existed, so
    // the clickable overload is only taken when there is somewhere to go.
    if (onClick == null) {
        Card(
            shape = IqraShape.card,
            colors = CardDefaults.cardColors(containerColor = c.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) { content() }
        }
    } else {
        Card(
            onClick = onClick,
            shape = IqraShape.card,
            colors = CardDefaults.cardColors(containerColor = c.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) { content() }
        }
    }
}

/**
 * The headline number, chosen by the reader.
 *
 * The metric is a setting because no single figure is honest for everyone. A
 * session where the engine judged nothing is not a 0% session and not a 100%
 * one, and which of those it looks like depends entirely on the denominator:
 * counting SKIPPED as judged made an untested session report a large score; as a
 * fraction of CORRECT it reads as total failure. Both are wrong in opposite
 * directions, which is the tell that the choice belongs to the reader.
 *
 * Null is always rendered "—", never 0%, because an empty numerator and a failed
 * test are different events.
 */
@Composable
private fun VerdictCard(r: PracticeLog.Record, c: IqraColors) {
    val ctx = LocalContext.current
    val tick by ReaderPrefs.tick.collectAsStateWithLifecycle()
    val metric = remember(tick) { ReaderPrefs.metric(ctx) }

    // The words in the scope, summed from each ayah's own word count where the
    // record carries one. Derived from the record rather than passed in, so a
    // report read months later still knows what it was a report OF.
    //
    // `getOrNull(4)`, not `[4]`: parseRecord builds every per-ayah entry as
    // IntArray(4) - [correct, wrong, skipped, unknown] - so a subscript here
    // throws and takes the entire report down with it, on every record written
    // so far. A sum of zero therefore means "this record does not say", which is
    // not the same claim as "a scope of zero words"; `judgedLine` prints the
    // bare count in that case rather than an invented denominator.
    val scopeWords = remember(r.perAyah) { r.perAyah.values.sumOf { it.getOrNull(4) ?: 0 } }
    val judgedLine = if (scopeWords > 0) stringResource(R.string.report_judged_of, n(r.judged), n(scopeWords)) else "${r.judged}"

    val reached = r.judged + r.unknown
    val coverage = if (reached > 0) r.judged.toFloat() / reached else null
    val headlineValue: String
    val headlineLabel: String
    val headlineFraction: Float?
    when (metric) {
        ReaderPrefs.Metric.ACCURACY -> {
            headlineValue = r.accuracy?.let { pct1(it) } ?: "—"
            headlineLabel = stringResource(R.string.report_metric_accuracy)
            headlineFraction = r.accuracy
        }
        ReaderPrefs.Metric.COVERAGE -> {
            headlineValue = coverage?.let { pct1(it) } ?: "—"
            headlineLabel = stringResource(R.string.report_metric_coverage)
            headlineFraction = coverage
        }
        ReaderPrefs.Metric.DECIDED -> {
            headlineValue = judgedLine
            headlineLabel = stringResource(R.string.report_stat_decided)
            headlineFraction = null
        }
        ReaderPrefs.Metric.NET -> {
            headlineValue = "${r.correct} / ${r.wrong}"
            headlineLabel = stringResource(R.string.report_metric_net)
            headlineFraction = null
        }
    }

    Panel(c) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // A ring is a fraction, so it only ever carries one. DECIDED and NET
            // have no fraction to draw, and putting their bare counts inside the
            // dial claimed a score the session never earned: "23" in a
            // percentage ring reads as 23%. Those metrics draw an empty
            // decorative ring and put the number in the column beside it, where
            // its unit is stated rather than implied.
            AccuracyRing(
                fraction = headlineFraction,
                accent = c.accent,
                track = c.chartEmpty,
                caption = headlineFraction?.let { "$headlineValue%" },
                captionColor = c.ink,
                accentColor = c.ink,
            )
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                // The headline is named exactly once. It used to be printed as a
                // label above a Stat that repeated the same words below it, so the
                // DECIDED metric read "words decided" twice in a row. With a
                // fraction the ring already shows the number and the column only
                // names it; without one the pair moves down here.
                if (headlineFraction != null) {
                    Text(headlineLabel, fontSize = 11.sp, color = c.inkMuted)
                } else {
                    Stat(c.ink, headlineValue, headlineLabel)
                }
                Spacer(Modifier.height(10.dp))
                // The denominator, finally. "23 words decided" answers nothing on
                // its own - 23 out of a 29-word surah is a good session and 23 out
                // of a 600-word one is barely started, and the report could not tell
                // those apart. `scopeWords` is the scope the session was chosen for,
                // and is omitted rather than faked when the record does not carry it.
                if (metric != ReaderPrefs.Metric.DECIDED) {
                    Stat(c.ink, judgedLine, stringResource(R.string.report_stat_decided))
                    Spacer(Modifier.height(10.dp))
                }
                Stat(c.ink, r.durationSec?.let { formatSecs(it) } ?: "—",
                    stringResource(R.string.report_stat_duration))
                Spacer(Modifier.height(10.dp))
                Stat(
                    c.gold,
                    if (r.wpm > 1.0 && r.judged > 0) java.lang.String.format(java.util.Locale.US, "%.0f", r.wpm) else "—",
                    stringResource(R.string.report_stat_wpm),
                )
            }
        }
        val full = r.accuracyWithUnknown
        val acc0 = r.accuracy
        // Only where there is an accuracy to revise. Without one there is nothing
        // to say about unheard words, and "accuracy is —" is not a sentence.
        // pct1 carries no unit, so the percent sign is spelled out here: the
        // sentence used to close on a bare "72.4.", which reads as a count.
        if (acc0 != null && full != null && acc0 - full > 0.005f) {
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.report_unheard_note, n(r.unknown), "${pct1(full)}"),
                fontSize = 12.sp, lineHeight = 17.sp, color = c.inkMuted,
            )
        }
        // The session's silent counts, as plain figures among the other
        // figures - letters of the verified reading, and ayat fully decided.
        // Their basis lives in the record's documentation, not on this screen.
        if (r.letters != null || r.ayatDone != null) {
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
            Spacer(Modifier.height(12.dp))
            if (r.letters != null) {
                Text(
                    stringResource(R.string.report_letters_note, n(r.letters)),
                    fontSize = 12.sp, lineHeight = 17.sp, color = c.inkMuted,
                )
            }
            if (r.ayatDone != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.report_ayat_done_note, n(r.ayatDone.toLong())),
                    fontSize = 12.sp, lineHeight = 17.sp, color = c.inkMuted,
                )
            }
        }
    }
}

/**
 * The consolidation read: per "surah:ayah", how many times the lock VISITED
 * (a maximal run of frames on the same surah and ayah = one pass) and whether
 * the LAST pass was clean (every word judged inside that pass's window was
 * CORRECT). Computed at read time from the record's own frame ring and word
 * rows - the record has carried both since build 300; older records simply have
 * no pass data and the card keeps its counts alone. Nothing here accuses.
 *
 * Two fields the first version dropped matter:
 *
 *  * the frame row carries `s` because ayah numbers repeat across a handoff.
 *    Splitting on `lock` alone joined 2:1 and 3:1 into one "visit" when the
 *    surah changed but the ayah number did not.
 *  * a word row's `wa` is when an acquittal turned it green; `wt` is when it
 *    was first accused. Dating the row by `wt` put the green word in the pass
 *    that charged it, so the pass that actually fixed it read as the dirty one.
 *
 * A repeat of the same ayah without a lock move is still one span: the frame
 * ring has no pass event. The counts stay honest about what the record knows.
 */
private data class AyahPasses(val visits: Int, val lastClean: Boolean)

private fun ayahPasses(r: PracticeLog.Record): Map<String, AyahPasses> {
    if (r.frameRows.isEmpty()) return emptyMap()
    // A span is a maximal run of frames on the same position. Old records have
    // no `s`, so the key is empty and the split stays lock-only.
    val spans = ArrayList<Triple<Long, Long, String>>() // tStart, tEnd, key
    var curStart = -1L
    var curSurah = -1
    var curLock = -1
    r.frameRows.forEach { f ->
        val surahChanged = f.surah > 0 && f.surah != curSurah
        if (f.lock != curLock || surahChanged) {
            if (curLock > 0 && curStart >= 0) {
                spans.add(Triple(curStart, f.tMs,
                    if (curSurah > 0) "$curSurah:$curLock" else ""))
            }
            curSurah = f.surah
            curLock = f.lock
            curStart = f.tMs
        }
    }
    if (curLock > 0 && curStart >= 0) {
        spans.add(Triple(curStart, r.frameRows.last().tMs,
            if (curSurah > 0) "$curSurah:$curLock" else ""))
    }
    val out = HashMap<String, AyahPasses>()
    spans.forEach { (t0, t1, knownKey) ->
        // the span's ayah: known from the frame's own surah, else the most
        // common key among words decided inside it (old records)
        val inside = HashMap<String, Int>()
        var allCorrect = true
        var insideAny = false
        r.wordRows.forEach { w ->
            val key = w.key.substringBefore(':') + ":" + w.key.substringAfter(':').substringBefore(':')
            // A known span speaks only for its own ayah. An ahead-word judged
            // while the lock stood here belongs to the NEXT ayah's pass; letting
            // it through dirty the wrong one.
            if (knownKey.isNotEmpty() && key != knownKey) return@forEach
            val t = w.wa ?: w.wt ?: return@forEach
            if (t >= t0 - 500 && t <= t1 + 500) {
                inside[key] = (inside[key] ?: 0) + 1
                insideAny = true
                if (w.st != "CORRECT") allCorrect = false
            }
        }
        val ayahKey = knownKey.ifEmpty {
            inside.maxByOrNull { it.value }?.key ?: return@forEach
        }
        val prev = out[ayahKey]
        // A visit with no word judged inside it is not clean evidence; it is
        // no evidence. Calling it clean prints a datum the record does not hold.
        out[ayahKey] = AyahPasses((prev?.visits ?: 0) + 1, insideAny && allCorrect)
    }
    // visits recorded; the caller reads lastClean from the LAST span attributed
    return out
}

/**
 * The ayah-by-ayah card: this session's verdicts per ayah, the record's own
 * within-session passes when the frame ring carries them, and [streaks] -
 * the cross-session clean count from the durable history. Three layers, one
 * honesty rule: none of them is a verdict, and none of them counts silence.
 */
@Composable
private fun AyahCard(r: PracticeLog.Record, c: IqraColors, streaks: Map<String, Int>) {
    // In recitation order, one outcome per ayah: the ayah's WORST verdict, because a
    // single mistake inside a mostly-correct ayah is the thing worth seeing.
    // Sort by surah FIRST, then ayah. The key is "surah:ayah", and a session
    // that spanned a handoff legitimately holds both 2:286 and 3:1 - sorting on
    // the substring after the colon alone put 3:1 between 2:1 and 2:2 and drew
    // the strip out of recitation order. The header next door already detects
    // the handoff; the strip has to agree with it.
    val entries = r.perAyah.entries.sortedWith(
        compareBy({ it.key.substringBefore(':').toIntOrNull() ?: 0 },
                  { it.key.substringAfter(':').toIntOrNull() ?: 0 })
    )
    val outcomes = entries.map { (_, v) ->
        when {
            v[1] > 0 -> 1
            v[3] > 0 && v[0] == 0 && v[1] == 0 && v[2] == 0 -> 2
            v[2] > 0 -> 2
            else -> 0
        }
    }
    Panel(c) {
        Text(stringResource(R.string.report_ayah_by_ayah), fontSize = 11.sp, color = c.inkMuted)
        Spacer(Modifier.height(12.dp))
        AyahStrip(
            outcomes = outcomes,
            good = c.wordGood,
            bad = c.chartBad,
            unknown = c.wordUnknown,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Legend(c, c.wordGood, stringResource(R.string.report_legend_clean), outcomes.count { it == 0 })
        Legend(c, c.chartBad, stringResource(R.string.report_legend_wrong), outcomes.count { it == 1 })
        Legend(c, c.wordUnknown, stringResource(R.string.report_legend_unheard), outcomes.count { it == 2 })
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
        Spacer(Modifier.height(10.dp))
        // The consolidation read, when the record carries the frame ring:
        // how many times the lock visited each ayah, and whether the last
        // visit was clean - the memoriser's own signal, read from the record,
        // never a verdict and never counted in the score.
        val passes = remember(r) { ayahPasses(r) }
        entries.forEach { (key, v) ->
            val ayah = key.substringAfter(':').toIntOrNull() ?: 0
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Text(stringResource(R.string.report_ayah_n, n(ayah)), fontSize = 11.sp, color = c.inkMuted,
                    modifier = Modifier.width(64.dp))
                Counts(c, v)
            }
            passes[key]?.let { p ->
                Text(
                    if (p.lastClean) stringResource(R.string.report_pass_clean, p.visits)
                    else stringResource(R.string.report_pass_dirty, p.visits),
                    fontSize = 10.sp, color = c.inkFaint,
                    modifier = Modifier.padding(start = 64.dp, top = 1.dp),
                )
            }
            // Across sessions, not within this one: consecutive sessions that
            // reached this ayah with a word of it decided right and none
            // wrong. Zero says nothing - the row's own counts already carry
            // this session's outcome. Consolidated at three, in gold: the
            // memoriser's own line, never a score.
            val streak = streaks[key] ?: 0
            if (streak > 0) {
                val held = streak >= com.iqra.quran.data.PracticeShares.CONSOLIDATED_AFTER
                Text(
                    if (held) stringResource(R.string.report_consolidated, streak)
                    else stringResource(R.string.report_clean_streak, streak),
                    fontSize = 10.sp, color = if (held) c.gold else c.inkFaint,
                    modifier = Modifier.padding(start = 64.dp, top = 1.dp),
                )
            }
        }
    }
}

@Composable
private fun Legend(c: IqraColors, colour: Color, label: String, n: Int) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(9.dp).height(9.dp).clip(RoundedCornerShape(3.dp)).background(colour))
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 11.sp, color = c.inkMuted, modifier = Modifier.weight(1f))
        Text("$n", fontSize = 11.sp, color = c.inkFaint, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun Counts(c: IqraColors, v: IntArray) {
    Text(
        buildString {
            fun add(t: String) { if (isNotEmpty()) append(" · "); append(t) }
            if (v[0] > 0) add(stringResource(R.string.report_counts_right, n(v[0])))
            if (v[1] > 0) add(stringResource(R.string.report_counts_wrong, n(v[1])))
            if (v[3] > 0) add(stringResource(R.string.report_counts_unheard, n(v[3])))
            if (v[2] > 0) add(stringResource(R.string.report_counts_passed, n(v[2])))
            if (isEmpty()) append(stringResource(R.string.report_counts_none))
        },
        fontSize = 11.sp, color = c.inkFaint,
    )
}

@Composable
private fun BreakdownCard(r: PracticeLog.Record, c: IqraColors) {
    val acc = r.accuracy
    val full = r.accuracyWithUnknown
    val accF = acc
    Panel(c) {
        Text(stringResource(R.string.report_verdicts), fontSize = 11.sp, color = c.inkMuted)
        Spacer(Modifier.height(10.dp))
        if (acc != null) {
            CompareBars(
                rows = listOfNotNull(
                    accF?.takeIf { it > 0f }?.let { stringResource(R.string.report_bar_judged) to it },
                    full?.takeIf { it > 0f && (acc == null || it < acc - 0.001f) }
                        ?.let { stringResource(R.string.report_bar_incl_unheard) to it },
                ),
                valueFmt = { "${pct1(it)}%" },
                primary = c.accent,
                secondary = c.inkFaint,
                track = c.chartEmpty,
                labelColor = c.ink,
            )
        } else {
            Text(stringResource(R.string.report_nothing_judged), fontSize = 12.sp, color = c.inkMuted)
        }
        Spacer(Modifier.height(14.dp))
        Row {
            Stat(c.wordGood, "${r.correct}", stringResource(R.string.report_stat_correct))
            Spacer(Modifier.width(20.dp))
            Stat(c.chartBad, "${r.wrong}", stringResource(R.string.report_stat_wrong))
            Spacer(Modifier.width(20.dp))
            Stat(c.inkFaint, "${r.skipped}", stringResource(R.string.report_stat_passed))
            Spacer(Modifier.width(20.dp))
            Stat(c.inkFaint, "${r.unknown}", stringResource(R.string.report_stat_unheard))
        }
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.report_verdicts_note),
            fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
        )
    }
}

@Composable
private fun MissesCard(r: PracticeLog.Record, data: QuranData, c: IqraColors) {
    // Words judged wrong, and only those: the note under the list says the
    // unheard ones are not counted as mistakes.
    val misses = remember(r) { r.missed.take(14) }
    val missWords = remember(misses) {
        misses.associateWith { key ->
            val surah = key.substringBefore(':').toIntOrNull() ?: 0
            val idx = key.split(":").getOrNull(2)?.toIntOrNull() ?: 0
            val ayah = key.split(":").getOrNull(1)?.toIntOrNull() ?: 0
            com.iqra.quran.data.Mushaf.ayahWords(surah, ayah).getOrNull(idx - 1)
        }
    }
    if (misses.isEmpty()) {
        Panel(c) {
            Text(
                // Not "nothing came out wrong". On a session where every word was
                // passed over, that is praise for a session nobody attempted - the
                // most misleading kind of report, because it reads as success.
                if (r.judged > 0) stringResource(R.string.report_misses_none_wrong)
                else stringResource(R.string.report_misses_none),
                fontSize = 11.sp, color = c.inkMuted,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (r.judged > 0) stringResource(R.string.report_misses_none_body)
                else stringResource(R.string.report_misses_none_body2, r.skipped, r.unknown),
                fontSize = 13.sp, lineHeight = 19.sp, color = c.ink,
            )
        }
        return
    }
    Panel(c) {
        Text(stringResource(R.string.report_misses_title), fontSize = 11.sp, color = c.inkMuted)
        Spacer(Modifier.height(10.dp))
        misses.forEach { key ->
            val surah = key.substringBefore(':').toIntOrNull() ?: 0
            val ayah = key.split(":").getOrNull(1)?.toIntOrNull() ?: 0
            val idx = key.split(":").getOrNull(2)?.toIntOrNull() ?: 0
            val word = missWords[key]
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Text(
                    word ?: stringResource(R.string.report_ayah_fallback, ayah),
                    fontSize = 16.sp, fontFamily = quranFont,
                    color = if (word != null) c.wordBad else c.inkMuted,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    data.surahInfo(surah)?.displayName(LocalConfiguration.current)
                        ?: stringResource(R.string.report_surah_fallback, n(surah)),
                    fontSize = 11.sp, color = c.inkFaint,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.report_misses_note),
            fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
        )
    }
}


/**
 * The sound dashboard: the session's own audio, kept on this device only.
 * The transport follows the observer's playhead card (48.dp icon button, one
 * accent tint, a Monospace clock), the scrubber caches its drag like the
 * reference bar's, and above them the mistake map: one tick per wrong
 * verdict at the instant it was decided, gold-capped when the blame sat on
 * the word's first letter - the shape the borrow charges take. The playhead
 * is drawn only while the whole session plays: a marker that marks nothing
 * reads as "nothing is current". A record that predates the capture shows
 * no card at all; a record that names audio whose file is gone says so
 * rather than offering a button that does nothing.
 */
@Composable
private fun SessionAudioDashboardScreen(
    r: PracticeLog.Record,
    data: QuranData,
    c: IqraColors,
    wavFile: File?,
    playingKey: String?,
    hear: (String, Int, Int) -> Unit,
    sessionPosMs: Int,
    sessionDurMs: Int,
    seekSession: (Int) -> Unit,
    onBack: () -> Unit,
    onOpenConsole: () -> Unit,
    isPaused: Boolean,
    isPlaying: Boolean,
    speed: Float,
    volume: Float,
    muted: Boolean,
    loop: Boolean,
    onTogglePause: () -> Unit,
    onStop: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetVolume: (Float) -> Unit,
    onToggleMute: () -> Unit,
    onToggleLoop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Dedicated session sound dashboard: not a section buried in the long
    // report. One transport, one main timeline, measured stats, linked log.
    Scaffold(
        modifier = modifier,
        containerColor = c.ground,
        topBar = {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = c.inkMuted)
                }
                Text(
                    stringResource(R.string.report_audio_title),
                    fontSize = 17.sp,
                    color = c.ink,
                    modifier = Modifier.weight(1f),
                )
            }
        },
    ) { pad ->
        val mistakeAnchors = remember(r, sessionDurMs) {
            val anchor0 = r.audioStartMs - r.startedAt
            r.wordRows.filter { it.st == "WRONG" && it.wt != null }
                .map { (it.wt!!.toLong() - anchor0).coerceIn(0, sessionDurMs.toLong()).toInt() }
                .distinct().sorted()
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                SessionAudioCard(
                    r, c, wavFile, playingKey, hear, sessionPosMs, sessionDurMs, seekSession,
                    isPaused = isPaused,
                    isPlaying = isPlaying,
                    speed = speed,
                    volume = volume,
                    muted = muted,
                    loop = loop,
                    onTogglePause = onTogglePause,
                    onStop = onStop,
                    onSetSpeed = onSetSpeed,
                    onSetVolume = onSetVolume,
                    onToggleMute = onToggleMute,
                    onToggleLoop = onToggleLoop,
                    onRestart = { seekSession(0) },
                    onSeekBack = { seekSession((sessionPosMs - 10_000).coerceAtLeast(0)) },
                    onSeekForward = { seekSession((sessionPosMs + 10_000).coerceAtMost(sessionDurMs)) },
                    onPreviousMistake = {
                        val prev = mistakeAnchors.lastOrNull { it < sessionPosMs - 1200 }
                            ?: mistakeAnchors.firstOrNull() ?: 0
                        seekSession(prev)
                    },
                    onNextMistake = {
                        val next = mistakeAnchors.firstOrNull { it > sessionPosMs + 1200 }
                            ?: sessionPosMs
                        seekSession(next)
                    },
                    onFirstMistake = {
                        mistakeAnchors.firstOrNull()?.let { seekSession(it) }
                    },
                )
            }
            if (r.wordRows.isNotEmpty()) {
                item {
                    RecitationLogCard(r, data, c, wavFile != null, playingKey, hear, onOpenConsole)
                }
            }
            item {
                Panel(c) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.console_report_card),
                            fontSize = 13.sp, color = c.ink,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onOpenConsole) {
                            Text(stringResource(R.string.report_open), color = c.accent, fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionAudioCard(
    r: PracticeLog.Record,
    c: IqraColors,
    wavFile: File?,
    playingKey: String?,
    hear: (String, Int, Int) -> Unit,
    posMs: Int,
    durMs: Int,
    onSeek: (Int) -> Unit,
    isPaused: Boolean = false,
    isPlaying: Boolean = false,
    speed: Float = 1f,
    volume: Float = 1f,
    muted: Boolean = false,
    loop: Boolean = false,
    onTogglePause: () -> Unit = {},
    onStop: () -> Unit = {},
    onSetSpeed: (Float) -> Unit = {},
    onSetVolume: (Float) -> Unit = {},
    onToggleMute: () -> Unit = {},
    onToggleLoop: () -> Unit = {},
    onRestart: () -> Unit = {},
    onSeekBack: () -> Unit = {},
    onSeekForward: () -> Unit = {},
    onPreviousMistake: () -> Unit = {},
    onNextMistake: () -> Unit = {},
    onFirstMistake: () -> Unit = {},
) {
    // Session-only sound dashboard. It is intentionally inside this report,
    // not a separate claim to a new product: one wide timeline, transport,
    // measured stats, and the real WAV. Nothing here changes a verdict.
    Panel(c) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.report_audio_title),
                fontSize = 13.sp,
                color = c.ink,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.weight(1f),
            )
            Text(
                formatClock(durMs),
                fontSize = 11.sp,
                color = c.inkFaint,
                fontFamily = FontFamily.Monospace,
            )
        }
        Spacer(Modifier.height(12.dp))
        if (wavFile == null) {
            Text(
                stringResource(R.string.report_audio_missing, r.audioFile ?: ""),
                fontSize = 11.sp,
                color = c.inkFaint,
            )
            return@Panel
        }

        // Every WRONG verdict at its own instant on the WAV clock. The same
        // anchors drive previous/next-mistake transport and the visible map.
        // Memoised on the record + duration: this card recomposes on every
        // playback tick, and the full word-row scan must not run per tick.
        val wrongs = remember(r, durMs) {
            val anchor0 = r.audioStartMs - r.startedAt
            r.wordRows.filter { it.st == "WRONG" && it.wt != null }
                .map {
                    Triple(
                        (it.wt!!.toLong() - anchor0).coerceIn(0, durMs.toLong()).toInt(),
                        it.wu == 0,
                        it.key,
                    )
                }
        }
        val mistakeAnchors = remember(wrongs) { wrongs.map { it.first }.distinct().sorted() }
        val firstLetterCount = remember(wrongs) { wrongs.count { it.second } }
        fun jumpTo(target: Int) {
            val around = 2600
            val remaining = (durMs - target).coerceAtLeast(around)
            hear("session", target, remaining + 500)
        }

        if (durMs > 0) {
            val playing = playingKey == "session"
            val mistakeMapDesc = stringResource(
                R.string.report_mistake_map_cd, wrongs.size, durMs / 1000,
            )
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.hairline)
                    .semantics { contentDescription = mistakeMapDesc },
            ) {
                for ((t, firstLetter, _) in wrongs) {
                    val x = t / durMs.toFloat() * size.width
                    drawRect(
                        c.wordBad,
                        topLeft = Offset(x - 1.5.dp.toPx(), 0f),
                        size = Size(3.dp.toPx(), size.height),
                    )
                    if (firstLetter) {
                        drawRect(
                            c.gold,
                            topLeft = Offset(x - 1.5.dp.toPx(), 0f),
                            size = Size(3.dp.toPx(), 3.dp.toPx()),
                        )
                    }
                }
                if (playing) {
                    val x = posMs.coerceIn(0, durMs) / durMs.toFloat() * size.width
                    drawRect(
                        c.accent,
                        topLeft = Offset(x - 1.dp.toPx(), 0f),
                        size = Size(2.dp.toPx(), size.height),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(formatClock(posMs), fontSize = 12.sp, color = c.inkMuted, fontFamily = FontFamily.Monospace)
            Text(stringResource(R.string.report_audio_caption), fontSize = 10.sp, color = c.inkFaint)
            Text(formatClock(durMs), fontSize = 12.sp, color = c.inkMuted, fontFamily = FontFamily.Monospace)
        }
        Spacer(Modifier.height(8.dp))

        // Real audio controller, not just skip-to-mistake. Primary transport
        // is compact; secondary actions are quiet icon buttons. Speed, volume,
        // mute, loop, restart, seek and pause are all live. Each icon is the
        // action it performs: restart is a replay arrow, skip-back is rewind,
        // stop is a square - never two buttons wearing the same glyph.
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            IconButton(onClick = onRestart, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Filled.Replay, stringResource(R.string.report_restart),
                    tint = c.inkMuted, modifier = Modifier.size(24.dp),
                )
            }
            IconButton(onClick = onSeekBack, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Filled.FastRewind, stringResource(R.string.report_back10),
                    tint = c.inkMuted, modifier = Modifier.size(24.dp),
                )
            }
            IconButton(onClick = onTogglePause, modifier = Modifier.size(56.dp)) {
                Icon(
                    if (isPaused || !isPlaying) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    if (isPaused || !isPlaying) stringResource(R.string.report_play)
                    else stringResource(R.string.report_pause),
                    tint = c.accent,
                    modifier = Modifier.size(32.dp),
                )
            }
            IconButton(onClick = onSeekForward, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Filled.FastForward, stringResource(R.string.report_forward10),
                    tint = c.inkMuted, modifier = Modifier.size(24.dp),
                )
            }
            IconButton(onClick = onStop, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Filled.Stop, stringResource(R.string.report_stop),
                    tint = c.inkMuted, modifier = Modifier.size(24.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        if (wrongs.isEmpty()) {
            // No wrong verdict was decided, so there is no mistake to jump
            // to. Saying so is quieter - and truer - than three dead buttons.
            Text(
                stringResource(R.string.report_no_mistakes),
                fontSize = 10.sp, color = c.inkFaint,
            )
        } else {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(onClick = onPreviousMistake, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.SkipPrevious, stringResource(R.string.report_skip_prev_mistake), tint = c.inkMuted, modifier = Modifier.size(24.dp))
                }
                TextButton(onClick = onFirstMistake) {
                    Text(stringResource(R.string.report_first_mistake), color = c.accent, fontSize = 12.sp)
                }
                IconButton(onClick = onNextMistake, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.SkipNext, stringResource(R.string.report_skip_next_mistake), tint = c.inkMuted, modifier = Modifier.size(24.dp))
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { onSetSpeed(0.75f) }) { Text(stringResource(R.string.report_speed, "0.75"), color = if (speed == 0.75f) c.accent else c.inkMuted, fontSize = 11.sp) }
            TextButton(onClick = { onSetSpeed(1f) }) { Text(stringResource(R.string.report_speed, "1"), color = if (speed == 1f) c.accent else c.inkMuted, fontSize = 11.sp) }
            TextButton(onClick = { onSetSpeed(1.25f) }) { Text(stringResource(R.string.report_speed, "1.25"), color = if (speed == 1.25f) c.accent else c.inkMuted, fontSize = 11.sp) }
            TextButton(onClick = { onSetSpeed(1.5f) }) { Text(stringResource(R.string.report_speed, "1.5"), color = if (speed == 1.5f) c.accent else c.inkMuted, fontSize = 11.sp) }
            TextButton(onClick = { onSetSpeed(2f) }) { Text(stringResource(R.string.report_speed, "2"), color = if (speed == 2f) c.accent else c.inkMuted, fontSize = 11.sp) }
        }
        val volumeLabel = stringResource(R.string.report_volume)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onToggleLoop) {
                Text(
                    stringResource(if (loop) R.string.report_loop_on else R.string.report_loop),
                    color = if (loop) c.accent else c.inkMuted, fontSize = 11.sp,
                )
            }
            TextButton(onClick = onToggleMute) {
                Text(
                    stringResource(if (muted) R.string.report_muted else R.string.report_volume),
                    color = if (muted) c.accent else c.inkMuted, fontSize = 11.sp,
                )
            }
            Slider(
                value = if (muted) 0f else volume,
                onValueChange = onSetVolume,
                valueRange = 0f..1f,
                enabled = !muted,
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = volumeLabel },
            )
        }

        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AudioStat(
                label = stringResource(R.string.report_stat_duration),
                value = formatClock(durMs),
                c = c,
                modifier = Modifier.weight(1f),
            )
            AudioStat(
                label = stringResource(R.string.report_legend_wrong),
                value = wrongs.size.toString(),
                c = c,
                modifier = Modifier.weight(1f),
            )
            AudioStat(
                label = stringResource(R.string.report_band_first),
                value = firstLetterCount.toString(),
                c = c,
                modifier = Modifier.weight(1f),
            )
        }

        if (durMs > 0) {
            Spacer(Modifier.height(12.dp))
            var scrub by remember { mutableStateOf<Float?>(null) }
            val seekLabel = stringResource(R.string.report_seek)
            Slider(
                value = (scrub ?: posMs.toFloat()).coerceIn(0f, durMs.toFloat()),
                onValueChange = { scrub = it },
                onValueChangeFinished = {
                    scrub?.let { onSeek(it.toInt()) }
                    scrub = null
                },
                valueRange = 0f..durMs.toFloat(),
                enabled = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = seekLabel },
            )
        }
    }
}

@Composable
private fun AudioStat(
    label: String,
    value: String,
    c: IqraColors,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(c.ground)
            .padding(10.dp),
    ) {
        Text(label, fontSize = 10.sp, color = c.inkFaint, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Text(
            value,
            fontSize = 14.sp,
            color = c.ink,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
        )
    }
}

private fun formatClock(ms: Int): String {
    val totalSec = ms.coerceAtLeast(0) / 1000
    val min = totalSec / 60
    val sec = totalSec % 60
    return "$min:" + sec.toString().padStart(2, '0')
}

private fun applyPlayerSettings(
    player: android.media.MediaPlayer,
    speed: Float,
    volume: Float,
    loop: Boolean,
) {
    runCatching {
        player.setPlaybackParams(android.media.PlaybackParams().setSpeed(speed))
    }
    runCatching { player.setVolume(volume, volume) }
    runCatching { player.isLooping = loop }
}

/**
 * The recitation itself, coloured as the engine judged it — the one view
 * every other card in this report is summarising.
 *
 * The mushaf words of each ayah are printed in mushaf order with the
 * record's own verdict on each index: a WRONG word in wordBad, an UNKNOWN
 * or SKIPPED word muted, a CORRECT word (or a word with no row) in plain
 * ink. That plain ink is deliberate — colouring every correct word would
 * make the page a traffic light, and CORRECT is the default the reader
 * already has.
 *
 * A word is tappable, and the tap opens [WordEvidence] — blame position,
 * kind split, the heard symbols around the decision, the clip, and the
 * road to the console — the same evidence the recitation log carries for
 * that row, rendered once. A word the record holds no decided row for
 * says so, rather than inheriting its neighbour's verdict.
 *
 * Advisory words keep their verdict's colour and gain only a gold
 * underline: "the engine noticed, and did not accuse".
 *
 * A repeat decision writes a second row for the same key, so the LAST
 * row per key is the face shown — the one the engine finally held.
 */
@Composable
private fun AyahTraceCard(
    r: PracticeLog.Record,
    data: QuranData,
    c: IqraColors,
    audioAvailable: Boolean,
    playingKey: String?,
    hear: (String, Int, Int) -> Unit,
    onOpenConsole: () -> Unit,
) {
    var wrongOnly by remember { mutableStateOf(false) }
    var shown by remember { mutableIntStateOf(8) }
    var openKey by remember { mutableStateOf<String?>(null) }

    val byKey = remember(r) { r.wordRows.associateBy { it.key } }
    val noteKeys = remember(r) { r.advisories.map { it.key }.toSet() }
    val ayahKeys = remember(r) {
        buildList {
            val seen = HashSet<String>()
            r.wordRows.forEach { w ->
                val k = w.key.substringBeforeLast(':')
                if (seen.add(k)) add(k)
            }
            r.perAyah.keys.forEach { k -> if (seen.add(k)) add(k) }
        }.sortedWith(
            compareBy(
                { it.substringBefore(':').toIntOrNull() ?: 0 },
                { it.substringAfter(':').toIntOrNull() ?: 0 },
            )
        )
    }
    // Ayahs holding a timed WRONG row, computed once per record. The old
    // helper scanned every row for every ayah on every recomposition.
    val wrongAyahs = remember(ayahKeys, byKey) {
        byKey.values.asSequence()
            .filter { it.st == "WRONG" && it.wt != null }
            .map { it.key.substringBeforeLast(':') }
            .toSet()
    }
    val hasWrong = wrongAyahs.isNotEmpty()
    val visible = remember(ayahKeys, wrongOnly, wrongAyahs) {
        if (wrongOnly) ayahKeys.filter { it in wrongAyahs } else ayahKeys
    }
    val wordsByAyah = remember(ayahKeys) {
        ayahKeys.associateWith { k ->
            val s = k.substringBefore(':').toIntOrNull() ?: 0
            val a = k.substringAfter(':').toIntOrNull() ?: 0
            com.iqra.quran.data.Mushaf.ayahWords(s, a)
        }
    }
    val slice = visible.take(shown)
    val openRow = openKey?.let { byKey[it] }

    Panel(c) {
        Text(stringResource(R.string.report_trace_title), fontSize = 13.sp, color = c.ink,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
        Spacer(Modifier.height(3.dp))
        Text(
            stringResource(R.string.report_trace_showing, n(slice.size), n(visible.size)) +
                " · " + stringResource(R.string.report_trace_sub),
            fontSize = 11.sp, lineHeight = 15.sp, color = c.inkFaint,
        )
        if (hasWrong) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = wrongOnly,
                    onClick = { wrongOnly = true; shown = 8 },
                    label = { Text(stringResource(R.string.report_trace_wrong_only)) },
                )
                FilterChip(
                    selected = !wrongOnly,
                    onClick = { wrongOnly = false; shown = 8 },
                    label = { Text(stringResource(R.string.report_trace_all)) },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        slice.forEach { ayahKey ->
            val s = ayahKey.substringBefore(':').toIntOrNull() ?: 0
            val a = ayahKey.substringAfter(':').toIntOrNull() ?: 0
            val words = wordsByAyah[ayahKey].orEmpty()
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                Text(
                    (data.surahInfo(s)?.displayName(LocalConfiguration.current)
                        ?: stringResource(R.string.report_surah_fallback, n(s))) +
                        " · " + stringResource(R.string.report_ayah_n, n(a)),
                    fontSize = 10.sp, color = c.inkFaint,
                    modifier = Modifier.weight(1f),
                )
                val counts = r.perAyah[ayahKey]
                if (counts != null) {
                    val mark = buildString {
                        if ((counts.getOrNull(0) ?: 0) > 0) append("${n(counts[0])}✓ ")
                        if ((counts.getOrNull(1) ?: 0) > 0) append("${n(counts[1])}✕ ")
                        if ((counts.getOrNull(3) ?: 0) > 0) append("?${n(counts[3])}")
                    }.trim()
                    if (mark.isNotEmpty()) {
                        Text(mark, fontSize = 10.sp, color = c.inkFaint,
                            fontFamily = FontFamily.Monospace)
                    }
                }
            }
            if (words.isEmpty()) {
                Text(
                    stringResource(R.string.report_no_text, n(s), n(a)),
                    fontSize = 12.sp, color = c.inkFaint,
                )
            } else {
                val annotated = buildAnnotatedString {
                    words.forEachIndexed { i, word ->
                        val key = "$s:$a:${i + 1}"
                        val row = byKey[key]
                        val colour = when (row?.st) {
                            "WRONG" -> c.wordBad
                            "UNKNOWN", "SKIPPED" -> c.wordUnknown
                            else -> c.ink
                        }
                        pushStringAnnotation("word", key)
                        withStyle(
                            SpanStyle(
                                color = colour,
                                textDecoration = if (key in noteKeys)
                                    androidx.compose.ui.text.style.TextDecoration.Underline
                                else androidx.compose.ui.text.style.TextDecoration.None,
                            )
                        ) { append(word) }
                        pop()
                        append(" ")
                    }
                }
                var layout by remember(annotated) { mutableStateOf<TextLayoutResult?>(null) }
                Text(
                    text = annotated,
                    style = androidx.compose.ui.text.TextStyle(
                        fontFamily = quranFont, fontSize = 19.sp, lineHeight = 30.sp,
                        textDirection = TextDirection.Rtl,
                    ),
                    onTextLayout = { layout = it },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                        .pointerInput(annotated) {
                            detectTapGestures { pos ->
                                val offset = layout?.getOffsetForPosition(pos) ?: return@detectTapGestures
                                annotated.getStringAnnotations("word", offset, offset)
                                    .firstOrNull()?.let { ann ->
                                        openKey = if (openKey == ann.item) null else ann.item
                                    }
                            }
                        },
                )
            }
            val ok = openKey
            if (ok != null && ok.substringBeforeLast(':') == ayahKey) {
                val row = openRow
                if (row != null && row.wt != null) {
                    WordEvidence(r, data, c, row, audioAvailable, playingKey, hear, onOpenConsole)
                } else {
                    val idx = ok.substringAfterLast(':').toIntOrNull() ?: 0
                    val expected = words.getOrNull(idx - 1)
                    Column(
                        Modifier.fillMaxWidth().padding(bottom = 10.dp)
                            .clip(RoundedCornerShape(14.dp)).background(c.ground)
                            .padding(horizontal = 11.dp, vertical = 9.dp),
                    ) {
                        if (expected != null) {
                            Text(expected, fontSize = 17.sp, fontFamily = quranFont, color = c.ink)
                            Spacer(Modifier.height(3.dp))
                        }
                        Text(
                            stringResource(R.string.report_trace_no_row),
                            fontSize = 11.sp, color = c.inkFaint,
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
            Spacer(Modifier.height(12.dp))
        }
        if (visible.size > slice.size) {
            TextButton(onClick = { shown += 8 }) {
                Text(
                    stringResource(R.string.report_trace_show_more) +
                        " · " + stringResource(R.string.report_trace_showing, n(visible.size - slice.size), n(visible.size)),
                    color = c.accent, fontSize = 12.sp,
                )
            }
        }
    }
}

/**
 * The evidence for one decided word — the single rendering the trace and
 * the log share.
 */
@Composable
private fun WordEvidence(
    r: PracticeLog.Record,
    data: QuranData,
    c: IqraColors,
    row: PracticeLog.Record.WordRow,
    audioAvailable: Boolean,
    playingKey: String?,
    hear: (String, Int, Int) -> Unit,
    onOpenConsole: () -> Unit,
) {
    val parts = row.key.split(":")
    val s = parts.getOrNull(0)?.toIntOrNull() ?: 0
    val a = parts.getOrNull(1)?.toIntOrNull() ?: 0
    val idx = parts.getOrNull(2)?.toIntOrNull() ?: 0
    val expected = com.iqra.quran.data.Mushaf.ayahWords(s, a).getOrNull(idx - 1)
    val isAdvisory = remember(r) { r.advisories.any { it.key == row.key } }
    val isWrong = row.st == "WRONG"
    Column(
        Modifier.fillMaxWidth().padding(bottom = 10.dp)
            .clip(RoundedCornerShape(14.dp)).background(c.ground)
            .padding(horizontal = 11.dp, vertical = 9.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when (row.st) { "CORRECT" -> "✓"; "WRONG" -> "✕"; "UNKNOWN" -> "?"; else -> "—" },
                fontSize = 13.sp,
                color = when (row.st) {
                    "CORRECT" -> c.wordGood
                    "WRONG" -> c.wordBad
                    "UNKNOWN" -> c.inkMuted
                    else -> c.inkFaint
                },
                modifier = Modifier.padding(end = 8.dp),
            )
            Text(
                expected ?: stringResource(R.string.report_no_text, n(s), n(a)),
                fontSize = 17.sp, fontFamily = quranFont,
                color = if (isWrong) c.wordBad else c.ink,
                modifier = Modifier.weight(1f),
            )
            Text(
                (row.wa ?: row.wt)?.let {
                    stringResource(R.string.report_decided_at, f("%.1fs", it / 1000f))
                } ?: "—",
                fontSize = 10.sp, color = c.inkFaint, fontFamily = FontFamily.Monospace,
            )
        }
        Text(
            "$s:$a:${n(idx)}",
            fontSize = 10.sp, color = c.inkFaint, fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(top = 2.dp),
        )
        if (isAdvisory) {
            Text(
                stringResource(R.string.report_trace_advisory),
                fontSize = 10.sp, color = c.gold,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        // What was said instead, where two listeners agree on it. That is the thing a
        // reciter wants to know; where in the word the blame fell is for want of it.
        if (isWrong && row.heard != null && row.right != null) {
            Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for (slip in remember(row) { slips(row.heard, row.right) }.take(3)) {
                    Text(
                        when {
                            slip.said.isEmpty() -> stringResource(R.string.report_slip_missing, slip.text)
                            slip.text.isEmpty() -> stringResource(R.string.report_slip_added, slip.said)
                            else -> stringResource(R.string.report_slip_other, slip.said, slip.text)
                        },
                        fontSize = 15.sp, color = c.ink,
                    )
                }
            }
        } else if (isWrong) {
            if (row.wu != null) {
                Text(
                    when {
                        row.wu == 0 -> stringResource(R.string.report_blame_first)
                        r.v < 2 -> stringResource(R.string.report_blame_past_first)
                        row.wu >= 1000 -> stringResource(R.string.report_blame_last)
                        row.wu <= 500 -> stringResource(R.string.report_blame_half1)
                        else -> stringResource(R.string.report_blame_half2)
                    },
                    fontSize = 10.sp, color = c.inkFaint,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            if (row.wunits != null && row.wunits > 0) {
                val sub = row.wsub ?: -1
                val miss = row.wmiss ?: 0
                if (sub > 0) {
                    Text(
                        if (miss > 0) stringResource(R.string.report_mistake_shape, n(sub), n(row.wunits), n(miss))
                        else stringResource(R.string.report_mistake_shape_clean, n(sub), n(row.wunits)),
                        fontSize = 10.sp, color = c.inkFaint,
                    )
                }
            }
        }
        val shownHeard = remember(r, row.wt) {
            if (row.wt != null && r.emMs.isNotEmpty()) {
            val wt = row.wt
            // Gate (kept verbatim for device_blame_parity): heard-near-
            // verdict only for a timed row on a record with an emission
            // stream. The isWrong binding above is the row's WRONG test;
            // the heard line itself is gated on the verdict time + stream.
            if (wt == null || r.emMs.isEmpty()) ""
            else {
                val heard = ArrayList<String>()
                for (i in r.emMs.indices) {
                    if (r.emMs[i] >= wt - 2500 && r.emMs[i] <= wt + 250 && i < r.emissions.size) {
                        heard.add(r.emissions[i])
                    }
                }
                heard.take(12).joinToString(" ") + if (heard.size > 12) " …" else ""
            }
            } else ""
        }
        if (shownHeard.isNotEmpty()) {
            Row(Modifier.padding(top = 5.dp)) {
                Text(
                    stringResource(R.string.report_heard),
                    fontSize = 10.sp, color = c.inkFaint,
                    modifier = Modifier.width(64.dp).padding(top = 3.dp),
                )
                Text(
                    shownHeard,
                    fontSize = 15.sp, color = c.inkMuted, fontFamily = quranFont,
                    style = androidx.compose.ui.text.TextStyle(textDirection = TextDirection.Rtl),
                )
            }
        }
        if (audioAvailable && row.wt != null) {
            val key = "w:" + row.key
            val into = ((row.wt - 2500) - (r.audioStartMs - r.startedAt)).toInt().coerceAtLeast(0)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 7.dp),
            ) {
                IconButton(onClick = { hear(key, into, 2600) }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        if (playingKey == key) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        if (playingKey == key) stringResource(R.string.report_stop_clip)
                        else stringResource(R.string.report_hear_clip),
                        tint = c.accent, modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.report_full_alignment),
                    fontSize = 11.sp, color = c.accent,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp))
                        .clickable { onOpenConsole() }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        if (row.wt == null) {
            Text(
                stringResource(R.string.report_no_time),
                fontSize = 10.sp, color = c.inkFaint,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/**
 * Where in their words the blame landed, on a v2 record - the card the
 * binary writer made impossible. A charge on the first letter reads
 * differently from one at the last: the first is "wrong word or wrong
 * start", the last is "finished the word, then slipped" - and the
 * fractions between say how deep into the word the recitation diverged.
 * v1 records carry no finer position than first/past-first, so they get
 * no card here: the per-row labels in the log are the honest v1 view.
 */
@Composable
private fun BlameBandsCard(r: PracticeLog.Record, c: IqraColors) {
    val counts = remember(r) {
        IntArray(7).also { c7 ->
            r.wordRows.forEach { w ->
                if (w.st != "WRONG") return@forEach
                val wu = w.wu ?: return@forEach
                c7[when {
                    wu == 0 -> 0
                    wu in 1..200 -> 1
                    wu in 201..400 -> 2
                    wu in 401..600 -> 3
                    wu in 601..800 -> 4
                    wu in 801..999 -> 5
                    else -> 6
                }]++
            }
        }
    }
    val bands = listOf(
        stringResource(R.string.report_band_first) to counts[0],
        stringResource(R.string.report_band_near_start) to counts[1],
        stringResource(R.string.report_band_early) to counts[2],
        stringResource(R.string.report_band_middle) to counts[3],
        stringResource(R.string.report_band_late) to counts[4],
        stringResource(R.string.report_band_near_end) to counts[5],
        stringResource(R.string.report_band_last) to counts[6],
    ).filter { it.second > 0 }
    if (bands.isEmpty()) return
    Panel(c) {
        Text(stringResource(R.string.report_blame_title), fontSize = 11.sp, color = c.inkMuted)
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
        ) {
            bands.forEach { (_, n) ->
                Box(
                    Modifier
                        .weight(n.toFloat())
                        .fillMaxSize()
                        .background(c.wordBad.copy(alpha = 0.45f)),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        bands.forEach { (label, n) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
                Text(label, fontSize = 12.sp, color = c.ink, modifier = Modifier.weight(1f))
                Text(
                    stringResource(
                        if (n == 1) R.string.report_word_one else R.string.report_word_many, n(n),
                    ),
                    fontSize = 12.sp, color = c.inkFaint, fontFamily = FontFamily.Monospace,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.report_blame_footer, n(counts.sum())),
            fontSize = 10.sp, color = c.inkFaint,
        )
    }
}


/**
 * The recitation log — the words as the engine saw them, in the order it
 * decided them.
 *
 * This is idea A (a list capturing the recited words against the actual words
 * of the ayah), on the data a session record honestly holds: the record does
 * not keep a transcript of what was said - it keeps, per expected word, the
 * verdict with the moment it was decided (`wt`) and, for wrong words, where
 * in the word the blame began (`wu`). That is the walk-through the reader can
 * follow: the ayah's own word beside the verdict and the time.
 *
 * Row order is decision order (`wa` for an acquitted word, otherwise `wt`),
 * not mushaf order - a repeat or a backtrack then reads as a repeat. A green
 * row acquitted from WRONG is dated when it turned green, not when it was
 * red; `wt` remains in the record as the accusation's own clock. Rows without
 * a decision time (words that received a no-verdict state without a round of
 * the wrong path) follow in record order, under their own heading, so times
 * are never invented.
 *
 * Where the record is silent it says so: suburbs beyond the log (what was
 * actually heard, sound by sound) are the desktop replay's cause panel.
 */
@Composable
private fun RecitationLogCard(
    r: PracticeLog.Record,
    data: QuranData,
    c: IqraColors,
    audioAvailable: Boolean,
    playingKey: String?,
    hear: (String, Int, Int) -> Unit,
    onOpenConsole: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    // The log's control: a review pass usually wants the misses; the full
    // walk stays one tap away. Off by default, so the card opens exactly as
    // it always did.
    var wrongOnly by remember { mutableStateOf(false) }
    // The drill-down: one wrong word unfolds its evidence at a time - the
    // list stays scannable, the proof one tap deep. (توسيعًا وتدليلًا)
    var openKey by remember { mutableStateOf<String?>(null) }
    // A repeat decision writes a second row for the same key; the log shows
    // the face the engine finally held - the same one the trace colours.
    val deduped = remember(r) { r.wordRows.associateBy { it.key }.values.toList() }
    val timedAll = remember(deduped) {
        deduped.filter { it.wt != null }.sortedBy { it.wa ?: it.wt }
    }
    val untimedAll = remember(deduped) { deduped.filter { it.wt == null } }
    val timed = remember(timedAll, wrongOnly) {
        if (wrongOnly) timedAll.filter { it.st == "WRONG" } else timedAll
    }
    val untimed = remember(untimedAll, wrongOnly) {
        if (wrongOnly) untimedAll.filter { it.st == "WRONG" } else untimedAll
    }
    val kindWrongRows = remember(deduped) {
        deduped.filter { it.st == "WRONG" && (it.wsub ?: 0) > 0 && (it.wunits ?: 0) > 0 }
    }
    var logShown by remember { mutableIntStateOf(30) }
    val allRows = timed + untimed
    val rows = if (expanded) allRows else allRows.take(logShown)

    Panel(c) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.report_log_title), fontSize = 11.sp, color = c.inkMuted)
                Text(
                    stringResource(R.string.report_log_subtitle, n(deduped.size)),
                    fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
                )
            }
            if (allRows.size > rows.size) {
                TextButton(onClick = {
                    if (expanded) { expanded = false; logShown = 30 }
                    else logShown += 30
                }) {
                    Text(
                        if (expanded) stringResource(R.string.report_show_first)
                        else stringResource(R.string.report_log_more, n(allRows.size - rows.size)),
                        fontSize = 11.sp, color = c.accent,
                    )
                }
            }
            TextButton(onClick = { wrongOnly = !wrongOnly }) {
                Text(
                    if (wrongOnly) stringResource(R.string.report_all_words)
                    else stringResource(R.string.report_wrong_only),
                    fontSize = 11.sp, color = c.accent,
                )
            }
        }
        // The kind summary, from the record's own splits: how many wrong
        // words were charged as a different sound, how many carry units that
        // were never said. The zero-substitution guard holds here too - a
        // split of zero cannot belong to a WRONG verdict, so such rows count
        // as neither and keep their position line alone.
        if (wrongOnly) {
            val wrongRows = kindWrongRows
            if (wrongRows.isNotEmpty()) {
                val swaps = wrongRows.count { (it.wmiss ?: 0) == 0 }
                val withMiss = wrongRows.count { (it.wmiss ?: 0) > 0 }
                Text(
                    stringResource(R.string.report_errors_kinds, n(swaps), n(withMiss)),
                    fontSize = 10.sp, color = c.inkFaint,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        rows.forEach { row ->
                val parts = row.key.split(":")
                val surah = parts.getOrNull(0)?.toIntOrNull() ?: 0
                val ayah = parts.getOrNull(1)?.toIntOrNull() ?: 0
                val idx = parts.getOrNull(2)?.toIntOrNull() ?: 0
                val expected = com.iqra.quran.data.Mushaf.ayahWords(surah, ayah).getOrNull(idx - 1)
                val isWrong = row.st == "WRONG"
                val isOpen = openKey == row.key

                if (!isWrong) {
                    // The non-verdict rows keep their quiet walk: a mark, the
                    // word, the time. They were never the accusation surface.
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                when (row.st) {
                                    "CORRECT" -> "✓"
                                    "UNKNOWN" -> "?"
                                    else -> "—"
                                },
                                fontSize = 13.sp,
                                color = when (row.st) {
                                    "CORRECT" -> c.wordGood
                                    "UNKNOWN" -> c.inkMuted
                                    else -> c.inkFaint
                                },
                                modifier = Modifier.padding(end = 8.dp, top = 2.dp),
                            )
                            Text(
                                expected ?: stringResource(R.string.report_no_text, n(surah), n(ayah)),
                                fontSize = 16.sp, fontFamily = quranFont, color = c.inkMuted,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Text(
                            ((row.wa ?: row.wt)?.let { stringResource(R.string.report_decided_at, f("%.1fs", it / 1000f)) } ?: "—") +
                                " · " + ltr("${n(surah)}:${n(ayah)}"),
                            fontSize = 10.sp, color = c.inkFaint,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    return@forEach
                }

                // A wrong word: a recessed row that OPENS. Collapsed, it says
                // what happened in one line - the word, its kind chip, its
                // ref. Open, it lays out the evidence: where the blame sat,
                // the kind split, the expected against the heard, the clip of
                // the moment, and the road to the full alignment.
                Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(c.ground)
                        .clickable { openKey = if (isOpen) null else row.key }
                        .padding(horizontal = 11.dp, vertical = 12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("✕", fontSize = 13.sp, color = c.wordBad, modifier = Modifier.padding(end = 8.dp))
                        Text(
                            expected ?: stringResource(R.string.report_no_text, n(surah), n(ayah)),
                            fontSize = 17.sp, fontFamily = quranFont, color = c.wordBad,
                            modifier = Modifier.weight(1f),
                        )
                        val sub = row.wsub ?: -1
                        val miss = row.wmiss ?: 0
                        if (sub > 0) {
                            Text(
                                stringResource(
                                    if (miss > 0) R.string.report_chip_both
                                    else R.string.report_chip_swap,
                                ),
                                fontSize = 10.sp, color = c.gold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(1.dp, c.gold.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (isOpen) "▴" else "▾",
                            fontSize = 11.sp, color = c.inkFaint,
                        )
                    }
                    Text(
                        (row.wt?.let { stringResource(R.string.report_decided_at, f("%.1fs", it / 1000f)) } ?: "—") +
                            " · " + ltr("${n(surah)}:${n(ayah)}"),
                        fontSize = 10.sp, color = c.inkFaint,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(top = 2.dp),
                    )

                }
                if (isOpen) {
                    Spacer(Modifier.height(4.dp))
                    WordEvidence(r, data, c, row, audioAvailable, playingKey, hear, onOpenConsole)
                }
                }
            }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.report_log_footer),
            fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
        )
    }
}


@Composable
private fun Stat(colour: Color, value: String, label: String) {
    Column {
        Text(value, fontSize = 20.sp, lineHeight = 24.sp, color = colour,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
        Text(label, fontSize = 10.sp, lineHeight = 13.sp, color = colour.copy(alpha = 0.55f))
    }
}

/** Plain text, for pasting somewhere. No share intent: nothing here needs one. */
fun reportText(r: PracticeLog.Record, data: QuranData): String = buildString {
    val pos = r.safePosition
    val name = pos?.let { data.surahInfo(it.first)?.nameEn ?: "Surah ${it.first}" }
        ?: "Surah boundary"
    appendLine("$name — ${shortDate(r.dayKey)}")
    val a = r.accuracy
    val fu = r.accuracyWithUnknown
    a?.let { appendLine("Accuracy: ${pct1(it)}%") }
    if (fu != null && a != null && a - fu > 0.005f) {
        appendLine("Including unheard: ${pct1(fu)}%")
    }
    appendLine("Words judged: ${r.judged}")
    r.durationSec?.let { appendLine("Duration: ${it / 60}m ${f("%02d", it % 60)}s") }
    if (r.wpm > 1.0) appendLine("Pace: " + f("%.0f wpm", r.wpm))
    appendLine("Correct ${r.correct} · wrong ${r.wrong} · passed over ${r.skipped} · unheard ${r.unknown}")
    // The kind split, when the record carries it - the pasted summary can
    // answer "what kind of mistakes" without the report screen open. Only
    // rows the app could have written: a WRONG verdict always has at least
    // one substituted unit, so a zero there is a writer defect, not a kind.
    val kindRows = r.wordRows.filter { it.st == "WRONG" && (it.wsub ?: 0) > 0 && (it.wunits ?: 0) > 0 }
    if (kindRows.isNotEmpty()) {
        val sub = kindRows.sumOf { it.wsub ?: 0 }
        val miss = kindRows.sumOf { it.wmiss ?: 0 }
        appendLine("Kind split: $sub units said with a different sound, $miss never said, over ${kindRows.size} wrong words")
    }
    val notes = r.advisories.sumOf { it.count }
    if (notes > 0) {
        // Events and words apart: LOW_EVIDENCE fires per poll and measures
        // the microphone; the words are the recitation plan. Both numbers,
        // one line, so the paste says what the report's detail says.
        val words = r.advisories.map { it.key }.distinct().size
        appendLine("Notes (advisories, never verdicts): $notes events on $words words")
    }
}
