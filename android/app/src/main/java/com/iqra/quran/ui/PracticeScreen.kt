package com.iqra.quran.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MediumTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iqra.quran.R
import com.iqra.quran.data.Mushaf
import com.iqra.quran.data.MushafPage
import com.iqra.quran.data.MushafWord
import com.iqra.quran.data.PracticeLog
import com.iqra.quran.data.QuranData
import com.iqra.quran.ui.theme.ActivityHeatmap
import com.iqra.quran.ui.theme.BulletBars
import com.iqra.quran.ui.theme.BulletRow
import com.iqra.quran.ui.theme.IqraColors
import com.iqra.quran.ui.theme.IqraShape
import com.iqra.quran.ui.theme.LocalIqraColors
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Indices shared by the shell and the existing Now/Trends/Qur’an views. */
internal const val PRACTICE_TAB_NOW = 0
internal const val PRACTICE_TAB_TRENDS = 1
internal const val PRACTICE_TAB_QURAN = 2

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
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PracticeScreen(
    data: QuranData,
    onOpen: (Int, Int) -> Unit,
    onPractise: (surah: Int, from: Int, count: Int) -> Unit,
    onOpenSession: (String) -> Unit,
    onStart: () -> Unit,
    tab: Int,
    onTabChange: (Int) -> Unit,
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
    // A restored value must never select a nonexistent tab in SecondaryTabRow.
    val selectedTab = tab.coerceIn(PRACTICE_TAB_NOW, PRACTICE_TAB_QURAN)

    // A collapsing medium app bar, which is Material's own pattern for a
    // screen whose title and one-line summary should give way to the content
    // as it scrolls. The header this replaces was a hand-built Row that
    // occupied the same height whether the list was at rest or halfway down.
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        containerColor = c.ground,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumTopAppBar(
                title = {
                    Column {
                        Text(
                            stringResource(if (selectedTab == PRACTICE_TAB_TRENDS) R.string.insights_title else R.string.practice_title),
                            fontSize = 21.sp,
                            color = c.ink,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        summary?.let { st ->
                            Text(
                                stringResource(
                                    R.string.practice_header_sub,
                                    n(st.sessions), nGrouped(st.judgedWords),
                                ),
                                fontSize = 11.sp, lineHeight = 14.sp, color = c.inkFaint,
                                maxLines = 1,
                                modifier = Modifier.padding(top = 1.dp),
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.action_back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = c.ground,
                    scrolledContainerColor = c.ground,
                    titleContentColor = c.ink,
                    navigationIconContentColor = c.inkMuted,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { pad ->
        when {
            summary == null -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                CircularProgressIndicator(color = c.accent)
            }

            summary.isEmpty -> EmptyPractice(c, onStart)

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
                // Three short views instead of one eight-card scroll. The
                // old surface put a plan, a chart, a calendar, a surah list,
                // a word list and a diagnostics drawer in a single column, so
                // the thing a reciter opened the screen for - what next - sat
                // above two thousand pixels of history. The segments are the
                // three questions the data answers: how am I doing, when have
                // I practised, and which parts of the Qur'an have I touched.
                Column(Modifier.fillMaxSize().padding(pad)) {
                    // The tabs are Material's secondary tab row: an indicator
                    // and a selected content colour, not three hand-cut pills
                    // in a rounded box. They sit outside the scrolling column
                    // so switching views never scrolls the control away.
                    StudioTabs(selectedTab, c, onTabChange)
                    Crossfade(
                        targetState = selectedTab,
                        animationSpec = tween(180, easing = FastOutSlowInEasing),
                        label = "studio",
                    ) { view ->
                        LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 28.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            when (view) {
                                PRACTICE_TAB_NOW -> {
                                    item("start") { StartPracticeCard(c, onStart) }
                                    item("kpis") { StudioKpis(s, c) }
                                    item("plan") { RevisionPlanCard(s, data, pages, c, onOpen, onPractise) }
                                    if (s.recent.isNotEmpty()) item("recent") {
                                        RecentSessionsCard(s, data, c, onOpenSession, onManage = { manageFor = it })
                                    }
                                }
                                PRACTICE_TAB_TRENDS -> {
                                    item("chart") { StudioChart(s, c) }
                                    item("calendar") { PracticeCalendarCard(s, c) }
                                }
                                else -> {
                                    item("coverage") { SurahCoverageCard(s, data, c, onOpen) }
                                    if (s.hardest.isNotEmpty()) item("hard") {
                                        HardestWordsCard(s, data, c, hardWords, pages, onOpen)
                                    }
                                    item("lab") { EngineLabCard(s, c, onOpenSession) }
                                    item("foot") { Text(
                                        stringResource(R.string.practice_footnote),
                                        fontSize = 11.sp, lineHeight = 16.sp, color = c.inkFaint,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                                    ) }
                                }
                            }
                        }
                    }
                }
                manageFor?.let { name ->
                    // The friendly title, from the same summary the row read -
                    // a raw file name told the reciter nothing about which
                    // recitation they were holding.
                    val held = summary.recent.firstOrNull { it.name == name }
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
private fun StartPracticeCard(c: IqraColors, onStart: () -> Unit) {
    Panel(c) {
        Text(
            stringResource(R.string.home_test_title),
            fontSize = 15.sp,
            color = c.ink,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.home_test_blurb),
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = c.inkMuted,
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onStart,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = c.accent,
                contentColor = c.ground,
            ),
        ) {
            Text(stringResource(R.string.practice_start))
        }
    }
}

@Composable
private fun EmptyPractice(c: IqraColors, onStart: () -> Unit) {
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
            Spacer(Modifier.height(18.dp))
            Button(
                onClick = onStart,
                colors = ButtonDefaults.buttonColors(
                    containerColor = c.accent,
                    contentColor = c.ground,
                ),
            ) {
                Text(stringResource(R.string.practice_start))
            }
        }
    }
}

// ---- cards ---------------------------------------------------------------

/**
 * A panel is a Material card, not a rectangle with a line drawn round it.
 *
 * Every card on this screen used to carry a 1 dp outline. Forty outlines on one
 * page is a wireframe: the eye reads each box before it reads any content, and
 * the borders double up wherever a row sat inside a card. A tonal card and a
 * single surface step do the same job with nothing drawn, which is why the
 * reference apps people compare this to look calm at the same density.
 */
@Composable
private fun Panel(c: IqraColors, content: @Composable ColumnScope.() -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        shape = IqraShape.card,
        colors = CardDefaults.cardColors(containerColor = c.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}

@Composable
private fun PanelTitle(title: String, sub: String?, c: IqraColors) {
    Text(
        title,
        fontSize = 13.sp, lineHeight = 17.sp, color = c.ink,
        fontWeight = FontWeight.SemiBold,
    )
    if (sub != null) {
        Spacer(Modifier.height(3.dp))
        Text(sub, fontSize = 11.sp, lineHeight = 15.sp, color = c.inkFaint)
    }
}

/**
 * The three views, as a Material secondary tab row.
 *
 * The pill-in-a-box this replaces was a segmented control imitated by hand:
 * a background, a moving fill, two animated colours and a clickable per
 * segment. Material has that pattern, and its version carries the selection
 * semantics a hand-rolled Box does not - the row reports itself as a tab list,
 * and each tab is announced as selected.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudioTabs(tab: Int, c: IqraColors, onPick: (Int) -> Unit) {
    val labels = listOf(
        R.string.studio_tab_now to Icons.Outlined.Bolt,
        R.string.studio_tab_trends to Icons.Outlined.Insights,
        R.string.studio_tab_quran to Icons.AutoMirrored.Outlined.MenuBook,
    )
    SecondaryTabRow(
        selectedTabIndex = tab,
        containerColor = c.ground,
        contentColor = c.accent,
    ) {
        labels.forEachIndexed { i, (label, icon) ->
            Tab(
                selected = tab == i,
                onClick = { onPick(i) },
                selectedContentColor = c.accent,
                unselectedContentColor = c.inkMuted,
                text = {
                    Text(
                        stringResource(label), fontSize = 12.sp,
                        fontWeight = if (tab == i) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                    )
                },
                icon = { Icon(icon, null, Modifier.size(18.dp)) },
            )
        }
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
/**
 * The opening figure, and the three that qualify it.
 *
 * This was four equal tiles, each with its own sparkline. Equal weight is a
 * claim: it says a 74-day streak, a weekly word count and a clarity score all
 * matter the same, and four 20 dp charts side by side are noise where a single
 * number should carry the answer. Clarity is the figure a reciter opens this
 * screen for, so it gets the size; the other three are one row of plain
 * figures beneath it, each with the comparison that makes it mean something.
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
    val current = remember(s.series, cut7, today) { s.series.filter { it.dayKey in cut7..today } }
    val prior = remember(s.series, cut14, priorCut) { s.series.filter { it.dayKey in cut14..priorCut } }

    val accNow = remember(current) { pooledAccuracy(current) }
    val accPrev = remember(prior) { pooledAccuracy(prior) }
    val accDelta = if (accNow != null && accPrev != null) (accNow - accPrev) * 100f else null

    val wordsNow = remember(current) { current.sumOf { it.judged } }

    // One point per calendar day, so a gap is a gap and not a compression. The
    // sparkline draws shape only; every figure it sits under is printed.
    val sparkDays = remember(today) { (13 downTo 0).map { PracticeLog.shiftDay(today, -it) } }
    val byDay = remember(s.series) { s.series.groupBy { it.dayKey } }
    val accSpark = remember(byDay, sparkDays) {
        sparkDays.map { k -> byDay[k]?.let { pooledAccuracy(it) }?.times(100f) }
    }

    Panel(c) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.studio_clarity),
                    fontSize = 11.sp, letterSpacing = 0.4.sp, color = c.inkMuted,
                )
                // One text run, with the sign at its own size. Two Texts in a
                // Row put the sign on the baseline of the smaller one, which
                // left it floating a line below the figure and - in Arabic -
                // a column away from the digits it belongs to.
                Text(
                    buildAnnotatedString {
                        append(s.accuracy?.let { pct1(it) } ?: "—")
                        if (s.accuracy != null) withStyle(
                            SpanStyle(fontSize = 20.sp, color = c.inkMuted),
                        ) { append(stringResource(R.string.studio_percent)) }
                    },
                    fontSize = 46.sp, lineHeight = 50.sp, color = c.ink,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    stringResource(R.string.studio_clarity_sub),
                    fontSize = 11.sp, lineHeight = 15.sp, color = c.inkFaint,
                )
            }
            accDelta?.let { DeltaPill(it, c, stringResource(R.string.studio_points)) }
        }
        if (accSpark.count { it != null } >= 2) {
            Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                MiniBars(
                    values = accSpark,
                    colour = c.series1,
                    empty = c.chartEmpty.copy(alpha = 0.05f),
                    modifier = Modifier.fillMaxWidth().height(30.dp),
                )
                // A baseline, so fourteen days read as fourteen days even when
                // nine of them hold no session. Without it the strip looked
                // like a chart that had been cut off after the fifth bar.
                Spacer(Modifier.height(4.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.hairline))
            }
        }
        HorizontalDivider(
            color = c.hairline,
            modifier = Modifier.padding(vertical = 14.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            // All-time figures, because the opening screen should not read
            // three zeros after a week off. "This week" is still printed, as
            // the hint under the total, where a zero is information rather
            // than the whole first impression.
            StatCell(
                stringResource(R.string.studio_words_judged),
                nGrouped(s.judgedWords),
                stringResource(R.string.studio_hint_week, nGrouped(wordsNow)),
                c, Modifier.weight(1f),
            )
            VerticalDivider(Modifier.height(36.dp), color = c.hairline)
            StatCell(
                stringResource(R.string.studio_active_days),
                n(s.activeDays),
                stringResource(R.string.studio_hint_streak, n(s.currentStreak)),
                c, Modifier.weight(1f),
            )
            VerticalDivider(Modifier.height(36.dp), color = c.hairline)
            StatCell(
                stringResource(R.string.studio_metric_pace),
                meanPace(s.series)?.let { f("%.0f", it) } ?: "—",
                stringResource(R.string.practice_wpm),
                c, Modifier.weight(1f),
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
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

/** One of the three qualifying figures under the hero. */
@Composable
private fun StatCell(
    label: String,
    value: String,
    hint: String?,
    c: IqraColors,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(horizontal = 12.dp)) {
        Text(label, fontSize = 10.5.sp, color = c.inkFaint, maxLines = 1)
        Text(
            value, fontSize = 19.sp, lineHeight = 23.sp, color = c.ink,
            fontWeight = FontWeight.Medium, maxLines = 1,
            modifier = Modifier.padding(top = 3.dp),
        )
        if (hint != null) Text(
            hint, fontSize = 9.5.sp, lineHeight = 13.sp, color = c.inkFaint, maxLines = 2,
        )
    }
}

/**
 * Fourteen days of clarity, one mark a day. Null is a day with nothing
 * decided, not a zero.
 *
 * A line could not do this honestly. With sessions on four of fourteen days it
 * broke into fragments that read as a drawing error, and joining two unrelated
 * days with a stroke invents a continuity the record does not have. A column per
 * day shows the gaps as gaps, and a day with nothing judged keeps a stub at the
 * baseline so the row still reads as fourteen days.
 */
@Composable
private fun MiniBars(
    values: List<Float?>,
    colour: Color,
    empty: Color,
    modifier: Modifier = Modifier,
) {
    val pts = values.filterNotNull()
    if (pts.size < 2) return
    val lo = pts.minOrNull() ?: 0f
    val hi = pts.maxOrNull() ?: 1f
    val span = (hi - lo).takeIf { it > 0.01f } ?: 1f
    // Forced left-to-right: time runs left to right on every chart in this app,
    // including the calendar below, and a sparkline that mirrored with the
    // interface direction made the newest day appear on the wrong end.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            values.forEach { v ->
                Box(Modifier.weight(1f).fillMaxHeight(), Alignment.BottomCenter) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(
                                v?.let { (((it - lo) / span) * 0.7f + 0.3f).coerceIn(0f, 1f) } ?: 0.06f
                            )
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (v == null) empty else colour.copy(alpha = 0.7f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun DeltaPill(delta: Float, c: IqraColors, suffix: String = "") {
    val good = delta >= 0f
    val colour = if (good) c.chartGood else c.chartBad
    Text(
        (if (good) "↑ " else "↓ ") + n1(kotlin.math.abs(delta)) + suffix,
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
 * measure on one axis was the alternative and it is a lie - accuracy is a
 * fraction, pace is a rate, and a shared axis invents a relationship.
 *
 * The rows are buckets, not sessions: a day at seven days, a week at thirty, a
 * month over the whole history. Forty sessions drawn as forty marks is a
 * texture, not a trend, and the axis had to move to hold them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudioChart(s: PracticeLog.Summary, c: IqraColors) {
    var range by rememberSaveable { mutableIntStateOf(1) }
    var metric by rememberSaveable { mutableIntStateOf(0) }
    val days = when (range) {
        0 -> 7
        1 -> 30
        else -> null
    }
    val cutoff = days?.let { PracticeLog.shiftDay(todayKey(), -(it - 1)) } ?: 0L
    val scoped = s.series.filter { it.dayKey >= cutoff }
    val points = scoped.filter { it.judged > 0 && (metric != 1 || it.wpm > 1.0) }
    val lang = uiLanguage(LocalConfiguration.current)
    val colour = when (metric) {
        0 -> c.series1
        1 -> c.series2
        else -> c.accent
    }
    val buckets = remember(points, range, lang) { bucketSessions(points, range, lang) }

    val values = remember(buckets, metric) { buckets.map { b ->
        when (metric) {
            0 -> if (b.judged > 0) b.correct.toFloat() / b.judged else 0f
            1 -> b.wpm.toFloat()
            else -> b.judged.toFloat()
        }
    } }
    val trackMax = when (metric) {
        0 -> 1f
        1 -> (values.maxOrNull() ?: 0f).coerceAtLeast(20f) * 1.15f
        else -> (values.maxOrNull() ?: 1f).coerceAtLeast(1f) * 1.1f
    }
    val reference = remember(points, metric, values) {
        when (metric) {
            0 -> pooledAccuracy(points)
            1 -> meanPace(points)?.toDouble()
            else -> values.average().takeIf { values.isNotEmpty() }
        }
    }
    val pctValue = stringResource(R.string.studio_pct_value)
    val rows = remember(buckets, values, metric, trackMax, pctValue) { buckets.mapIndexed { i, b ->
        val v = values[i]
        BulletRow(
            label = b.label,
            value = v,
            max = trackMax,
            display = when (metric) {
                0 -> java.lang.String.format(pctValue, pct1(v))
                1 -> f("%.0f", v)
                else -> nGrouped(v.toInt())
            },
        )
    } }

    Panel(c) {
        PanelTitle(
            stringResource(
                when (metric) {
                    0 -> R.string.practice_panel_accuracy
                    1 -> R.string.practice_panel_pace
                    else -> R.string.studio_metric_volume
                }
            ),
            stringResource(R.string.studio_chart_sub, n(points.size)),
            c,
        )
        Spacer(Modifier.height(14.dp))

        // Range is a one-of-three choice, which is exactly Material's
        // segmented button; the metric is a filter over what is shown, which is
        // its chip. They were six hand-cut pills in two rows, each with its own
        // border - the busiest control cluster on the screen.
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(
                R.string.studio_range_7d,
                R.string.studio_range_30d,
                R.string.studio_range_all,
            ).forEachIndexed { i, label ->
                SegmentedButton(
                    selected = range == i,
                    onClick = { range = i },
                    shape = SegmentedButtonDefaults.itemShape(i, 3),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = c.accent.copy(alpha = 0.16f),
                        activeContentColor = c.accent,
                        activeBorderColor = c.accent.copy(alpha = 0.45f),
                        inactiveContainerColor = Color.Transparent,
                        inactiveContentColor = c.inkMuted,
                        inactiveBorderColor = c.hairline,
                    ),
                    label = {
                        Text(stringResource(label), fontSize = 11.sp, maxLines = 1)
                    },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                R.string.studio_metric_accuracy,
                R.string.studio_metric_pace,
                R.string.studio_metric_volume,
            ).forEachIndexed { i, label ->
                FilterChip(
                    selected = metric == i,
                    onClick = { metric = i },
                    label = {
                        Text(stringResource(label), fontSize = 11.sp, maxLines = 1)
                    },
                )
            }
        }
        Spacer(Modifier.height(18.dp))

        if (rows.isEmpty()) {
            Text(
                stringResource(R.string.studio_chart_empty),
                fontSize = 11.sp, lineHeight = 16.sp, color = c.inkFaint,
            )
            return@Panel
        }

        BulletBars(
            rows = rows,
            colour = colour,
            track = c.chartEmpty,
            reference = reference?.toFloat(),
            referenceColour = c.gold.copy(alpha = 0.75f),
            labelColour = c.inkMuted,
            valueColour = c.ink,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(14.dp))
        if (reference != null) {
            Text(
                stringResource(
                    R.string.studio_chart_mean,
                    if (metric == 0) java.lang.String.format(pctValue, pct1(reference.toFloat()))
                    else f("%.0f", reference),
                ),
                fontSize = 10.sp, lineHeight = 14.sp, color = c.gold,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(
                when (metric) {
                    0 -> R.string.studio_chart_hint_accuracy
                    1 -> R.string.practice_pace_hint
                    else -> R.string.studio_chart_hint_volume
                }
            ),
            fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
        )
    }
}

/** One time bucket: a day, a week, or a month, pooled from the sessions in it. */
private data class MetricBucket(
    val label: String,
    val correct: Int,
    val judged: Int,
    val wpm: Double,
)

/**
 * Group sessions into the buckets the range control asks for.
 *
 * Accuracy is pooled over the bucket's words - sum of correct over sum of
 * judged - not averaged over its sessions. A twelve-word session and a
 * four-hundred-word session are not equal evidence, and the mean of their
 * percentages says they are.
 */
private fun bucketSessions(
    points: List<PracticeLog.SessionPoint>,
    range: Int,
    lang: String,
): List<MetricBucket> {
    if (points.isEmpty()) return emptyList()
    val sym = java.text.DateFormatSymbols(java.util.Locale.forLanguageTag(lang))
    val groups = points.groupBy { p ->
        when (range) {
            0 -> p.dayKey
            1 -> PracticeLog.shiftDay(p.dayKey, -weekdayIndex(p.dayKey))
            else -> p.dayKey / 100L
        }
    }.toSortedMap()
    return groups.map { (key, rows) ->
        val judged = rows.sumOf { it.judged }
        val paced = rows.filter { it.wpm > 1.0 }
        MetricBucket(
            label = when (range) {
                0 -> sym.shortWeekdays.getOrNull(weekdayIndex(key) + 1) ?: ""
                // A numeric week start, isolated so Arabic does not reorder the
                // two numbers around the slash.
                1 -> ltr(f("%d/%d", (key % 100).toInt(), ((key / 100) % 100).toInt()))
                else -> sym.shortMonths.getOrNull((key % 100).toInt() - 1) ?: ""
            },
            correct = rows.sumOf { ((it.accuracy ?: 0f) * it.judged).toInt() },
            judged = judged,
            wpm = if (paced.isEmpty()) 0.0 else paced.sumOf { it.wpm } / paced.size,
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
    // A raw count cannot be compared across sessions of different lengths. The
    // rate per 1,000 judged words can, and it is the number a change to the
    // engine should move. Words affected, not events, for the reason above.
    val judged = s.recent.sumOf { it.judged }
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
                        if (judged > 0)
                            stringResource(
                                R.string.studio_engine_lab_rate,
                                n(words), n1(words * 1000f / judged),
                            )
                        else stringResource(R.string.studio_engine_lab_words, n(words)),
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

/** A day, summed from the sessions the record kept. */
private data class DayStat(
    val words: Int,
    val correct: Int,
    val sessions: Int,
    val seconds: Int,
) {
    val accuracy: Float? get() = if (words <= 0) null else correct.toFloat() / words
}

/**
 * The practice calendar, as an instrument.
 *
 * Three things changed from the card this replaces. Its cells were laid out
 * by ACTIVE day index, not by date, so a week with two rest days silently
 * compressed and every later cell sat under the wrong weekday. Its 26 weeks
 * were wider than a phone, so the left-hand history was clipped. And a cell
 * could not be read: "darker means more" was the end of the sentence.
 *
 * Now the grid is real calendar days, it fits the width it is given, and a
 * tap names the day with the counts the record holds. A day with no session
 * says so; it does not print 0%.
 */
@Composable
private fun PracticeCalendarCard(s: PracticeLog.Summary, c: IqraColors) {
    val today = todayKey()
    val stats: Map<Long, DayStat> = remember(s.series) {
        s.series.groupBy { it.dayKey }.mapValues { (_, rows) ->
            DayStat(
                words = rows.sumOf { it.judged },
                correct = rows.sumOf { it.judged - it.wrong },
                sessions = rows.size,
                seconds = rows.sumOf { it.durationSec },
            )
        }
    }
    val volume: Map<Long, Int> = stats.filterValues { it.words > 0 }.mapValues { it.value.words }
    var picked by rememberSaveable { mutableStateOf<Long?>(null) }
    val lang = uiLanguage(LocalConfiguration.current)

    Panel(c) {
        BoxWithConstraints {
            // 26 weeks fits a tablet; a phone gets four months at a cell size
            // a thumb can actually hit. Both end at today.
            val wide = maxWidth >= 560.dp
            val weeks = if (wide) 26 else 13
            val gap = 3.dp
            // Size the cells to the width they are given. A fixed 13 dp cell
            // left the phone's calendar clinging to the right edge with a
            // third of the card empty.
            val weekStep = maxWidth / weeks
            val cell = weekStep - gap
            // The window ends with the CURRENT week, not with today. Ending
            // on today put today in the last row of the last column, so every
            // weekday above it was wrong by however far into the week it was.
            val dow = weekdayIndex(today)
            val days = remember(today, weeks) {
                val start = PracticeLog.shiftDay(today, -((weeks - 1) * 7) - dow)
                (0 until weeks * 7).map { PracticeLog.shiftDay(start, it) }
            }
            val active = days.count { volume[it] != null }
            val fallback = days.lastOrNull { volume[it] != null } ?: today
            val shown = (picked ?: fallback).takeIf { it in days } ?: fallback
            val d = stats[shown]

            Column {
                PanelTitle(
                    stringResource(R.string.studio_calendar_title),
                    stringResource(R.string.practice_active_days, n(active)) + " · " +
                        stringResource(R.string.studio_calendar_window, n(weeks)),
                    c,
                )
                Spacer(Modifier.height(12.dp))

                // The readout is the point of making the grid tappable. It
                // names the day and the counts in it, and says plainly when
                // there was no session rather than showing an empty score.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        shortDateLocalized(shown, lang),
                        fontSize = 13.sp, color = c.ink, modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (d != null && d.words > 0)
                            stringResource(R.string.practice_row_words, n(d.words))
                        else stringResource(R.string.practice_no_session),
                        fontSize = 11.sp, color = if (d != null) c.inkMuted else c.inkFaint,
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    if (d != null && d.words > 0) {
                        val acc = d.accuracy
                        buildString {
                            if (acc != null) append(stringResource(R.string.studio_day_clarity, pct1(acc)) + " · ")
                            append(sessionsLabel(d.sessions))
                            if (d.seconds > 0) append(" · " + formatSecs(d.seconds))
                        }
                    } else {
                        stringResource(R.string.studio_day_empty)
                    },
                    fontSize = 10.5.sp, lineHeight = 14.sp, color = c.inkFaint,
                )
                Spacer(Modifier.height(12.dp))

                ActivityHeatmap(
                    days = days,
                    volume = volume,
                    weeks = weeks,
                    accent = c.accent,
                    empty = c.chartEmpty,
                    frame = c.inkFaint,
                    todayKey = today,
                    cell = cell,
                    gap = gap,
                    selected = shown,
                    onPick = { picked = it },
                    modifier = Modifier.fillMaxWidth().height(weekStep * 7 + 16.dp),
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.studio_less),
                        fontSize = 9.5.sp, color = c.inkFaint,
                    )
                    Spacer(Modifier.width(5.dp))
                    listOf(0.20f, 0.45f, 0.7f, 1f).forEach { a ->
                        Box(
                            Modifier.size(8.dp).clip(RoundedCornerShape(2.dp))
                                .background(if (a >= 1f) c.accent else c.accent.copy(alpha = a)),
                        )
                        Spacer(Modifier.width(3.dp))
                    }
                    Text(
                        stringResource(R.string.studio_more),
                        fontSize = 9.5.sp, color = c.inkFaint,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        stringResource(R.string.studio_tap_day),
                        fontSize = 9.5.sp, color = c.inkFaint,
                    )
                }
            }
        }
    }
}

/**
 * Which parts of the Qur'an you have touched, all 114 at once.
 *
 * The card this replaces was a top-ten list sorted by judged words, so the
 * only surahs visible were the ones already practised - the screen could not
 * answer "what have I not opened". A grid of 114 is smaller than that list,
 * carries more information, and a tap opens the part it names.
 */
@Composable
private fun SurahCoverageCard(
    s: PracticeLog.Summary,
    data: QuranData,
    c: IqraColors,
    onOpen: (Int, Int) -> Unit,
) {
    val practiced = remember(s.surahs) { s.surahs.associateBy { it.surah } }
    val all = remember(data) { data.surahList() }
    val totalAyat = remember(all) { all.sumOf { it.ayahCount } }
    val cols = 19
    val rows = (114 + cols - 1) / cols
    val gap = 3.dp
    val measurer = rememberTextMeasurer()
    var picked by rememberSaveable {
        mutableIntStateOf(practiced.values.maxByOrNull { it.judged }?.surah ?: 0)
    }
    val detail = practiced[picked]
    val info = if (picked > 0) data.surahInfo(picked) else null
    // Per-surah `reached` is only written by live rows, so a surah practised
    // through records alone reports 0. The grid's heat is therefore the count
    // it can trust - words judged - on a log scale so one long surah does not
    // flatten every other square.
    val heaviest = practiced.values.maxOfOrNull { it.judged } ?: 0

    Panel(c) {
        PanelTitle(
            stringResource(R.string.studio_coverage_title),
            stringResource(
                R.string.studio_coverage_sub,
                n(practiced.size), n(totalAyat), n(s.ayahs),
            ),
            c,
        )
        Spacer(Modifier.height(12.dp))
        BoxWithConstraints {
            val cell = (maxWidth - gap * (cols - 1)) / cols
            val gridH = cell * rows + gap * (rows - 1)
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(gridH)
                    .pointerInput(practiced) {
                        detectTapGestures { at ->
                            val cs = cell.toPx()
                            val gp = gap.toPx()
                            val visual = (at.x / (cs + gp)).toInt()
                            val row = (at.y / (cs + gp)).toInt()
                            if (visual !in 0 until cols || row !in 0 until rows) return@detectTapGestures
                            val n = row * cols + (cols - 1 - visual) + 1
                            if (n in 1..114) picked = n
                        }
                    },
            ) {
                val cs = cell.toPx()
                val gp = gap.toPx()
                val numStyle = TextStyle(fontSize = 8.sp)
                for (n in 1..114) {
                    val row = (n - 1) / cols
                    // The mushaf is read right to left. A canvas does not
                    // mirror, so surah 1 belongs in the top-RIGHT square.
                    val col = cols - 1 - (n - 1) % cols
                    val p = practiced[n]
                    val heat = if (p != null && heaviest > 0)
                        (kotlin.math.ln(1f + p.judged) / kotlin.math.ln(1f + heaviest))
                            .coerceIn(0f, 1f) else 0f
                    // Untouched squares recede to a fifth of a step. The map
                    // should read as the surahs you have recited - the rest
                    // still locatable by number - rather than as 114 equal keys
                    // on a keypad, which is what a filled box per surah with a
                    // border drawn round every letter looked like.
                    val fill = when {
                        p == null -> c.chartEmpty.copy(alpha = 0.12f)
                        else -> c.accent.copy(alpha = 0.20f + 0.70f * heat)
                    }
                    drawRoundRect(
                        fill,
                        Offset(col * (cs + gp), row * (cs + gp)),
                        Size(cs, cs),
                        CornerRadius(cs * 0.24f),
                    )
                    // Only a started surah carries its number. A number on
                    // all 114 turned the map into a keypad: 107 grey keys with
                    // an unreadable digit each, competing with the seven that
                    // hold the actual information. An unstarted square is
                    // still tappable and still names its surah below.
                    if (p != null) {
                        val label = measurer.measure(
                            n.toString(),
                            numStyle.copy(color = if (heat > 0.5f) c.ground else c.ink),
                        )
                        drawText(
                            label,
                            topLeft = Offset(
                                col * (cs + gp) + (cs - label.size.width) / 2f,
                                row * (cs + gp) + (cs - label.size.height) / 2f,
                            ),
                        )
                    }
                    if (n == picked) {
                        drawRoundRect(
                            c.gold,
                            Offset(col * (cs + gp) - 1.5f, row * (cs + gp) - 1.5f),
                            Size(cs + 3f, cs + 3f),
                            CornerRadius(cs * 0.3f),
                            style = Stroke(1.6f),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.studio_less),
                fontSize = 9.5.sp, color = c.inkFaint,
            )
            Spacer(Modifier.width(5.dp))
            listOf(0.18f, 0.42f, 0.68f, 0.92f).forEach { a ->
                Box(
                    Modifier.size(8.dp).clip(RoundedCornerShape(2.dp))
                        .background(c.accent.copy(alpha = a)),
                )
                Spacer(Modifier.width(3.dp))
            }
            Text(
                stringResource(R.string.studio_more),
                fontSize = 9.5.sp, color = c.inkFaint,
            )
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(R.string.studio_tap_surah),
                fontSize = 9.5.sp, color = c.inkFaint,
            )
        }
        Spacer(Modifier.height(4.dp))
        HorizontalDivider(color = c.hairline)
        if (picked <= 0) {
            Text(
                stringResource(R.string.studio_coverage_none),
                fontSize = 11.sp, lineHeight = 16.sp, color = c.inkFaint,
            )
            return@Panel
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(enabled = info != null) { onOpen(picked, info?.startPage ?: 1) }
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                n(picked), fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                color = c.gold, modifier = Modifier.width(26.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    info?.displayName(LocalConfiguration.current)
                        ?: stringResource(R.string.home_surah_n, n(picked)),
                    fontSize = 13.sp, color = c.ink,
                )
                Text(
                    buildString {
                        if (detail != null && detail.reached > 0 && detail.ayahCount > 0)
                            append(stringResource(R.string.practice_reached, n(detail.reached), n(detail.ayahCount)))
                        else if (detail != null)
                            append(stringResource(R.string.practice_row_words, nGrouped(detail.judged)))
                        else append(stringResource(R.string.studio_coverage_untouched))
                        detail?.accuracy?.let {
                            if (isNotEmpty()) append(" · ")
                            append(stringResource(R.string.studio_clarity_short, pct1(it)))
                        }
                        if (detail != null && detail.sessions > 0) {
                            append(" · " + sessionsLabel(detail.sessions))
                        }
                    },
                    fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Text("←", fontSize = 14.sp, color = c.accent)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.studio_coverage_hint),
            fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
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
    onPractise: (surah: Int, from: Int, count: Int) -> Unit,
) {
    // One row per AYAH: the words of an ayah share its fate, and the reciter
    // revises ayat, not word indices. Ranked by a review weight rather than
    // raw misses: a word missed four times last week is less urgent than one
    // missed three times two months ago, and one that has come right since is
    // less urgent than either. The formula is [PracticeShares.urgency] and the
    // hint below prints it; the terms are on the row, so the ranking is
    // checkable by eye.
    val plan = remember(s.hardest) {
        val now = System.currentTimeMillis()
        s.hardest.groupBy { "${it.surah}:${it.ayah}" }
            .map { (key, ws) ->
                val first = ws.first()
                val lastSeen = ws.maxOf { it.lastAt }
                val ageDays = if (lastSeen > 0) ((now - lastSeen) / 86_400_000L).coerceAtLeast(0) else 0
                PlanRow(
                    surah = first.surah,
                    ayah = first.ayah,
                    misses = ws.sumOf { it.misses },
                    ageDays = ageDays,
                    weight = ws.sumOf {
                        com.iqra.quran.data.PracticeShares
                            .urgency(it.misses, ageDays, it.cleanSince).toDouble()
                    }.toFloat(),
                )
            }
            .sortedByDescending { it.weight }
            .take(4)
    }
    if (plan.isEmpty()) return
    val lang = uiLanguage(LocalConfiguration.current)
    val pageByAyah = remember(pages, plan) {
        val map = HashMap<Pair<Int, Int>, Int>()
        pages?.forEachIndexed { pi, pg ->
            pg.lines.forEach { ln ->
                ln.words?.forEach { w -> map.putIfAbsent(w.surah to w.verse, pi + 1) }
            }
        }
        map
    }
    Panel(c) {
        PanelTitle(
            stringResource(R.string.plan_title),
            stringResource(R.string.plan_sub),
            c,
        )
        Spacer(Modifier.height(10.dp))
        plan.forEach { row ->
            val verse = data.getVerse(row.surah, row.ayah)
            val page = pageByAyah[row.surah to row.ayah] ?: 0
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = page > 0) { onOpen(row.surah, page) }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        verse?.textClean
                            ?: stringResource(R.string.report_surah_fallback, n(row.surah)),
                        fontFamily = quranFont, fontSize = 16.sp, color = c.ink,
                        maxLines = 2,
                    )
                    Text(
                        (data.surahInfo(row.surah)?.displayName(LocalConfiguration.current)
                            ?: stringResource(R.string.home_surah_n, n(row.surah)))
                            + " · " + stringResource(R.string.plan_ayah, n(row.ayah))
                            + " · " + stringResource(R.string.plan_misses, n(row.misses))
                            + " · " + if (row.ageDays <= 0)
                                stringResource(R.string.plan_today)
                            else stringResource(R.string.plan_age, n(row.ageDays)),
                        fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                // The plan says what to recite next, so it can start it. From the
                // ayah before to the one after: a weak ayah is usually lost at its
                // joins, and nobody recites it alone.
                val length = data.surahInfo(row.surah)?.ayahCount ?: 0
                if (length > 0) {
                    val from = maxOf(1, row.ayah - 1)
                    val to = minOf(length, row.ayah + 1)
                    TextButton(
                        onClick = { onPractise(row.surah, from, to - from + 1) },
                        contentPadding = PaddingValues(horizontal = 10.dp),
                    ) {
                        Text(stringResource(R.string.plan_practise), fontSize = 12.sp, color = c.accent)
                    }
                }
            }
            HorizontalDivider(color = c.hairline.copy(alpha = 0.6f))
        }
        Text(
            stringResource(R.string.plan_hint),
            fontSize = 9.5.sp, lineHeight = 13.sp, color = c.inkFaint,
        )
    }
}

/** One revision target, after the staleness weighting. */
private data class PlanRow(
    val surah: Int,
    val ayah: Int,
    val misses: Int,
    val ageDays: Long,
    val weight: Float,
)

/** 0 = Sunday, 6 = Saturday, on the same calendar the day keys use. */
private fun weekdayIndex(dayKey: Long): Int {
    val cal = java.util.Calendar.getInstance().apply {
        set(
            (dayKey / 10000L).toInt(),
            ((dayKey / 100L) % 100L).toInt() - 1,
            (dayKey % 100L).toInt(),
        )
    }
    return cal.get(java.util.Calendar.DAY_OF_WEEK) - 1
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
    // Four surahs at a time, with the rest behind one deliberate tap. A list of
    // every surah that ever had a miss is a second history log, not a plan.
    var showAll by remember { mutableStateOf(false) }
    val shownGroups = if (showAll) groups else groups.take(4)
    val pageByAyah = remember(pages, shownGroups) {
        val map = HashMap<Pair<Int, Int>, Int>()
        pages?.forEachIndexed { pi, pg ->
            pg.lines.forEach { ln ->
                ln.words?.forEach { w -> map.putIfAbsent(w.surah to w.verse, pi + 1) }
            }
        }
        map
    }
    Panel(c) {
        PanelTitle(
            stringResource(R.string.practice_hard_title),
            stringResource(R.string.practice_hard_sub),
            c,
        )
        Spacer(Modifier.height(12.dp))
        shownGroups.forEach { (surah, ws, misses) ->
            val info = data.surahInfo(surah)
            val isOpen = openGroup == surah
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable { openGroup = if (isOpen) null else surah }
                    .padding(vertical = 10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        info?.displayName(LocalConfiguration.current)
                            ?: stringResource(R.string.home_surah_n, n(surah)),
                        fontSize = 12.sp, color = if (isOpen) c.accent else c.ink,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        stringResource(R.string.practice_group_meta, n(ws.size), n(misses)),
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
                                    val page = pageByAyah[surah to w.ayah] ?: 0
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
            HorizontalDivider(color = c.hairline.copy(alpha = 0.6f))
        }
        if (groups.size > 4) {
            TextButton(
                onClick = { showAll = !showAll },
                contentPadding = PaddingValues(horizontal = 2.dp),
            ) {
                Text(
                    if (showAll) stringResource(R.string.practice_show_less)
                    else stringResource(R.string.practice_show_all, n(groups.size - 4)),
                    fontSize = 11.sp, color = c.accent,
                )
            }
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
    // Three rows, then a deliberate reveal. The studio used to print every
    // retained record, which turned the first screen a reciter opens into a
    // history log whose tail nobody scrolls to.
    var showAll by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(0) } // 0 all, 1 audio, 2 a mistake
    val filtered = remember(s.recent, filter) {
        s.recent.filter { r ->
            when (filter) {
                1 -> r.audioFile != null
                2 -> r.wrong > 0
                else -> true
            }
        }
    }
    val rows = remember(filtered, showAll) { if (showAll) filtered else filtered.take(3) }
    Panel(c) {
        PanelTitle(
            stringResource(R.string.practice_recent_title),
            stringResource(R.string.practice_recent_sub),
            c,
        )
        Spacer(Modifier.height(8.dp))
        if (s.recent.size > 3) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = filter == 0,
                    onClick = { filter = 0 },
                    label = { Text(stringResource(R.string.practice_filter_all)) },
                )
                FilterChip(
                    selected = filter == 1,
                    onClick = { filter = 1 },
                    label = { Text(stringResource(R.string.practice_filter_audio)) },
                )
                FilterChip(
                    selected = filter == 2,
                    onClick = { filter = 2 },
                    label = { Text(stringResource(R.string.practice_filter_wrong)) },
                )
            }
            Spacer(Modifier.height(4.dp))
        }
        rows.forEach { r ->
            // Each session is its own small instrument, recessed into the
            // panel: the accuracy ring carries the same number the report
            // would show, and the night strip below is the session's own
            // timeline - every verdict a mark at the instant it was decided,
            // the heard-density wave beneath it. Both draw only what the
            // record holds; a record without times simply has no strip.
            Column(
                Modifier
                    .fillMaxWidth()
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
                            buildString {
                                val span = sessionSpanLabel(r, data)
                                append(span ?: (pos?.let {
                                    data.surahInfo(it.first)?.displayName(LocalConfiguration.current)
                                        ?: stringResource(R.string.home_surah_n, n(it.first))
                                } ?: stringResource(R.string.practice_row_session, shortDateLocalized(r.dayKey, lang))))
                                append(" · " + shortDateLocalized(r.dayKey, lang))
                            },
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
                                if (r.wpm > 1.0 && r.judged > 0) {
                                    append(" · " + f("%.0f", r.wpm) + " " + stringResource(R.string.practice_wpm_short))
                                }
                                if (r.audioFile != null) {
                                    append(" · " + stringResource(R.string.practice_row_audio))
                                }
                                append(if (r.ended) " · " + stringResource(R.string.practice_row_finished)
                                       else " · " + stringResource(R.string.practice_row_ended_early))
                                if (notedWords == 1) append(" · " + stringResource(R.string.practice_row_notes_one))
                                else if (notedWords > 1) append(" · " + stringResource(R.string.practice_row_notes, n(notedWords)))
                            },
                            fontSize = 10.sp, lineHeight = 14.sp, color = c.inkFaint,
                        )
                    }
                    IconButton(onClick = { onManage(r.name) }, modifier = Modifier.size(40.dp)) {
                        Icon(
                            Icons.Filled.MoreVert, stringResource(R.string.practice_manage_report),
                            tint = c.inkFaint, modifier = Modifier.size(20.dp),
                        )
                    }
                }
                SessionNightStrip(r, c)
            }
            HorizontalDivider(color = c.hairline.copy(alpha = 0.6f))
        }
        if (filtered.size > 3) {
            TextButton(
                onClick = { showAll = !showAll },
                contentPadding = PaddingValues(horizontal = 2.dp),
            ) {
                Text(
                    if (showAll) stringResource(R.string.practice_show_less)
                    else stringResource(R.string.practice_show_all, n(filtered.size - 3)),
                    fontSize = 11.sp, color = c.accent,
                )
            }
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
    // The density wave, computed once per record in composition (not in the
    // draw lambda): emissions per 250 ms bin, normalised to the loudest bin.
    val bins = remember(r.emMs, span) {
        IntArray(((span / 250L) + 1).toInt().coerceAtLeast(1)).also { arr ->
            r.emMs.forEach { ms ->
                val b = (ms / 250L).toInt()
                if (b in arr.indices) arr[b]++
            }
        }
    }
    val maxB = remember(bins) { (bins.maxOrNull() ?: 1).coerceAtLeast(1) }
    val wrongMarks = remember(r, span) {
        r.wordRows.mapNotNull { row ->
            if (row.st != "WRONG") null else row.wt?.let { it.toFloat() / span }
        }
    }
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
        // Only the wrong words are marked. Every decided word used to get a
        // dot, and a four-minute session has hundreds of them: at 1.4 px each
        // they merged into a barcode that measured the microphone's density,
        // not the recitation. The gold marks are the ones a reciter can act on.
        wrongMarks.forEach { frac ->
            val x = frac * w
            drawCircle(
                c.gold.copy(alpha = 0.22f), radius = 4.5f, center = Offset(x, h * 0.30f),
            )
            drawCircle(c.gold, radius = 2.2f, center = Offset(x, h * 0.30f))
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

/** "Al-Fatiha 1–7" within one surah, "Al-Fatiha 1 → Al-Baqarah 5" across a boundary, from the record's own per-ayah keys. Null when the record carries none. */
@Composable
private fun sessionSpanLabel(r: PracticeLog.Record, data: QuranData): String? {
    // Min/max key directly: sorting every key per row per recomposition was
    // the sessions list's quiet tax. Null when the record carries no keys.
    var firstP: Pair<Int, Int>? = null
    var lastP: Pair<Int, Int>? = null
    r.perAyah.keys.forEach { k ->
        val s = k.substringBefore(':').toIntOrNull() ?: return@forEach
        val a = k.substringAfter(':').toIntOrNull() ?: return@forEach
        val p = s to a
        val curFirst = firstP
        if (curFirst == null || p.first < curFirst.first ||
            (p.first == curFirst.first && p.second < curFirst.second)) firstP = p
        val curLast = lastP
        if (curLast == null || p.first > curLast.first ||
            (p.first == curLast.first && p.second > curLast.second)) lastP = p
    }
    val first = firstP ?: return null
    val last = lastP ?: return null
    val firstName = data.surahInfo(first.first)?.displayName(LocalConfiguration.current)
        ?: stringResource(R.string.home_surah_n, n(first.first))
    val lastName = data.surahInfo(last.first)?.displayName(LocalConfiguration.current)
        ?: stringResource(R.string.home_surah_n, n(last.first))
    return if (first.first == last.first) {
        if (first.second == last.second) "$firstName ${n(first.second)}"
        else stringResource(R.string.practice_row_span_same, firstName, n(first.second), n(last.second))
    } else {
        stringResource(R.string.practice_row_span_full, firstName, n(first.second), lastName, n(last.second))
    }
}

/** "1 session", not "1 sessions". Arabic and English both inflect here. */
@Composable
fun sessionsLabel(count: Int): String =
    if (count == 1) stringResource(R.string.practice_one_session)
    else stringResource(R.string.practice_n_sessions, n(count))

/** 12996 -> 12,996. A five-figure count is read as digits, not as a number. */
fun nGrouped(v: Int): String = java.lang.String.format(java.util.Locale.US, "%,d", v)

fun nGrouped(v: Long): String = java.lang.String.format(java.util.Locale.US, "%,d", v)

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
