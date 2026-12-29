package com.iqra.quran.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import com.iqra.quran.data.AudioPrefs
import com.iqra.quran.data.PracticeLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.ShowChart
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iqra.quran.R
import com.iqra.quran.data.AyahBookmarks
import com.iqra.quran.data.QuranData
import com.iqra.quran.data.SurahInfo
import com.iqra.quran.ui.theme.IqraColors
import com.iqra.quran.ui.theme.IqraShape
import com.iqra.quran.ui.theme.LocalIqraColors
import androidx.compose.material3.MaterialTheme

/**
 * The home screen: where you are, and the one door into the recitation test.
 *
 * Extracted from MainActivity, which had grown to 2,865 lines holding the app
 * shell, the surah index, the search results, the juz and bookmark lists and the
 * page renderer. It is a mechanical move - no behaviour changed - and it is worth
 * making before the theming reaches this file, because the hardcoded palette here
 * is the last thing standing between the app and one visual language.
 */

@Composable
fun HomeScreen(
    vm: PracticeViewModel,
    lastRead: Pair<Int, Int>?,
    onOpen: (Int, Int) -> Unit,
    onOpenAyah: (Int, Int, Int) -> Unit = { _, _, _ -> },
    onSettings: () -> Unit = {},
    onTest: (Int, Int) -> Unit = { _, _ -> },
    onProgress: () -> Unit = {},
    onResume: () -> Unit = {},
    // The two further resume doors. Read resumes the page; recite resumes the
    // last recorded position with its anchor; listen resumes the last surah
    // whose playback was chosen. All three remember a different act.
    onRecite: (Int, Int, Int) -> Unit = { _, _, _ -> },
    onListen: (Int, Int) -> Unit = { _, _ -> },
) {
    val data = vm.data.collectAsStateWithLifecycle().value ?: return
    var tab by rememberSaveable { mutableStateOf(HomeTab.Surahs) }
    // Hoisted so the layout toggle can live in the tab row instead of owning a
    // dead 48dp band of its own above the list.
    var surahView by rememberSaveable { mutableStateOf(SurahView.List) }
    // surahList() rebuilds all 114 SurahInfo objects on every call, so it is
    // built once here and handed down rather than each child rebuilding its own
    // copy. HomeScreen recomposes on every keystroke in the search field, which
    // made that 114 allocations per character typed.
    val surahs = remember(data) { data.surahList() }
    val cs = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize().background(cs.background)) {
        // Deliberately quiet: no gradient slab, no tagline stack, no 9sp
        // disclaimer. One wordmark, one search field, one tab underline.
        Row(
            Modifier.fillMaxWidth().statusBarsPadding()
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.app_name),
                fontFamily = quranFont,
                fontSize = 24.sp,
                color = cs.onSurface,
            )
            Spacer(Modifier.width(8.dp))
            Ornament(diameter = 7.dp, color = LocalIqraColors.current.gold.copy(alpha = 0.8f))
            Spacer(Modifier.weight(1f))
            if (lastRead != null) {
                // Resuming is a navigation decision, so it lives here - on
                // home - rather than inside the reading surface. A book, not a
                // clock: the clock duplicated the practice log and said
                // "history" when the action is "go back to reading".
                IconButton(onClick = onResume) {
                    Icon(
                        Icons.Outlined.AutoStories,
                        stringResource(R.string.home_cd_last_read),
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            // Three doors, not five. Data files and the engine check are
            // Settings concerns - they each already had a labelled row there -
            // and a header of unlabeled icons was reading as clutter rather
            // than navigation.
            IconButton(onClick = onProgress) {
                Icon(
                    Icons.Outlined.ShowChart,
                    stringResource(R.string.home_cd_practice),
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
            IconButton(onClick = onSettings) {
                Icon(
                    Icons.Outlined.Tune,
                    stringResource(R.string.home_cd_settings),
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        NoVoiceYet(onChoose = onSettings)

        // One search field for both surah names and ayah text.
        var q by remember { mutableStateOf("") }
        val focus = LocalFocusManager.current
        OutlinedTextField(
            value = q,
            onValueChange = { q = it },
            placeholder = {
                Text(
                    stringResource(R.string.home_search_hint),
                    fontSize = 14.sp,
                    color = cs.onSurfaceVariant,
                )
            },
            singleLine = true,
            shape = IqraShape.field,
            leadingIcon = { Icon(Icons.Filled.Search, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp)) },
            trailingIcon = {
                if (q.isNotEmpty()) {
                    IconButton(onClick = { q = "" }) {
                        Icon(Icons.Outlined.Close, stringResource(R.string.home_cd_clear), tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
                    }
                }
            },
            // A quiet filled field: the hairline outline made the search box
            // the third bordered rectangle on the first screen, next to the
            // hero and the doors. Only focus draws a line now.
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = cs.primary,
                unfocusedBorderColor = Color.Transparent,
                focusedContainerColor = cs.surface,
                unfocusedContainerColor = cs.surface,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .heightIn(min = 52.dp),
        )

        val trimmed = q.trim()
        // The stored names are fully vocalised, so the Arabic side of the
        // match is folded (marks stripped, alef variants unified) on both
        // sides - see arabicFold. The English side is a plain case-fold.
        val qAr = remember(trimmed) { arabicFold(trimmed) }
        val surahHits = remember(trimmed, qAr, surahs) {
            if (trimmed.isBlank()) emptyList() else {
                val qEn = trimmed.lowercase()
                val qNum = trimmed.toIntOrNull()
                surahs.filter {
                    it.number == qNum ||
                        it.nameEn.lowercase().contains(qEn) ||
                        (qAr.isNotEmpty() && arabicFold(it.name).contains(qAr))
                }
            }
        }
        val ayahHits = remember(trimmed) { if (trimmed.isBlank()) emptyList() else vm.searchAyat(trimmed) }

        if (trimmed.isNotBlank()) {
            SearchResults(
                vm = vm,
                surahHits = surahHits,
                ayahHits = ayahHits,
                data = data,
                lastRead = lastRead,
                onOpen = onOpen,
                onOpenAyah = onOpenAyah,
            )
            return@Column
        }

        HomeTabRow(
            selected = tab,
            view = surahView,
            onViewChange = {
                surahView = if (surahView == SurahView.List) SurahView.Grid else SurahView.List
            },
        ) { tab = it }
        when (tab) {
            HomeTab.Surahs -> SurahIndex(vm, lastRead, data, onOpen, surahs, onTest, onRecite, onListen, onProgress, surahView)
            HomeTab.Juz -> JuzList(vm, data, onOpen)
            HomeTab.Bookmarks -> BookmarkList(vm, data, onOpen, onOpenAyah)
        }
    }
}

@Composable
private fun SearchResults(
    vm: PracticeViewModel,
    surahHits: List<com.iqra.quran.data.SurahInfo>,
    ayahHits: List<com.iqra.quran.data.AyahSearch.Hit>,
    data: com.iqra.quran.data.QuranData,
    lastRead: Pair<Int, Int>?,
    onOpen: (Int, Int) -> Unit,
    onOpenAyah: (Int, Int, Int) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val prefTick by ReaderPrefs.tick.collectAsStateWithLifecycle()
    val sctx = LocalContext.current
    val scale = remember(prefTick, sctx) { ReaderPrefs.fontScale(sctx) }
    val lazy = rememberLazyListState()
    LaunchedEffect(surahHits.size, ayahHits.size) { lazy.scrollToItem(0) }
    LazyColumn(
        state = lazy,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        if (surahHits.isNotEmpty()) {
            item { SectionHeader(stringResource(R.string.home_section_surahs), surahHits.size, false) }
            items(surahHits, key = { "s${it.number}" }) { s ->
                SurahRow(s, lastRead) { n, p -> onOpen(n, p) }
            }
        }
        if (ayahHits.isNotEmpty()) {
            item { SectionHeader(stringResource(R.string.home_section_verses), ayahHits.size, false) }
            items(ayahHits, key = { "a${it.surah}:${it.ayah}" }) { h ->
                val v = data.getVerse(h.surah, h.ayah)
                val surah = data.surahInfo(h.surah)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            // The AYAH's own page - the searcher found a word
                            // somewhere in the middle of a surah, and landing
                            // on its first page defeated the search.
                            val p = vm.pageOfVerse(h.surah, h.ayah)
                                ?: surah?.startPage ?: 1
                            onOpenAyah(h.surah, p, h.ayah)
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .heightIn(min = 64.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${h.surah}:${h.ayah}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.width(48.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        val previewSize = (17f * scale).coerceAtLeast(16f)
                        Text(
                            v?.textUthmani?.take(90) ?: "",
                            fontFamily = quranFont,
                            fontSize = previewSize.sp,
                            lineHeight = (previewSize * 1.6f).sp,
                            color = cs.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            surah?.nameEn ?: "",
                            fontSize = 12.sp,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                HorizontalDivider(color = cs.outline)
            }
        }
        if (surahHits.isEmpty() && ayahHits.isEmpty()) {
            item { EmptyHint(stringResource(R.string.home_empty_search)) }
        }
    }
}

@Composable
fun HomeTabRow(
    selected: HomeTab,
    view: SurahView = SurahView.List,
    onViewChange: () -> Unit = {},
    onSelect: (HomeTab) -> Unit,
) {
    val c = LocalIqraColors.current
    val tabs = HomeTab.values()
    Row(
        Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEach { t ->
            val sel = t == selected
            Column(
                Modifier.weight(1f).padding(horizontal = 3.dp)
                    .clip(IqraShape.pill)
                    // selectable, not clickable: TalkBack must announce which
                    // tab is current, and a role alone does not carry state.
                    .selectable(
                        selected = sel,
                        role = Role.Tab,
                        onClick = { onSelect(t) },
                    )
                    .heightIn(min = 48.dp)
                    // The selected tab is a raised tab, not an underlined text:
                    // on the paper ground a 2dp line was the only difference
                    // between three otherwise identical words.
                    .background(if (sel) c.surfaceHigh else Color.Transparent, IqraShape.pill)
                    .padding(vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    when (t) {
                        HomeTab.Surahs -> stringResource(R.string.home_tab_surahs)
                        HomeTab.Juz -> stringResource(R.string.home_tab_juz)
                        HomeTab.Bookmarks -> stringResource(R.string.home_tab_saved)
                    },
                    fontSize = 13.sp,
                    fontWeight = if (sel) FontWeight.Medium else FontWeight.Normal,
                    color = if (sel) c.ink else c.inkMuted,
                    maxLines = 1,
                )
            }
        }
        // The layout toggle used to own a 48dp row above the list. It belongs
        // to the Surahs tab, where it changes something.
        if (selected == HomeTab.Surahs) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onViewChange),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (view == SurahView.List) Icons.Filled.ViewModule else Icons.Filled.ViewList,
                    stringResource(R.string.home_cd_toggle_layout),
                    tint = c.inkFaint,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
fun SurahIndex(
    vm: PracticeViewModel,
    lastRead: Pair<Int, Int>?,
    data: com.iqra.quran.data.QuranData,
    onOpen: (Int, Int) -> Unit,
    surahs: List<com.iqra.quran.data.SurahInfo> =
        data.surahList(),
    onTest: (Int, Int) -> Unit = { _, _ -> },
    onRecite: (Int, Int, Int) -> Unit = { _, _, _ -> },
    onListen: (Int, Int) -> Unit = { _, _ -> },
    onProgress: () -> Unit = {},
    view: SurahView = SurahView.List,
) {
    // `surahs` arrives prebuilt from HomeScreen. The default keeps this
    // composable usable on its own without forcing every caller to remember it.
    // Filtering is driven by the single search field on HomeScreen; this
    // composable used to carry a second one and home rendered two boxes.
    val meccan = remember(surahs) { surahs.filter { it.revelationType == "Meccan" } }
    val madani = remember(surahs) { surahs.filter { it.revelationType == "Madani" } }
    val gridRows = remember(surahs) { surahs.chunked(3) }
    // Where a recitation test should start on this page: the first ayah of this
    // surah that the page actually contains. Derived from the mushaf rather
    // than from `lastRead`, which only remembers a surah and a page - testing
    // from ayah 1 of a surah whose page 50 you were on would be a different
    // exercise from the one the card is offering.
    val mushafPages = vm.mushaf.collectAsStateWithLifecycle().value
    val resumeCtx = LocalContext.current
    val resumeTick by ReaderPrefs.tick.collectAsStateWithLifecycle()
    val resume = rememberHomeResume(resumeCtx, resumeTick)
    val anchorOn: (Int, Int) -> Int = { surah, page ->
        mushafPages?.getOrNull(page - 1)?.lines
            ?.flatMap { it.words ?: emptyList() }
            ?.firstOrNull { it.surah == surah }?.verse ?: 1
    }
    val continueInfo = remember(lastRead, surahs) {
        lastRead?.let { (num, page) -> surahs.firstOrNull { it.number == num }?.let { it to page } }
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().weight(1f)) {
            if (view == SurahView.List) {
                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    homeOverview(
                        vm = vm,
                        surahs = surahs,
                        continueInfo = continueInfo,
                        onOpen = onOpen,
                        onRecite = onRecite,
                        onListen = onListen,
                        onProgress = onProgress,
                        onTest = onTest,
                        recent = resume.recent,
                        lastListen = resume.lastListen,
                        anchorOn = anchorOn,
                    )
                    if (meccan.isNotEmpty()) {
                        item { SectionHeader(stringResource(R.string.home_section_meccan), meccan.size, false) }
                        items(meccan, key = { it.number }) { SurahRow(it, lastRead, onOpen) }
                    }
                    if (madani.isNotEmpty()) {
                        item { SectionHeader(stringResource(R.string.home_section_madani), madani.size, true) }
                        items(madani, key = { it.number }) { SurahRow(it, lastRead, onOpen) }
                    }
                    if (surahs.isEmpty()) {
                        item { EmptyHint(stringResource(R.string.home_empty_surah_match)) }
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    contentPadding = PaddingValues(bottom = 24.dp, top = 4.dp),
                ) {
                    homeOverview(
                        vm = vm,
                        surahs = surahs,
                        continueInfo = continueInfo,
                        onOpen = onOpen,
                        onRecite = onRecite,
                        onListen = onListen,
                        onProgress = onProgress,
                        onTest = onTest,
                        recent = resume.recent,
                        lastListen = resume.lastListen,
                        anchorOn = anchorOn,
                    )
                    items(gridRows, key = { it.first().number }) { row ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            row.forEach { s ->
                                Box(Modifier.weight(1f)) { SurahGridCell(s, lastRead, onOpen) }
                            }
                            repeat(3 - row.size) { Box(Modifier.weight(1f)) {} }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The opening items shared by the surah list and grid. Keeping them as lazy
 * items, rather than one composed block, preserves independent scrolling and
 * avoids maintaining two copies of the same Home content.
 */
private fun LazyListScope.homeOverview(
    vm: PracticeViewModel,
    surahs: List<SurahInfo>,
    continueInfo: Pair<SurahInfo, Int>?,
    onOpen: (Int, Int) -> Unit,
    onRecite: (Int, Int, Int) -> Unit,
    onListen: (Int, Int) -> Unit,
    onProgress: () -> Unit,
    onTest: (Int, Int) -> Unit,
    recent: List<PracticeLog.Record>,
    lastListen: Int,
    anchorOn: (Int, Int) -> Int,
) {
    item {
        val target = continueInfo?.first?.number ?: 1
        val targetPage = continueInfo?.second ?: 1
        TestHeroCard(
            surah = target,
            surahName = continueInfo?.first?.name,
            onTest = { onTest(target, anchorOn(target, targetPage)) },
        )
    }
    item {
        ResumeDoorsRow(
            vm = vm,
            surahs = surahs,
            continueInfo = continueInfo,
            onOpen = onOpen,
            onRecite = onRecite,
            onListen = onListen,
            recent = recent,
            lastListen = lastListen,
        )
    }
    item { RecentMiniCard(surahs, recent.take(2), onOpenLog = onProgress) }
}

/**
 * The three resume doors in one row - reading, reciting, listening are three
 * acts that end in different places, and the old layout stacked one icon and
 * two full-width cards in two different places. Compact, equal, quiet: the
 * act is named, the place is named, nothing else. A door with nothing behind
 * it dims rather than disappears, so the row holds its shape.
 */
/**
 * The small amount of Home's resume state, loaded once per preference/session
 * change. The resume row and the recent-session card used to each parse the
 * session directory; they now share this snapshot. Both reads are IO work,
 * including the playback preference, and a failed read leaves the previous
 * usable snapshot in place rather than crashing Home.
 */
private data class HomeResumeSnapshot(
    val recent: List<PracticeLog.Record> = emptyList(),
    val lastListen: Int = 0,
)

@Composable
private fun rememberHomeResume(ctx: android.content.Context, tick: Int): HomeResumeSnapshot {
    var snapshot by remember { mutableStateOf(HomeResumeSnapshot()) }
    LaunchedEffect(ctx, tick) {
        val previous = snapshot
        snapshot = withContext(Dispatchers.IO) {
            HomeResumeSnapshot(
                recent = runCatching { PracticeLog.latest(ctx, 5) }.getOrElse { previous.recent },
                lastListen = runCatching { AudioPrefs.lastPlayedSurah(ctx) }.getOrElse { previous.lastListen },
            )
        }
    }
    return snapshot
}

@Composable
private fun ResumeDoorsRow(
    vm: PracticeViewModel,
    surahs: List<com.iqra.quran.data.SurahInfo>,
    continueInfo: Pair<com.iqra.quran.data.SurahInfo, Int>?,
    onOpen: (Int, Int) -> Unit,
    onRecite: (Int, Int, Int) -> Unit,
    onListen: (Int, Int) -> Unit,
    recent: List<PracticeLog.Record>,
    lastListen: Int,
) {
    val c = LocalIqraColors.current
    val lastRecite = recent.firstOrNull { it.safePosition != null }?.safePosition
    val reciteInfo = lastRecite?.let { (sn, ay) ->
        surahs.firstOrNull { it.number == sn }?.let { info ->
            Triple(info, ay, vm.pageOfVerse(sn, ay) ?: info.startPage)
        }
    }
    val listenInfo = if (lastListen in 1..114)
        surahs.firstOrNull { it.number == lastListen } else null

    // One panel with two rules, not three bordered chips: the three acts are
    // one row of a book's index, and separate boxes made them look like three
    // unrelated features.
    Surface(shape = IqraShape.row, color = c.surface, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(96.dp)) {
            DoorTile(
                icon = Icons.Outlined.AutoStories,
                label = stringResource(R.string.home_doors_read),
                place = continueInfo?.let { (info, page) ->
                    info.displayName(LocalConfiguration.current) + " · " +
                        stringResource(R.string.home_door_page, n(page))
                },
                active = continueInfo != null,
                c = c,
                modifier = Modifier.weight(1f),
            ) { continueInfo?.let { (info, page) -> onOpen(info.number, page) } }
            DoorRule(c)
            DoorTile(
                icon = Icons.Filled.Mic,
                label = stringResource(R.string.home_doors_recite),
                place = reciteInfo?.let { (info, ay, _) ->
                    info.displayName(LocalConfiguration.current) + " · " +
                        stringResource(R.string.home_door_ayah, n(ay))
                },
                active = reciteInfo != null,
                c = c,
                modifier = Modifier.weight(1f),
            ) {
                reciteInfo?.let { (info, ay, page) -> onRecite(info.number, page, ay) }
            }
            DoorRule(c)
            DoorTile(
                icon = Icons.Outlined.Headphones,
                label = stringResource(R.string.home_doors_listen),
                place = listenInfo?.displayName(LocalConfiguration.current),
                active = listenInfo != null,
                c = c,
                modifier = Modifier.weight(1f),
            ) { listenInfo?.let { onListen(it.number, it.startPage) } }
        }
    }
}

@Composable
private fun DoorRule(c: com.iqra.quran.ui.theme.IqraColors) {
    Box(
        Modifier.fillMaxHeight().width(1.dp).padding(vertical = 18.dp)
            .background(c.hairline),
    )
}

@Composable
private fun DoorTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    place: String?,
    active: Boolean,
    c: com.iqra.quran.ui.theme.IqraColors,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .fillMaxHeight()
            .clickable(enabled = active, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            icon,
            null,
            tint = if (active) c.gold else c.inkFaint,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            label,
            fontSize = 11.sp,
            color = if (active) c.inkMuted else c.inkFaint,
        )
        if (place != null) {
            Text(
                place,
                fontSize = 12.sp, lineHeight = 16.sp,
                color = if (active) c.ink else c.inkFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/**
 * The last two sessions, as quiet rows under the doors: the accuracy in its
 * Latin form, the session's own name, its day. The full log is one tap away.
 */
@Composable
private fun RecentMiniCard(
    surahs: List<com.iqra.quran.data.SurahInfo>,
    recent: List<PracticeLog.Record>,
    onOpenLog: () -> Unit,
) {
    val c = LocalIqraColors.current
    if (recent.isEmpty()) return
    val lang = uiLanguage(LocalConfiguration.current)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.practice_recent_title),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = c.inkMuted,
            )
            Text(
                stringResource(R.string.home_log_all),
                fontSize = 12.sp, color = c.accent,
                modifier = Modifier.clickable(onClick = onOpenLog).padding(4.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        // One panel with dividers instead of a chip per session: two bordered
        // boxes at 4dp apart read as two unrelated cards, and the list grows
        // into a stack of them.
        Column(Modifier.fillMaxWidth().clip(IqraShape.row).background(c.surface)) {
        recent.forEachIndexed { i, r ->
            Row(
                Modifier.fillMaxWidth()
                    .height(48.dp)
                    .clickable(onClick = onOpenLog)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // One narrow, right-aligned column so 100% and 96.6% line up.
                // A dash means "no accuracy was recorded", never zero.
                Text(
                    r.accuracy?.let { pct1(it) + "%" } ?: "—",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = FontFamily.Monospace,
                    color = if (r.accuracy == null) c.inkFaint else c.ink,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(52.dp),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    r.safePosition?.let { (sn, _) ->
                        surahs.firstOrNull { it.number == sn }
                            ?.displayName(LocalConfiguration.current)
                    } ?: stringResource(R.string.home_session_fallback),
                    fontSize = 13.sp, color = c.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    shortDateLocalized(r.dayKey, lang),
                    fontSize = 12.sp,
                    color = c.inkMuted,
                )
            }
            if (i != recent.lastIndex) {
                HorizontalDivider(
                    color = c.hairline.copy(alpha = 0.7f),
                    modifier = Modifier.padding(start = 14.dp),
                )
            }
        }
        }
    }
}

@Composable
private fun TestHeroCard(
    surah: Int,
    surahName: String? = null,
    onTest: () -> Unit,
) {
    val c = LocalIqraColors.current
    // The one illuminated plate on the home screen. A mushaf page opens with a
    // ruled frame around the surah's name, so the hero is that frame: a double
    // gold rule with lozenges, the surah written in the Quran face, and the one
    // action as a seal inside it. The plate is the accent bled into the paper by
    // a few percent - a tint, not a hue - and shifts one step from top to
    // bottom instead of sitting flat.
    val plate = lerp(c.surface, c.accent, 0.05f)
    Card(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp)
            .clip(IqraShape.card)
            .clickable(onClick = onTest),
        shape = IqraShape.card,
        colors = CardDefaults.cardColors(containerColor = c.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .drawBehind {
                    drawRect(Brush.verticalGradient(listOf(plate, c.surfaceHigh)))
                    mushafRule(c)
                }
                .padding(horizontal = 26.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Seal(c)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                if (surahName != null) {
                    Text(
                        surahName,
                        fontFamily = quranFont,
                        fontSize = 21.sp,
                        color = c.gold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                }
                Text(
                    stringResource(R.string.home_test_title),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = c.ink,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    stringResource(R.string.home_test_blurb),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = c.inkMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * The one action on the plate, as a seal: a gold rim around the accent, with
 * the page colour for the glyph so it reads on every theme.
 */
@Composable
private fun Seal(c: IqraColors) {
    Box(
        Modifier.size(52.dp).clip(CircleShape)
            .background(c.accent)
            .border(1.5.dp, c.gold.copy(alpha = 0.8f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.Mic, null, tint = c.ground, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun SectionHeader(title: String, count: Int, madani: Boolean) {
    val c = LocalIqraColors.current
    // No coloured dot: it repeated the section title and added another hue to
    // a page that should spend colour in one place. The count is a number, so
    // it is Latin and tabular, not a "· 32" string built in code.
    Row(
        Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 24.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = c.ink)
        Spacer(Modifier.width(10.dp))
        // The rule is what makes it read as an index heading rather than one
        // more line of text; the count closes it.
        Box(Modifier.weight(1f).height(1.dp).background(c.hairline))
        Spacer(Modifier.width(10.dp))
        Text(
            n(count),
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = c.inkMuted,
        )
    }
}

@Composable
fun SurahRow(
    s: com.iqra.quran.data.SurahInfo,
    lastRead: Pair<Int, Int>? = null,
    onOpen: (Int, Int) -> Unit,
) {
    val madani = s.revelationType == "Madani"
    val c = LocalIqraColors.current
    // The row resumes, it does not restart: tapping the surah you were last
    // reading opened its FIRST page, and the page you were actually on was
    // reachable only by hunting for it. The continue card knew better; the
    // rows now agree with it.
    val resuming = lastRead?.first == s.number
    val openPage = if (resuming) lastRead.second else s.startPage
    // An index line, not a card. 114 bordered boxes stacked into one long
    // wall; the mushaf's own index is ruled lines with a roundel per surah,
    // and that is what this is. Cards are kept for the things you DO.
    Column(Modifier.fillMaxWidth().clickable { onOpen(s.number, openPage) }) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AyahRoundel(s.number, c, active = resuming)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(s.name, fontFamily = quranFont, fontSize = 19.sp, color = c.ink, maxLines = 1)
                Spacer(Modifier.height(1.dp))
                Text(
                    stringResource(
                        R.string.home_surah_meta_line,
                        stringResource(if (madani) R.string.home_section_madani else R.string.home_section_meccan),
                        pluralStringResource(R.plurals.home_ayah_count, s.ayahCount, s.ayahCount),
                    ),
                    fontSize = 11.sp,
                    color = c.inkMuted,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                n(openPage),
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                color = if (resuming) c.accent else c.inkFaint,
            )
        }
        HorizontalDivider(
            color = c.hairline.copy(alpha = 0.55f),
            modifier = Modifier.padding(horizontal = 6.dp),
        )
    }
}

@Composable
fun SurahGridCell(
    s: com.iqra.quran.data.SurahInfo,
    lastRead: Pair<Int, Int>? = null,
    onOpen: (Int, Int) -> Unit,
) {
    val madani = s.revelationType == "Madani"
    val c = LocalIqraColors.current
    val openPage = if (lastRead?.first == s.number) lastRead.second else s.startPage
    Column(
        Modifier.padding(bottom = 8.dp)
            .fillMaxWidth()
            .clip(IqraShape.field)
            .clickable { onOpen(s.number, openPage) }
            .background(c.surface)
            .heightIn(min = 84.dp)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth()) {
            Text(
                n(s.number),
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = c.gold.copy(alpha = 0.85f),
                modifier = Modifier.align(Alignment.TopStart),
            )
            if (madani) {
                // The grid drops the Meccan/Madani section headers, so one
                // 4dp gold dot carries that fact without a second disc hue.
                Box(
                    Modifier.align(Alignment.TopEnd).size(4.dp)
                        .background(c.gold, CircleShape),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            s.name,
            fontFamily = quranFont,
            fontSize = 18.sp,
            color = c.ink,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        Text(
            s.nameEn,
            fontSize = 12.sp,
            color = c.inkMuted,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun JuzList(
    vm: PracticeViewModel,
    data: com.iqra.quran.data.QuranData,
    onOpen: (Int, Int) -> Unit,
) {
    val juz = remember { data.juzList() }
    val surahs = remember { data.surahList() }
    // Juz number -> the surah it starts in, once each (was a 114-entry scan per
    // row per recomposition).
    val surahByJuzStart = remember(juz, surahs) {
        juz.associate { j -> j.number to surahs.firstOrNull { j.startPage in it.startPage..it.endPage } }
    }
    val c = LocalIqraColors.current
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 12.dp),
        contentPadding = PaddingValues(bottom = 24.dp, top = 8.dp),
    ) {
        itemsIndexed(juz, key = { _, j -> j.number }) { idx, j ->
            val surah = surahByJuzStart[j.number]
            val endPage = juz.getOrNull(idx + 1)?.startPage?.minus(1) ?: 604
            // The same index line as the surah list: a roundel, the name, the
            // meta - not a third kind of bordered card on the same screen.
            Column(
                Modifier.fillMaxWidth().clickable { onOpen(surah?.number ?: 1, j.startPage) },
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AyahRoundel(j.number, c)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.home_juz_title, n(j.number)),
                            fontFamily = quranFont,
                            fontSize = 19.sp,
                            color = c.ink,
                        )
                        Text(
                            stringResource(R.string.home_juz_pages, n(j.startPage), n(endPage)) +
                                surah?.let {
                                    " · " + it.displayName(LocalConfiguration.current)
                                }.orEmpty(),
                            fontSize = 11.sp,
                            color = c.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                HorizontalDivider(
                    color = c.hairline.copy(alpha = 0.55f),
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
            }
        }
    }
}

@Composable
fun BookmarkList(
    vm: PracticeViewModel,
    data: com.iqra.quran.data.QuranData,
    onOpen: (Int, Int) -> Unit,
    onOpenAyah: (Int, Int, Int) -> Unit = { _, _, _ -> },
) {
    val pages by vm.bookmarks.collectAsStateWithLifecycle()
    val sorted = remember(pages) { pages.sorted() }
    val surahs = remember { data.surahList() }
    val juzList = remember { data.juzList() }
    val byNumber = remember(surahs) { surahs.associateBy { it.number } }
    // Page -> containing surah, built once per surah list (was a 114-entry
    // scan per bookmark row per recomposition).
    fun surahForPage(page: Int): com.iqra.quran.data.SurahInfo? =
        surahs.firstOrNull { page in it.startPage..it.endPage }
    val juzOfPage: (Int) -> Int? = remember(juzList) {
        { page -> juzList.lastOrNull { it.startPage <= page }?.number }
    }
    val cfg = LocalConfiguration.current
    val c = LocalIqraColors.current
    val ctx = LocalContext.current
    var ayahTick by remember { mutableStateOf(0) }
    // Deleting a saved place used to be final on the first tap - one stray
    // touch and the ayah or page was gone. The delete now offers an undo for
    // as long as the snackbar is up.
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val undoLabel = stringResource(R.string.action_undo)
    val removedAyahMsg = stringResource(R.string.home_bookmark_removed_ayah)
    val removedPageMsg = stringResource(R.string.home_bookmark_removed_page)
    val ayahKeys = remember(ayahTick) {
        AyahBookmarks.all(ctx)
            .mapNotNull { k ->
                val p = k.split(":")
                val s = p.getOrNull(0)?.toIntOrNull()
                val a = p.getOrNull(1)?.toIntOrNull()
                if (s != null && a != null) s to a else null
            }
            .sortedWith(compareBy({ it.first }, { it.second }))
    }
    if (sorted.isEmpty() && ayahKeys.isEmpty()) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                Icons.Filled.BookmarkBorder,
                null,
                tint = c.inkFaint,
                modifier = Modifier.size(32.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.home_bookmarks_empty_title),
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                color = c.ink,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.home_bookmarks_empty_hint),
                fontSize = 13.sp,
                color = c.inkMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp).widthIn(max = 280.dp),
            )
        }
        return
    }
    // A saved-place list is a data screen, and those open folded once they get
    // long: with more than a handful of rows a section starts collapsed, so
    // the tab is two counted headings instead of a scroll of everything ever
    // saved. The choice sticks per section while the tab lives.
    var ayahOpen by rememberSaveable { mutableStateOf(ayahKeys.size <= 4) }
    var pageOpen by rememberSaveable { mutableStateOf(sorted.size <= 4) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            contentPadding = PaddingValues(bottom = 24.dp, top = 8.dp),
        ) {
            if (ayahKeys.isNotEmpty()) {
                item(key = "hdr-ayah") {
                    BookmarkSectionHeader(
                        title = stringResource(R.string.home_bookmark_section_ayahs),
                        count = ayahKeys.size,
                        expanded = ayahOpen,
                    ) { ayahOpen = !ayahOpen }
                }
                if (ayahOpen) {
                    itemsIndexed(ayahKeys, key = { _, k -> "a:${k.first}:${k.second}" }) { i, key ->
                        val s = key.first
                        val a = key.second
                        val info = byNumber[s]
                        val raw = remember(s, a) { vm.ayahText(s, a) }
                        AyahBookmarkRow(
                            ayah = a,
                            surahName = info?.displayName(cfg)
                                ?: stringResource(R.string.home_surah_n, n(s)),
                            // ayahText closes with a " (s:a)" reference for the
                            // debug sheets; a bookmark row should read as the
                            // verse, not as a log line.
                            text = raw.removeSuffix(" ($s:$a)"),
                            c = c,
                            showDivider = i != ayahKeys.lastIndex,
                            onOpen = {
                                onOpenAyah(s, vm.pageOfVerse(s, a) ?: info?.startPage ?: 1, a)
                            },
                            onDelete = {
                                AyahBookmarks.toggle(ctx, s, a)
                                ayahTick++
                                scope.launch {
                                    val r = snackbar.showSnackbar(
                                        removedAyahMsg,
                                        actionLabel = undoLabel,
                                        duration = SnackbarDuration.Short,
                                    )
                                    if (r == SnackbarResult.ActionPerformed) {
                                        AyahBookmarks.toggle(ctx, s, a)
                                        ayahTick++
                                    }
                                }
                            },
                        )
                    }
                }
            }
            if (sorted.isNotEmpty()) {
                item(key = "hdr-page") {
                    BookmarkSectionHeader(
                        title = stringResource(R.string.home_bookmark_section_pages),
                        count = sorted.size,
                        expanded = pageOpen,
                    ) { pageOpen = !pageOpen }
                }
                if (pageOpen) {
                    itemsIndexed(sorted, key = { _, p -> p }) { i, page ->
                        val info = surahForPage(page)
                        PageBookmarkRow(
                            page = page,
                            surahName = info?.displayName(cfg) ?: "",
                            // The juz of the PAGE, not of the surah's first page:
                            // a surah can start in one juz and the saved page be
                            // three juz later (النساء starts in 4, page 98 is 5).
                            juz = juzOfPage(page),
                            c = c,
                            showDivider = i != sorted.lastIndex,
                            onOpen = { onOpen(info?.number ?: 1, page) },
                            onDelete = {
                                vm.toggleBookmark(page)
                                scope.launch {
                                    val r = snackbar.showSnackbar(
                                        removedPageMsg,
                                        actionLabel = undoLabel,
                                        duration = SnackbarDuration.Short,
                                    )
                                    if (r == SnackbarResult.ActionPerformed) vm.toggleBookmark(page)
                                }
                            },
                        )
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

/**
 * A section heading that is also the fold control: title, a rule, the count,
 * and a chevron. The bookmarks screen is a data screen, so its sections can be
 * folded away instead of only scrolled past.
 */
@Composable
private fun BookmarkSectionHeader(
    title: String,
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val c = LocalIqraColors.current
    Row(
        Modifier.fillMaxWidth()
            .clip(IqraShape.row)
            .clickable(
                onClickLabel = stringResource(
                    if (expanded) R.string.action_collapse else R.string.action_expand,
                ),
                onClick = onToggle,
            )
            .padding(start = 6.dp, end = 6.dp, top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = c.ink)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).height(1.dp).background(c.hairline))
        Spacer(Modifier.width(10.dp))
        Text(
            n(count),
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            color = c.inkMuted,
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            null,
            tint = c.inkFaint,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * One saved ayah as an index line - the ayah number in its roundel, the surah
 * above the verse in the Quran face - not a bordered card per bookmark. The
 * delete control is the only thing on the trailing edge.
 */
@Composable
private fun AyahBookmarkRow(
    ayah: Int,
    surahName: String,
    text: String,
    c: IqraColors,
    showDivider: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen)
                .padding(start = 6.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AyahRoundel(ayah, c)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    surahName,
                    fontSize = 12.sp,
                    color = c.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text,
                    fontFamily = quranFont,
                    fontSize = 17.sp,
                    lineHeight = 26.sp,
                    color = c.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Filled.Delete,
                    stringResource(R.string.home_cd_remove_ayah_bookmark),
                    tint = c.inkFaint,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (showDivider) {
            HorizontalDivider(
                color = c.hairline.copy(alpha = 0.55f),
                modifier = Modifier.padding(start = 50.dp),
            )
        }
    }
}

/** One saved page as the same index line: the page in the roundel, its surah, its juz. */
@Composable
private fun PageBookmarkRow(
    page: Int,
    surahName: String,
    juz: Int?,
    c: IqraColors,
    showDivider: Boolean,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen)
                .padding(start = 6.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AyahRoundel(page, c)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    surahName,
                    fontFamily = quranFont,
                    fontSize = 18.sp,
                    color = c.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (juz != null) {
                    Text(
                        stringResource(R.string.home_juz_title, n(juz)),
                        fontSize = 11.sp,
                        color = c.inkMuted,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Filled.Delete,
                    stringResource(R.string.home_cd_remove_bookmark),
                    tint = c.inkFaint,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (showDivider) {
            HorizontalDivider(
                color = c.hairline.copy(alpha = 0.55f),
                modifier = Modifier.padding(start = 50.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// The home screen's small drawn details.
//
// The app is a mushaf reader, so its shapes come from the mushaf: the ruled
// frame around a surah's name, the roundel that numbers an ayah, and the
// lozenge that sits between two words of a heading. They are drawn, never
// typed as characters, so they scale with the screen and take the theme's
// gold instead of whatever the font does with an ornament glyph.
// ---------------------------------------------------------------------------

/** A small gold lozenge - the ornament used between heading words. */
@Composable
private fun Ornament(diameter: Dp = 7.dp, color: Color = LocalIqraColors.current.gold) {
    Canvas(Modifier.size(diameter)) {
        rotate(45f) {
            val s = size.minDimension * 0.62f
            drawRect(
                color,
                topLeft = Offset((size.width - s) / 2f, (size.height - s) / 2f),
                size = Size(s, s),
            )
        }
    }
}

/**
 * The surah number in a mushaf roundel: two gold circles with a bead at each
 * cardinal point. [active] marks the surah that resumes your last read.
 */
@Composable
private fun AyahRoundel(number: Int, c: IqraColors, active: Boolean = false) {
    val hue = if (active) c.accent else c.gold
    Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension / 2f - 1.dp.toPx()
            drawCircle(hue.copy(alpha = 0.8f), radius, center, style = Stroke(1.dp.toPx()))
            drawCircle(
                hue.copy(alpha = 0.3f), radius - 3.dp.toPx(), center,
                style = Stroke(0.75.dp.toPx()),
            )
            for (i in 0..3) {
                rotate(i * 90f, pivot = center) {
                    drawCircle(
                        hue.copy(alpha = 0.85f), 1.dp.toPx(),
                        Offset(center.x, center.y - radius),
                    )
                }
            }
        }
        Text(
            n(number),
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = hue,
        )
    }
}

/**
 * The double rule of a mushaf page frame, with a lozenge on the top and bottom
 * rules. Drawn inside the card's own bounds so it never depends on padding.
 */
private fun DrawScope.mushafRule(c: IqraColors) {
    val line = 1.dp.toPx()
    val inset = 9.dp.toPx()
    val radius = 13.dp.toPx()
    drawRoundRect(
        color = c.gold.copy(alpha = 0.5f),
        topLeft = Offset(inset, inset),
        size = Size(size.width - inset * 2, size.height - inset * 2),
        cornerRadius = CornerRadius(radius),
        style = Stroke(line),
    )
    val inner = inset + 3.dp.toPx()
    drawRoundRect(
        color = c.gold.copy(alpha = 0.26f),
        topLeft = Offset(inner, inner),
        size = Size(size.width - inner * 2, size.height - inner * 2),
        cornerRadius = CornerRadius(radius - 3.dp.toPx()),
        style = Stroke(line * 0.75f),
    )
    for (y in listOf(inset, size.height - inset)) {
        val r = 2.4.dp.toPx()
        val x = size.width / 2f
        val path = Path().apply {
            moveTo(x, y - r); lineTo(x + r, y); lineTo(x, y + r); lineTo(x - r, y); close()
        }
        drawPath(path, c.gold.copy(alpha = 0.65f))
    }
}
