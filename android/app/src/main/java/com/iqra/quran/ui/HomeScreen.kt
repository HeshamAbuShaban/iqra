package com.iqra.quran.ui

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
import androidx.compose.material.icons.filled.Mic
import com.iqra.quran.data.AudioPrefs
import com.iqra.quran.data.PracticeLog
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Close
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iqra.quran.R
import com.iqra.quran.data.AyahBookmarks
import com.iqra.quran.data.QuranData
import com.iqra.quran.data.SurahInfo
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
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = cs.primary,
                unfocusedBorderColor = cs.outline,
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
                Modifier.weight(1f).clip(IqraShape.field)
                    // selectable, not clickable: TalkBack must announce which
                    // tab is current, and a role alone does not carry state.
                    .selectable(
                        selected = sel,
                        role = Role.Tab,
                        onClick = { onSelect(t) },
                    )
                    .padding(top = 8.dp, bottom = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    when (t) {
                        HomeTab.Surahs -> stringResource(R.string.home_tab_surahs)
                        HomeTab.Juz -> stringResource(R.string.home_tab_juz)
                        HomeTab.Bookmarks -> stringResource(R.string.home_tab_saved)
                    },
                    fontSize = 14.sp,
                    fontWeight = if (sel) FontWeight.Medium else FontWeight.Normal,
                    color = if (sel) c.ink else c.inkMuted,
                    maxLines = 1,
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier.width(24.dp).height(2.dp)
                        .background(if (sel) c.accent else Color.Transparent, IqraShape.pill),
                )
            }
        }
        // The layout toggle used to own a 48dp row above the list. It belongs
        // to the Surahs tab, where it changes something.
        if (selected == HomeTab.Surahs) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).clickable(onClick = onViewChange),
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
    val filtered = surahs
    val meccan = remember(filtered) { filtered.filter { it.revelationType == "Meccan" } }
    val madani = remember(filtered) { filtered.filter { it.revelationType == "Madani" } }
    val gridRows = remember(filtered) { filtered.chunked(3) }
    // Where a recitation test should start on this page: the first ayah of this
    // surah that the page actually contains. Derived from the mushaf rather
    // than from `lastRead`, which only remembers a surah and a page - testing
    // from ayah 1 of a surah whose page 50 you were on would be a different
    // exercise from the one the card is offering.
    val mushafPages = vm.mushaf.collectAsStateWithLifecycle().value
    fun anchorOn(surah: Int, page: Int): Int =
        mushafPages?.getOrNull(page - 1)?.lines
            ?.flatMap { it.words ?: emptyList() }
            ?.firstOrNull { it.surah == surah }?.verse ?: 1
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
                    item {
                        val target = continueInfo?.first?.number ?: 1
                        val targetPage = continueInfo?.second ?: 1
                        TestHeroCard(
                            surah = target,
                            surahName = continueInfo?.first?.name,
                            onTest = { onTest(target, anchorOn(target, targetPage)) },
                        )
                    }

                    item { ResumeDoorsRow(vm, surahs, continueInfo, onOpen, onRecite, onListen) }
                    item { RecentMiniCard(surahs, onOpenLog = onProgress) }
                    if (meccan.isNotEmpty()) {
                        item { SectionHeader(stringResource(R.string.home_section_meccan), meccan.size, false) }
                        items(meccan, key = { it.number }) { SurahRow(it, lastRead, onOpen) }
                    }
                    if (madani.isNotEmpty()) {
                        item { SectionHeader(stringResource(R.string.home_section_madani), madani.size, true) }
                        items(madani, key = { it.number }) { SurahRow(it, lastRead, onOpen) }
                    }
                    if (filtered.isEmpty()) {
                        item { EmptyHint(stringResource(R.string.home_empty_surah_match)) }
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    contentPadding = PaddingValues(bottom = 24.dp, top = 4.dp),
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

                    item { ResumeDoorsRow(vm, surahs, continueInfo, onOpen, onRecite, onListen) }
                    item { RecentMiniCard(surahs, onOpenLog = onProgress) }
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
 * The three resume doors in one row - reading, reciting, listening are three
 * acts that end in different places, and the old layout stacked one icon and
 * two full-width cards in two different places. Compact, equal, quiet: the
 * act is named, the place is named, nothing else. A door with nothing behind
 * it dims rather than disappears, so the row holds its shape.
 */
@Composable
private fun ResumeDoorsRow(
    vm: PracticeViewModel,
    surahs: List<com.iqra.quran.data.SurahInfo>,
    continueInfo: Pair<com.iqra.quran.data.SurahInfo, Int>?,
    onOpen: (Int, Int) -> Unit,
    onRecite: (Int, Int, Int) -> Unit,
    onListen: (Int, Int) -> Unit,
) {
    val ctx = LocalContext.current
    val tick by ReaderPrefs.tick.collectAsStateWithLifecycle()
    val c = LocalIqraColors.current
    val lastRecite = remember(tick) {
        PracticeLog.summarise(ctx).recent
            .firstOrNull { it.safePosition != null }?.safePosition
    }
    val lastListen = remember(tick) { AudioPrefs.lastPlayedSurah(ctx) }
    val reciteInfo = lastRecite?.let { (sn, ay) ->
        surahs.firstOrNull { it.number == sn }?.let { info ->
            Triple(info, ay, vm.pageOfVerse(sn, ay) ?: info.startPage)
        }
    }
    val listenInfo = if (lastListen in 1..114)
        surahs.firstOrNull { it.number == lastListen } else null

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DoorTile(
            label = stringResource(R.string.home_doors_read),
            place = continueInfo?.let { (info, page) ->
                info.displayName(LocalConfiguration.current) + " · " +
                    stringResource(R.string.home_door_page, n(page))
            },
            active = continueInfo != null,
            c = c,
            modifier = Modifier.weight(1f),
        ) { continueInfo?.let { (info, page) -> onOpen(info.number, page) } }
        DoorTile(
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
        DoorTile(
            label = stringResource(R.string.home_doors_listen),
            place = listenInfo?.displayName(LocalConfiguration.current),
            active = listenInfo != null,
            c = c,
            modifier = Modifier.weight(1f),
        ) { listenInfo?.let { onListen(it.number, it.startPage) } }
    }
}

@Composable
private fun DoorTile(
    label: String,
    place: String?,
    active: Boolean,
    c: com.iqra.quran.ui.theme.IqraColors,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .heightIn(min = 72.dp)
            .clip(IqraShape.row)
            .background(if (active) c.surface else Color.Transparent)
            .border(1.dp, c.hairline, IqraShape.row)
            .clickable(enabled = active, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Text(
            label,
            fontSize = 12.sp,
            color = if (active) c.inkMuted else c.inkFaint,
        )
        if (place != null) {
            Text(
                place,
                fontSize = 13.sp, lineHeight = 17.sp,
                color = if (active) c.ink else c.inkFaint,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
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
    onOpenLog: () -> Unit,
) {
    val ctx = LocalContext.current
    val tick by ReaderPrefs.tick.collectAsStateWithLifecycle()
    val c = LocalIqraColors.current
    val recent = remember(tick) { PracticeLog.summarise(ctx).recent.take(2) }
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
        recent.forEachIndexed { i, r ->
            Row(
                Modifier.fillMaxWidth()
                    .height(48.dp)
                    .clip(IqraShape.field)
                    .background(c.surface)
                    .border(1.dp, c.hairline, IqraShape.field)
                    .clickable(onClick = onOpenLog)
                    .padding(horizontal = 12.dp),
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
            if (i != recent.lastIndex) Spacer(Modifier.height(4.dp))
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
    // The one object on the page. A real surface with a hairline, not a 10%
    // accent wash: #DFE5DB against the ground was 1.04:1 and read as a smear.
    // One microphone, one action; the trailing copy of the same icon is gone.
    Card(
        Modifier.fillMaxWidth().padding(vertical = 8.dp)
            .clip(IqraShape.card)
            .clickable(onClick = onTest)
            .border(1.dp, c.hairline, IqraShape.card),
        shape = IqraShape.card,
        colors = CardDefaults.cardColors(containerColor = c.surface),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(c.accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Mic,
                    null,
                    tint = c.surface,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                if (surahName != null) {
                    Text(
                        surahName,
                        fontFamily = quranFont,
                        fontSize = 15.sp,
                        color = c.gold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                }
                Text(
                    stringResource(R.string.home_test_title),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.ink,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.home_test_blurb),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = c.inkMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun SectionHeader(title: String, count: Int, madani: Boolean) {
    val c = LocalIqraColors.current
    // No coloured dot: it repeated the section title and added another hue to
    // a page that should spend colour in one place. The count is a number, so
    // it is Latin and tabular, not a "· 32" string built in code.
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 24.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = c.ink)
        Spacer(Modifier.weight(1f))
        Text(
            n(count),
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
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
    val openPage = if (lastRead?.first == s.number) lastRead.second else s.startPage
    Card(
        Modifier.fillMaxWidth().padding(vertical = 4.dp)
            .clip(IqraShape.row)
            .clickable { onOpen(s.number, openPage) }
            .border(1.dp, c.hairline, IqraShape.row),
        shape = IqraShape.row,
        colors = CardDefaults.cardColors(containerColor = c.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 88.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // A 24dp number column, not a 42dp tinted disc. The disc was a
            // third colour marker on every row; the number is the marker.
            Text(
                n(s.number),
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = c.inkFaint,
                modifier = Modifier.width(24.dp),
            )
            Spacer(Modifier.width(12.dp))
            if (lastRead?.first == s.number) {
                // The resume state is visible, not only a tap target.
                Box(
                    Modifier.width(2.dp).height(24.dp)
                        .background(c.accent, IqraShape.pill),
                )
                Spacer(Modifier.width(8.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(s.name, fontFamily = quranFont, fontSize = 20.sp, color = c.ink, maxLines = 1)
                Spacer(Modifier.height(2.dp))
                Text(
                    s.nameEn,
                    fontSize = 13.sp,
                    color = c.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(
                        R.string.home_surah_meta,
                        stringResource(if (madani) R.string.home_section_madani else R.string.home_section_meccan),
                        n(s.ayahCount), n(s.startPage), n(s.endPage), n(s.juz),
                    ),
                    fontSize = 12.sp,
                    color = c.inkMuted,
                    maxLines = 1,
                )
            }
        }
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
            .border(1.dp, c.hairline, IqraShape.field)
            .heightIn(min = 84.dp)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth()) {
            Text(
                n(s.number),
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = c.inkFaint,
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
    val c = LocalIqraColors.current
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 12.dp),
        contentPadding = PaddingValues(bottom = 24.dp, top = 8.dp),
    ) {
        itemsIndexed(juz, key = { _, j -> j.number }) { idx, j ->
            val surah = surahs.firstOrNull { j.startPage in it.startPage..it.endPage }
            val endPage = juz.getOrNull(idx + 1)?.startPage?.minus(1) ?: 604
            Card(
                Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    .clip(IqraShape.row)
                    .clickable { onOpen(surah?.number ?: 1, j.startPage) }
                    .border(1.dp, c.hairline, IqraShape.row),
                shape = IqraShape.row,
                colors = CardDefaults.cardColors(containerColor = c.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        n(j.number),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = c.inkMuted,
                        modifier = Modifier.width(32.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.home_juz_title, n(j.number)),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = c.ink,
                        )
                        Text(
                            stringResource(R.string.home_juz_pages, n(j.startPage), n(endPage)) +
                                if (j.surahNameEn.isNotEmpty()) " · ${j.surahNameEn}" else "",
                            fontSize = 12.sp,
                            color = c.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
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
    val sorted = pages.sorted()
    val surahs = remember { data.surahList() }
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
                tint = LocalIqraColors.current.inkFaint,
                modifier = Modifier.size(32.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.home_bookmarks_empty_title),
                fontSize = 17.sp,
                fontWeight = FontWeight.Medium,
                color = LocalIqraColors.current.ink,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                stringResource(R.string.home_bookmarks_empty_hint),
                fontSize = 13.sp,
                color = LocalIqraColors.current.inkMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp).widthIn(max = 280.dp),
            )
        }
        return
    }
    val bothSections = sorted.isNotEmpty() && ayahKeys.isNotEmpty()
    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 12.dp),
        contentPadding = PaddingValues(bottom = 24.dp, top = 8.dp),
    ) {
        if (ayahKeys.isNotEmpty()) {
            if (bothSections) {
                item(key = "hdr-ayah") { BookmarkSectionHeader(stringResource(R.string.home_bookmark_section_ayahs)) }
            }
            items(ayahKeys, key = { "a:${it.first}:${it.second}" }) { (s, a) ->
                val info = surahs.firstOrNull { it.number == s }
                val text = remember(s, a) { vm.ayahText(s, a) }
                Card(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        .clip(IqraShape.row)
                        .clickable {
                            onOpenAyah(s, vm.pageOfVerse(s, a) ?: info?.startPage ?: 1, a)
                        }
                        .border(1.dp, c.hairline, IqraShape.row),
                    shape = IqraShape.row,
                    colors = CardDefaults.cardColors(containerColor = c.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 72.dp)
                            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(
                                    R.string.home_surah_ayah,
                                    info?.nameEn ?: stringResource(R.string.home_surah_n, n(s)),
                                    n(a),
                                ),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text,
                                fontSize = 14.sp,
                                fontFamily = quranFont,
                                color = c.inkMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = {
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
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                Icons.Filled.Delete,
                                stringResource(R.string.home_cd_remove_ayah_bookmark),
                                tint = c.inkFaint,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
        if (sorted.isNotEmpty()) {
            if (bothSections) {
                item(key = "hdr-page") { BookmarkSectionHeader(stringResource(R.string.home_bookmark_section_pages)) }
            }
        items(sorted, key = { it }) { page ->
            val info = surahs.firstOrNull { page in it.startPage..it.endPage }
            Card(
                Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    .clip(IqraShape.row)
                    .clickable { onOpen(info?.number ?: 1, page) }
                    .border(1.dp, c.hairline, IqraShape.row),
                shape = IqraShape.row,
                colors = CardDefaults.cardColors(containerColor = c.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.home_page_n, n(page)),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = c.ink,
                        )
                        Text(
                            info?.let {
                                stringResource(R.string.home_surah_juz, it.nameEn, n(it.juz))
                            } ?: "",
                            fontSize = 12.sp,
                            color = c.inkMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = {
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
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            Icons.Filled.Delete,
                            stringResource(R.string.home_cd_remove_bookmark),
                            tint = c.inkFaint,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
        }
    }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun BookmarkSectionHeader(text: String) {
    Text(
        text,
        fontSize = 15.sp,
        fontWeight = FontWeight.Medium,
        color = LocalIqraColors.current.ink,
        modifier = Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp),
    )
}
