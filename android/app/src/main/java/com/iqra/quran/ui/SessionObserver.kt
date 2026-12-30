package com.iqra.quran.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqra.quran.R
import com.iqra.quran.data.Mushaf
import com.iqra.quran.data.PracticeLog
import com.iqra.quran.data.QuranData
import com.iqra.quran.ui.theme.AyahStrip
import com.iqra.quran.ui.theme.IqraColors
import com.iqra.quran.ui.theme.IqraShape
import com.iqra.quran.ui.theme.LocalIqraColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * The observer seat, on the phone.
 *
 * The desktop replay (`engine/replay/replay_export.py`) reads a record and lets
 * one re-watch the session; this is the same seat, built on the record file
 * itself because the fold that feeds the report drops exactly the timed walk
 * this screen exists to show: the frame ring's timestamps, the word verdicts at
 * `wt`, and the model's emissions with their arrival times (`emMs`).
 *
 * What it can honestly draw is bounded by what the record writes, and the
 * screen says so rather than filling the gaps:
 *
 *  - Verdicts and lock moves carry times, so they place on the timeline.
 *  - Advisories do not (the writer stores key, kind and count), so they are
 *    named as untimed instead of being invented a moment.
 *  - Emission arrival times are poll-granular by their own design (`emMs` is
 *    one time per retained emission), so the heard stream advances in steps.
 *  - Records written before `emMs` existed have no arrival times at all; the
 *    heard panel refuses for them, per the refuse-rather-than-invent rule.
 *
 * It replays, it does not re-judge: nothing here can change a verdict. The
 * colours at time t are the verdicts decided by t, which is what the reader
 * saw at t.
 */
@Composable
fun SessionObserverScreen(
    data: QuranData,
    recordName: String,
    onBack: () -> Unit,
) {
    val c = LocalIqraColors.current
    val ctx = LocalContext.current
    var obs by remember { mutableStateOf<ObsRecord?>(null) }
    // The route name, not just a Boolean, is the loading identity. Otherwise
    // opening another record reuses the previous record for the first frame;
    // `loaded` alone cannot distinguish those two states.
    var loadedName by remember { mutableStateOf<String?>(null) }
    var t by rememberSaveable { mutableLongStateOf(0L) }
    var playing by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(recordName) {
        // A route change starts a new playback at its beginning. A process
        // recreation has no previous loadedName, so it keeps the saveable
        // playhead instead of resetting it on every rotation.
        if (loadedName != null && loadedName != recordName) {
            t = 0L
            playing = false
        }
        obs = null
        loadedName = null
        val parsed = withContext(Dispatchers.IO) {
            // The observer names words by their record key (surah:ayah:word).
            // Load the same mushaf index used by the report before reading it
            // on the main thread; a whitespace split of textClean is a
            // different population in 327 ayat. Parsing and building the
            // replay indexes belong on this dispatcher too, not in the first
            // frame after the file arrives.
            Mushaf.load(ctx)
            PracticeLog.rawRecord(ctx, recordName)?.let { parseObsRecord(it) }
        }
        obs = parsed
        loadedName = recordName
    }
    val loaded = loadedName == recordName

    // The transport. Real time, 60 ms a tick: a session plays back at the pace
    // it happened. Scrubbing pauses, because holding a slider while it fights
    // the playhead is not a gesture anyone can use.
    LaunchedEffect(playing, obs) {
        val d = obs ?: return@LaunchedEffect
        if (!playing) return@LaunchedEffect
        if (t >= d.durationMs) return@LaunchedEffect
        while (true) {
            delay(60)
            val nt = (t + 60).coerceAtMost(d.durationMs)
            t = nt
            if (nt >= d.durationMs) { playing = false; return@LaunchedEffect }
        }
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
                    Text(stringResource(R.string.obs_title), fontSize = 17.sp, color = c.ink,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    Text(
                        recordName.removeSuffix(".json"),
                        fontSize = 11.sp, color = c.inkFaint,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        },
    ) { pad ->
        val d = obs
        when {
            !loaded -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text(stringResource(R.string.obs_loading), color = c.inkFaint, fontSize = 13.sp)
            }
            d == null -> Box(Modifier.fillMaxSize().padding(36.dp), Alignment.Center) {
                Text(
                    stringResource(R.string.obs_gone),
                    color = c.inkMuted, fontSize = 13.sp, textAlign = TextAlign.Center,
                )
            }
            d.frames.isEmpty() && d.words.isEmpty() -> Box(
                Modifier.fillMaxSize().padding(36.dp), Alignment.Center,
            ) {
                Text(
                    stringResource(R.string.obs_no_walk),
                    color = c.inkMuted, fontSize = 13.sp, textAlign = TextAlign.Center,
                )
            }
            else -> Box(Modifier.fillMaxSize().padding(pad)) {
                ObserverBody(d, data, t, playing, c,
                    onSeek = { playing = false; t = it },
                    onTogglePlay = { playing = !playing },
                )
            }
        }
    }
}

@Composable
private fun ObserverBody(
    d: ObsRecord,
    data: QuranData,
    t: Long,
    playing: Boolean,
    c: IqraColors,
    onSeek: (Long) -> Unit,
    onTogglePlay: () -> Unit,
) {
    val snapshot = remember(d, t) { d.snapshotAt(t) }
    val cur = snapshot.frame
    val ayatIndex = remember(d) { d.ayat.withIndex().associate { (i, a) -> a.key to i } }
    val currentIndex = cur?.let { ayatIndex["${it.surah}:${it.lock}"] } ?: -1
    // Word text is looked up once per record, not once per tick: during
    // playback this composition runs every 60 ms. The record's third key
    // component is the mushaf word index, not a whitespace token index. A
    // multi-word token such as 'بَعْدَ مَا' makes those indexes diverge, so the
    // report and observer must both read `Mushaf.ayahWords`.
    val wordText = remember(d, data) {
        val wordsByAyah = d.words
            .map { it.surah to it.ayah }
            .distinct()
            .associate { (surah, ayah) ->
                val words = if (data.getVerse(surah, ayah) != null)
                    Mushaf.ayahWords(surah, ayah) else emptyList()
                (surah to ayah) to words
            }
        d.words.associate { w ->
            w.key to wordsByAyah[w.surah to w.ayah]?.getOrNull(w.idx - 1)
        }
    }
    // The transport snapshot uses the record's sorted indexes. No word or
    // event list is scanned again on each 60 ms playback tick.
    val heardCount = snapshot.heardCount
    val events = snapshot.events
    val decisions = snapshot.decisions
    val movesSoFar = snapshot.moves
    // An ayah changes only when its first CORRECT or WRONG time is crossed.
    // Rebuilding the strip for every playback tick is unnecessary; the epoch
    // changes only on one of those actual transitions.
    val outcomes = remember(d, snapshot.outcomeEpoch) {
        d.outcomesAtEpoch(snapshot.outcomeEpoch)
    }
    val outcomeCounts = remember(outcomes) {
        val counts = IntArray(3)
        outcomes.forEach { counts[it]++ }
        counts
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Panel(c) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onTogglePlay, modifier = Modifier.size(48.dp)) {
                        Icon(
                            if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            if (playing) stringResource(R.string.obs_pause)
                            else stringResource(R.string.obs_play),
                            tint = c.accent, modifier = Modifier.size(30.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            f("%.1f s", t / 1000f) + "  /  " + f("%.0f s", d.durationMs / 1000f),
                            fontSize = 15.sp, color = c.ink,
                            fontFamily = FontFamily.Monospace,
                        )
                        Text(
                            stringResource(R.string.obs_playback_note),
                            fontSize = 10.sp, color = c.inkFaint,
                        )
                    }
                }
                Slider(
                    value = t.coerceIn(0L, d.durationMs).toFloat(),
                    onValueChange = { onSeek(it.toLong()) },
                    valueRange = 0f..d.durationMs.coerceAtLeast(1L).toFloat(),
                )
                Row {
                    Text(stringResource(R.string.obs_decisions_so_far, decisions),
                        fontSize = 10.sp, color = c.inkFaint)
                    Spacer(Modifier.weight(1f))
                    Text(stringResource(R.string.obs_moves_line, movesSoFar, d.movesCounter),
                        fontSize = 10.sp, color = c.inkFaint)
                }
            }
        }

        item {
            Panel(c) {
                Text(stringResource(R.string.obs_lock_title), fontSize = 11.sp, color = c.inkMuted)
                Spacer(Modifier.height(8.dp))
                if (cur != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.obs_lock_pos, cur.surah, cur.lock),
                            fontSize = 18.sp, color = c.ink,
                            fontFamily = FontFamily.Monospace,
                        )
                        Spacer(Modifier.width(14.dp))
                        // -1 is the frame ring's "not computed", not a coverage.
                        Text(
                            stringResource(R.string.obs_next) + " " +
                                (if (cur.next >= 0f) pct1(cur.next) + "%" else "—") +
                                " · " + stringResource(R.string.obs_here) + " " +
                                (if (cur.here >= 0f) pct1(cur.here) + "%" else "—"),
                            fontSize = 11.sp, color = c.inkMuted,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                } else {
                    // Before the first frame the engine had not yet looked at a
                    // window; saying nothing is honest, a lock of 1:1 is not.
                    Text(stringResource(R.string.obs_no_frame), fontSize = 13.sp, color = c.inkMuted)
                }
                Spacer(Modifier.height(12.dp))
                if (d.ayat.isNotEmpty()) {
                    AyahStrip(
                        outcomes = outcomes,
                        good = c.wordGood,
                        bad = c.chartBad,
                        unknown = c.wordUnknown,
                        currentIndex = currentIndex,
                        current = c.accent,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    // The strip's colours are as-of-now states, not the
                    // report's final outcomes, so they are named rather than
                    // assumed: a reader who has seen the report's strip would
                    // otherwise read "grey" as "unjudged at all".
                    LegendRow(c, c.wordGood, stringResource(R.string.obs_legend_clean), outcomeCounts[0])
                    LegendRow(c, c.chartBad, stringResource(R.string.obs_legend_wrong), outcomeCounts[1])
                    LegendRow(c, c.wordUnknown, stringResource(R.string.obs_legend_pending), outcomeCounts[2])
                }
            }
        }

        item {
            Panel(c) {
                Text(stringResource(R.string.obs_decisions_title), fontSize = 11.sp, color = c.inkMuted)
                Text(
                    stringResource(R.string.obs_decisions_sub),
                    fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
                )
                Spacer(Modifier.height(10.dp))
                if (events.isEmpty()) {
                    Text(stringResource(R.string.obs_nothing_decided), fontSize = 12.sp,
                        color = c.inkMuted)
                } else {
                    // A plain Column, capped at the same 200 rows the nested
                    // list showed: a LazyColumn inside this LazyColumn's panel
                    // was a scroll trap - a swipe starting on the feed scrolled
                    // the 320dp inner list and never reached the rest of the
                    // screen. The outer list scrolls; the feed is just rows.
                    Column(Modifier.fillMaxWidth()) {
                        events.subList(0, minOf(200, events.size)).forEach { e ->
                            if (e.kind == "move") {
                                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    Text("→", fontSize = 12.sp, color = c.accent,
                                        modifier = Modifier.padding(end = 8.dp))
                                    Text(e.meta, fontSize = 13.sp, color = c.accent,
                                        modifier = Modifier.weight(1f))
                                    Text(f("%.1f s", e.t / 1000f), fontSize = 10.sp,
                                        color = c.inkFaint, fontFamily = FontFamily.Monospace)
                                }
                            } else {
                                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    Row(Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            when (e.st) {
                                                "CORRECT" -> "✓"
                                                "WRONG" -> "✕"
                                                "UNKNOWN" -> "?"
                                                else -> "—"
                                            },
                                            fontSize = 13.sp,
                                            color = when (e.st) {
                                                "CORRECT" -> c.wordGood
                                                "WRONG" -> c.wordBad
                                                "UNKNOWN" -> c.inkMuted
                                                else -> c.inkFaint
                                            },
                                            modifier = Modifier.padding(end = 8.dp, top = 2.dp),
                                        )
                                        Text(
                                            wordText[e.key]
                                                ?: stringResource(R.string.obs_no_text, e.key),
                                            fontSize = 16.sp, fontFamily = quranFont,
                                            color = when (e.st) {
                                                "WRONG" -> c.wordBad
                                                "CORRECT" -> c.ink
                                                else -> c.inkMuted
                                            },
                                        )
                                    }
                                    Text(
                                        f("%.1f s", e.t / 1000f) + " · " + e.key,
                                        fontSize = 10.sp, color = c.inkFaint,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Panel(c) {
                Text(stringResource(R.string.obs_heard_title), fontSize = 11.sp, color = c.inkMuted)
                Spacer(Modifier.height(8.dp))
                if (!d.hasEmTimes) {
                    Text(
                        stringResource(R.string.obs_no_em_times, d.units.size),
                        fontSize = 12.sp, lineHeight = 17.sp, color = c.inkMuted,
                    )
                } else if (heardCount == 0) {
                    Text(stringResource(R.string.obs_nothing_heard), fontSize = 12.sp, color = c.inkMuted)
                } else {
                    Text(
                        d.units.subList(maxOf(0, heardCount - 48), heardCount)
                            .joinToString(" ") { it.first },
                        fontSize = 20.sp, lineHeight = 34.sp, fontFamily = quranFont,
                        color = c.inkMuted,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.obs_units_heard, heardCount, d.units.size),
                        fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
                    )
                }
            }
        }

        item {
            Panel(c) {
                Text(stringResource(R.string.obs_limits_title), fontSize = 11.sp, color = c.inkMuted)
                Spacer(Modifier.height(8.dp))
                // stringResource only resolves in composable context, so the three
                // sentences are resolved before the (non-composable) buildString.
                val limitsAudio = stringResource(R.string.obs_limits_audio)
                val limitsAdvisories = stringResource(
                    R.string.obs_limits_advisories, d.advisoryCount,
                )
                val limitsCoverage = stringResource(R.string.obs_limits_coverage)
                Text(
                    limitsAudio + limitsAdvisories + limitsCoverage,
                    fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
                )
            }
        }
    }
}

@Composable
private fun LegendRow(c: IqraColors, colour: androidx.compose.ui.graphics.Color,
                      label: String, n: Int) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(9.dp).height(9.dp)
            .clip(RoundedCornerShape(3.dp)).background(colour))
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 11.sp, color = c.inkMuted, modifier = Modifier.weight(1f))
        Text("$n", fontSize = 11.sp, color = c.inkFaint, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun Panel(c: IqraColors, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = IqraShape.card,
        colors = CardDefaults.cardColors(containerColor = c.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}

// ---- the record, read for the walk ----------------------------------------

private class ObsFrame(
    val t: Long, val surah: Int, val lock: Int,
    val next: Float, val here: Float, val tag: Int,
)

private class ObsWord(
    val key: String, val surah: Int, val ayah: Int, val idx: Int,
    val st: String, val wt: Long,
)

private class ObsAyah(val key: String, val surah: Int, val ayah: Int)

/** One feed line: a verdict at its `wt`, or a lock move at its frame time. */
private class ObsEvent(
    val t: Long, val kind: String,
    val key: String = "", val st: String = "", val meta: String = "",
)

private class ObsSnapshot(
    val frame: ObsFrame?,
    val events: List<ObsEvent>,
    val decisions: Int,
    val moves: Int,
    val heardCount: Int,
    val outcomeEpoch: Int,
)

private class ObsRecord(
    val durationMs: Long,
    val frames: List<ObsFrame>,
    val words: List<ObsWord>,
    val units: List<Pair<String, Long>>,
    val hasEmTimes: Boolean,
    val ayat: List<ObsAyah>,
    val movesCounter: Int,
    val advisoryCount: Int,
) {
    // Built while the record is parsed on IO. Playback only searches these
    // indexes; it never rebuilds or sorts the session on the main thread.
    private val timeline: List<ObsEvent> = feedAt(Long.MAX_VALUE)
    private val decisionPrefix = IntArray(timeline.size + 1)
    private val movePrefix = IntArray(timeline.size + 1)
    private val firstCorrect: Map<String, Long>
    private val firstWrong: Map<String, Long>
    private val outcomeTimes: LongArray

    init {
        timeline.forEachIndexed { i, event ->
            decisionPrefix[i + 1] = decisionPrefix[i] + if (event.kind == "word") 1 else 0
            movePrefix[i + 1] = movePrefix[i] + if (event.kind == "move") 1 else 0
        }
        val knownAyahs = ayat.map { "${it.surah}:${it.ayah}" }.toHashSet()
        val correct = HashMap<String, Long>()
        val wrong = HashMap<String, Long>()
        words.forEach { w ->
            val key = "${w.surah}:${w.ayah}"
            if (key !in knownAyahs) return@forEach
            when (w.st) {
                "CORRECT" -> correct[key] = minOf(correct[key] ?: Long.MAX_VALUE, w.wt)
                "WRONG" -> wrong[key] = minOf(wrong[key] ?: Long.MAX_VALUE, w.wt)
            }
        }
        firstCorrect = correct
        firstWrong = wrong
        outcomeTimes = (correct.values + wrong.values).distinct().sorted().toLongArray()
    }

    /** The last frame at or before [t]; null before the first frame. */
    private fun frameAt(t: Long): ObsFrame? {
        var lo = 0
        var hi = frames.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (frames[mid].t <= t) lo = mid + 1 else hi = mid
        }
        return if (lo == 0) null else frames[lo - 1]
    }

    /**
     * Everything with a time at or before [t], newest first: word verdicts
     * (wt) and lock moves (frames where the lock or surah changed).
     */
    private fun feedAt(t: Long): List<ObsEvent> {
        val out = ArrayList<ObsEvent>(words.size / 4 + 64)
        words.forEach { w ->
            if (w.wt in 0..t) {
                out.add(ObsEvent(w.wt, "word", key = w.key, st = w.st))
            }
        }
        var prev: ObsFrame? = null
        frames.forEach { f ->
            val p = prev
            if (p != null && f.t <= t && (f.lock != p.lock || f.surah != p.surah)) {
                val label = when (f.tag) {
                    2 -> "surah handoff → ${f.surah}:${f.lock}"
                    3 -> "page escape → ${f.surah}:${f.lock}"
                    else -> "lock → ${f.surah}:${f.lock}"
                }
                out.add(ObsEvent(f.t, "move", meta = label))
            }
            prev = f
        }
        out.sortByDescending { it.t }
        return out
    }

    private fun firstEventAtOrBefore(t: Long): Int {
        // timeline is newest first, so the eligible suffix starts at the first
        // event whose time is no later than t.
        var lo = 0
        var hi = timeline.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (timeline[mid].t > t) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun heardCountAt(t: Long): Int {
        var lo = 0
        var hi = units.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (units[mid].second <= t) lo = mid + 1 else hi = mid
        }
        return lo
    }

    private fun outcomeEpoch(t: Long): Int {
        var lo = 0
        var hi = outcomeTimes.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (outcomeTimes[mid] <= t) lo = mid + 1 else hi = mid
        }
        return lo
    }

    fun outcomesAtEpoch(epoch: Int): List<Int> {
        val index = epoch.coerceIn(0, outcomeTimes.size)
        val cutoff = if (index == 0) Long.MIN_VALUE else outcomeTimes[index - 1]
        return ayat.map { a ->
            val key = "${a.surah}:${a.ayah}"
            when {
                firstWrong[key]?.let { it <= cutoff } == true -> 1
                firstCorrect[key]?.let { it <= cutoff } == true -> 0
                else -> 2
            }
        }
    }

    fun snapshotAt(t: Long): ObsSnapshot {
        val start = firstEventAtOrBefore(t)
        val size = timeline.size
        return ObsSnapshot(
            frame = frameAt(t),
            events = timeline.subList(start, size),
            decisions = decisionPrefix[size] - decisionPrefix[start],
            moves = movePrefix[size] - movePrefix[start],
            heardCount = heardCountAt(t),
            outcomeEpoch = outcomeEpoch(t),
        )
    }
}

private fun parseObsRecord(json: String): ObsRecord? = try {
    val o = JSONObject(json)
    val started = o.optLong("startedAt", 0L)
    val flushed = o.optLong("flushedAt", 0L)

    val frames = ArrayList<ObsFrame>()
    o.optJSONArray("frames")?.let { fa ->
        for (i in 0 until fa.length()) {
            val f = fa.optJSONObject(i) ?: continue
            frames.add(
                ObsFrame(
                    t = f.optLong("t", -1L),
                    surah = f.optInt("s", 0),
                    lock = f.optInt("lock", 0),
                    next = f.optDouble("next", -1.0).toFloat(),
                    here = f.optDouble("here", -1.0).toFloat(),
                    tag = f.optInt("tag", 0),
                ),
            )
        }
    }
    frames.removeAll { it.t < 0L }

    val words = ArrayList<ObsWord>()
    o.optJSONArray("words")?.let { wa ->
        for (i in 0 until wa.length()) {
            val w = wa.optJSONObject(i) ?: continue
            val key = w.optString("key")
            val parts = key.split(":")
            words.add(
                ObsWord(
                    key = key,
                    surah = parts.getOrNull(0)?.toIntOrNull() ?: 0,
                    ayah = parts.getOrNull(1)?.toIntOrNull() ?: 0,
                    idx = parts.getOrNull(2)?.toIntOrNull() ?: 0,
                    st = w.optString("st"),
                    wt = if (w.has("wt")) w.optLong("wt", -1L) else -1L,
                ),
            )
        }
    }

    val emissions = o.optJSONArray("emissions")
    val emMs = o.optJSONArray("emMs")
    val units = ArrayList<Pair<String, Long>>()
    if (emissions != null && emMs != null) {
        val n = minOf(emissions.length(), emMs.length())
        for (i in 0 until n) {
            units.add(emissions.optString(i) to emMs.optLong(i, -1L))
        }
    }

    val ayat = ArrayList<ObsAyah>()
    o.optJSONArray("ayahStatus")?.let { aa ->
        for (i in 0 until aa.length()) {
            val a = aa.optJSONObject(i) ?: continue
            val key = a.optString("ayah")
            val parts = key.split(":")
            ayat.add(
                ObsAyah(
                    key = key,
                    surah = parts.getOrNull(0)?.toIntOrNull() ?: 0,
                    ayah = parts.getOrNull(1)?.toIntOrNull() ?: 0,
                ),
            )
        }
    }
    ayat.sortWith(compareBy({ it.surah }, { it.ayah }))

    val advisoryCount = o.optJSONArray("advisories")?.let { adv ->
        (0 until adv.length()).sumOf { adv.optJSONObject(it)?.optInt("count", 0) ?: 0 }
    } ?: 0
    val moves = o.optJSONObject("counters")?.optInt("moves", 0) ?: 0

    // The session's own span. Wall clock (flushed - started) and the monotonic
    // clocks the walk uses (frames, wt, emMs) are different instruments and can
    // disagree by a second; the slider spans the furthest anything is known to
    // have happened, so nothing with a time is ever off the end of it.
    var dur = (flushed - started).coerceAtLeast(0L)
    frames.forEach { dur = maxOf(dur, it.t) }
    words.forEach { if (it.wt > 0) dur = maxOf(dur, it.wt) }
    units.forEach { if (it.second > 0) dur = maxOf(dur, it.second) }

    ObsRecord(
        durationMs = dur,
        frames = frames,
        words = words,
        units = units,
        hasEmTimes = units.isNotEmpty(),
        ayat = ayat,
        movesCounter = moves,
        advisoryCount = advisoryCount,
    )
} catch (e: Exception) {
    null
}
