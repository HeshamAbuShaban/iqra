package com.iqra.quran.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqra.quran.R
import com.iqra.quran.data.Mushaf
import com.iqra.quran.data.MushafPage
import com.iqra.quran.data.MushafWord
import com.iqra.quran.data.PracticeLog
import com.iqra.quran.data.QuranData
import com.iqra.quran.data.SurahInfo
import com.iqra.quran.ui.theme.ActivityHeatmap
import com.iqra.quran.ui.theme.IqraColors
import com.iqra.quran.ui.theme.LocalIqraColors
import com.iqra.quran.ui.theme.TrendLine
import com.iqra.quran.ui.theme.TrendPoint
import com.iqra.quran.ui.theme.trendX
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Everything you have practised, told as a practice history rather than a
 * diagnostics dump.
 *
 * WHAT THIS REPLACES, AND WHY IT HAD TO BE REPLACED
 * -------------------------------------------------
 * The previous version of this surface was, in order: a streak card, a card that
 * said "the lock moved N times over M evaluations, so the recitation was heard",
 * two integer percentages, fourteen identical boxes filled or not, a list of
 * surahs with a bar whose formula was accuracy x ln(ayahs), a list of words drawn
 * with red error pips that were mostly words the user had got RIGHT, and a list of
 * recent sessions.
 *
 * Almost none of that was a style complaint. Three of those items were wrong:
 *
 *  - "evaluations" is a 4 Hz audio poll count. Quoting a sampling rate to someone
 *    reciting from memory is not information.
 *  - The words list showed correct words as errors, because the parser counted
 *    every verdict the engine recorded as a miss. The engine started recording
 *    CORRECT in cf9a2bb; the filter did not move with it.
 *  - "N ayat" was a sum of distinct-surah counts.
 *
 * And the omission mattered more than the errors: there was no trend, no
 * comparison, no baseline and no date anywhere. A number with nothing to be
 * measured against is a number you cannot act on, which is the whole reason to
 * collect it.
 */
@Composable
fun PracticeScreen(
    data: QuranData,
    onOpen: (Int, Int) -> Unit,
    onOpenSession: (String) -> Unit,
    onBack: () -> Unit,
) {
    val c = LocalIqraColors.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val tick by ReaderPrefs.tick.collectAsStateWithLifecycle()
    val summary = rememberSummary(ctx, data, tick)
    var deleteCandidate by remember { mutableStateOf<String?>(null) }
    var manageFor by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val pages = rememberMushafPages(ctx)

    Scaffold(
        containerColor = c.ground,
        topBar = {
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp, end = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = c.inkMuted)
                }
                Text(
                    stringResource(R.string.practice_title),
                    fontSize = 19.sp,
                    color = c.ink,
                    modifier = Modifier.weight(1f),
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                )
            }
        },
    ) { pad ->
        when {
            summary == null -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                CircularProgressIndicator(color = c.accent)
            }

            summary.isEmpty -> EmptyPractice(c)

            else -> {
                val s = summary
                // Words to work on, keyed as the engine keys them. The text
                // must come from the mushaf table: a hard word's `key` uses the
                // mushaf word index, and the whitespace split this replaces
                // disagreed with it from the first multi-word token - printing
                // the wrong word at the top of "words you got wrong". A word
                // whose text cannot be resolved falls back to naming its ayah,
                // never to inventing text (rule 10).
                val hardWords = remember(pages, s.hardest) {
                    val bySurah = HashMap<Int, List<MushafWord>>()
                    s.hardest.associate { w ->
                        val inSurah = bySurah.getOrPut(w.surah) {
                            pages?.let { Mushaf.wordsForSurah(it, w.surah) }.orEmpty()
                        }
                        w.key to inSurah
                            .firstOrNull { it.verse == w.ayah && it.wordInVerse == w.wordInAyah }
                            ?.text
                    }
                }
                LazyColumn(
                    Modifier.fillMaxSize().padding(pad),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // The studio opens on the four numbers a reciter acts on,
                    // then one chart. The old surface stacked a headline ring,
                    // an accuracy trend and a pace trend as three separate
                    // panels, so the same week appeared three times in three
                    // shapes and none of them could be compared with another.
                    item("kpis") { StudioKpis(s, c) }
                    item("chart") { StudioChart(s, c) }
                    item("plan") { RevisionPlanCard(s, data, pages, c, onOpen) }
                    if (s.recent.isNotEmpty()) item("recent") {
                        RecentSessionsCard(s, data, c, onOpenSession, onManage = { manageFor = it })
                    }
                    item("activity") { ActivityCard(s, c) }
                    if (s.surahs.isNotEmpty()) item("surahs") { SurahMasteryCard(s, data, c, onOpen) }
                    if (s.hardest.isNotEmpty()) item("hard") { HardestWordsCard(s, data, c, hardWords, pages, onOpen) }
                    item("lab") { EngineLabCard(s, c, onOpenSession) }
                    item("foot") { Text(
                        stringResource(R.string.practice_footnote),
                        fontSize = 11.sp, lineHeight = 16.sp, color = c.inkFaint,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                    )
                    }
                }
                manageFor?.let { name ->
                    // The friendly title, from the same summary the row read -
                    // a raw file name told the reciter nothing about which
                    // recitation they were holding.
                    val held = summary?.recent?.firstOrNull { it.name == name }
                    val lang = uiLanguage(LocalConfiguration.current)
                    val heldTitle = held?.let { r ->
                        r.safePosition?.let { (sn, _) ->
                            data.surahInfo(sn)?.displayName(LocalConfiguration.current)
                                ?: stringResource(R.string.home_surah_n, n(sn))
                        } ?: stringResource(R.string.practice_row_session, shortDateLocalized(r.dayKey, lang))
                    } ?: name
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { manageFor = null },
                        title = { Text(heldTitle, fontSize = 15.sp) },
                        text = null,
                        confirmButton = {
                            TextButton(onClick = {
                                manageFor = null
                                onOpenSession(name)
                            }) { Text(stringResource(R.string.practice_manage_report), color = c.accent) }
                        },
                        dismissButton = {
                            TextButton(onClick = {
                                manageFor = null
                                deleteCandidate = name
                            }) { Text(stringResource(R.string.practice_manage_delete), color = c.wordBad) }
                        },
                        containerColor = c.surface,
                    )
                }
                deleteCandidate?.let { name ->
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { deleteCandidate = null },
                        title = { Text(stringResource(R.string.practice_delete_title)) },
                        text = { Text(stringResource(R.string.practice_delete_body)) },
                        confirmButton = {
                            TextButton(onClick = {
                                deleteCandidate = null
                                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                    PracticeLog.deleteSession(ctx, name)
                                    ReaderPrefs.refresh()
                                }
                            }) { Text(stringResource(R.string.practice_delete_yes), color = c.wordBad) }
                        },
                        dismissButton = {
                            TextButton(onClick = { deleteCandidate = null }) {
                                Text(stringResource(R.string.practice_delete_no))
                            }
                        },
                        containerColor = c.surface,
                    )
                }
            }
        }
    }
}

/** Read the summary off the main thread; the aggregate rewrite makes this IO. */
@Composable
private fun rememberSummary(ctx: android.content.Context, data: QuranData, tick: Int):
    PracticeLog.Summary? {
    var st: PracticeLog.Summary? by remember { mutableStateOf(null) }
    LaunchedEffect(ctx, tick) {
        st = withContext(Dispatchers.IO) { PracticeLog.summarise(ctx, data) }
    }
    return st
}

/**
 * The mushaf word table, loaded off the main thread; [Mushaf.load] caches it
 * process-wide, so this is one heavy read and then cheap. The screen needs it
 * because a hard word's key is the mushaf word index, which need not match a
 * whitespace position in the verse text.
 */
@Composable
private fun rememberMushafPages(ctx: android.content.Context): List<MushafPage>? {
    var pages: List<MushafPage>? by remember { mutableStateOf(null) }
    LaunchedEffect(ctx) {
        pages = Mushaf.load(ctx)
    }
    return pages
}

@Composable
private fun EmptyPractice(c: IqraColors) {
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Column(
            Modifier.padding(36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(64.dp).clip(RoundedCornerShape(32.dp))
                    .background(c.accent.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Text("۞", fontSize = 26.sp, color = c.accent)
            }
            Spacer(Modifier.height(18.dp))
            Text(
                stringResource(R.string.practice_empty_title),
                fontSize = 17.sp, color = c.ink,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.practice_empty_body),
                fontSize = 13.sp, lineHeight = 19.sp, color = c.inkMuted,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// ---- cards ---------------------------------------------------------------

@Composable
private fun Panel(c: IqraColors, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(c.surface)
            .padding(16.dp),
    ) { content() }
}

@Composable
private fun PanelTitle(title: String, sub: String?, c: IqraColors) {
    Text(
        title,
        fontSize = 11.sp, color = c.inkMuted,
        letterSpacing = 1.1.sp,
        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
    )
    if (sub != null) {
        Spacer(Modifier.height(3.dp))
        Text(sub, fontSize = 11.sp, lineHeight = 15.sp, color = c.inkFaint)
    }
}

/**
 * The four numbers the studio opens on.
 *
 * The old surface put an accuracy ring, an accuracy trend and a pace trend in
 * three separate panels, so one week appeared three times in three shapes and
 * none of them could be compared with another. These are the same numbers, in
 * one row of figures with their comparison attached.
 *
 * A delta is only drawn when BOTH the current seven days and the seven before
 * them carry a decided word. With one week there is no baseline, and the old
 * card's "level with your previous session" compared against a session that did
 * not exist.
 */
@Composable
private fun StudioKpis(s: PracticeLog.Summary, c: IqraColors) {
    val today = todayKey()
    val cut7 = PracticeLog.shiftDay(today, -6)
    val cut14 = PracticeLog.shiftDay(today, -13)
    val priorCut = PracticeLog.shiftDay(today, -7)
    val current = s.series.filter { it.dayKey in cut7..today }
    val prior = s.series.filter { it.dayKey in cut14..priorCut }

    val accNow = pooledAccuracy(current)
    val accPrev = pooledAccuracy(prior)
    val paceNow = meanPace(current)
    val pacePrev = meanPace(prior)
    val accDelta = if (accNow != null && accPrev != null) (accNow - accPrev) * 100f else null
    val paceDelta = if (paceNow != null && pacePrev != null) paceNow - pacePrev else null

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KpiTile(
                label = stringResource(R.string.studio_clarity),
                value = s.accuracy?.let { pct1(it) } ?: "—",
                unit = if (s.accuracy != null) "%" else null,
                hint = stringResource(R.string.studio_clarity_sub),
                delta = accDelta,
                c = c,
            )
            KpiTile(
                label = stringResource(R.string.studio_ayat_done),
                value = s.ayatDone?.let { n(it) } ?: "—",
                unit = null,
                hint = if (s.ayatDone != null) stringResource(R.string.studio_ayat_done_sub)
                else stringResource(R.string.practice_all_time),
                delta = null,
                c = c,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KpiTile(
                label = stringResource(R.string.practice_streak_days),
                value = n(s.currentStreak),
                unit = null,
                hint = stringResource(R.string.practice_streak_best, n(s.longestStreak)),
                delta = null,
                c = c,
            )
            KpiTile(
                label = stringResource(R.string.studio_metric_pace),
                value = meanPace(s.series)?.let {
                    java.lang.String.format(java.util.Locale.US, "%.0f", it)
                } ?: "—",
                unit = null,
                hint = stringResource(R.string.practice_wpm),
                delta = paceDelta,
                c = c,
            )
        }
        if (accDelta != null || paceDelta != null) {
            Text(
                stringResource(R.string.studio_vs_prior),
                fontSize = 10.sp, color = c.inkFaint,
                modifier = Modifier.padding(start = 4.dp),
            )
        }

        // The accounting the headline needs. Accuracy drops UNKNOWN from both
        // sides, which is right for "how well did you read" and wrong for "how
        // much did the app understand", so the second figure is shown rather
        // than the first being quietly flattering.
        val full = s.accuracyWithUnknown
        if (full != null && s.accuracy != null && s.accuracy - full > 0.02f) {
            Text(
                stringResource(
                    R.string.practice_accuracy_with_unknown,
                    n(100 - (full * 100).toInt()), pct1(full),
                ),
                fontSize = 11.sp, lineHeight = 16.sp, color = c.inkMuted,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

/** A figure, its label, and a comparison that names what it compares against. */
@Composable
private fun RowScope.KpiTile(
    label: String,
    value: String,
    unit: String?,
    hint: String,
    delta: Float?,
    c: IqraColors,
) {
    Column(
        Modifier
            .weight(1f)
            .clip(RoundedCornerShape(16.dp))
            .background(c.surface)
            .border(1.dp, c.hairline, RoundedCornerShape(16.dp))
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label, Modifier.weight(1f),
                fontSize = 10.sp, lineHeight = 13.sp, color = c.inkMuted,
            )
            if (delta != null) DeltaPill(delta, c)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                value, fontSize = 24.sp, lineHeight = 27.sp, color = c.ink,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
            )
            if (unit != null) Text(
                unit, fontSize = 12.sp, color = c.inkMuted,
                modifier = Modifier.padding(start = 1.dp, bottom = 4.dp),
            )
        }
        Spacer(Modifier.height(3.dp))
        Text(hint, fontSize = 10.sp, lineHeight = 13.sp, color = c.inkFaint, maxLines = 2)
    }
}

@Composable
private fun DeltaPill(delta: Float, c: IqraColors) {
    val good = delta >= 0f
    val colour = if (good) c.chartGood else c.chartBad
    Text(
        (if (good) "↑ " else "↓ ") + n1(kotlin.math.abs(delta)),
        fontSize = 10.sp, color = colour,
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(colour.copy(alpha = 0.12f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/**
 * One chart for the whole practice history.
 *
 * Range and measure are separate controls because they answer different
 * questions: "the last month" is a slice, "pace" is a measure. Drawing every
 * measure at once on one axis was the alternative and it is a lie - accuracy is
 * a fraction, pace is a rate, and a shared axis invents a relationship.
 */
@Composable
private fun StudioChart(s: PracticeLog.Summary, c: IqraColors) {
    var range by remember { mutableStateOf(1) }
    var metric by remember { mutableStateOf(0) }
    val days = when (range) {
        0 -> 7
        1 -> 30
        else -> null
    }
    val cutoff = days?.let { PracticeLog.shiftDay(todayKey(), -(it - 1)) } ?: 0L
    val scoped = s.series.filter { it.dayKey >= cutoff }
    val points = when (metric) {
        0 -> scoped.filter { it.accuracy != null && it.judged > 0 }
        1 -> scoped.filter { it.wpm > 1.0 && it.judged > 0 }
        else -> scoped.filter { it.judged > 0 }
    }
    val colour = when (metric) {
        0 -> c.series1
        1 -> c.series2
        else -> c.accent
    }
    val wpmUnit = stringResource(R.string.practice_wpm)
    // A date followed by a number reorders under an RTL paragraph: "29 Nov ·
    // 96.8%" came out as "Nov · 96.8% 29". The isolate keeps the readout in
    // the order it was built, whatever the interface direction.
    val scrubLabels = points.map { p ->
        "\u202D" + shortDate(p.dayKey) + " · " + when (metric) {
            0 -> pct1(p.accuracy ?: 0f) + "%"
            1 -> java.lang.String.format(java.util.Locale.US, "%.0f", p.wpm) + " " + wpmUnit
            else -> stringResource(R.string.practice_row_words, n(p.judged))
        } + "\u202C"
    }
    val yOf: (PracticeLog.SessionPoint) -> Float = when (metric) {
        0 -> { p -> p.accuracy ?: 0f }
        1 -> { p -> p.wpm.toFloat() }
        else -> { p -> p.judged.toFloat() }
    }

    Panel(c) {
        PanelTitle(
            stringResource(R.string.studio_chart_title),
            stringResource(R.string.studio_chart_sub, n(scoped.size)),
            c,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StudioChip(stringResource(R.string.studio_range_7d), range == 0, c) { range = 0 }
            StudioChip(stringResource(R.string.studio_range_30d), range == 1, c) { range = 1 }
            StudioChip(stringResource(R.string.studio_range_all), range == 2, c) { range = 2 }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StudioChip(stringResource(R.string.studio_metric_accuracy), metric == 0, c) { metric = 0 }
            StudioChip(stringResource(R.string.studio_metric_pace), metric == 1, c) { metric = 1 }
            StudioChip(stringResource(R.string.studio_metric_volume), metric == 2, c) { metric = 2 }
        }
        Spacer(Modifier.height(14.dp))

        if (points.isEmpty()) {
            Text(
                stringResource(R.string.studio_chart_empty),
                fontSize = 11.sp, lineHeight = 16.sp, color = c.inkFaint,
            )
            return@Panel
        }

        val ys = points.map(yOf)
        val yMin: Float
        val yMax: Float
        when (metric) {
            0 -> {
                val mn = ys.minOrNull() ?: 0f
                val mx = ys.maxOrNull() ?: 1f
                yMin = (mn - 0.04f).coerceAtLeast(0f)
                yMax = (mx + 0.04f).coerceAtMost(1f).let {
                    if (it <= yMin) (yMin + 0.1f).coerceAtMost(1f) else it
                }
            }
            1 -> {
                val mn = ys.minOrNull() ?: 0f
                val mx = ys.maxOrNull() ?: 20f
                yMin = (mn - 10f).coerceAtLeast(0f)
                yMax = (mx + 10f).let { if (it <= yMin) yMin + 20f else it }
            }
            else -> {
                yMin = 0f
                yMax = ((ys.maxOrNull() ?: 1f) * 1.15f).coerceAtLeast(1f)
            }
        }

        TrendLine(
            points = points.mapIndexed { i, p ->
                TrendPoint(trendX(i, points.size), yOf(p), shortDate(p.dayKey))
            },
            line = colour,
            fill = colour,
            yMin = yMin,
            yMax = yMax,
            gridLines = 3,
            gridSuffix = if (metric == 0) "%" else "",
            gridColor = c.hairline,
            labelColor = c.inkFaint,
            bars = if (metric == 0) points.map { it.judged.toFloat() } else emptyList(),
            barColor = colour.copy(alpha = 0.12f),
            modifier = Modifier.fillMaxWidth().height(152.dp),
            scrub = if (points.size > 1) { i -> scrubLabels.getOrNull(i) } else null,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            when (metric) {
                0 -> stringResource(R.string.practice_accuracy_chart_hint)
                1 -> stringResource(R.string.practice_pace_hint)
                else -> stringResource(R.string.studio_chart_scrub)
            },
            fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
        )
    }
}

@Composable
private fun StudioChip(label: String, selected: Boolean, c: IqraColors, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(if (selected) c.accent.copy(alpha = 0.14f) else Color.Transparent)
            .border(
                1.dp,
                if (selected) c.accent.copy(alpha = 0.36f) else c.hairline,
                RoundedCornerShape(9.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            label, fontSize = 11.sp,
            color = if (selected) c.accent else c.inkMuted,
        )
    }
}

/**
 * The engine's own shelf.
 *
 * Observer, console and blame diagnostics belong in the session report, where
 * the record they describe is open. What belongs here is the one durable thing
 * they say across sessions: which advisories the engine kept filing. Collapsed
 * by default so a reciter's practice surface is not a developer console.
 */
@Composable
private fun EngineLabCard(
    s: PracticeLog.Summary,
    c: IqraColors,
    onOpenSession: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val byKind = remember(s.recent) {
        s.recent.flatMap { it.advisories }
            .groupBy { it.kind }
            .mapValues { (_, notes) -> notes.map { it.key }.distinct().size }
            .toList()
            .sortedByDescending { it.second }
    }
    Panel(c) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                PanelTitle(
                    stringResource(R.string.studio_engine_lab),
                    stringResource(R.string.studio_engine_lab_sub),
                    c,
                )
            }
            Text(if (open) "▴" else "▾", fontSize = 12.sp, color = c.inkFaint)
        }
        if (!open) return@Panel
        Spacer(Modifier.height(12.dp))
        if (byKind.isEmpty()) {
            Text(
                stringResource(R.string.studio_engine_lab_empty),
                fontSize = 11.sp, lineHeight = 16.sp, color = c.inkFaint,
            )
        } else {
            byKind.forEach { (kind, words) ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        kind, fontFamily = FontFamily.Monospace, fontSize = 10.5.sp,
                        color = c.inkMuted, modifier = Modifier.weight(1f),
                    )
                    Text(
                        stringResource(R.string.studio_engine_lab_words, n(words)),
                        fontSize = 10.5.sp, color = c.inkFaint,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.studio_engine_lab_note),
            fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
        )
        s.recent.firstOrNull()?.let { latest ->
            TextButton(onClick = { onOpenSession(latest.name) }) {
                Text(
                    stringResource(R.string.studio_engine_lab_open) + " →",
                    fontSize = 11.sp, color = c.accent,
                )
            }
        }
    }
}

/** Pooled accuracy over a window: correct / judged, weighted by each session's own count. */
private fun pooledAccuracy(points: List<PracticeLog.SessionPoint>): Float? {
    val judged = points.filter { it.accuracy != null && it.judged > 0 }
    val total = judged.sumOf { it.judged }
    if (total <= 0) return null
    return judged.sumOf { ((it.accuracy ?: 0f) * it.judged).toDouble() }.toFloat() / total
}

/** Mean pace over sessions that actually judged a word. A rate over nothing is not zero. */
private fun meanPace(points: List<PracticeLog.SessionPoint>): Float? {
    val paced = points.filter { it.wpm > 1.0 && it.judged > 0 }
    if (paced.isEmpty()) return null
    return paced.sumOf { it.wpm }.toFloat() / paced.size
}

@Composable
private fun ActivityCard(s: PracticeLog.Summary, c: IqraColors) {
    val vol = remember(s.series) {
        s.series.groupBy { it.dayKey }
            .mapValues { (_, v) -> v.sumOf { it.judged } }
    }
    Panel(c) {
        PanelTitle(
            stringResource(R.string.practice_activity_title),
            stringResource(R.string.practice_active_days, n(s.activeDays)),
            c,
        )
        Spacer(Modifier.height(18.dp))
        ActivityHeatmap(
            days = s.days,
            volume = vol,
            weeks = 26,
            accent = c.accent,
            empty = c.chartEmpty,
            frame = c.inkFaint,
            todayKey = todayKey(),
            modifier = Modifier.fillMaxWidth().height(120.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.practice_activity_hint),
            fontSize = 10.sp, color = c.inkFaint,
        )
    }
}

@Composable
private fun SurahMasteryCard(
    s: PracticeLog.Summary,
    data: QuranData,
    c: IqraColors,
    onOpen: (Int, Int) -> Unit,
) {
    val rows = s.surahs.filter { it.judged > 0 }.take(10)
    Panel(c) {
        PanelTitle(
            stringResource(R.string.practice_by_surah),
            if (s.surahs.size > 10) stringResource(R.string.practice_top_of, n(s.surahs.size)) else null,
            c,
        )
        Spacer(Modifier.height(12.dp))
        rows.forEach { p ->
            val info: SurahInfo? = data.surahInfo(p.surah)
            Row(
                Modifier.fillMaxWidth().padding(vertical = 7.dp).clickable {
                    onOpen(p.surah, info?.startPage ?: 1)
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "${p.surah}",
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                    color = c.gold, modifier = Modifier.width(20.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        info?.displayName(LocalConfiguration.current)
                            ?: stringResource(R.string.home_surah_n, n(p.surah)),
                        fontSize = 13.sp, color = c.ink,
                    )
                    // "reached N of M" and "N sessions" are composed from
                    // resources so Arabic can reorder; the " · " separators
                    // between the three parts stay in code.
                    val reachedTxt =
                        if (p.reached > 0 && p.ayahCount > 0)
                            stringResource(R.string.practice_reached, n(p.reached), n(p.ayahCount))
                        else null
                    val sessionsTxt =
                        if (p.sessions > 1) stringResource(R.string.practice_n_sessions, n(p.sessions)) else null
                    Text(
                        buildString {
                            p.accuracy?.let { append(pct1(it)) }
                            if (reachedTxt != null) {
                                if (isNotEmpty()) append(" · ")
                                append(reachedTxt)
                            }
                            if (sessionsTxt != null) append(" · $sessionsTxt")
                        },
                        fontSize = 10.sp, color = c.inkFaint,
                    )
                }
                CoverageBar(p.mastery, c)
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.practice_mastery_hint),
            fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
        )
    }
}

@Composable
private fun CoverageBar(v: Float, c: IqraColors) {
    val a by animateFloatAsState(v.coerceIn(0f, 1f), tween(600), label = "cov")
    Box(
        Modifier.width(58.dp).height(5.dp).clip(RoundedCornerShape(3.dp))
            .background(c.chartEmpty),
    ) {
        Box(
            Modifier.fillMaxWidth(a).height(5.dp).clip(RoundedCornerShape(3.dp))
                .background(c.accent),
        )
    }
}

/**
 * The revision plan: the app's first forward-looking surface. Every card so
 * far looked backward - what happened; this one turns the accumulated miss
 * counts into WHAT TO RECITE NEXT, ranked by misses and by how long the ayah
 * has gone without a clean pass. The data is the durable aggregate's own;
 * nothing here is invented, and nothing here accuses - an ayah that improved
 * simply leaves the list.
 */
@Composable
private fun RevisionPlanCard(
    s: PracticeLog.Summary,
    data: QuranData,
    pages: List<com.iqra.quran.data.MushafPage>?,
    c: IqraColors,
    onOpen: (Int, Int) -> Unit,
) {
    // One row per AYAH: the words of an ayah share its fate, and the reciter
    // revises ayat, not word indices. Ranked by misses, then by how long ago
    // the ayah was last practised - the stale wound rises.
    val plan = remember(s.hardest) {
        s.hardest.groupBy { "${it.surah}:${it.ayah}" }
            .map { (key, ws) ->
                val first = ws.first()
                val lastSeen = ws.maxOf { it.lastAt }
                Triple(first.surah, first.ayah, Pair(ws.sumOf { it.misses }, lastSeen))
            }
            .sortedWith(
                compareByDescending<Triple<Int, Int, Pair<Int, Long>>> { it.third.first }
                    .thenBy { it.third.second },
            )
            .take(5)
    }
    if (plan.isEmpty()) return
    val lang = uiLanguage(LocalConfiguration.current)
    Panel(c) {
        PanelTitle(
            stringResource(R.string.plan_title),
            stringResource(R.string.plan_sub),
            c,
        )
        Spacer(Modifier.height(10.dp))
        plan.forEach { (surah, ayah, burden) ->
            val verse = data.getVerse(surah, ayah)
            val page = pages?.indexOfFirst { pg ->
                pg.lines.any { ln ->
                    ln.words?.any { it.surah == surah && it.verse == ayah } == true
                } == true
            }?.plus(1) ?: 0
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.ground)
                    .clickable(enabled = page > 0) { onOpen(surah, page) }
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        verse?.textClean
                            ?: stringResource(R.string.report_surah_fallback, n(surah)),
                        fontFamily = quranFont, fontSize = 16.sp, color = c.ink,
                        maxLines = 2,
                    )
                    Text(
                        (data.surahInfo(surah)?.displayName(LocalConfiguration.current)
                            ?: stringResource(R.string.home_surah_n, n(surah)))
                            + " · " + stringResource(R.string.plan_ayah, n(ayah))
                            + " · " + stringResource(R.string.plan_misses, n(burden.first))
                            + " · " + shortDateLocalized(missDayKey(burden.second), lang),
                        fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Text("←", fontSize = 14.sp, color = c.accent)
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

/** The wall-clock of a miss, folded to the day key the dates render from. */
private fun missDayKey(epochMs: Long): Long {
    if (epochMs <= 0L) return 0L
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = epochMs }
    return (cal.get(java.util.Calendar.YEAR) * 100L + cal.get(java.util.Calendar.MONTH) + 1L) * 100L +
        cal.get(java.util.Calendar.DAY_OF_MONTH)
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HardestWordsCard(
    s: PracticeLog.Summary,
    data: QuranData,
    c: IqraColors,
    hardWords: Map<String, String?>,
    pages: List<com.iqra.quran.data.MushafPage>?,
    onOpen: (Int, Int) -> Unit,
) {
    val words = s.hardest.take(12)
    // Grouped by surah, folded: the surah row carries the burden (how many
    // words, how many misses), and a tap unfolds its words in the Qur'an face
    // - each one a door to its own ayah. A flat list of twelve unrelated
    // words made the reciter do the grouping in their head.
    val groups = remember(words, hardWords) {
        words.groupBy { it.surah }.entries
            .map { (surah, ws) ->
                Triple(surah, ws, ws.sumOf { it.misses })
            }
            .sortedByDescending { it.third }
    }
    // `remember`, not `rememberSaveable`: this card is a LazyColumn item, and a
    // saveable holder inside a prefetched/reused item crashes Compose with
    // "Cannot disable reuse from root if it was caused by other groups" when the
    // list is scrolled to the bottom. The open group is transient view state; it
    // need not survive process death.
    var openGroup by remember { mutableStateOf<Int?>(null) }
    Panel(c) {
        PanelTitle(
            stringResource(R.string.practice_hard_title),
            stringResource(R.string.practice_hard_sub),
            c,
        )
        Spacer(Modifier.height(12.dp))
        groups.forEach { (surah, ws, misses) ->
            val info = data.surahInfo(surah)
            val isOpen = openGroup == surah
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.ground)
                    .clickable { openGroup = if (isOpen) null else surah }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        info?.displayName(LocalConfiguration.current)
                            ?: stringResource(R.string.home_surah_n, n(surah)),
                        fontSize = 12.sp, color = if (isOpen) c.accent else c.ink,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        stringResource(R.string.practice_group_meta, ws.size, misses),
                        fontSize = 10.sp, color = c.inkFaint,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (isOpen) "▴" else "▾", fontSize = 11.sp, color = c.inkFaint)
                }
                if (isOpen) {
                    Spacer(Modifier.height(4.dp))
                    ws.forEach { w ->
                        val text = hardWords[w.key]
                        Row(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(9.dp))
                                .clickable {
                                    val page = pages?.indexOfFirst { pg ->
                                        pg.lines.any { ln ->
                                            ln.words?.any { it.surah == surah && it.verse == w.ayah } == true
                                        } == true
                                    }?.plus(1) ?: 0
                                    if (page > 0) onOpen(surah, page)
                                }
                                .padding(horizontal = 6.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text ?: stringResource(R.string.practice_ayah_n, n(w.ayah)),
                                fontFamily = quranFont,
                                fontSize = 16.sp,
                                color = if (text != null) c.ink else c.inkMuted,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                stringResource(R.string.practice_word_ref,
                                    info?.displayName(LocalConfiguration.current)
                                        ?: stringResource(R.string.home_surah_n, n(w.surah)), n(w.ayah)),
                                fontSize = 10.sp, color = c.inkFaint,
                            )
                            Spacer(Modifier.width(9.dp))
                            Text(
                                "×" + n(w.misses),
                                fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                                color = c.chartBad,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun RecentSessionsCard(
    s: PracticeLog.Summary,
    data: QuranData,
    c: IqraColors,
    onOpen: (String) -> Unit,
    onManage: (String) -> Unit,
) {
    Panel(c) {
        PanelTitle(
            stringResource(R.string.practice_recent_title),
            stringResource(R.string.practice_recent_sub),
            c,
        )
        Spacer(Modifier.height(10.dp))
        s.recent.forEach { r ->
            // Each session is its own small instrument, recessed into the
            // panel: the accuracy ring carries the same number the report
            // would show, and the night strip below is the session's own
            // timeline - every verdict a mark at the instant it was decided,
            // the heard-density wave beneath it. Both draw only what the
            // record holds; a record without times simply has no strip.
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.ground)
                    .combinedClickable(
                        onClick = { onOpen(r.name) },
                        // The management gesture: a held session names itself
                        // for deletion, with its audio, behind a confirmation.
                        onLongClick = { onManage(r.name) },
                    )
                    .padding(horizontal = 12.dp, vertical = 11.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val a = r.accuracy
                    AccuracyRoundel(
                        fraction = a,
                        label = a?.let { pct1(it) } ?: "—",
                        colour = when {
                            a == null -> c.inkFaint
                            a >= 0.95f -> c.chartGood
                            a >= 0.8f -> c.accent
                            else -> c.chartBad
                        },
                        c = c,
                    )
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f)) {
                        val pos = r.safePosition
                        val lang = uiLanguage(LocalConfiguration.current)
                        Text(
                            pos?.let {
                                "${data.surahInfo(it.first)?.displayName(LocalConfiguration.current)
                                    ?: stringResource(R.string.home_surah_n, n(it.first))} · ${shortDateLocalized(r.dayKey, lang)}"
                            } ?: stringResource(R.string.practice_row_session, shortDateLocalized(r.dayKey, lang)),
                            fontSize = 13.sp, color = c.ink,
                        )
                        // The notes are part of what the session found, and
                        // this list is where a recitation plan is chosen
                        // from - a row that scores but hides its advisories
                        // sends the reader into the report to learn the one
                        // thing they came for. Counted as WORDS AFFECTED,
                        // not events: a per-event kind like LOW_EVIDENCE can
                        // fire per poll, and record #272's 2,750 events sit
                        // on 85 words - the events measure the microphone,
                        // the words are the recitation plan. The report's
                        // detail lines keep the event counts per kind.
                        val notedWords = r.advisories.map { it.key }.distinct().size
                        Text(
                            buildString {
                                // With the denominator where the record carries
                                // one. "29 words" is a number with nothing to be
                                // a number OF - the same session's list showed
                                // "13 words" for a 43-word scope, which reads as
                                // a short session rather than a barely-decided
                                // one. Every fragment here is a resource: an
                                // Arabic row reading "294 of 359 words · 5m ٠٦s ·
                                // finished · ملاحظات..." was three languages in
                                // one line.
                                val scope = r.perAyah.values.sumOf { it.getOrNull(4) ?: 0 }
                                if (scope > 0) append(stringResource(R.string.practice_row_words_of, n(r.judged), n(scope)))
                                else append(stringResource(R.string.practice_row_words, n(r.judged)))
                                val dur = r.durationSec
                                append(" · " + (dur?.let { formatSecs(it) }
                                    ?: stringResource(R.string.practice_row_dur_unknown)))
                                append(if (r.ended) " · " + stringResource(R.string.practice_row_finished)
                                       else " · " + stringResource(R.string.practice_row_ended_early))
                                if (notedWords > 0) append(" · " + stringResource(R.string.practice_row_notes, n(notedWords)))
                            },
                            fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
                        )
                    }
                }
                SessionNightStrip(r, c)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** The accuracy ring: the same number the report shows, drawn as its arc. */
@Composable
private fun AccuracyRoundel(fraction: Float?, label: String, colour: Color, c: IqraColors) {
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        // The arc sweeps in with the composition - the rest of this screen's
        // instruments move; a ring that pops static reads as a placeholder.
        val shown by animateFloatAsState(
            (fraction ?: 0f).coerceIn(0f, 1f), tween(700), label = "roundel",
        )
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 4.dp.toPx()
            val inset = stroke / 2
            val arc = Size(size.width - stroke, size.height - stroke)
            drawArc(
                c.hairline, 0f, 360f, false,
                topLeft = Offset(inset, inset), size = arc,
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
            if (shown > 0f) {
                drawArc(
                    colour, 0f, 360f * shown, false,
                    topLeft = Offset(inset, inset), size = arc,
                    style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        }
        Text(label, fontSize = 11.sp, color = c.ink)
    }
}

/**
 * The session's own night, one strip tall: the heard-density wave beneath
 * (what reached the engine per 250 ms bin, from the record's `emMs`), every
 * decided word a mark at its `wt` instant - gold where the verdict is WRONG,
 * the rest quiet. Drawn only from what the record carries; a record without
 * emission times draws nothing rather than inventing a timeline.
 */
@Composable
private fun SessionNightStrip(r: PracticeLog.Record, c: IqraColors) {
    val span = r.emMs.lastOrNull() ?: return
    if (span <= 0L) return
    Canvas(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .height(30.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(c.ground),
    ) {
        val w = size.width
        val h = size.height
        // the density wave: emissions per 250 ms bin, normalised to the
        // loudest bin - the same envelope the console's night draws
        val bins = IntArray(((span / 250L) + 1).toInt().coerceAtLeast(1))
        r.emMs.forEach { ms ->
            val b = (ms / 250L).toInt()
            if (b in bins.indices) bins[b]++
        }
        val maxB = (bins.maxOrNull() ?: 1).coerceAtLeast(1)
        val waveBottom = h
        val waveTop = h * 0.42f
        val path = Path()
        path.moveTo(0f, waveBottom)
        bins.forEachIndexed { i, n ->
            val x = (i + 0.5f) / bins.size * w
            val y = waveBottom - (n.toFloat() / maxB) * (waveBottom - waveTop)
            path.lineTo(x, y)
        }
        path.lineTo(w, waveBottom)
        path.close()
        drawPath(path, c.accent.copy(alpha = 0.16f))
        // the baseline the verdicts sit on
        drawLine(
            c.hairline, Offset(0f, h * 0.52f), Offset(w, h * 0.52f),
            strokeWidth = 1f,
        )
        // every decided word at its own instant
        r.wordRows.forEach { row ->
            val wt = row.wt?.toFloat() ?: return@forEach
            val x = (wt / span) * w
            when (row.st) {
                "WRONG" -> {
                    drawCircle(
                        c.gold.copy(alpha = 0.28f), radius = 4.5f, center = Offset(x, h * 0.30f),
                    )
                    drawCircle(c.gold, radius = 2.2f, center = Offset(x, h * 0.30f))
                }
                "CORRECT" -> drawCircle(
                    c.accent.copy(alpha = 0.62f), radius = 1.4f, center = Offset(x, h * 0.36f),
                )
                else -> drawCircle(
                    c.inkMuted.copy(alpha = 0.28f), radius = 1.2f, center = Offset(x, h * 0.42f),
                )
            }
        }
    }
}

// ---- shared bits ---------------------------------------------------------

@Composable
private fun Metric(
    colour: Color,
    value: String,
    label: String,
    hint: String? = null,
) {
    // Its own Column, because this is called directly inside Row scopes. Three
    // bare Text children in a Row come out as one line reading "64words per
    // minutemost recent".
    Column {
        Text(value, fontSize = 26.sp, lineHeight = 30.sp, color = colour,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
        Text(label, fontSize = 11.sp, lineHeight = 14.sp, color = colour.copy(alpha = 0.62f))
        if (hint != null) Text(hint, fontSize = 10.sp, lineHeight = 13.sp,
            color = colour.copy(alpha = 0.42f))
    }
}

/** "87.4" not "87". A denominator of one word looks identical to one of 400. Latin digits, always. */
fun pct1(v: Float): String = if (v >= 0.995f) "100" else n1(v * 100)

fun shortDate(dayKey: Long): String {
    // A record with no start time has no day key, and dayKeyOf(0) is 0, which
    // formatted as "0 ?" - a date made entirely of placeholders.
    if (dayKey <= 0L) return "no date"
    val m = (dayKey / 100) % 100
    val d = dayKey % 100
    val mm = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        .getOrNull((m - 1).toInt()) ?: "?"
    return "$d $mm"
}

fun todayKey(): Long {
    val c = java.util.Calendar.getInstance()
    return (c.get(java.util.Calendar.YEAR) * 10000L +
        (c.get(java.util.Calendar.MONTH) + 1) * 100L +
        c.get(java.util.Calendar.DAY_OF_MONTH))
}

/** "45s" under a minute, "2m 05s" above. Used wherever a duration is shown. */
@Composable
fun formatSecs(s: Int): String =
    if (s < 60) stringResource(R.string.practice_secs, n(s))
    else stringResource(R.string.practice_min_secs, n(s / 60), "%02d".format(java.util.Locale.US, s % 60))
