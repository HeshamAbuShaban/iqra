package com.iqra.quran.ui

import com.iqra.quran.R
import androidx.compose.ui.res.stringResource
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.graphics.RectF
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.filled.Refresh
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Share
import android.content.Intent
import android.view.WindowManager
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.max
import kotlin.math.min
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.shadow
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iqra.quran.data.AudioPrefs
import com.iqra.quran.data.AudioStore
import com.iqra.quran.data.AyahBookmarks
import com.iqra.quran.data.AyahTimings
import com.iqra.quran.data.QuranData
import com.iqra.quran.data.MushafPage
import com.iqra.quran.data.MushafWord
import com.iqra.quran.data.HighlightLayer
import com.iqra.quran.data.PracticeLog
import com.iqra.quran.data.Reciters
import com.iqra.quran.data.WordStatus
import com.iqra.quran.data.GlyphCoords
import androidx.compose.runtime.CompositionLocalProvider
import com.iqra.quran.ui.theme.IqraPalettes
import com.iqra.quran.ui.theme.LocalIqraColors
import com.iqra.quran.ui.theme.LocalLiveColors
import com.iqra.quran.ui.theme.iqraScheme
import com.iqra.quran.ui.theme.liveColorsFor

class MainActivity : ComponentActivity() {
    private val vm by lazy {
        ViewModelProvider(this)[PracticeViewModel::class.java]
    }
    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) pendingStart?.invoke() else vm.microphoneRefused()
        pendingStart = null
    }
    private var pendingStart: (() -> Unit)? = null

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vm.leftTheScreen()
    }

    // The app's chosen UI language, applied below API 33 where the system has
    // no per-app locale store. On 33+ the LocaleManager owns it and this is a
    // no-op pass-through. See AppLocales.
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLocales.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Before the first composition reads a setting, so a migrated value is
        // never briefly the old one on screen.
        ReaderPrefs.migrate(this)
        // Paint the window with the chosen paper before Compose exists, and
        // choose bar icons for it. `windowBackground` used to be a fixed
        // #15151A with no light-bar flag, so FancyLight opened with black
        // bands above and below an ivory page. This is the cold-start half;
        // the SideEffect inside setContent keeps it true when the theme
        // changes while the app is running.
        val startupCols = IqraPalettes.of(ReaderPrefs.theme(this))
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        // With a transparent navigation bar Android 10+ paints its own
        // contrast scrim behind the buttons, which is why a cream app still
        // sat on a black band. The window background is ours to choose, so
        // the scrim is off and the bar is the paper it covers.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        window.setBackgroundDrawable(ColorDrawable(startupCols.ground.toArgb()))
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = startupCols.isLight
            isAppearanceLightNavigationBars = startupCols.isLight
        }
        setContent {
            // The theme is read here, above everything, so a change repaints the
            // whole app and every CompositionLocal below it - including the charts
            // and the horizon, which are drawn on a Canvas and never consult
            // MaterialTheme for themselves.
            val themeState = ReaderPrefs.tick.collectAsStateWithLifecycle()
            val t = remember(themeState.value) { ReaderPrefs.theme(this) }

            // The screen stays on for the whole app.
            //
            // This used to be three unrelated decisions: a view-local
            // `keepScreenOn = true` inside LiveMode, and a preference read by
            // the reader but only applied while `recording`. So the one screen
            // where it mattered most - a recitation, with the phone on a table
            // and the reciter walking around the room - was the one screen whose
            // behaviour could not be turned off, while every other screen ran
            // against the phone's own timeout. A recitation whose screen dimmed
            // mid-ayah does not read as a dimmed screen. It reads as the session
            // having ended.
            //
            // `FLAG_KEEP_SCREEN_ON` is set on the window rather than on a view so
            // there is exactly one place that owns it, and so it covers screens
            // that have no view of their own to hang it on. The preference is
            // still honoured and still defaults to on: someone who deliberately
            // reads a long passage on a battery they are trying to protect has
            // asked for something specific, and silently overriding that would be
            // its own kind of surprise.
            val keepAwake = remember(themeState.value) { ReaderPrefs.keepAwake(this) }
            LaunchedEffect(keepAwake) {
                if (keepAwake) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            val cols = remember(t) { IqraPalettes.of(t) }
            // The reader can hold its own day/night paper, independent of the
            // app theme. It reports that choice here so the system bars can
            // follow the paper actually on screen; `null` means no reader.
            var readerNight by remember { mutableStateOf<Boolean?>(null) }
            val barNight = readerNight ?: !cols.isLight
            val barSurface = when (readerNight) {
                null -> cols.ground
                true -> Color(0xFF1A1A1C)
                false -> Color(0xFFEFE6CF)
            }
            // Keep the system bars on the same paper as the page, and flip the
            // icon appearance when a light theme is selected. Without this the
            // window kept the cold-start background and light theme opened
            // under black bands.
            val windowView = LocalView.current
            SideEffect {
                this@MainActivity.window.statusBarColor = Color.Transparent.toArgb()
                this@MainActivity.window.navigationBarColor = Color.Transparent.toArgb()
                this@MainActivity.window.setBackgroundDrawable(ColorDrawable(barSurface.toArgb()))
                WindowCompat.getInsetsController(this@MainActivity.window, windowView).apply {
                    isAppearanceLightStatusBars = !barNight
                    isAppearanceLightNavigationBars = !barNight
                }
            }
            // The recitation screen may paint with a theme of its own. Derived
            // from its own palette, not from `cols`, so the override is a real
            // palette change rather than a tint of the app's - which is what
            // makes it worth having on a screen that is one glowing element on
            // a dark ground.
            val liveTheme = remember(themeState.value) { ReaderPrefs.liveTheme(this) }
            val liveCols = remember(liveTheme) { liveColorsFor(IqraPalettes.of(liveTheme)) }
            CompositionLocalProvider(
                LocalIqraColors provides cols,
                LocalLiveColors provides liveCols,
            ) {
            MaterialTheme(
                colorScheme = iqraScheme(cols),
                shapes = mushafShapes(),
                typography = com.iqra.quran.ui.theme.uiTypography(),
            ) {
                App(
                    vm,
                    onReaderBar = { readerNight = it },
                    onRequestMic = { block ->
                        if (ContextCompat.checkSelfPermission(
                                this, Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                        ) {
                            block()
                        } else {
                            pendingStart = block
                            permLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                )
            }
            }
        }
    }
}

/** Day mat: the reference's tiled paper gradient; night: flat grey. */
private fun pageMat(ctx: android.content.Context, night: Boolean): Color =
    if (night) NightPalette.mat(ctx) else Color(0xFFF6F1E3)

/**
 * The face for Quranic text.
 *
 * Amiri is a Naskh revival, which is not the same thing as the Uthmani script the
 * mushaf is written in. It carries the whole Unicode Arabic block so nothing goes
 * missing, but its `ccmp` has no rule for the tatweel + superscript-alef pair
 * (U+0640 U+0670) that 5,805 mushaf words use for the dagger alef, so
 * `ٱلرَّحْمَـٰنِ` draws a stray baseline kashida with a small mark floating above it
 * instead of one Uthmani dagger alef. The text data is already correct Uthmani
 * orthography in plain codepoints, so this was purely a letterform problem.
 *
 * DigitalKhatt Old Madina is Uthmani-style calligraphic and is what this font
 * family leads with. Amiri stays in the chain because DigitalKhatt lacks exactly
 * two codepoints the text uses - U+06EA and U+06EB, the empty-centre stop marks,
 * one occurrence of each in the whole Quran - and a missing glyph is a tofu box on
 * a page of scripture, which is not a trade worth making for the sake of two
 * characters.
 *
 * SIL Open Font License 1.1. The KFGQPC Uthmani faces were rejected: their
 * embedded EULA reserves all rights and forbids modification, which collides with
 * Play's automatic font subsetting.
 */
internal val quranFont = FontFamily(
    Font(R.font.oldmadina),
    Font(R.font.amiri),
)
internal val accentColor = Color(0xFF2BB6A0)

/**
 * Minimum glyph box width, in the DB's 1024-wide page space, for a box to
 * count as a word body. Superscript and diacritic marks are stored as their
 * own glyph rows and are far smaller (median height 21px vs 70px).
 */
private const val MIN_WORD_BOX = 20f

/**
 * How far hide mode's mask is grown beyond a word's own box, in the DB's
 * 1024-wide page space.
 *
 * Word diacritics overhang their glyph box by a few px: measured on page 14,
 * 855 px of ink sat outside all 121 word rects, in clusters of 3-7px strokes,
 * which stayed visible as specks of a word the user was trying to memorise.
 * 3px covers the observed overhang and is far below the gap between adjacent
 * word bodies, so no neighbour is clipped. Applied to the paper fill and the
 * clip identically - if they disagreed the fill would no longer match its hole.
 */
private const val HIDDEN_OUTSET_PX = 3f

/**
 * Minimum glyph box HEIGHT for the same test, and the reason it is separate
 * from the width. Measured over all 88,246 rows of ayahinfo_1024.db the height
 * is cleanly bimodal: 4,359 rows are 23px tall or less (the marks), NO row is
 * between 24 and 26, and the word bodies climb back to a mode at 57-58px. So
 * the height separates the two populations across a real gap rather than a
 * tuned constant. The width cannot do that job: 4,090 of the mark rows are
 * 20-23px tall but narrower than [MIN_WORD_BOX], so the width is what used to
 * reject them - and once the inverted rows are repaired (see [pairAyahBoxes])
 * 37 more marks are 20-29px WIDE and only the height still rejects them.
 */
private const val MIN_WORD_H = 24f
internal val wrongColor = Color(0xFFE0625A)
internal val goldColor = Color(0xFFD9B36B)

/**
 * A highlight hue dark enough to read on the cream day page.
 *
 * The night palette is chosen against near-black and the day page is cream.
 * Gold #D9B36B on parchment is about 1.5:1 - visible as a wash, invisible as
 * text - which is why a coloured word could read at night and plain by day.
 *
 * 0.58 is the darkening that takes every state ink to WCAG AA (4.5:1) on the
 * day mat; gold is the binding hue (4.7:1 here, 4.25:1 at 0.62). That ratio is
 * measured against the mat `pageMat` paints, not against the page image's own
 * paper, which is not in the repo. `reader_ink_parity.py` holds the floor in
 * both themes.
 */
internal fun onPaper(c: Color) = Color(c.red * 0.58f, c.green * 0.58f, c.blue * 0.58f, c.alpha)

/**
 * The picked theme's accent, moved far enough from the reader's page to read.
 *
 * The theme accent is chosen against the app's own ground, not against the
 * reader's cream day page or its black night page. Measured on the day bar:
 * InkAndSilver's blue is 2.2:1 and Parchment's gold 1.5:1; on black,
 * FancyLight's teal is 3.8:1. Keeping one fixed reader accent is what made
 * every theme look like NightGarden in the reader, so the hue now follows the
 * theme and only moves toward the page's opposite until it clears AA.
 */
private fun readableInk(ink: Color, night: Boolean): Color {
    val bg = if (night) Color.Black else Color(0xFFEFE6CF)
    fun ratio(c: Color): Float {
        val hi = maxOf(c.luminance(), bg.luminance())
        val lo = minOf(c.luminance(), bg.luminance())
        return (hi + 0.05f) / (lo + 0.05f)
    }
    var out = ink
    var guard = 0
    while (ratio(out) < 4.5f && guard < 32) {
        out = lerp(out, if (night) Color.White else Color.Black, 0.08f)
        guard++
    }
    return out
}

private val PAGE_MASK = Color(0xFFF3ECD9) // parchment, used to hide words on light page images
private fun lightReaderScheme(
    night: Boolean,
    mat: Color,
    ink: Color,
    chrome: Color,
    accent: Color,
    gold: Color,
) = lightColorScheme(
    primary = accent,
    secondary = gold,
    background = mat,
    surface = mat,
    surfaceVariant = if (night) Color(0xFF1A1A1C) else Color(0xFFEFE6CF),
    onBackground = chrome,
    onSurface = chrome,
    onPrimary = if (accent.luminance() > 0.5f) Color(0xFF101012) else Color.White,
    outline = if (night) Color(0x33FFFFFF) else Color(0x22000000),
    // keep the API-wide behaviour predictable when ink differs from onSurface
    onSurfaceVariant = if (night) Color(0xFF8A8D95) else Color(0xFF5A5A60),
    error = wrongColor,
)

private val Pill = RoundedCornerShape(50)
private val CardRadius = RoundedCornerShape(16.dp)

private fun mushafShapes() = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/**
 * A compact progress strip over the ayah of the surah in scope.
 *
 * Each ayah is a cell, filled by the share of its words the engine has heard.
 * This is the memoriser's answer to "how far through am I", which the reader
 * bar - the locked ayah alone - could not give. It is a bar, not a number,
 * because a percentage here would read as a score of the reciter, and it is not
 * one: it is how far the LOCK has come.
 */
/**
 * What stopped the engine, in words.
 *
 * [inEnglish] for the reader, whose chrome is English by the owner's decision: one
 * Arabic sentence among its English ones is neither.
 */
@Composable
internal fun engineHintText(hint: PracticeViewModel.EngineHint, inEnglish: Boolean = false): String {
    val id = when (hint) {
        PracticeViewModel.EngineHint.FILES_MISSING -> R.string.hint_files_missing
        PracticeViewModel.EngineHint.START_FAILED -> R.string.hint_start_failed
        PracticeViewModel.EngineHint.MIC_DENIED -> R.string.hint_mic_denied
        PracticeViewModel.EngineHint.MIC_UNAVAILABLE -> R.string.hint_mic_unavailable
        PracticeViewModel.EngineHint.MIC_LOST -> R.string.hint_mic_lost
        PracticeViewModel.EngineHint.DECODER_STOPPED -> R.string.hint_decoder_stopped
        PracticeViewModel.EngineHint.WORD_BOXES_MISSING -> R.string.hint_word_boxes_missing
    }
    if (!inEnglish) return stringResource(id)
    val ctx = LocalContext.current
    return remember(ctx, id) {
        val config = android.content.res.Configuration(ctx.resources.configuration)
        config.setLocale(java.util.Locale.ENGLISH)
        ctx.createConfigurationContext(config).getString(id)
    }
}

@Composable
private fun ScopeProgressStrip(
    ayahs: List<ScopeAyah>,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Canvas(modifier.height(14.dp)) {
        val n = ayahs.size
        if (n == 0) return@Canvas
        val gap = if (n > 120) 0.5f else 1.2f
        val cell = (size.width - gap * (n - 1)) / n
        ayahs.forEachIndexed { i, a ->
            val x = i * (cell + gap)
            val frac = if (a.words > 0) a.heard.toFloat() / a.words else 0f
            if (a.heard > 0) {
                drawRect(
                    cs.onSurface.copy(alpha = 0.12f),
                    androidx.compose.ui.geometry.Offset(x, 0f),
                    androidx.compose.ui.geometry.Size(cell, size.height),
                )
            }
            if (frac > 0f) {
                drawRect(
                    cs.onSurface.copy(alpha = 0.42f),
                    androidx.compose.ui.geometry.Offset(x, size.height * (1f - frac)),
                    androidx.compose.ui.geometry.Size(cell, size.height * frac),
                )
            }
            if (a.isLocked) {
                drawRect(
                    cs.primary,
                    androidx.compose.ui.geometry.Offset(x, -1f),
                    androidx.compose.ui.geometry.Size(cell, 2f),
                )
            }
        }
    }
}

/**
 * Find anything in the mushaf from one field.
 *
 * The old sheet had two jobs split badly: a word search, and a "Go to page…"
 * dialog of three linked dropdowns. The picker was unusable for its own job -
 * reaching page 564 meant scrolling a 604-row menu - and the word search could
 * not answer "Al-Mulk" or "67:27" at all. This reads the query as whichever of
 * the four things it can be:
 *
 *  - a page: "564", "page 564", "ص 564";
 *  - an ayah reference: "67:27", "67 27";
 *  - a surah: its Arabic or English name, or its number;
 *  - anything else of two letters or more: the ayat, through the engine.
 *
 * A bare number can be both a page and a surah ("67"), so both rows appear.
 * The reader picks the one they meant; the app never guesses for them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchSheet(
    surahs: List<com.iqra.quran.data.SurahInfo>,
    pageCount: Int,
    pageSurah: (Int) -> com.iqra.quran.data.SurahInfo?,
    pageOfAyah: (Int, Int) -> Int?,
    queryAyat: (String) -> List<com.iqra.quran.data.AyahSearch.Hit>,
    onJumpPage: (Int) -> Unit,
    onJumpAyah: (Int, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = LocalIqraColors.current
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val q = text.trim()
    val skeleton = remember(q) { com.iqra.quran.data.AyahSearch.normalize(q) }

    val page = remember(q, pageCount) {
        Regex("^(?:ص|صفحة|page)?\\s*(\\d{1,3})$", RegexOption.IGNORE_CASE)
            .find(q)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..pageCount }
    }
    val ref = remember(q, surahs) {
        Regex("^(\\d{1,3})\\s*[:.\\-]\\s*(\\d{1,3})$").find(q)?.let { m ->
            val s = m.groupValues[1].toIntOrNull() ?: return@let null
            val a = m.groupValues[2].toIntOrNull() ?: return@let null
            val info = surahs.firstOrNull { it.number == s } ?: return@let null
            if (a in 1..info.ayahCount) s to a else null
        }
    }
    val surahHits = remember(q, surahs, skeleton) {
        if (q.isEmpty()) emptyList() else surahs.filter { s ->
            s.number.toString() == q ||
                s.nameEn.contains(q, ignoreCase = true) ||
                (skeleton.length >= 2 && com.iqra.quran.data.AyahSearch.normalize(s.name).contains(skeleton))
        }.take(8)
    }
    val ayat = remember(q, page, ref) {
        if (q.length < 2 || page != null || ref != null) emptyList() else queryAyat(q)
    }

    fun jumpAyah(s: Int, a: Int) {
        keyboard?.hide()
        onJumpAyah(s, a)
    }
    fun jumpPage(p: Int) {
        keyboard?.hide()
        onJumpPage(p)
    }

    // The app is Arabic and lays out right-to-left; this sheet is deliberately
    // English chrome, so its own content reads left-to-right. Without this the
    // English sentences were mirrored and a full stop landed at the start.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    MaterialTheme(colorScheme = iqraScheme(c)) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = c.surfaceHigh,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text("Find", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.ink)
            Spacer(Modifier.height(2.dp))
            Text(
                "A page, a surah, an ayah, or a word.",
                fontSize = 12.sp,
                color = c.inkMuted,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Page, surah, ayah, or words") },
                leadingIcon = { Icon(Icons.Filled.Search, null, tint = c.inkMuted) },
                trailingIcon = {
                    if (text.isNotEmpty()) {
                        IconButton(onClick = { text = "" }) {
                            Icon(Icons.Filled.Close, "Clear", tint = c.inkMuted)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    when {
                        ref != null -> jumpAyah(ref.first, ref.second)
                        page != null -> jumpPage(page)
                        surahHits.isNotEmpty() -> jumpAyah(surahHits.first().number, 1)
                        ayat.isNotEmpty() -> jumpAyah(ayat.first().surah, ayat.first().ayah)
                    }
                }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            Spacer(Modifier.height(12.dp))
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                if (q.isEmpty()) {
                    item {
                        Column(Modifier.padding(vertical = 6.dp)) {
                            Text(
                                "Try",
                                fontSize = 11.sp,
                                color = c.inkFaint,
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FindChip("564") { text = "564" }
                                FindChip("67:27") { text = "67:27" }
                                FindChip("Al-Mulk") { text = "Al-Mulk" }
                            }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "A page, a surah, an ayah reference, or any word in the mushaf.",
                                fontSize = 12.sp,
                                color = c.inkMuted,
                            )
                        }
                    }
                }
                page?.let { p ->
                    item { FindSection("Page") }
                    item {
                        val s = pageSurah(p)
                        FindRow(
                            title = "Page $p",
                            subtitle = s?.let { "${it.nameEn} · Juz ${it.juz}" } ?: "The mushaf's page",
                            accent = c.accent,
                        ) { jumpPage(p) }
                    }
                }
                if (surahHits.isNotEmpty()) {
                    item { FindSection(if (surahHits.size == 1) "Surah" else "Surahs") }
                    items(surahHits, key = { it.number }) { s ->
                        FindRow(
                            title = "${s.nameEn} · ${s.number}",
                            subtitle = "Page ${s.startPage} · ${s.ayahCount} ayat · Juz ${s.juz}",
                            accent = c.accent,
                        ) { jumpAyah(s.number, 1) }
                    }
                }
                ref?.let { r ->
                    item { FindSection("Ayah") }
                    item {
                        val name = surahs.firstOrNull { it.number == r.first }?.nameEn ?: "Surah ${r.first}"
                        val pg = pageOfAyah(r.first, r.second)
                        FindRow(
                            title = "${r.first}:${r.second}",
                            subtitle = name + (pg?.let { " · page $it" } ?: ""),
                            accent = c.accent,
                        ) { jumpAyah(r.first, r.second) }
                    }
                }
                if (ayat.isNotEmpty()) {
                    item { FindSection("Ayat") }
                    items(ayat.size) { i ->
                        val hit = ayat[i]
                        FindRow(
                            title = "${hit.surah}:${hit.ayah}",
                            subtitle = ayahSnippet(hit),
                            accent = c.gold,
                            quranSubtitle = true,
                        ) { jumpAyah(hit.surah, hit.ayah) }
                    }
                }
                if (q.isNotEmpty() && page == null && ref == null &&
                    surahHits.isEmpty() && ayat.isEmpty()
                ) {
                    item {
                        Text(
                            if (q.length < 2) "Keep typing to search the ayat."
                            else "No page, surah, ayah, or word matches \u2018$q\u2019.",
                            fontSize = 13.sp,
                            color = c.inkMuted,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                }
            }
        }
    }
    }
    }
    LaunchedEffect(Unit) {
        focus.requestFocus()
        kotlinx.coroutines.delay(120)
        keyboard?.show()
    }
}

@Composable
private fun FindChip(label: String, onClick: () -> Unit) {
    val c = LocalIqraColors.current
    Surface(
        shape = Pill,
        color = c.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, c.hairline),
        onClick = onClick,
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Text(
            label,
            fontSize = 12.sp,
            color = c.ink,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun FindSection(label: String) {
    Text(
        label,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        color = LocalIqraColors.current.inkFaint,
        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
    )
}

@Composable
private fun FindRow(
    title: String,
    subtitle: String,
    accent: Color,
    quranSubtitle: Boolean = false,
    onClick: () -> Unit,
) {
    val c = LocalIqraColors.current
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
    ) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = accent)
        Spacer(Modifier.height(2.dp))
        if (quranSubtitle) {
            Text(
                subtitle,
                fontFamily = quranFont,
                fontSize = 16.sp,
                lineHeight = 23.sp,
                color = c.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(subtitle, fontSize = 12.sp, color = c.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    HorizontalDivider(color = c.hairline)
}

/**
 * The ayah text behind a search hit, for the result row.
 *
 * [QuranData.load] is suspending, so the text is produced on a coroutine and
 * the row renders whatever has arrived. A result row that shows its ayah number
 * for a frame and then its text is the normal shape of this, and it is why the
 * list is driven by the engine's hits rather than by a blocking lookup.
 */
@Composable
private fun ayahSnippet(hit: com.iqra.quran.data.AyahSearch.Hit): String {
    val ctx = LocalContext.current
    val text by produceState("", hit) {
        value = withContext(Dispatchers.IO) {
            runCatching { QuranData.load(ctx).getVerse(hit.surah, hit.ayah)?.textClean ?: "" }
                .getOrDefault("")
        }
    }
    return text
}

/** Append text; separately tint tajweed marks (harakat/diacritics) only. */
private fun appendWithTajweed(b: AnnotatedString.Builder, text: String) {
    var i = 0
    while (i < text.length) {
        val ch = text[i]
        if (isTajweedMark(ch)) {
            b.pushStyle(SpanStyle(color = tajweedColor))
            b.append(ch.toString())
            b.pop()
        } else {
            b.append(ch.toString())
        }
        i++
    }
}

@Composable
private fun ExpectedWordsLine(
    words: List<MushafWord>,
    statusMap: Map<String, WordStatus>,
    currentKey: String?,
    playOrder: Map<String, Int>,
    playHead: Int,
    modifier: Modifier = Modifier,
    advisories: Map<String, Advisory> = emptyMap(),
    hide: Boolean,
    night: Boolean,
    accent: Color,
    gold: Color,
) {
    // Hide mode: this bar printed the standing ayah's words in full, and it
    // is the one place in the reader where a hidden verse's text was drawn
    // outside the page, so the page's mask could not cover it.
    if (hide) return
    if (words.isEmpty()) return
    // Mushaf text the app draws itself scales with the user's text-size setting.
    // The page image does not and cannot: it is the printed bitmap, and scaling
    // it would resample the glyphs. So this bar and the fallback line renderer
    // are the two places the setting applies, and they must agree.
    val scale = ReaderPrefs.fontScale(LocalContext.current)
    val b = AnnotatedString.Builder()
    // Hoist stable reads out of the per-word loop: one prefs read, one
    // advisory policy, one scale. Keeps `ExpectedWordsLine` cheap on scroll.
    val ctx = LocalContext.current
    val showInFlowNotes = ReaderPrefs.advisoryDisplay(ctx) == ReaderPrefs.AdvisoryDisplay.IN_FLOW
    words.forEachIndexed { i, w ->
        val key = "${w.surah}:${w.verse}:${w.wordInVerse}"
        val st = statusMap[key]
        val gi = playOrder[key]
        val isPlayed = gi != null && gi <= playHead
        val isHead = gi != null && gi == playHead
        val isCur = key == currentKey
        val hasNote = advisories[key] != null && showInFlowNotes
        val amberInk = if (night) amberColor else onPaper(amberColor)
        val wrongInk = if (night) wrongColor else onPaper(wrongColor)
        val fg = when {
            st == null && hasNote -> amberInk
            st == null -> MaterialTheme.colorScheme.onSurface
            st == WordStatus.WRONG -> wrongInk
            isCur -> accent
            isPlayed || isHead -> gold
            st == WordStatus.UNKNOWN && hasNote -> amberInk
            st == WordStatus.SKIPPED && hasNote -> amberInk
            st == WordStatus.SKIPPED -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
            else -> MaterialTheme.colorScheme.onSurface
        }
        b.pushStyle(
            SpanStyle(
                color = fg,
                background = when {
                    isCur -> accent.copy(alpha = 0.30f)
                    st == WordStatus.WRONG -> wrongColor.copy(alpha = 0.25f)
                    hasNote -> amberColor.copy(alpha = 0.10f)
                    else -> Color.Transparent
                },
                fontWeight = if (isCur || isHead) FontWeight.SemiBold else FontWeight.Normal,
            ),
        )
        appendWithTajweed(b, w.text)
        b.pop()
        if (i < words.lastIndex) b.append(" ")
    }
    Text(
        b.toAnnotatedString(),
        fontFamily = quranFont,
        fontSize = (15 * scale).sp,
        maxLines = 2,
        modifier = modifier,
    )
}

@Composable
internal fun PulseDot(
    color: Color = wrongColor,
    label: String? = null,
    animate: Boolean = true,
) {
    val a = if (animate) {
        val t = rememberInfiniteTransition(label = "pulse")
        t.animateFloat(
            0.35f, 1f,
            infiniteRepeatable(tween(750), RepeatMode.Reverse),
            label = "a",
        ).value
    } else 1f
    Box(
        Modifier
            .size(10.dp)
            .background(color.copy(alpha = a), CircleShape)
            .then(
                if (label != null) {
                    Modifier.semantics { contentDescription = label }
                } else {
                    Modifier
                },
            ),
    )
}

@Composable
fun SplashScreen() {
    // Cheap cold-start splash: no infinite animation frames, no indeterminate
    // progress re-layout. The app releases `loading` as soon as QuranData is
    // ready; heavy Mushaf/glyph/search work continues in background. No fake
    // percentage. One solid surface; `android:windowBackground` splash still
    // applies before Compose. `unslop`: no looping/glow, quiet chrome.
    // The mark uses the picked theme: fixed NightGarden teal and gold were
    // 2.2:1 and 1.75:1 on FancyLight's paper, so the first screen of the app
    // was the least readable one on a light theme.
    val c = LocalIqraColors.current
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "Iqra",
                color = c.gold,
                fontFamily = quranFont,
                fontSize = 40.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "ٱقْرَأْ",
                color = c.gold.copy(alpha = 0.72f),
                fontFamily = quranFont,
                fontSize = 24.sp,
            )
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                modifier = Modifier.width(96.dp),
                color = c.accent,
                trackColor = c.accent.copy(alpha = 0.16f),
            )
        }
    }
}

@Composable
fun App(
    vm: PracticeViewModel,
    onReaderBar: (Boolean?) -> Unit = {},
    onRequestMic: (() -> Unit) -> Unit,
) {
    val loading by vm.loading.collectAsStateWithLifecycle()
    val data by vm.data.collectAsStateWithLifecycle()
    val mushaf by vm.mushaf.collectAsStateWithLifecycle()
    val lastRead by vm.lastRead.collectAsStateWithLifecycle()
    // rememberSaveable, not remember: `screen` was plain remember, so rotating
    // the phone mid-recitation threw the user back to the surah list. That is
    // the single most common way a reader is interrupted, and Android does it
    // on every rotation and on every keyboard open.
    var screenName by rememberSaveable { mutableStateOf("picker") }
    var screenSurah by rememberSaveable { mutableStateOf(0) }
    var screenPage by rememberSaveable { mutableStateOf(-1) }
    var screenAnchor by rememberSaveable { mutableStateOf(-1) }
    var screenCount by rememberSaveable { mutableStateOf(7) }
    // Keep the task that opened a chooser or live session so Back returns to
    // that task instead of unexpectedly discarding it.
    var chooseFrom by rememberSaveable { mutableStateOf("picker") }
    var liveReturn by rememberSaveable { mutableStateOf("picker") }
    // Session record file name for the single-session report route.
    var screenReport by rememberSaveable { mutableStateOf("") }
    // Where the report was opened from, so its back button returns there. It
    // used to hard-code "progress": finishing a recitation (the report opens
    // straight from Live) and pressing back dumped the reciter into the
    // history list, two contexts away from where they stood.
    var reportFrom by rememberSaveable { mutableStateOf("progress") }
    // The same return contract for every other screen that can be opened from
    // more than one place. Each used to hard-code one origin, so a reader
    // opened from Practice dropped the reader back to Home, and Settings' own
    // Data / Diagnostics / Library / Practice doors all came back to Home.
    // The origin is captured at the moment of opening, which is the only
    // moment that knows it.
    var readerReturn by rememberSaveable { mutableStateOf("picker") }
    var dataReturn by rememberSaveable { mutableStateOf("picker") }
    var diagReturn by rememberSaveable { mutableStateOf("picker") }
    var progressReturn by rememberSaveable { mutableStateOf("picker") }
    var libraryReturn by rememberSaveable { mutableStateOf("settings") }
    // Captured once, because the screen-dispatch lambdas below are plain lambdas
    // and cannot read a composition local.
    val appCtx = LocalContext.current

    if (loading || data == null) {
        SplashScreen()
        return
    }
    // Rebuilt from the four saveable fields rather than being itself saved: a
    // sealed object is not a type rememberSaveable can put in a Bundle without
    // a custom Saver, and four primitives are both cheaper and restore exactly.
    val screen: Screen = when (screenName) {
        "data" -> Screen.Data
        "settings" -> Screen.Settings
        "progress" -> Screen.Progress
        "diag" -> Screen.Diag
        "reader" -> Screen.Reader(
            screenSurah,
            screenPage.takeIf { it > 0 },
            screenAnchor.takeIf { it > 0 },
        )
        "live" -> Screen.Live(screenSurah, screenPage.coerceAtLeast(1), screenCount)
        "report" -> Screen.Report(screenReport)
        "observer" -> Screen.Observer(screenReport)
        "choose" -> Screen.Choose
        "library" -> Screen.Library
        "console" -> Screen.Console
        else -> Screen.Picker
    }
    // [from] is the task the reader was opened from, captured so Back and the
    // reader's own back affordance return there. The reader is the one screen
    // reachable from three tasks - Home, Practice and the audio library - and
    // answering all three with "picker" is how a reader opened from Practice
    // lost the practice screen behind it.
    val goReader: (Int, Int?, Int?, String) -> Unit = { s, p, a, from ->
        screenSurah = s; screenPage = p ?: -1; screenAnchor = a ?: -1
        readerReturn = from
        screenName = "reader"
    }

    // System back mirrors the screen's own back affordance instead of leaving
    // the app from a child screen. Leaving the reader or the live screen while
    // the mic is up stops the session first: a back press must never leave a
    // hot microphone behind a screen the user can no longer see.
    BackHandler(enabled = screenName != "picker") {
        when (screenName) {
            "reader" -> {
                if (vm.recording.value) vm.stopRecite("back out of reader")
                screenName = readerReturn
            }
            "live" -> {
                if (vm.recording.value) vm.stopRecite("live exit")
                screenName = liveReturn
            }
            "choose" -> screenName = chooseFrom
            "report" -> screenName = reportFrom
            "observer" -> screenName = "report"
            "data" -> screenName = dataReturn
            "diag" -> screenName = diagReturn
            "progress" -> screenName = progressReturn
            "library" -> screenName = libraryReturn
            "console" -> screenName = when {
                vm.recording.value -> "live"
                screenReport.isNotEmpty() -> "report"
                reportFrom != "picker" -> reportFrom
                else -> "picker"
            }
            else -> screenName = "picker"
        }
    }

    when (screen) {
        Screen.Data -> DataSetupScreen { screenName = dataReturn }
        Screen.Settings -> SettingsScreen(
            onBack = { screenName = "picker" },
            onOpenData = { dataReturn = "settings"; screenName = "data" },
            onOpenProgress = { progressReturn = "settings"; screenName = "progress" },
            onOpenLibrary = { libraryReturn = "settings"; screenName = "library" },
            onOpenDiag = { diagReturn = "settings"; screenName = "diag" },
        )
        Screen.Library -> AudioLibraryScreen(
            onBack = { screenName = libraryReturn },
            onPlay = { surah, reciterId ->
                // The row's file and the row's reciter are one choice: seat
                // the reciter first so playback resolves to the file that was
                // tapped, then open its mushaf page with the transport up.
                AudioPrefs.setReciter(appCtx, reciterId)
                AudioPrefs.setLastPlayedSurah(appCtx, surah)
                goReader(surah, null, null, "library")
                vm.togglePlaySurah(surah)
            },
        )
        // The practice surface. Replaces the old ProgressScreen, which reported
        // lock advances and audio polls as though they were a score.
        is Screen.Progress -> data?.let { d ->
            PracticeScreen(
                data = d,
                onOpen = { s, p -> goReader(s, p, null, "progress") },
                onPractise = { s, from, count ->
                    screenSurah = s; screenPage = from; screenCount = count
                    liveReturn = "progress"
                    reportFrom = "progress"
                    screenName = "live"
                },
                onOpenSession = { name ->
                    screenReport = name
                    reportFrom = "progress"
                    screenName = "report"
                },
                onStart = {
                    chooseFrom = "progress"
                    screenName = "choose"
                },
            ) { screenName = progressReturn }
        }
        is Screen.Choose -> data?.let { d ->
            ChooseScreen(
                data = d,
                lastRead = lastRead,
                onBegin = { s, a, n ->
                    screenSurah = s; screenPage = a; screenCount = n
                    liveReturn = chooseFrom
                    reportFrom = chooseFrom
                    screenName = "live"
                },
                onBack = { screenName = chooseFrom },
            )
        }
        is Screen.Report -> data?.let { d ->
            SessionReportScreen(
                d, screenReport,
                onOpenObserver = { screenName = "observer" },
                onOpenConsole = { screenName = "console" },
            ) { screenName = reportFrom }
        }
        // The observer reads the same record file as the report, back into it.
        is Screen.Observer -> data?.let { d ->
            SessionObserverScreen(d, screenReport) { screenName = "report" }
        }
        Screen.Picker -> HomeScreen(vm, lastRead,
            onOpen = { surah, page -> goReader(surah, page, null, "picker") },
            onOpenAyah = { surah, page, ayah -> goReader(surah, page, ayah, "picker") },
            onSettings = { screenName = "settings" },
            onProgress = { progressReturn = "picker"; screenName = "progress" },
            onRecite = { s, p, a -> goReader(s, p, a, "picker") },
            onListen = { s, p -> goReader(s, p, null, "picker") },
            // Opens the door, not the session. Choosing what to train on is a
            // question this card should not answer on the reader's behalf.
            onTest = { _, _ ->
                chooseFrom = "picker"
                screenName = "choose"
            },
            onResume = {
                // goReader carries the page; resumeLastRead would jump the
                // engine first and the reader entry would jump again - two
                // session boundaries for one tap.
                lastRead?.let { (s, p) -> goReader(s, p, null, "picker") }
            },
        )
        is Screen.Live -> data?.let { d ->
            LiveModeScreen(
                vm = vm,
                data = d,
                surah = screen.surah,
                startAyah = screen.startAyah,
                ayahCount = if (screen.count <= 0) {
                    (d.surahInfo(screen.surah)?.ayahCount ?: 7) - screen.startAyah + 1
                } else screen.count,
                // onRequestMic takes the block to run once permission is
                // granted, so asking for the mic and starting on that surah are
                // one gesture - which is what a tap on the orb means.
                onRequestMic = {
                    val pg = vm.pageOfVerse(screen.surah, screen.startAyah)
                        ?: d.surahInfo(screen.surah)?.startPage ?: 1
                    onRequestMic { vm.startRecite(pg, screen.surah to screen.startAyah) }
                },
                onExit = { screenName = liveReturn },
                onOpenEngine = { screenName = "console" },
                onOpenSetup = { dataReturn = "live"; screenName = "data" },
                // Finishing a session goes straight to its report. `stopRecite`
                // flushes the record synchronously before tearing the session down,
                // so the file is on disk by the time this runs. Landing on a list
                // of 114 surahs instead is how a report screen goes unused.
                onFinished = {
                    val name = PracticeLog.latestRecordName(appCtx)
                    if (name != null) {
                        // Returning to Live would re-enter a dead screen. The
                        // report goes back to the task that started it instead.
                        screenReport = name
                        reportFrom = liveReturn
                        screenName = "report"
                    }
                    else screenName = liveReturn
                },
            )
        }
        is Screen.Diag -> DiagScreen(vm) { screenName = diagReturn }
        Screen.Console -> EngineConsoleScreen(
            vm,
            // From the report, the console replays that record; from the
            // recite screen, it watches the running session.
            recordName = if (vm.recording.value) null else screenReport.ifEmpty { null },
        ) {
            // Back goes where the watching started: the running session, or
            // the report the session just became.
            screenName = when {
                vm.recording.value -> "live"
                screenReport.isNotEmpty() -> "report"
                reportFrom != "picker" -> reportFrom
                else -> "picker"
            }
        }
        is Screen.Reader -> {
            val pages = mushaf
            if (pages == null) {
                SplashScreen()
            } else {
                ReaderScreen(
                    vm = vm,
                    surah = screenSurah,
                    startPage = screenPage.takeIf { it > 0 },
                    initialAnchorAyah = screenAnchor.takeIf { it > 0 },
                    // Leaving the reader ends a running session - the same
                    // rule system back follows below. The recite bar's Stop
                    // is still the way to finish deliberately (its record and
                    // report follow), but no exit may leave the mic hot.
                    onBack = {
                        if (vm.recording.value) vm.stopRecite("back out of reader")
                        screenName = readerReturn
                    },
                    onRequestMic = onRequestMic,
                    onBarMode = onReaderBar,
                )
            }
        }
    }
}

sealed interface Screen {
    data object Picker : Screen
    data class Reader(val surah: Int, val page: Int? = null, val anchorAyah: Int? = null) : Screen
    data object Diag : Screen
    data object Data : Screen
    data object Settings : Screen
    /** The offline reference-audio library, reached from Settings. */
    data object Library : Screen
    data object Progress : Screen
    /** One session in full, by record file name. */
    data class Report(val name: String) : Screen
    /** The same record, replayed on a timeline instead of reported. */
    data class Observer(val name: String) : Screen
    /** Standalone door for the recitation test. Asks what to train on. */
    data object Choose : Screen
    /** Recitation test from memory. Count 0 means "to the end of the surah". */
    data object Console : Screen
    data class Live(val surah: Int, val startAyah: Int, val count: Int) : Screen
}

enum class HomeTab { Surahs, Juz, Bookmarks }
enum class SurahView { List, Grid }

@Composable
fun DiagScreen(vm: PracticeViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val engineLabel by vm.engineLabel.collectAsStateWithLifecycle()
    val lastMatch by vm.lastMatch.collectAsStateWithLifecycle()
    val wpm by vm.wpmFlow.collectAsStateWithLifecycle()
    val gate by vm.gateReason.collectAsStateWithLifecycle()
    val decoder by vm.decoderState.collectAsStateWithLifecycle()
    val recording by vm.recording.collectAsStateWithLifecycle()
    val activeVerse by vm.activeVerse.collectAsStateWithLifecycle()
    // The live ring is the common case, but it is empty after process death -
    // which is exactly when the persisted log is the only evidence there is.
    // derivedStateOf reads from disk only while the live ring stays empty, and
    // caches the moment this process emits anything, so it does not hit the
    // filesystem on every recomposition.
    val log by remember {
        derivedStateOf { vm.diagLog.value.ifEmpty { vm.persistedDiag() } }
    }
    val live by vm.policyLive.collectAsStateWithLifecycle()
    val needs = vm.policyNeeds()
    var snap by remember { mutableStateOf(vm.engineFilesInfo()) }
    var micDb by remember { mutableStateOf(0f) }
    var micN by remember { mutableStateOf(0) }
    var micStalled by remember { mutableStateOf(false) }
    var streamInfo by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    LaunchedEffect(recording) {
        var last = -1
        while (true) {
            micDb = vm.micLevel()
            val n = vm.micSampleCount()
            micStalled = recording && n == last && n > 0
            last = n
            micN = n
            streamInfo = vm.streamStats()
            delay(300)
        }
    }
    fun hint(): String? {
        if (snap.any { !it.present }) return ctx.getString(R.string.reader_hint_missing_files)
        if (recording && micN > 0 && micDb < 0.005f) return ctx.getString(R.string.reader_hint_silence)
        if (micStalled) return ctx.getString(R.string.reader_hint_frozen)
        // The gate is fed by SherpaVad.feedAndDetect() (or the RMS fallback)
        // and its per-frame verdict is folded straight into gateReason, never
        // published, so name the gate that is actually running instead of
        // pointing at a VAD row that does not exist.
        if (recording && gate == "silence") {
            val which = if (engineLabel.endsWith("/VAD")) "Silero VAD" else "RMS"
            return ctx.getString(R.string.reader_hint_gate_silence, which)
        }
        if (recording && lastMatch == null) return ctx.getString(R.string.reader_hint_no_match)
        return null
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back), tint = MaterialTheme.colorScheme.onSurface)
            }
            Text(stringResource(R.string.reader_diag_title), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            IconButton(onClick = { snap = vm.engineFilesInfo() }) {
                Icon(Icons.Filled.Refresh, stringResource(R.string.reader_diag_refresh), tint = MaterialTheme.colorScheme.onSurface)
            }
            IconButton(onClick = { clipboard.setText(AnnotatedString(log.joinToString("\n"))) }) {
                Icon(Icons.Filled.ContentCopy, stringResource(R.string.reader_diag_copy_log))
            }
            // "Copy log" hands over the event lines alone, which on their own are
            // close to unreadable: they say the lock moved and not what it was
            // looking at when it decided not to. This builds the whole picture -
            // engine, files, mic, matcher, thresholds and the ring buffer - into
            // one block, and shares it rather than only pasting it, because the
            // person who can read it is rarely the person holding the phone.
            IconButton(onClick = {
                val text = buildEngineReport(ctx, vm, snap, micDb, micN, micStalled, log, streamInfo)
                clipboard.setText(AnnotatedString(text))
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, ctx.getString(R.string.reader_diag_report_subject))
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                ctx.startActivity(Intent.createChooser(send, ctx.getString(R.string.reader_diag_share_via)))
            }) {
                Icon(Icons.Filled.Share, stringResource(R.string.reader_diag_share_report))
            }
            // The frame ring is what a lock-policy question is actually answered
            // from: per frame it records the lock plus every coverage the
            // decision was made on, including the ones that were rejected. Its
            // header carries the thresholds, so a dump never has to hard-code
            // the policy it was recorded under.
            IconButton(onClick = { clipboard.setText(AnnotatedString(vm.frameRingDump())) }) {
                Icon(Icons.Filled.Receipt, stringResource(R.string.reader_diag_copy_ring))
            }
            // Without this the rotated logs accumulate for the life of the
            // install and "the log" stops meaning one debugging session.
            IconButton(onClick = { vm.clearPersistedDiag() }) {
                Icon(Icons.Filled.Delete, stringResource(R.string.reader_diag_clear_log))
            }
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 12.dp),
            contentPadding = PaddingValues(bottom = 24.dp),
        ) {
            item {
                DiagSection(
                    if (engineLabel.isNotEmpty()) ctx.getString(R.string.reader_diag_engine, engineLabel)
                    else ctx.getString(R.string.reader_diag_engine_idle)
                ) {
                    snap.forEach { f ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(10.dp).background(
                                    if (f.present) accentColor else wrongColor,
                                    CircleShape,
                                ),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(f.name, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                                Text(
                                    f.detail + (f.fix?.let { " — $it" } ?: ""),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                )
                            }
                        }
                    }
                }
            }
            item {
                DiagSection(ctx.getString(R.string.reader_diag_mic, f("%.3f", micDb), micN)) {
                    DiagRow("Recording", if (recording) "yes" else "no")
                    DiagRow("Stalled", if (micStalled) "YES — restart recitation" else "no")
                    // What the gate hears now. engineLabel ends on /VAD, or on /RMS
                    // where loudness alone decides because the detector is missing.
                    DiagRow(
                        "Endpointing",
                        when (live.vadSpeech) {
                            null -> engineLabel.ifEmpty { "—" }
                            true -> "$engineLabel: speech"
                            false -> "$engineLabel: silence"
                        },
                    )
                }
            }
            item {
                DiagSection(stringResource(R.string.reader_diag_matcher)) {
                    DiagRow("Lock", activeVerse?.toString() ?: "—")
                    DiagRow("Last match", lastMatch?.let { "${it.first} @ ${f("%.2f", it.second)}" } ?: "—")
                    if (live.next >= 0f) {
                        DiagRow("Next (need ${f("%.2f", needs.first)})", f("%.2f", live.next))
                        DiagRow("Here (need < ${f("%.2f", needs.second)})", f("%.2f", live.here))
                        DiagRow("Back (need ${f("%.2f", needs.third)})", f("%.2f", live.back))
                        if (live.held.isNotEmpty()) DiagRow("Holding", live.held)
                    }
                    if (live.gateClosed > 0) {
                        DiagRow("Gate closed", "${live.gateClosed} frames, none reached the decoder")
                    }
                    if (live.stallNote.isNotEmpty()) {
                        DiagRow("Stalled", live.stallNote)
                    }
                    DiagRow("WPM", f("%.0f", wpm))
                    DiagRow("Gate", gate.ifEmpty { "—" })
                    DiagRow("Decoder", decoder.ifEmpty { "—" })
                    DiagRow("Stream", streamInfo.ifEmpty { "—" })
                    hint()?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(it, fontSize = 13.sp, color = goldColor)
                    }
                }
            }
            item {
                DiagSection(stringResource(R.string.reader_diag_lock_policy)) {
                    // The gates, spelled out, because "the lock did not move" is
                    // the most common report and it has a small number of causes
                    // that look identical from the outside. Each of these is a
                    // distinct reason the lock is sitting still right now.
                    DiagRow("Advance", "next ayah coverage >= ${f("%.2f", needs.first)}")
                    DiagRow("Back", "previous ayah coverage >= ${f("%.2f", needs.third)}")
                    DiagRow("Frames held", live.held.ifEmpty { "—" })
                    DiagRow("Stall", if (live.stallNote.isEmpty()) "none" else live.stallNote)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.reader_diag_four_states, f("%.2f", needs.first)),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "The full gate set lives in PracticeViewModel.kt's companion " +
                            "object; the three above are the ones the app publishes. " +
                            "engine/replay/lock_trace.py replays the same policy over " +
                            "recorded audio and is where thresholds are changed.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                    )
                }
            }
            item {
                DiagSection(stringResource(R.string.reader_diag_events, log.size)) {
                    if (log.isEmpty()) {
                        Text(
                            stringResource(R.string.reader_diag_no_events),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                        )
                    } else {
                        log.takeLast(60).reversed().forEach {
                            Text(
                                it,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                                modifier = Modifier.padding(vertical = 1.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagSection(title: String, content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = CardRadius,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = goldColor)
            Spacer(Modifier.height(6.dp))
            content()
        }
    }
}

/**
 * The whole engine state as one plain-text block.
 *
 * This exists because the pieces were already on screen but not obtainable
 * together. The event log records what the lock did; the header records which
 * files loaded; the matcher rows record the coverages it decided on. A report
 * containing only the log is a list of moves with no way to tell a wrong gate
 * from a wrong threshold from a model that never heard the ayah - which are
 * three different bugs with three different fixes, and the log alone reads
 * identically for all three.
 *
 * Plain text and no JSON on purpose: this gets pasted into an issue tracker by
 * a person, and a person should be able to read it.
 */
private fun buildEngineReport(
    ctx: android.content.Context,
    vm: PracticeViewModel,
    files: List<PracticeViewModel.EngineFileInfo>,
    micDb: Float,
    micSamples: Int,
    micStalled: Boolean,
    log: List<String>,
    streamInfo: String,
): String {
    val live = vm.policyLive.value
    val needs = vm.policyNeeds()
    val b = StringBuilder()

    fun section(t: String) {
        b.append("\n== ").append(t).append(" ==\n")
    }

    b.append("Iqra engine report\n")
    b.append("generated: ").append(
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", java.util.Locale.US)
            .format(java.util.Date())
    ).append('\n')

    section("Engine")
    b.append("label      : ").append(vm.engineLabel.value.ifEmpty { "idle" }).append('\n')
    b.append("gate       : ").append(vm.gateReason.value.ifEmpty { "-" }).append('\n')
    b.append("decoder    : ").append(vm.decoderState.value.ifEmpty { "-" }).append('\n')
    b.append("recording  : ").append(vm.recording.value).append('\n')
    b.append("stream     : ").append(streamInfo.ifEmpty { "-" }).append('\n')

    section("Files")
    files.forEach {
        b.append("  ").append(it.toString()).append('\n')
    }

    section("Mic")
    b.append("level      : ").append(f("%.5f", micDb)).append('\n')
    b.append("samples    : ").append(micSamples).append('\n')
    b.append("stalled    : ").append(micStalled).append('\n')

    section("Matcher")
    b.append("lock       : ").append(vm.activeVerse.value ?: "-").append('\n')
    b.append("last match : ").append(
        vm.lastMatch.value?.let { "${it.first} @ ${f("%.3f", it.second)}" } ?: "-"
    ).append('\n')
    b.append("wpm        : ").append(f("%.0f", vm.wpmFlow.value)).append('\n')

    section("Policy thresholds")
    b.append("advance    : ").append(f("%.2f", needs.first)).append('\n')
    b.append("back       : ").append(f("%.2f", needs.third)).append('\n')
    b.append("current next coverage : ").append(f("%.3f", live.next)).append('\n')
    b.append("current here coverage : ").append(f("%.3f", live.here)).append('\n')
    b.append("frames held           : ").append(live.held.ifEmpty { "-" }).append('\n')
    b.append("stall note            : ").append(live.stallNote.ifEmpty { "-" }).append('\n')
    b.append(
        "note: the remaining gates (STRONG/WEAK/STUCK/JUMP/HANDOFF and the " +
            "pinned-lock escape) are compile-time constants in PracticeViewModel.kt " +
            "and are not published as state, so they cannot be read from here.\n",
    )

    section("Practice summary")
    val log1 = runCatching { PracticeLog.summarise(ctx).let {
        "sessions=${it.sessions} words=${it.judgedWords} " +
            "accuracy=${it.accuracy?.let { a -> f("%.1f%%", a * 100) } ?: "n/a"} " +
            "streak=${it.currentStreak} records=${it.recordsIngested} " +
            "hardest=${it.hardest.size}"
    } }.getOrDefault("unavailable")
    b.append(log1).append('\n')

    section("Frame ring (last 400 frames)")
    b.append(runCatching { vm.frameRingDump() }.getOrDefault("unavailable")).append('\n')

    section("Events (last ${minOf(log.size, 120)})")
    log.takeLast(120).forEach { b.append(it).append('\n') }

    return b.toString()
}

@Composable
private fun DiagRow(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            k,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            modifier = Modifier.width(110.dp),
        )
        Text(fontSize = 13.sp, text = v)
    }
}

@Composable
fun EmptyHint(text: String) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
    }
}

/**
 * Verdicts the reciter has actually earned, kept by the READER.
 *
 * `PracticeViewModel.statusMap` is the only per-word paint source the UI is
 * handed, and it is rebuilt every poll out of a window of lockedAyah +/- 2: the
 * retained verdicts are expired outside it (PracticeViewModel.kt:2844) and the
 * whole map is emptied on a surah load, a jump, an anchor and a new recitation.
 * So a word coloured and then went blank again two ayat later, which is what
 * "the colours just stay shortly" describes - while `resolveWordStyle`'s
 * hide-mode comment claimed the verdict "is now carried permanently in the
 * paint map for the whole session", which that pruning denies. `scopeProgress`
 * is the archive-backed, never-pruned half of the truth and is ayah-granular;
 * this is the per-word half, built from the one per-word feed the reader is
 * given.
 *
 * Contract shared with `archiveVerdict()` and the `sessionStatuses` retention:
 * CORRECT is final, and a WRONG is cleared only by a later CORRECT. A later
 * UNKNOWN or SKIPPED means the evidence window has moved on, not that the
 * verdict was withdrawn, so it must not be able to take one back.
 *
 * This once kept the FIRST verdict whatever came after. A word said wrong, then
 * right, was green while the engine still held it and turned red again two ayat
 * later, when the page fell back to this map.
 */
private class EarnedVerdicts {
    private val byWord = LinkedHashMap<String, WordStatus>()

    /**
     * Bumped only when something actually changes, because the page draw is
     * remembered on it - `byWord` is one instance for the whole session and
     * would compare equal to itself as a `remember` key.
     */
    var version by mutableIntStateOf(0)
        private set

    /**
     * The furthest word judged so far, as (surah, ayah, wordInVerse) in reading
     * order. Tracked as a running maximum while folding rather than scanned on
     * demand: the scan would be over the whole session's map, and it would call
     * `standWordsFor` per entry, on a key that changes several times a second.
     *
     * A back-move cannot lower it - a repetition of earlier words yields
     * verdicts behind the furthest point reached - which is what stops a repeat
     * from dragging the page backwards. Reading order, not page order: a handoff
     * takes the session into the next surah, and the next surah is further on.
     */
    var judgedPosition: Triple<Int, Int, Int>? = null
        private set

    /**
     * The verdicts themselves. ONE instance for the whole session, so a caller
     * cannot tell it changed by comparing it - that is what [version] is for.
     */
    val words: Map<String, WordStatus> get() = byWord

    fun fold(live: Map<String, WordStatus>) {
        var changed = false
        for ((k, v) in live) {
            if (v != WordStatus.CORRECT && v != WordStatus.WRONG) continue
            val prev = byWord[k]
            if (prev == WordStatus.CORRECT || prev == v) continue
            byWord[k] = v
            val p = k.split(':')
            if (p.size == 3) {
                val s = p[0].toIntOrNull()
                val a = p[1].toIntOrNull()
                val wi = p[2].toIntOrNull()
                if (s != null && a != null && wi != null) {
                    val cur = judgedPosition
                    // Triple is not Comparable, so the order is spelled out.
                    if (cur == null || s > cur.first ||
                        (s == cur.first && a > cur.second) ||
                        (s == cur.first && a == cur.second && wi > cur.third)
                    ) {
                        judgedPosition = Triple(s, a, wi)
                    }
                }
            }
            changed = true
        }
        if (changed) version++
    }

    /**
     * Forget everything, driven by the engine clearing its own retained
     * verdicts - a new surah, a jump, an anchor, a new recitation, which is
     * what the session epoch is bumped for. Teardown is deliberately NOT one
     * of those: it clears the paint map only, so the verdicts the reciter
     * earned stay on the page until the next session starts.
     */
    fun clear() {
        if (byWord.isEmpty()) return
        byWord.clear()
        judgedPosition = null
        version++
    }
}

/** Whether the session archive holds a verdict for any word of this ayah. */
private fun ScopeAyah?.judged(): Boolean = (this?.decided ?: 0) > 0

/**
 * Whether [word] is exactly the word a verdict key named.
 *
 * `standWordsFor(ayah)` answers for the session's ACTIVE surah, so after a
 * handoff it returns a different surah's words for the same ayah number. The
 * ayah and the word index alone would then match a word on some unrelated page
 * and turn the reader there, so all three parts of the key are compared.
 */
private fun isSameWord(word: MushafWord, surah: Int, ayah: Int, wordInVerse: Int): Boolean =
    word.surah == surah && word.verse == ayah && word.wordInVerse == wordInVerse

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    vm: PracticeViewModel,
    surah: Int,
    startPage: Int? = null,
    initialAnchorAyah: Int? = null,
    onBack: () -> Unit,
    onRequestMic: (() -> Unit) -> Unit,
    onBarMode: (Boolean?) -> Unit = {},
) {
    val mushaf = vm.mushaf.collectAsStateWithLifecycle().value ?: return
    val data = vm.data.collectAsStateWithLifecycle().value
    val hide by vm.hideVerse.collectAsStateWithLifecycle()
    val recording by vm.recording.collectAsStateWithLifecycle()
    var showPlaySheet by remember { mutableStateOf(false) }
    val statusMap by vm.statusMap.collectAsStateWithLifecycle()
    val sessionEpoch by vm.sessionEpoch.collectAsStateWithLifecycle()
    val advisoryMap by vm.advisoryMap.collectAsStateWithLifecycle()
    val currentKey by vm.currentKey.collectAsStateWithLifecycle()
    val currentPage by vm.currentPage.collectAsStateWithLifecycle()
    val playingSurah by vm.playingSurah.collectAsStateWithLifecycle()
    val playLoading by vm.playLoading.collectAsStateWithLifecycle()
    val playError by vm.playError.collectAsStateWithLifecycle()
    val seekNote by vm.seekNote.collectAsStateWithLifecycle()
    val playPaused by vm.playPaused.collectAsStateWithLifecycle()
    val playPosMs by vm.playPosMs.collectAsStateWithLifecycle()
    val playDurMs by vm.playDurMs.collectAsStateWithLifecycle()
    val cacheProgress by vm.cacheProgress.collectAsStateWithLifecycle()
    val cacheNote by vm.cacheNote.collectAsStateWithLifecycle()
    val engineLabel by vm.engineLabel.collectAsStateWithLifecycle()
    val sessionSound by vm.sessionSound.collectAsStateWithLifecycle()
    val paused by vm.paused.collectAsStateWithLifecycle()
    val preparing by vm.preparing.collectAsStateWithLifecycle()
    val activeVerse by vm.activeVerse.collectAsStateWithLifecycle()
    val activeWindow by vm.activeWindow.collectAsStateWithLifecycle()
    val scopeSurah by vm.scopeSurah.collectAsStateWithLifecycle()
    val scopeProgress by vm.scopeProgress.collectAsStateWithLifecycle()
    val selectedAyah by vm.selectedAyah.collectAsStateWithLifecycle()
    val selectedRange by vm.selectedRange.collectAsStateWithLifecycle()
    val repeatKey by vm.repeatAyahKey.collectAsStateWithLifecycle()
    val repeatLeft by vm.repeatLeft.collectAsStateWithLifecycle()
    val playIndex by vm.playIndex.collectAsStateWithLifecycle()
    val playHead by vm.playHead.collectAsStateWithLifecycle()
    val playPage by vm.playPage.collectAsStateWithLifecycle()
    val engineHint by vm.engineHint.collectAsStateWithLifecycle()
    val wpm by vm.wpmFlow.collectAsStateWithLifecycle()
    // Words of the active ayah, taken from the ViewModel's per-surah map rather
    // than rebuilt here. The old version was
    // `remember(activeVerse, mushaf) { mushaf.flatMap { all 604 pages }.filter { it.surah == surah } }`:
    // `surah` was read in the body but missing from the keys, so travelling
    // between surahs on the same ayah number left the control bar showing the
    // PREVIOUS surah while the colouring tracked the new one correctly. It also
    // flattened every word on every page and recomputed it on every lock move.
    // keysVersion changes whenever the ViewModel rebuilds its per-surah word map,
    // so this cannot outlive a surah change.
    val wordsVersion by vm.wordsVersion.collectAsStateWithLifecycle()
    val standWords = remember(activeVerse, wordsVersion) {
        val av = activeVerse ?: return@remember emptyList<MushafWord>()
        vm.standWordsFor(av)
    }
    // The session's decided words, held here because the engine's paint map
    // forgets them: it is pruned to the lock +/- 2 every poll. Fed on every
    // emission. Emptying is keyed on the engine's session epoch, which is
    // bumped exactly where the engine clears its own retained verdicts - a
    // new surah, a jump, an anchor, a new recitation. It is deliberately NOT
    // keyed on an empty paint map any more: the engine also empties the PAINT
    // on teardown (stopRecite) without touching the verdicts, so keying on
    // that wiped the colours the moment the reciter stopped - "they just
    // stay shortly".
    val earned = remember { EarnedVerdicts() }
    LaunchedEffect(sessionEpoch) { earned.clear() }
    LaunchedEffect(statusMap) { if (statusMap.isNotEmpty()) earned.fold(statusMap) }
    // scopeProgress indexed by ayah, for the paint. It is built from the DURABLE
    // session archive and never pruned, so unlike the per-word map it still
    // knows after a rotation that an ayah three ayat back was judged.
    val judgedByAyah = remember(scopeProgress) { scopeProgress.associateBy { it.ayah } }
    val bookmarkPages by vm.bookmarks.collectAsStateWithLifecycle()
    var showSearch by remember { mutableStateOf(false) }
    // The ayah the play sheet opens at: 1 from the header's play affordance,
    // the selected ayah from the sheet's "Listen from this ayah". Every play
    // passes through the sheet so the reciter is a choice, not an assumption.
    var playSheetAyah by remember { mutableIntStateOf(1) }

    // The reader records in place: the Recite button and the ayah sheet's
    // "Practice from here" both start a session without leaving the mushaf, so
    // the wrong-verdict buzz is composed here too. It is the same session as
    // one on the live screen; a buzz that fires on one surface and stays
    // silent on the other makes the toggle a lies display on the other.
    WrongVerdictBuzz(vm)

    val active = recording || statusMap.isNotEmpty()
    val startIdx = remember(surah, startPage) { (startPage ?: Mushaf_firstPage(mushaf, surah)) - 1 }
    val pagerState = rememberPagerState(initialPage = startIdx, pageCount = { mushaf.size })
    // The page actually on screen.
    //
    // `currentPage` is what the ENGINE publishes and it follows the lock, so it
    // no longer describes the page the reader is looking at whenever the reciter
    // has read past an ayah boundary the lock has not reached - which is exactly
    // the case the follow below exists for. The poll rewrites it at poll rate,
    // so reading the header off it would make the page number flicker between
    // two pages while the reader sits on one. The pager's settled page is the
    // truth about what is in front of the reader, so everything the reader is
    // told uses it.
    val shownPage = pagerState.currentPage + 1
    // The header must describe the page currently on screen. It used to be
    // remember(data, surah) - frozen at the surah you opened - so the title and
    // page indicator stayed on the original surah after swiping into another.
    val headerSurah = data?.surahAtPage(shownPage)?.number ?: surah
    val surahInfo = remember(data, headerSurah) {
        data?.surahList()?.firstOrNull { it.number == headerSurah }
    }
    // Whether the CURRENT settled page came from a drag or from a programmatic
    // scroll. The intent handoff must only fire for the former: a swipe is the
    // reciter choosing, while animateScrollToPage/scrollToPage are the app
    // moving the reader (lock follow, search deep link, handoff latch). Treating
    // those as a swipe meant the app could arm its own surah change.
    var userTurned by remember { mutableStateOf(false) }
    // The page number this screen itself asked the pager to show. A
    // programmatic animateScrollToPage also drives isScrollInProgress, and the
    // effect below marked every such scroll as a USER turn. The app could then
    // arm its own surah handoff from a page it had just followed to - the exact
    // "surah changes without the reciter asking" failure the comment above
    // promises cannot happen. One-shot: consumed by the page-settled effect.
    var programmaticPage by remember { mutableIntStateOf(-1) }

    // Only re-seat the reader when it is not already there. This effect
    // re-runs after an activity recreation (locale, theme, process restore)
    // with the same startPage, and jumpToPage is a session boundary: it
    // stops a live recitation and clears its paint for a page the reader is
    // already on.
    LaunchedEffect(startPage) {
        if (startPage != null && startPage != currentPage) vm.jumpToPage(startPage)
    }
    // ---- which page the reader should be on -----------------------------
    //
    // `currentPage` is the page of the LOCKED ayah's FIRST word. Two ways that
    // leaves the reader behind the reciter, both reported on the phone:
    //
    //  - an ayah that spans a page break: `versePage` names the page the ayah
    //    BEGINS on (PracticeViewModel.kt:1550), so for the rest of that ayah
    //    the words being recited are printed on a page nobody is looking at;
    //  - the lock only leaves an ayah once the NEXT one is ADVANCE_COVERAGE
    //    (0.60) covered, so across a page break the reader is held on the old
    //    page for the whole opening ayah of the new one. The page-turn fight
    //    the user described is this: the app turns when the lock reaches a
    //    coordinate, and the reciter is already on the next one.
    //
    // So the target is the page carrying the last word that has EARNED a
    // verdict - the reciter's actual position, not the lock's.
    val judgedPos = earned.judgedPosition
    val judgedPage = remember(earned.version, judgedPos, wordsVersion) {
        val p = judgedPos ?: return@remember null
        // standWordsFor is the ACTIVE surah's word list, so a word key from a
        // surah the session has left names no page here and this is null - the
        // lock's own page is used instead. See isSameWord.
        vm.standWordsFor(p.second).firstOrNull { isSameWord(it, p.first, p.second, p.third) }?.page
    }
    // Archive-backed fallback for the case `earned` cannot cover: a reader
    // rebuilt mid-recitation (rotation, or leaving and re-entering) starts with
    // an empty per-word record while `scopeProgress` still knows which ayat hold
    // verdicts. Ayah-granular, so it names the page of the last RECITED ayah
    // rather than of its last word - never further on than judgedPage is.
    val recitedPage = remember(scopeProgress, wordsVersion) {
        val last = scopeProgress.lastOrNull { it.judged() } ?: return@remember null
        vm.standWordsFor(last.ayah).firstOrNull { it.wordInVerse == 1 }?.page
    }
    // The lock's page still leads, so everything that publishes `currentPage` -
    // a jump, a double-tap anchor, the surah-end latch and the handoff - keeps
    // working exactly as before; this only adds a turn the lock's coordinate
    // cannot produce on its own.
    //
    // While RECITING there is a floor at the page the reader is actually on,
    // and that is the guard against the page fighting both sides of this: the
    // poll rewrites `currentPage` back to the lock's page at poll rate, so
    // taking it literally dragged the reader off a page they had swiped to,
    // and a lock retreat over a repetition dragged them off a page they were
    // reading. Neither can be undone from under them any more.
    //
    // NOT while reading: a search hit, a jump and an anchor are explicit
    // navigation and must be able to take the reader anywhere, backwards
    // included - that is the opposite case, and flooring it would strand a
    // reader who picked a word from the far end of the mushaf.
    val followAudioOn = ReaderPrefs.followAudio(LocalContext.current)
    val enginePage = remember(currentPage, judgedPage, recitedPage, recording, shownPage, playPage, playingSurah, followAudioOn) {
        maxOf(
            currentPage ?: 0,
            if (recording) judgedPage ?: 0 else 0,
            if (recording) recitedPage ?: 0 else 0,
            // While a reciter plays, the reader turns with the recitation -
            // the listening flow used to leave the page behind. Off is a
            // setting, for the listener who prefers to stay put.
            if (playingSurah >= 0 && followAudioOn) playPage else 0,
            // The page on screen is a floor while reciting: the poll rewrites
            // `currentPage` back to the lock's page at poll rate, and without
            // this a lock retreat over a repetition dragged the reader off the
            // page they were reading.
            if (recording) shownPage else 0,
        )
    }
    // A manual page turn is a decision, not a suggestion.
    //
    // The surah-end latch republishes the next surah's page every poll. With
    // only the floor above, a reciter who swiped back to the ayah they were
    // still reciting was pulled forward again immediately - the page fought
    // the finger, twice in the measured 2 December session. The pin holds the
    // page the finger chose until the ENGINE has material beyond both the pin
    // and whatever it already wanted when the pin was set. A jump, anchor,
    // handoff or new session clears it through `sessionEpoch`.
    var userPinnedPage by remember { mutableStateOf(0) }
    var userPinCeiling by remember { mutableIntStateOf(0) }
    val watchPage = enginePage
    val followPage = remember(watchPage, userPinnedPage, userPinCeiling, mushaf.size) {
        val page = if (userPinnedPage != 0 && watchPage <= userPinCeiling) {
            userPinnedPage
        } else {
            watchPage
        }
        page.takeIf { it in 1..mushaf.size }
    }
    LaunchedEffect(sessionEpoch) {
        // Explicit navigation (jump, anchor, search, handoff, new session) is
        // allowed to move the reader anywhere; only a finger-driven turn pins.
        userPinnedPage = 0
        userPinCeiling = 0
    }
    LaunchedEffect(watchPage, userPinnedPage, userPinCeiling) {
        if (userPinnedPage != 0 && watchPage > userPinCeiling) {
            userPinnedPage = 0
            userPinCeiling = 0
        }
    }
    LaunchedEffect(followPage, pagerState.isScrollInProgress) {
        val target = followPage ?: (currentPage ?: (startIdx + 1))
        val targetIdx = target - 1
        // Never turn out from under a drag. The pager reports a settled page
        // only between gestures, so an in-progress scroll means the reader's
        // finger owns this page; the effect re-runs when the drag settles.
        if (!pagerState.isScrollInProgress) {
            if (targetIdx != pagerState.currentPage) {
                // The app owns this move: drop any finger pin first, and say
                // so before the scroll starts, so the scroll-in-progress
                // effect cannot mistake it for a drag.
                userPinnedPage = 0
                userPinCeiling = 0
                programmaticPage = target
                // One hop for a long jump. Animating across the mushaf
                // composes every page in between: each decodes a full-page
                // bitmap into a four-entry cache, re-runs the glyph query,
                // and can arm a spurious pin from an intermediate settle.
                // A single page still animates, because that is a turn.
                val far = targetIdx > pagerState.currentPage + 1 ||
                    targetIdx < pagerState.currentPage - 1
                if (far) {
                    pagerState.scrollToPage(targetIdx)
                    vm.saveLastRead(target)
                } else {
                    pagerState.animateScrollToPage(targetIdx)
                }
            } else {
                // Saved only for a page actually shown: a retarget during an
                // animation used to write a page the reader never saw.
                vm.saveLastRead(target)
            }
        }
    }
    // USER-driven page turn only. This effect also fires for programmatic
    // scrolls (scrollToPage from the lock, a search deep link, the handoff
    // latch), and treating those as a swipe would arm the intent handoff from
    // the app's own navigation - which is how "resume hinders the next surah"
    // and a surah changing without the reciter asking for it both happened.
    //
    // pagerState.currentPage is derived from the settled page, so the guard is
    // "was this scroll requested by the user": the pager reports the settled
    // page only after a drag, and programmatic scrolls are issued from a
    // LaunchedEffect on a different key.
    // Set while the user's finger drives the pager. Settles back to false after
    // the page has changed, so one drag arms exactly one turn.
    LaunchedEffect(pagerState.isScrollInProgress) {
        // A scroll the app started is not a finger. Without this, an
        // animation's intermediate pages read as user turns and pin the
        // reader between the origin and the target - the backward-jump
        // bounce.
        if (pagerState.isScrollInProgress && programmaticPage == -1) userTurned = true
    }
    LaunchedEffect(pagerState.currentPage) {
        val page = pagerState.currentPage + 1
        // Consume the one-shot target before deciding. A follow animation
        // raises isScrollInProgress just like a finger does, so userTurned
        // alone cannot tell them apart; the page this effect was asked to
        // reach can.
        val wasProgrammatic = page == programmaticPage
        if (wasProgrammatic) programmaticPage = -1
        val byUser = userTurned && !wasProgrammatic
        userTurned = false
        vm.setCurrentPage(page)
        if (byUser) {
            userPinnedPage = page
            // New engine material beyond this point may follow; anything the
            // engine already wanted when the finger moved may not.
            userPinCeiling = maxOf(watchPage, page)
            vm.onUserPageTurn(page)
        }
    }

    val density = LocalDensity.current

    // A deep link from search can pin the opening ayah.
    LaunchedEffect(initialAnchorAyah) {
        initialAnchorAyah?.let { vm.anchorToVerse(surah, it) }
    }

    // ---- Reader chrome, ported from quran_android's PagerActivity ----------
    // Chrome starts HIDDEN and auto-hides 2s after the window regains focus;
    // a single tap anywhere on the page toggles it, sliding the top bar off the
    // top and the bottom bar off the bottom together in 250ms.
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    // The screen is held on for the whole app by `FLAG_KEEP_SCREEN_ON`, set once
    // in `onCreate`'s composition. This block used to be the reader's own,
    // conditional on `recording`, and it is gone for the same reason the one in
    // LiveMode is: three owners meant the phone dimmed on whichever screen was
    // not thinking about it. A recitation and a reading are the same phone on the
    // same table, and the screen going dark mid-ayah reads as the session ending.

    // ---- record the result ------------------------------------------------
    //
    // This used to snapshot `statusMap` when the session ended. That reads the
    // wrong thing: the engine prunes verdicts to lock+/-2 every frame and clears
    // them outright on a surah change, so by the time a session ends the map
    // holds the last five ayat - the ones after the recitation stopped. Four
    // recorded sessions came out as 89 SKIPPED and 1 CORRECT, which looks like
    // "you recited almost nothing right" and is mostly an artefact.
    //
    // So the tally holds its own copy and is fed on every emission, keeping only
    // words whose verdict actually changed. Nothing is lost to pruning, and a
    // word that passes through UNKNOWN -> SKIPPED -> CORRECT is counted once.
    val tally = remember { PracticeLog.Tally() }
    var livePeak by remember { mutableStateOf(0) }
    LaunchedEffect(recording, statusMap, activeVerse) {
        if (!recording) return@LaunchedEffect
        tally.fold(statusMap)
        livePeak = maxOf(livePeak, activeVerse ?: 0)
    }
    LaunchedEffect(recording) {
        if (recording) { tally.reset(); livePeak = 0; return@LaunchedEffect }
        // The surah comes from the verdict keys rather than from a captured
        // value, because a captured one goes stale the moment a handoff lands.
        val surahOf = statusMap.keys.firstOrNull()
            ?.substringBefore(':')?.toIntOrNull() ?: 0
        val s = tally.foldAll(statusMap, surahOf, livePeak, wpm)
        if (s != null && PracticeLog.isWorthRecording(s)) {
            // Disk write, off the composition thread. The log is rewritten whole
            // on append, so this is not something to do while laying out.
            scope.launch(Dispatchers.IO) { PracticeLog.append(ctx, s) }
        }
        tally.reset()
    }

    var chromeVisible by remember { mutableStateOf(false) }
    val chromeOffset by animateFloatAsState(
        targetValue = if (chromeVisible) 0f else 1f,
        animationSpec = tween(250),
        label = "chrome",
    )
    var night by remember { mutableStateOf(ReaderPrefs.nightMode(ctx)) }
    // Keyed on the settings store's change tick as well as on `night`, because
    // the two brightness sliders write the preference on every drag and the
    // page behind the panel has to follow them. It used to key on `night` only,
    // so tuning brightness adjusted the panel's own preview and left the page
    // unchanged until something unrelated recomposed it.
    val prefTick by ReaderPrefs.tick.collectAsStateWithLifecycle()
    val animateLive = remember(prefTick) { ReaderPrefs.liveAnimation(ctx) }
    val mat = remember(night, prefTick) { pageMat(ctx, night) }
    val pageInk = remember(night, prefTick) { NightPalette.pageInk(ctx) }
    val chromeInk = remember(night, prefTick) { NightPalette.chrome(ctx) }
    // The reader follows the picked theme, not NightGarden's fixed teal. The
    // accent and gold are the theme's, moved only as far as the page demands.
    val themeCols = LocalIqraColors.current
    val readerAccent = remember(night, themeCols) { readableInk(themeCols.accent, night) }
    val readerGold = remember(night, themeCols) { readableInk(themeCols.gold, night) }

    // Report the reader's own paper up to the window. The system bars are
    // transparent, so the colour behind them is the window background; leaving
    // that on the app theme put white icons over a cream reader by day and a
    // pale band above a black page by night. `null` on exit hands the bars back
    // to the app's palette.
    DisposableEffect(night) {
        onBarMode(night)
        onDispose { onBarMode(null) }
    }

    fun showChrome() {
        chromeVisible = true
    }

    LaunchedEffect(Unit) {
        // quran_android: DEFAULT_HIDE_AFTER_TIME = 2000
        kotlinx.coroutines.delay(2000)
        chromeVisible = false
    }
    LaunchedEffect(Unit) { showChrome() }

    CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = remember(night, mat, chromeInk, readerAccent, readerGold) {
            lightReaderScheme(night, mat, pageInk, chromeInk, readerAccent, readerGold)
        }) {
        val matBrush = remember(night) {
            if (night) null
            else Brush.horizontalGradient(
                NightPalette.pageGradient().map { it.second },
                startX = 0f,
                endX = 4000f,
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                matBrush ?: androidx.compose.ui.graphics.SolidColor(mat)
            )
        ) {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { idx ->
                MushafPageView(
                    mushaf[idx], statusMap, hide, currentKey, active, activeVerse, playIndex, playHead,
                    onAnchorAyah = vm::anchorToVerse,
                    onSelectAyah = { s, a -> vm.selectAyah(s, a) },
                    onToggleSelectAyah = { s, a -> vm.toggleSelectAyah(s, a) },
                    onSeekAyah = { s, a -> vm.playFromAyah(s, a) },
                    playActive = playingSurah >= 0,
                    selectionOpen = selectedAyah != null,
                    selectedAyah = selectedAyah, activeWindow = activeWindow,
                    scopeSurah = scopeSurah,
                    advisories = advisoryMap,
                    earned = earned.words, earnedVersion = earned.version, judgedAyahs = judgedByAyah,
                    night = night, pageInk = pageInk, mat = mat,
                    accent = readerAccent, gold = readerGold,
                    chromeVisible = chromeVisible, onTapChrome = { chromeVisible = !chromeVisible },
                )
            }
            // Immersive reader header
            ReaderHeader(
                info = surahInfo,
                page = shownPage,
                playing = playingSurah == surah,
                loading = playLoading && playingSurah != surah,
                bookmarked = bookmarkPages.contains(shownPage),
                // The play affordance opens the pre-play sheet - reciter, start
                // ayah and speed are checked BEFORE anything sounds, per call.
                // One-tap play survives in the ayah sheet's "Listen from this
                // ayah" and in the audio library's rows.
                onPlayToggle = { playSheetAyah = 1; showPlaySheet = true },
                onToggleBookmark = { vm.toggleBookmark(shownPage) },
                onBack = onBack,
                onToggleNight = { night = !night; ReaderPrefs.setNightMode(ctx, night) },
                night = night,
                accent = readerAccent,
                gold = readerGold,
                offset = chromeOffset,
            )
            if (showPlaySheet) {
                // headerSurah, not `surah`: the sheet must target the surah
                // actually on screen - `surah` is the one the reader OPENED
                // with, and after a swipe the two differ.
                ReferencePlaySheet(
                    vm, headerSurah,
                    ayahCount = surahInfo?.ayahCount ?: 1,
                    startAtAyah = playSheetAyah,
                ) { showPlaySheet = false }
            }
            // A failed reference-audio start used to stop silently, and an ayah
            // seek on a reciter without timings would too. The pill names which
            // it was; it dismisses itself or on tap.
            val notice = playError ?: seekNote
            notice?.let { msg ->
                Surface(
                    shape = Pill,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.96f),
                    shadowElevation = 8.dp,
                    modifier = Modifier.align(Alignment.BottomCenter)
                        .heightIn(min = 48.dp)
                        .navigationBarsPadding()
                        .padding(bottom = 84.dp, start = 24.dp, end = 24.dp)
                        .clickable {
                            vm.clearPlayError()
                            vm.clearSeekNote()
                        },
                ) {
                    Text(
                        msg,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
            LaunchedEffect(notice) {
                if (notice != null) {
                    kotlinx.coroutines.delay(8000)
                    vm.clearPlayError()
                    vm.clearSeekNote()
                }
            }
            // Floating recitation bar - off the bottom while chrome is hidden
            // quran_android slides the bottom bar off the BOTTOM with
            // translationY(+height). Adding padding instead only grows the
            // surface, so the bar stayed on screen.
            val bottomShift = with(density) { (chromeOffset * 200.dp.toPx()).toDp() }
            val playerActive = playingSurah >= 0 || playLoading
            var playSpeedPct by remember { mutableStateOf(AudioPrefs.speedPercent(ctx)) }
            Surface(
                shape = Pill,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.96f),
                shadowElevation = 10.dp,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .offset(y = bottomShift)
                    .navigationBarsPadding()
                    .padding(bottom = 14.dp, start = 12.dp, end = 12.dp)
                    .then(if (playerActive) Modifier.fillMaxWidth() else Modifier),
            ) {
                // Listening and reciting are two different modes. While the
                // reference audio is up the bar is a transport; it cannot be
                // the recite bar, because a mic session running under the
                // speaker would judge the reciter for what the speaker said.
                if (playerActive) {
                    ReferencePlayerBar(
                        loading = playLoading && playingSurah < 0,
                        paused = playPaused,
                        posMs = playPosMs,
                        durMs = playDurMs,
                        speedPercent = playSpeedPct,
                        cacheProgress = cacheProgress,
                        cacheNote = cacheNote,
                        onPlayPause = vm::togglePlayPause,
                        onSeek = vm::seekPlay,
                        onPrev = { vm.playAdjacent(-1) },
                        onNext = { vm.playAdjacent(1) },
                        onCycleSpeed = {
                            playSpeedPct = if (playSpeedPct >= AudioPrefs.SPEED_MAX) {
                                AudioPrefs.SPEED_MIN
                            } else {
                                playSpeedPct + AudioPrefs.SPEED_STEP
                            }
                            vm.setPlaySpeed(playSpeedPct)
                        },
                        onDismissNote = vm::clearCacheNote,
                    )
                } else {
                Row(
                    Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { vm.toggleHide() }) {
                        Icon(
                            if (hide) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            "Hide verses",
                            tint = if (hide) readerAccent else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = { showSearch = true }) {
                        Icon(
                            Icons.Filled.Search,
                            "Search the mushaf",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (recording && standWords.isEmpty()) {
                        Spacer(Modifier.width(6.dp))
                        // The engine label is diagnostic, not reader-facing: it
                        // belongs in Diagnostics. Rendering it here made the row
                        // long enough to wrap, which grew the bar's height and
                        // squashed the Recite button into a vertical block.
                        // A paused session is not listening: the dot holds its
                        // colour and the words say what the session is doing,
                        // because "Listening" through a pause is the same lie
                        // the recording kept working through.
                        if (paused) {
                            PulseDot(
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                                label = "",
                                animate = false,
                            )
                        } else {
                            PulseDot(
                                animate = animateLive,
                                // REC says the session's audio is being KEPT (on
                                // this device only) - not just heard. The engine
                                // label stays diagnostic; the dot row is the one
                                // place a reciter can see the mic is recording.
                                label = "Listening" +
                                    (if (sessionSound) " · REC" else "") +
                                    if (engineLabel.isNotEmpty()) ", $engineLabel" else "",
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (paused) "Paused - the recording has stopped" else "Listening…",
                            fontSize = 12.sp,
                            color = if (paused) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    // The same pause LiveMode uses - one engine pause, and it
                    // is real: capture suspended, nothing kept, resume
                    // continues the same session. The reader never had one;
                    // a reciter's only escape used to be ending the session.
                    if (recording) {
                        IconButton(onClick = { vm.setPaused(!paused) }) {
                            Icon(
                                if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                if (paused) "Resume the session" else "Pause the session - recording stops",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    Button(
                        onClick = {
                            if (recording) vm.stopRecite()
                            else onRequestMic { vm.startRecite(shownPage) }
                        },
                        shape = Pill,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = readerAccent,
                            contentColor = if (readerAccent.luminance() > 0.5f) Color(0xFF101012) else Color.White,
                        ),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                    ) {
                        if (preparing) {
                            // Spinner only. A bare "N%" used to render here
                            // from _modelProgress, which is never assigned (it
                            // stays -1), so it could only ever show a stale
                            // number that looked like an unexplained glitch.
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Icon(if (recording) Icons.Filled.Close else Icons.Filled.Mic, null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (recording) "Stop" else "Recite")
                        }
                    }
                    if (recording && standWords.isNotEmpty()) {
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            ExpectedWordsLine(standWords, statusMap, currentKey, playIndex, playHead, Modifier.fillMaxWidth(), advisories = advisoryMap, hide = hide, night = night, accent = readerAccent, gold = readerGold)
                            // How far through the surah the recitation has come.
                            // Was hide-only; a reciter with the words visible has
                            // the same question (where am I in this surah) and
                            // the strip answers it without a percentage, which
                            // would read as a score of the reciter.
                            if (scopeProgress.isNotEmpty()) {
                                Spacer(Modifier.height(3.dp))
                                ScopeProgressStrip(scopeProgress, Modifier.fillMaxWidth())
                            }
                        }
                    } else if (!recording && engineHint != null) {
                        Spacer(Modifier.width(10.dp))
                        Text(
                            engineHint?.let { engineHintText(it, inEnglish = true) } ?: "",
                            fontSize = 11.sp,
                            color = wrongColor.copy(alpha = 0.85f),
                            maxLines = 2,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                }
            }
            if (showSearch) {
                SearchSheet(
                    surahs = data?.surahList().orEmpty(),
                    pageCount = mushaf.size,
                    pageSurah = { p -> data?.surahAtPage(p) },
                    pageOfAyah = { s2, a2 -> vm.pageOfVerse(s2, a2) },
                    queryAyat = { qq -> vm.searchAyat(qq) },
                    onJumpPage = { p -> showSearch = false; vm.jumpToPage(p) },
                    onJumpAyah = { s2, a2 -> showSearch = false; vm.anchorToVerse(s2, a2) },
                    onDismiss = { showSearch = false },
                )
            }
            if (repeatKey != null) {
                Surface(
                    shape = Pill,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.96f),
                    shadowElevation = 8.dp,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 150.dp),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Repeating $repeatKey · $repeatLeft left",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.width(6.dp))
                        IconButton(
                            onClick = { vm.cancelRepeat() },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Filled.Close, "Cancel repeat", tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            if (selectedAyah != null) {
                val selParts = selectedAyah!!.split(":")
                val selSurah = selParts[0].toInt()
                val selAyah = selParts[1].toInt()
                val selPage = remember(selectedAyah) { vm.pageOfVerse(selSurah, selAyah) }
                val selText = remember(selectedAyah) { vm.ayahText(selSurah, selAyah) }
                val selBookmarked = selPage?.let { bookmarkPages.contains(it) } ?: false
                // A long-press range is a first-class selection, not a hidden
                // field. When one is open the sheet names WHICH passage and
                // shows its text, so a multi-ayah selection is as visible and
                // copyable as a single ayah. Without this the range existed and
                // nothing could see it.
                val rangeEndAyah = selectedRange?.second?.split(":")?.getOrNull(1)?.toIntOrNull()
                val rangeIsMulti = rangeEndAyah != null && rangeEndAyah != selAyah
                val rangeText = remember(selectedRange, selSurah) {
                    if (rangeIsMulti && rangeEndAyah != null) {
                        generateSequence(selAyah) { it + 1 }.takeWhile { it <= rangeEndAyah }
                            .joinToString(" ") { vm.ayahText(selSurah, it) }
                    } else null
                }
                var repeatCount by remember(selectedAyah) { mutableStateOf(5) }
                var ayahTick by remember(selectedAyah) { mutableStateOf(0) }
                val clipboard = LocalClipboardManager.current
                val sheetCtx = LocalContext.current
                val selAyahBookmarked = remember(selectedAyah, ayahTick) {
                    AyahBookmarks.isBookmarked(sheetCtx, selSurah, selAyah)
                }
                val c = LocalIqraColors.current
                ModalBottomSheet(
                    onDismissRequest = { vm.clearSelection() },
                    containerColor = c.surfaceHigh,
                ) {
                    Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
                        Text(
                            if (rangeIsMulti && rangeEndAyah != null) "Ayahs $selAyah–$rangeEndAyah"
                            else "Ayah $selSurah:$selAyah",
                            fontWeight = FontWeight.Bold, fontSize = 18.sp,
                            color = c.ink,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            rangeText ?: selText,
                            fontFamily = quranFont,
                            fontSize = 20.sp,
                            textAlign = TextAlign.End,
                            color = c.ink,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(10.dp))
                        SheetAction(Icons.Filled.Mic, "Practice from here") {
                            vm.clearSelection()
                            vm.anchorToVerse(selSurah, selAyah)
                            onRequestMic {
                                vm.startRecite(
                                    selPage ?: shownPage,
                                    selSurah to selAyah,
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Text("Repeat", fontSize = 16.sp, modifier = Modifier.weight(1f))
                            IconButton(onClick = { if (repeatCount > 1) repeatCount-- }) {
                                Text("−", fontSize = 20.sp)
                            }
                            Text(
                                "$repeatCount×",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp),
                            )
                            IconButton(onClick = { if (repeatCount < 20) repeatCount++ }) {
                                Text("+", fontSize = 20.sp)
                            }
                            Button(
                                onClick = {
                                    vm.clearSelection()
                                    vm.startRepeat(selSurah, selAyah, repeatCount)
                                },
                                shape = Pill,
                                colors = ButtonDefaults.buttonColors(containerColor = c.accent),
                            ) {
                                Text("Start")
                            }
                        }
                        // Listen opens the play sheet pre-set to this ayah
                        // rather than streaming at once: reference audio can
                        // cost internet the first time it plays, and the
                        // reciter, start point and speed are the reader's
                        // choice to make before anything sounds.
                        SheetAction(Icons.Filled.PlayArrow, "Listen from this ayah") {
                            vm.clearSelection()
                            playSheetAyah = selAyah
                            showPlaySheet = true
                        }
                        SheetDivider()
                        SheetSectionHeader("Save")
                        BookmarkRow(
                            filled = selAyahBookmarked,
                            title = "This ayah",
                            detail = "Ayah $selSurah:$selAyah",
                        ) {
                            AyahBookmarks.toggle(sheetCtx, selSurah, selAyah)
                            ayahTick++
                        }
                        BookmarkRow(
                            filled = selBookmarked,
                            title = "This page",
                            detail = "Page ${selPage ?: shownPage}",
                        ) {
                            selPage?.let { vm.toggleBookmark(it) }
                        }
                        SheetDivider()
                        SheetSectionHeader("Share")
                        SheetAction(Icons.Filled.Share, "Share text") {
                            vm.clearSelection()
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, selText)
                            }
                            sheetCtx.startActivity(Intent.createChooser(send, null))
                        }
                        SheetAction(Icons.Filled.ContentCopy, "Copy text") {
                            vm.clearSelection()
                            clipboard.setText(AnnotatedString(selText))
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun SheetAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = LocalIqraColors.current.accent)
        Spacer(Modifier.width(14.dp))
        Text(label, fontSize = 15.sp, color = LocalIqraColors.current.ink)
    }
}

/** A sheet section label, in the same idiom as every panel title in the app. */
@Composable
private fun SheetSectionHeader(label: String) {
    Text(
        label,
        fontSize = 10.sp,
        color = LocalIqraColors.current.inkFaint,
        modifier = Modifier.padding(top = 8.dp, bottom = 1.dp),
    )
}

@Composable
private fun SheetDivider() {
    HorizontalDivider(
        color = LocalIqraColors.current.hairline,
        modifier = Modifier.padding(top = 8.dp),
    )
}

/**
 * A save target with its state visible: the filled bookmark says saved before
 * the row is read, the detail names exactly where the save lands, and the
 * trailing state word is the only thing that has to change on tap.
 */
@Composable
private fun BookmarkRow(
    filled: Boolean,
    title: String,
    detail: String,
    onToggle: () -> Unit,
) {
    val c = LocalIqraColors.current
    Row(
        Modifier.fillMaxWidth().clickable { onToggle() }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (filled) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
            null,
            tint = if (filled) c.gold else c.inkFaint,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = c.ink)
            Text(detail, fontSize = 11.sp, color = c.inkMuted)
        }
        Text(
            if (filled) "Saved" else "Save",
            fontSize = 12.sp,
            color = if (filled) c.accent else c.inkMuted,
        )
    }
}

/**
 * The pre-play sheet: who recites, where it starts, how fast - checked before
 * anything sounds, per call. The header's play button used to stream the
 * Settings reciter from the first ayah with no chance to look; the sheet is
 * the "specify and check" step, with one-tap play still available from the
 * ayah sheet and the library. Playing this surah already turns the primary
 * action into Stop, so the sheet is also the honest way to see what is
 * sounding and stop it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReferencePlaySheet(
    vm: PracticeViewModel,
    surah: Int,
    ayahCount: Int,
    startAtAyah: Int = 1,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val playingSurah by vm.playingSurah.collectAsStateWithLifecycle()
    var reciterId by remember { mutableStateOf(AudioPrefs.reciter(ctx)) }
    val reciterAtOpen = remember { AudioPrefs.reciter(ctx) }
    var ayah by remember { mutableIntStateOf(startAtAyah.coerceIn(1, ayahCount)) }
    var speed by remember { mutableIntStateOf(AudioPrefs.speedPercent(ctx)) }
    val seekable = remember(reciterId) { AyahTimings.isSupported(reciterId) }
    val c = LocalIqraColors.current

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = c.surfaceHigh) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text("Listen to the recitation", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = c.ink)
            Spacer(Modifier.height(4.dp))
            Text(
                "Reference recitation of surah $surah - a reciter's voice, not yours. " +
                    "Nothing you play here is judged as your recitation.",
                fontSize = 11.sp, color = c.inkMuted,
            )
            Spacer(Modifier.height(14.dp))

            Text("Reciter", fontSize = 12.sp, color = c.inkMuted)
            Spacer(Modifier.height(6.dp))
            // Rows, not chips: the picker decides among ten people, and a
            // person is named, marked when chosen, and told their terms -
            // whether their audio is already kept for this surah and whether
            // the ayah seek works for them. A chip hid all of that.
            Column(
                Modifier.fillMaxWidth().heightIn(max = 264.dp).verticalScroll(rememberScrollState()),
            ) {
                Reciters.ALL.forEach { r ->
                    val on = r.id == reciterId
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (on) c.accentSoft else Color.Transparent)
                            .clickable { reciterId = r.id }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (on) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                            if (on) "Selected" else "Not selected",
                            tint = if (on) c.accent else c.inkFaint,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                r.name,
                                fontSize = 14.sp,
                                color = if (on) c.ink else c.inkMuted,
                                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            )
                            Text(
                                buildString {
                                    if (AudioStore.file(ctx, r.id, surah).isFile)
                                        append("saved for offline replay")
                                    else append("streams, then saves a copy")
                                    if (AyahTimings.isSupported(r.id)) append(" · per-ayah timings")
                                },
                                fontSize = 10.sp, color = c.inkFaint,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Start from ayah", fontSize = 12.sp, color = c.inkMuted)
                    Text(
                        if (ayah == 1) "the beginning" else "ayah $ayah",
                        fontSize = 15.sp,
                    )
                }
                OutlinedIconButton(onClick = { ayah = (ayah - 1).coerceIn(1, ayahCount) }) {
                    Text("−", fontSize = 20.sp)
                }
                Spacer(Modifier.width(10.dp))
                OutlinedIconButton(onClick = { ayah = (ayah + 1).coerceIn(1, ayahCount) }) {
                    Text("+", fontSize = 20.sp)
                }
            }
            Text(
                if (seekable) "This reciter has per-ayah timings, so playback starts at the chosen ayah."
                else "This reciter has no per-ayah timings, so playback starts at the surah's beginning.",
                fontSize = 11.sp, color = c.inkMuted,
            )
            Spacer(Modifier.height(14.dp))

            Text("Speed", fontSize = 12.sp, color = c.inkMuted)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(75, 100, 125, 150).forEach { pct ->
                    val on = pct == speed
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (on) c.accent
                                else c.surface
                            )
                            .clickable { speed = pct }
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(
                            if (pct % 100 == 0) "${pct / 100}×" else "${pct / 100.0}×",
                            fontSize = 12.sp,
                            color = if (on) c.ground
                            else c.inkMuted,
                        )
                    }
                }
            }
            Spacer(Modifier.height(18.dp))

            val isPlayingThis = playingSurah == surah
            val switchingReciter = isPlayingThis && reciterId != reciterAtOpen
            Button(
                onClick = {
                    AudioPrefs.setReciter(ctx, reciterId)
                    AudioPrefs.setSpeedPercent(ctx, speed)
                    AudioPrefs.setLastPlayedSurah(ctx, surah)
                    when {
                        // A reciter chosen while one is playing restarts the
                        // surah in the new voice: the files and timings are
                        // per-reciter, so pretending to continue would be a
                        // position that does not exist.
                        switchingReciter -> {
                            vm.togglePlaySurah(surah)
                            vm.togglePlaySurah(surah)
                        }
                        isPlayingThis -> vm.togglePlaySurah(surah)
                        ayah == 1 -> vm.togglePlaySurah(surah)
                        else -> vm.playFromAyah(surah, ayah)
                    }
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    when {
                        switchingReciter ->
                            "Switch to ${Reciters.byId(reciterId).name} and replay the surah"
                        isPlayingThis -> "Stop the recitation"
                        ayah == 1 -> "Play surah $surah from the beginning"
                        else -> "Play surah $surah from ayah $ayah"
                    },
                )
            }
        }
    }
}

@Composable
fun ReaderHeader(
    info: com.iqra.quran.data.SurahInfo?,
    page: Int,
    playing: Boolean,
    loading: Boolean = false,
    bookmarked: Boolean,
    onPlayToggle: () -> Unit,
    onToggleBookmark: () -> Unit,
    onBack: () -> Unit,
    onToggleNight: () -> Unit = {},
    night: Boolean = false,
    accent: Color = accentColor,
    gold: Color = goldColor,
    offset: Float = 0f,
) {
    // quran_android slides the whole bar off the top over 250ms; offset 1 = hidden.
    val density = LocalDensity.current
    val shift = with(density) { (offset * -160.dp.toPx()).toDp() }
    var tuneNight by remember { mutableStateOf(false) }
    Box(
        Modifier.fillMaxWidth()
            .offset(y = shift)
            .background(
                // Three stops faded the scrim to nothing by the time it reached
                // the header's last text line, so that line sat on the page's own
                // paper with the page's ink striking through it. The
                // extra stop holds the scrim through the text and only then
                // fades, so the reference fade survives and the line is legible.
                Brush.verticalGradient(
                    0f to MaterialTheme.colorScheme.surfaceVariant,
                    0.55f to MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.80f),
                    0.80f to MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.80f).copy(alpha = 0.72f),
                    1f to Color.Transparent,
                )
            )
            .statusBarsPadding()
            .padding(top = 6.dp, bottom = 18.dp),
    ) {
        IconButton(onClick = onBack, Modifier.align(Alignment.TopStart).padding(4.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = MaterialTheme.colorScheme.onSurface)
        }
        Row(Modifier.align(Alignment.TopEnd)) {
            // tap toggles night mode; long-press opens the brightness
            // controls, which are a separate concern from the toggle
            Box(
                Modifier
                    .size(48.dp)
                    .combinedClickable(onClick = onToggleNight, onLongClick = { tuneNight = !tuneNight })
                    .padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (night) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                    if (night) "Day mode" else "Night mode",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(onClick = onToggleBookmark) {
                Icon(
                    if (bookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                    "Bookmark page",
                    tint = if (bookmarked) gold else MaterialTheme.colorScheme.onSurface,
                )
            }
            IconButton(onClick = onPlayToggle) {
                // Preparing a stream over the network takes a moment; the
                // button used to keep showing "play" as if the tap missed.
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                } else {
                    Icon(
                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        "Play recitation",
                        tint = if (playing) accent else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        // Sibling of the action Row: align() is a BoxScope modifier and has no
        // receiver inside a Row.
        if (tuneNight) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.96f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 56.dp, end = 6.dp)
                    .width(296.dp),
            ) { NightTuningPanel() }
        }
        // The title is painted after the icon rows, so anything wider than the
        // gap between them would slide underneath and be hidden. Cap it
        // explicitly rather than relying on padding around wrap-content text.
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 6.dp)
                .width(150.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // The full "سُورَةُ X" form is long enough to run under the
            // action buttons even with clearance, so show the surah name on its
            // own, single line, and let it ellipsise rather than overlap.
            Text(
                info?.name?.removePrefix("سُورَةُ")?.trim() ?: "",
                fontFamily = quranFont,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = gold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Text(
                buildString {
                    append(info?.nameEn ?: "")
                    info?.let {
                        append("  ·  ${it.revelationType}")
                        append("  ·  Juz ${it.juz}")
                        append("  ·  pp ${it.startPage}–${it.endPage}")
                    }
                    append("  ·  Page $page")
                },
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

fun Mushaf_firstPage(pages: List<MushafPage>, surah: Int): Int =
    com.iqra.quran.data.Mushaf.firstPageOfSurah(pages, surah)

private object PageImageCache {
    // Four full-page ARGB bitmaps are about 27 MB at the shipped 1024x1656
    // resolution. Six keeps the current page and its immediate neighbours
    // warm during an ordinary turn without retaining the whole mushaf.
    private const val MAX = 6
    private val map = LinkedHashMap<Int, ImageBitmap>(MAX, 0.75f, true)

    @Synchronized
    fun get(page: Int): ImageBitmap? = map[page]

    @Synchronized
    fun put(page: Int, bmp: ImageBitmap) {
        map[page] = bmp
        while (map.size > MAX) {
            map.remove(map.keys.first())
        }
    }
}

private data class WordDraw(val rect: RectF, val style: WordStyle, val mask: RectF = rect)

/**
 * A word's own box, and the marks the glyph DB split off from it.
 *
 * The DB stores a word as several rows when a letter does not fit one box:
 * a stem, an ascender tip, a fragment of the previous word's tail. Those rows
 * are too small to be word bodies, so the pairing drops them - and a mask
 * built from the body alone leaves them standing.
 */
private data class WordMask(val body: RectF, val marks: List<RectF>)

/**
 * A word as the reader knows it before the mask is drawn: its box, the
 * style it paints with, and the marks that belong to it.
 */
private data class MaskedWord(val rect: RectF, val style: WordStyle, val marks: List<RectF>)

/**
 * U+06DE ARABIC START OF RUB EL HIZB (۞) and U+06E9 ARABIC PLACE OF SAJDAH
 * (۩): the only two signs the layout folds into a word's text that the glyph
 * DB also gives a full-size box of its own. 199 ayat carry a ۞ (always ahead
 * of word 1) and 15 carry a ۩ (always behind its word). They are furniture,
 * like the ayah-end roundel, so they belong to no word: never hidden, never
 * highlighted.
 */
private const val ORNAMENT_RUB_EL_HIZB = 0x06DE
private const val ORNAMENT_SAJDAH = 0x06E9

/** A printed token ([SLOT_TOKEN]) or a recitation sign, in page reading order. */
private const val SLOT_TOKEN = 0
private const val SLOT_ORNAMENT = 1
private const val SLOT_WAQF = 2

private class PageSlot(val word: Int, val kind: Int)

/**
 * True when [t] is one of the recitation signs and not a printed token.
 *
 * mushaf.json splits a word's text on whitespace, and the nine sign codepoints
 * U+06D6..U+06E9 only ever appear as a whitespace-separated part of their own
 * - never inside a printed token (verified across all 77,429 words). So the
 * whitespace split alone separates tokens from signs, with no guesswork about
 * which Arabic codepoints are letters. Format characters (RLM, ZWNBSP, ALM)
 * are ignored: 27:26 word 8 is "ٱلْعَظِيمِ ۩‏", with a trailing RLM glued to
 * the ۩.
 */
private fun isSignToken(t: String): Boolean {
    var sawSign = false
    for (c in t) {
        val v = c.code
        if (v in 0x200B..0x200F || v == 0xFEFF || v == 0x061C) continue
        if (v !in 0x06D6..0x06E9) return false
        sawSign = true
    }
    return sawSign
}

/**
 * Every printed token and sign of an ayah's words, in reading order.
 *
 * A word is not always one printed token: 'إِلْ يَاسِينَ' (37:130) and
 * 'بَعْدَ مَا' (2:89 w3, 8:6 w4) are single verse words drawn as two, and the
 * DB gives each its own box, so those words take two slots and their rect is
 * the union.
 */
private fun pageSlots(texts: List<String>): List<PageSlot> {
    val out = ArrayList<PageSlot>(texts.size)
    for (wi in texts.indices) {
        for (part in texts[wi].split(' ', '\t', '\n', '\u00A0', '\u2007', '\u202F')) {
            if (part.isEmpty()) continue
            out.add(
                PageSlot(
                    wi,
                    when {
                        !isSignToken(part) -> SLOT_TOKEN
                        part.any { it.code == ORNAMENT_RUB_EL_HIZB || it.code == ORNAMENT_SAJDAH } -> SLOT_ORNAMENT
                        else -> SLOT_WAQF
                    },
                ),
            )
        }
    }
    return out
}

/**
 * Pair an ayah's words with the glyph DB boxes for that ayah, using the
 * printed structure rather than box geometry.
 *
 * The DB stores one box per printed token in reading order, and the layout
 * says what those tokens are, so the pairing is a straight zip. The only
 * judgement is the count, and each branch below asserts it exactly:
 *
 *  - the ayah-end roundel is always the ayah's LAST box, so it is dropped
 *    unconditionally - that can never remove a word body;
 *  - `tokens + 1` boxes (the common case, 6,233 of 6,236 ayat): the DB boxed
 *    exactly the ornaments, which belong to no word, so they are skipped;
 *  - `tokens + 1 + signs` boxes: the DB also boxed every waqf sign. Measured
 *    on exactly one ayah, 38:26, whose ۚ U+06DA got a 53x27px box;
 *  - `tokens` boxes: the layout split a word the DB did not (5:52 w52
 *    'دَآئِرَ ةٌۭ ۚ' and 13:37 w52), so the count is one short and the plain
 *    positional zip is exact.
 *
 * Any other count means the DB and the layout disagree and nothing can be
 * proven, so this returns null and the caller leaves the whole ayah unboxed.
 * A word with no box is never hidden - it leaks, which is the safe direction:
 * the alternative is guessing, and hide clips rects[i] per word, so one wrong
 * box erases the word being recited and leaves the previous word lit.
 *
 * The area-ranked tiebreak this replaces dropped a real word box on 193 ayat
 * (181 with a ۞, 12 with a ۩) and shifted 3,975 words.
 */
private fun pairAyahBoxes(
    rows: List<Pair<Int, RectF>>,
    slots: List<PageSlot>,
    words: Int,
): List<WordMask?>? {
    // 2,190 of the DB's 88,246 rows store max_x < min_x, so the width comes
    // out negative and the size test threw the row away. Repair the box before
    // testing it. What the repair actually turns up is not lost words: 2,153
    // of the 2,190 stay under the size test either way, and the 37 that now
    // pass hold 20px of ink each against 1,111px for a real word body, i.e.
    // they are diacritics. So the swap is what makes 37 marks newly eligible,
    // and [MIN_WORD_H] is what keeps them out - without it those 37 leave 37
    // ayat one box short.
    val boxes = ArrayList<RectF>(rows.size)
    val boxLines = ArrayList<Int>(rows.size)
    val marks = ArrayList<Pair<Int, RectF>>()
    for ((line, r) in rows) {
        val x0 = min(r.left, r.right)
        val x1 = max(r.left, r.right)
        val y0 = min(r.top, r.bottom)
        val y1 = max(r.top, r.bottom)
        if (x1 - x0 >= MIN_WORD_BOX && y1 - y0 >= MIN_WORD_H) {
            boxes.add(RectF(x0, y0, x1, y1))
            boxLines.add(line)
        } else {
            // Too small to be a word body: a fragment the DB split off, an
            // ascender tip, or a sign. 4,363 of them, and they overhang
            // their word by up to 42px - far outside the mask's 3px outset,
            // which is why a hidden word still showed specks of itself.
            marks.add(line to RectF(x0, y0, x1, y1))
        }
    }
    if (boxes.isEmpty()) return null
    val body = boxes.subList(0, boxes.size - 1)
    val bodyLines = boxLines.subList(0, boxLines.size - 1)
    var tokens = 0
    var ornaments = 0
    var signs = 0
    for (s in slots) {
        when (s.kind) {
            SLOT_TOKEN -> tokens++
            SLOT_ORNAMENT -> ornaments++
            else -> signs++
        }
    }
    val extra = body.size - tokens - ornaments
    val seq = when {
        extra == 0 -> slots.filter { it.kind != SLOT_WAQF }
        extra == signs -> slots
        // The layout split a word the DB did not; body.size == words means the
        // positional zip is still exact and still drops only the roundel.
        extra < 0 && body.size == words -> List(words) { PageSlot(it, SLOT_TOKEN) }
        else -> return null
    }
    if (seq.size != body.size) return null
    val out = arrayOfNulls<RectF>(words)
    val bodyWord = IntArray(body.size) { -1 }
    for (i in seq.indices) {
        val s = seq[i]
        if (s.kind != SLOT_TOKEN || s.word >= words) continue
        val r = body[i]
        bodyWord[i] = s.word
        val prev = out[s.word]
        out[s.word] = if (prev == null) {
            RectF(r)
        } else {
            RectF(
                min(prev.left, r.left), min(prev.top, r.top),
                max(prev.right, r.right), max(prev.bottom, r.bottom),
            )
        }
    }
    // Each mark belongs to the word it sits on: the same printed line, and
    // the smallest horizontal gap to that word's body. Over the whole DB the
    // gap never exceeds 15px and no mark lands on another line, so this is
    // an attachment and not a guess.
    val marksOf = Array(words) { mutableListOf<RectF>() }
    for ((line, m) in marks) {
        var best = -1
        var bestGap = Float.MAX_VALUE
        for (i in body.indices) {
            if (bodyLines[i] != line) continue
            val w = bodyWord[i]
            if (w < 0) continue
            val b = body[i]
            val gap = when {
                m.right < b.left -> b.left - m.right
                m.left > b.right -> m.left - b.right
                else -> 0f
            }
            if (gap < bestGap) {
                bestGap = gap
                best = w
            }
        }
        if (best >= 0) marksOf[best].add(m)
    }
    val result = ArrayList<WordMask?>(words)
    for (w in 0 until words) {
        val b = out[w]
        result.add(if (b == null) null else WordMask(b, marksOf[w]))
    }
    return result
}

/**
 * The paper a hidden word is covered with: its own box, outset for the
 * diacritics that overhang it, and every mark the DB split off from it.
 *
 * The outset alone left specks. Measured over all 88,246 rows of the glyph
 * DB: 4,363 of them are too small to be word bodies, 96% of those overhang
 * their word by more than the 3px outset, and the worst overhang is 42px.
 * On page 4 the union of the two took the last 90px of mark ink off the
 * page and hid nothing else - a single bigger outset would not do it, since
 * covering 99% of the marks needs 42px, and at 42px the masks of 131,166
 * word pairs reach into a neighbour's body.
 *
 * [orphanInk] adds the ink the DB does not describe at all, and
 * [revealed] keeps it away from the words the app is showing as recited.
 */
private fun maskRectOf(
    body: RectF,
    marks: List<RectF>,
    orphanInk: List<RectF> = emptyList(),
    revealed: List<RectF> = emptyList(),
): RectF {
    val m = RectF(
        body.left - HIDDEN_OUTSET_PX, body.top - HIDDEN_OUTSET_PX,
        body.right + HIDDEN_OUTSET_PX, body.bottom + HIDDEN_OUTSET_PX,
    )
    for (k in marks) m.union(k)
    for (o in orphanInk) {
        // Only the ink close to this word: the orphan ink of a far-away word
        // is not this word's to hide.
        if (o.left > body.right + ORPHAN_NEAR_PX || o.right < body.left - ORPHAN_NEAR_PX ||
            o.top > body.bottom + ORPHAN_NEAR_PX || o.bottom < body.top - ORPHAN_NEAR_PX
        ) continue
        // And never the ink of a word the app is showing as recited: taking
        // it would damage a word the reciter got right.
        var claimed = false
        for (rv in revealed) {
            if (o.left <= rv.right + ORPHAN_REVEALED_GUARD_PX &&
                o.right >= rv.left - ORPHAN_REVEALED_GUARD_PX &&
                o.top <= rv.bottom + ORPHAN_REVEALED_GUARD_PX &&
                o.bottom >= rv.top - ORPHAN_REVEALED_GUARD_PX
            ) {
                claimed = true
                break
            }
        }
        if (!claimed) m.union(o)
    }
    return m
}

/**
 * How far an orphan ink cluster may be from a word and still be that word's.
 */
private const val ORPHAN_NEAR_PX = 10f

/**
 * How close an orphan ink cluster may be to a REVEALED word before it is
 * taken to be that word's own ink.
 */
private const val ORPHAN_REVEALED_GUARD_PX = 4f

/**
 * The largest orphan ink cluster a mask may swallow. A bigger one is
 * furniture - a surah frame, its title, the basmala under a heading - and
 * masking furniture would take a line of the Qur'an off the page.
 */
private const val ORPHAN_CAP_PX = 256

/**
 * The ink of a page that no glyph row describes, as small boxes.
 *
 * The DB boxes every word it knows and most of the strokes attached to it,
 * but not every stroke of the print: 1,349px of ink on page 4 lies outside
 * all 88,246 rows' boxes, in clusters of 1-21px, and those clusters are the
 * specks a hidden word still showed. No rectangle reaches them: the only rect
 * rule that does, a 12px outset, bites 17,450px out of 124 of 134 words.
 *
 * So the mask grows by the ink itself - the components of the ink no row
 * describes, and only the small ones. Measured on the two pages checked, the
 * rule leaves ZERO specks while the ink it erases from words the app shows
 * as recited is exactly what the mask already erased before it.
 *
 * The fill walks only the ink outside every row box: 1,349px on page 4
 * (0.08% of the page) and 38,321px on the page that carries a surah frame
 * (2.3%), of which the frame itself is 89%.
 */
private fun pageOrphanInk(image: ImageBitmap, rows: List<RectF>): List<RectF> {
    val bmp = image.asAndroidBitmap()
    val w = bmp.width
    val h = bmp.height
    if (w <= 0 || h <= 0) return emptyList()
    // 0 = no ink, 1 = ink inside a glyph row, 2 = ink no row describes,
    // 3 = an orphan already visited.
    val state = ByteArray(w * h)
    val sx = w / 1024f
    val sy = h / 1656f
    for (r in rows) {
        val x0 = (min(r.left, r.right) * sx).toInt().coerceIn(0, w - 1)
        val x1 = (max(r.left, r.right) * sx).toInt().coerceIn(0, w - 1)
        val y0 = (min(r.top, r.bottom) * sy).toInt().coerceIn(0, h - 1)
        val y1 = (max(r.top, r.bottom) * sy).toInt().coerceIn(0, h - 1)
        for (y in y0..y1) {
            val base = y * w
            for (x in x0..x1) state[base + x] = 1
        }
    }
    val buf = IntArray(w)
    for (y in 0 until h) {
        bmp.getPixels(buf, 0, w, 0, y, w, 1)
        val base = y * w
        for (x in 0 until w) {
            if (state[base + x] != 0.toByte()) continue
            if ((buf[x] ushr 24) != 0) state[base + x] = 2
        }
    }
    val out = ArrayList<RectF>()
    var stack = IntArray(4096)
    for (y in 0 until h) {
        val base = y * w
        for (x in 0 until w) {
            if (state[base + x] != 2.toByte()) continue
            var sp = 0
            stack[sp++] = base + x
            state[base + x] = 3
            var pixels = 0
            var l = x
            var r = x
            var t = y
            var b = y
            while (sp > 0) {
                val p = stack[--sp]
                val py = p / w
                val px = p - py * w
                pixels++
                if (px < l) l = px
                if (px > r) r = px
                if (py < t) t = py
                if (py > b) b = py
                for (dy in -1..1) {
                    val ny = py + dy
                    if (ny < 0 || ny >= h) continue
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = px + dx
                        if (nx < 0 || nx >= w) continue
                        val np = ny * w + nx
                        if (state[np] != 2.toByte()) continue
                        state[np] = 3
                        if (sp == stack.size) stack = stack.copyOf(stack.size * 2)
                        stack[sp++] = np
                    }
                }
            }
            if (pixels <= ORPHAN_CAP_PX) {
                out.add(RectF(l / sx, t / sy, (r + 1) / sx, (b + 1) / sy))
            }
        }
    }
    return out
}

/** Page-only word/box join. No verdict or audio state belongs in this map. */
private typealias AyahWordsAndMasks = Map<String, Pair<List<MushafWord>, List<WordMask?>>>

/**
 * Build the geometry of one printed page on an IO dispatcher.
 *
 * The DB and layout are independent inputs, but their pairing is deterministic:
 * tokens and ornaments come from the layout, bodies and marks from the DB. Keep
 * that work out of `draws`, which is rebuilt whenever a verdict arrives.
 */
private fun buildWordsAndMasks(
    allWords: List<MushafWord>,
    lineGroups: Map<String, List<RectF>>,
): AyahWordsAndMasks {
    val slotsByAyah = allWords.groupBy { "${it.surah}:${it.verse}" }
        .mapValues { (_, ws) -> pageSlots(ws.sortedBy { it.wordInVerse }.map { it.text }) }
    val byAyah = LinkedHashMap<String, MutableList<Pair<Int, RectF>>>()
    val orderedKeys = lineGroups.keys.mapNotNull { k ->
        val pp = k.split(":")
        if (pp.size != 3) return@mapNotNull null
        val surah = pp[0].toIntOrNull() ?: return@mapNotNull null
        val ayah = pp[1].toIntOrNull() ?: return@mapNotNull null
        val line = pp[2].toIntOrNull() ?: return@mapNotNull null
        Triple(surah, ayah, line) to k
    }.sortedWith(compareBy({ it.first.first }, { it.first.second }, { it.first.third }))
    for ((_, gk) in orderedKeys) {
        val ak = gk.substringBeforeLast(":")
        val line = gk.substringAfterLast(":").toInt()
        byAyah.getOrPut(ak) { mutableListOf() }
            .addAll((lineGroups[gk] ?: emptyList()).map { line to it })
    }
    val wordsByAyah = allWords.groupBy { "${it.surah}:${it.verse}" }
        .mapValues { (_, ws) -> ws.sortedBy { it.wordInVerse } }
    return buildMap {
        for ((ak, rectsAll) in byAyah) {
            val words = wordsByAyah[ak] ?: continue
            // One box per printed token, zipped against the layout's own token
            // list. A count mismatch leaves this ayah unboxed rather than
            // guessing and erasing the wrong word in hide mode.
            val masks = pairAyahBoxes(rectsAll, slotsByAyah[ak] ?: emptyList(), words.size)
                ?: continue
            put(ak, words to masks)
        }
    }
}

/** Attach only the orphan ink near each word; never hide a revealed word. */
private fun buildOrphansByWord(
    hide: Boolean,
    orphanInk: List<RectF>,
    wordsAndMasksByAyah: AyahWordsAndMasks,
): Map<String, List<RectF>> {
    if (!hide || orphanInk.isEmpty()) return emptyMap()
    return buildMap {
        for ((ak, pair) in wordsAndMasksByAyah) {
            val (words, masks) = pair
            for (i in words.indices) {
                val wm = masks[i] ?: continue
                val b = wm.body
                val near = orphanInk.filter { o ->
                    !(o.left > b.right + ORPHAN_NEAR_PX || o.right < b.left - ORPHAN_NEAR_PX ||
                        o.top > b.bottom + ORPHAN_NEAR_PX || o.bottom < b.top - ORPHAN_NEAR_PX)
                }
                if (near.isNotEmpty()) {
                    put("${words[i].surah}:${words[i].verse}:${words[i].wordInVerse}", near)
                }
            }
        }
    }
}

private data class WordStyle(
    val fg: Color,
    val bg: Color,
    val tint: Color,
    val tintAlpha: Float,
    val bold: Boolean,
    val strike: Boolean,
    val hidden: Boolean = false,
    val outline: Boolean = false,
)

private val amberColor = Color(0xFFE09112)
// Tajweed guidance colour is on harakat only, never a WRONG verdict.
private val tajweedColor = Color(0xFF6FAFC0)

/**
 * The colour a masked word has to be filled with so the hole is invisible.
 *
 * Hide mode clips the hidden word rects OUT of the page, so those pixels end
 * up showing whatever is UNDER the page rather than the page's own paper. A
 * hardcoded fill cannot be right for both themes, so this samples the page.
 *
 * Two things were measured over the 604 runtime PNGs (murtraja images_1024,
 * which is what AssetPaths.pageUrl fetches): they are palette images whose
 * background is FULLY TRANSPARENT - on page 005, 1,497,455 of 1,695,744 pixels
 * have alpha 0 - and their modal opaque colour is the black ink
 * (0xFF000000), not paper. So "the dominant colour of the bitmap" is ink, and
 * taking it literally would paint the mask black. What the page actually shows
 * as paper is whatever its transparent pixels let through, so:
 *
 *  - if the page paints no paper of its own (the shipped PNGs), the paper IS
 *    the page layer's own background, passed in as [under];
 *  - if it does paint paper (an opaque-render variant of the same images), the
 *    modal sampled colour is that page's paper, and in night mode it is put
 *    through the same inversion the ink filter uses so the fill matches the
 *    page it sits on instead of glowing white in a dark room.
 */
private fun pagePaper(bmp: ImageBitmap, under: Color, night: Boolean, ctx: android.content.Context): Color {
    val grid = 24
    val b = bmp.asAndroidBitmap()
    val px = IntArray(grid * grid)
    var opaque = 0
    var i = 0
    for (gy in 0 until grid) {
        val y = (gy * (b.height - 1)) / (grid - 1)
        for (gx in 0 until grid) {
            val x = (gx * (b.width - 1)) / (grid - 1)
            val p = b.getPixel(x, y)
            px[i++] = p
            if ((p ushr 24) >= 128) opaque++
        }
    }
    if (opaque * 2 <= grid * grid) return under
    // 5 bits per channel: enough to group the paper together while keeping
    // the ink, which is orders of magnitude darker, in its own bucket.
    val hist = HashMap<Int, Int>(256)
    for (p in px) {
        if ((p ushr 24) < 128) continue
        hist[((p ushr 18) and 0x1F shl 10) or ((p ushr 10) and 0x1F shl 5) or ((p ushr 2) and 0x1F)] =
            (hist[((p ushr 18) and 0x1F shl 10) or ((p ushr 10) and 0x1F shl 5) or ((p ushr 2) and 0x1F)] ?: 0) + 1
    }
    val key = hist.maxByOrNull { it.value }?.key ?: return under
    var r = 0
    var g = 0
    var bl = 0
    var n = 0
    for (p in px) {
        if ((p ushr 24) < 128) continue
        val pr = (p ushr 16) and 0xFF
        val pg = (p ushr 8) and 0xFF
        val pb = p and 0xFF
        if (((pr shr 2) shl 10) or ((pg shr 2) shl 5) or (pb shr 2) != key) continue
        r += pr
        g += pg
        bl += pb
        n++
    }
    if (n == 0) return under
    val a = NightPalette.adjustedTextBrightness(
        ReaderPrefs.textBrightness(ctx), ReaderPrefs.backgroundBrightness(ctx),
    )
    fun ch(v: Int) = (if (night) a - v else v).coerceIn(0, 255)
    return Color(ch(r / n), ch(g / n), ch(bl / n))
}

private fun resolveLayer(
    st: WordStatus,
    isCurrent: Boolean,
    isPlayed: Boolean,
    isPlayHead: Boolean,
    inActiveAyah: Boolean,
    isSelected: Boolean,
    // Set when the word holds a verdict that the recitation window no longer
    // covers, which is the normal case for an ayah more than one behind the
    // lock: the engine expires those, the reader's own record does not.
    //
    // It earns the settled wash and nothing more. WRONG deliberately stays
    // gated on the window above: this record is first-verdict-wins, so a word
    // the reciter has since put right would otherwise keep a red it no longer
    // deserves, and a stale red is the one failure this app exists to prevent.
    judged: Boolean = false,
): HighlightLayer = when {
    st == WordStatus.WRONG && inActiveAyah -> HighlightLayer.WRONG
    isCurrent -> HighlightLayer.RECITATION_WORD
    isSelected -> HighlightLayer.SELECTION
    isPlayHead -> HighlightLayer.AUDIO_WORD
    isPlayed -> HighlightLayer.AUDIO
    inActiveAyah -> HighlightLayer.RECITATION_AYAH
    judged && st == WordStatus.CORRECT -> HighlightLayer.RECITATION_AYAH
    else -> HighlightLayer.NONE
}

/**
 * The layer a word paints with, from the two things the reader knows about it:
 * the engine's live paint map (fresh, but pruned to the lock +/- 2) and the
 * reader's own record of the verdicts it has seen this session.
 *
 * The two new branches are both gaps rather than new behaviour. `st == null`
 * used to short-circuit straight to UNSTARTED before [resolveLayer] was ever
 * consulted, so the one word the engine had explicitly placed the reciter on -
 * `currentKey` - was the one word guaranteed never to be highlighted whenever
 * the pruned map had forgotten it, and an ayah the archive could prove was
 * judged went back to looking untouched as soon as the lock passed it.
 */
private fun resolveWordLayer(
    status: WordStatus?,
    isCurrent: Boolean,
    isPlayed: Boolean,
    isPlayHead: Boolean,
    inActiveAyah: Boolean,
    isSelected: Boolean,
    hide: Boolean,
    judgedAyah: Boolean,
): HighlightLayer = when {
    status != null -> resolveLayer(
        status, isCurrent, isPlayed, isPlayHead, inActiveAyah, isSelected, judged = true,
    )
    // The word being spoken right now. Not while hiding: `currentKey` is also
    // published for a lock that was merely anchored or jumped to, and a mask
    // must not be broken by where the reader is looking rather than by what
    // the reciter said.
    isCurrent && !hide -> HighlightLayer.RECITATION_WORD
    // No verdict in hand, but the durable archive holds one for this ayah. Only
    // reachable for a reader rebuilt mid-session, where its own record starts
    // empty while `scopeProgress` does not forget. Both of these stay out of
    // hide mode, which may only ever be opened by this word's own verdict.
    !hide && judgedAyah -> HighlightLayer.RECITATION_AYAH
    else -> HighlightLayer.UNSTARTED
}

private fun resolveWordStyle(
    layer: HighlightLayer,
    st: WordStatus,
    hide: Boolean,
    onSurface: Color,
    background: Color,
    night: Boolean,
    advisory: Advisory? = null,
    advisoryCue: Boolean = false,
    // This word's ayah was judged but its own verdict is not in hand. It only
    // ever selects the settled wash, and only outside hide mode: the archive
    // counts verdicts per ayah, so it can say the ayah was judged and not that
    // THIS word was, and the reader has no proof for anything stronger.
    judgedAyah: Boolean = false,
    accent: Color = accentColor,
    gold: Color = goldColor,
): WordStyle {
    val wrongInk = if (night) wrongColor else onPaper(wrongColor)
    if (hide) {
        // `judgedAyah` is deliberately not read below. An ayah being judged
        // says nothing about any one word in it, so it must never open a mask;
        // only a verdict carried by this word can.
        // Hide mode reveals a word on its OWN verdict, not on where the lock
        // happens to be.
        //
        // It used to reveal through `HighlightLayer.RECITATION_AYAH`, which
        // `resolveLayer` only produces inside the active window. So a word you
        // had recited correctly was masked again the instant the lock moved past
        // its ayah, and the user's report was the honest one: "in hide they
        // remain revealed - that isn't the case".
        //
        // A memoriser reveals a word by reciting it. That fact does not expire
        // because the reader has moved on, so it is keyed on the verdict, which
        // the reader now carries for the whole session - the paint map alone
        // expired each verdict two ayat after the lock passed it, which is the
        // mask re-appearing the user reported.
        // UNKNOWN and SKIPPED are the absence of a verdict and stay masked:
        // revealing those would show the answer without being asked for it.
        when (st) {
            WordStatus.CORRECT ->
                return WordStyle(onSurface, Color.Transparent, Color.Transparent,
                    0f, false, false)
            WordStatus.WRONG ->
                return WordStyle(wrongInk, Color.Transparent, wrongInk, 0.6f, true, false)
            else -> Unit
        }
        // Every layer below is a POSITION, not a verdict: where the lock is,
        // where the play-head is, what the reader selected, which ayah is
        // active. A position must never open a mask. The standing word is the
        // very word the reciter has NOT said yet, so painting it in blue
        // printed the answer the mode exists to withhold; the play-head and
        // the selection did the same for whichever word they sat on.
        //
        // The amber outline on RECITATION_AYAH went with them: it traced the
        // box of every hidden word, so the mask was invisible but the word
        // boundaries were not - the shape of the answer, if not its letters.
        return when (layer) {
            // A verdict, so a reveal. The WordStatus arms above return first,
            // so this is unreachable today; it is kept so that a future layer
            // cannot make a wrong word vanish.
            HighlightLayer.WRONG -> WordStyle(wrongInk, Color.Transparent, wrongInk, 0.6f, true, false)
            HighlightLayer.AUDIO_WORD,
            HighlightLayer.AUDIO,
            HighlightLayer.RECITATION_WORD,
            HighlightLayer.SELECTION,
            HighlightLayer.RECITATION_AYAH,
            HighlightLayer.NONE,
            HighlightLayer.UNSTARTED,
            -> WordStyle(background, Color.Transparent, Color.Transparent, 0f, false, false, hidden = true)
        }
    }
    return when (layer) {
        // Positional highlights keep the glyph in the page's own ink and show
        // the state in the wash/outline. Painting the glyph itself gold or teal
        // works on black and disappears on the cream day page (gold #D9B36B on
        // parchment is about 1.5:1), which is why the same word looked coloured
        // at night and plain by day.
        //
        // The standing word gets an OUTLINE, not just a wash. On the image page
        // a fill is drawn over the bitmap glyphs, so raising its alpha to make
        // it noticeable also dims the word; a 2dp accent box is unmistakable
        // and leaves the letters untouched in both themes.
        HighlightLayer.AUDIO_WORD -> WordStyle(onSurface, gold.copy(alpha = 0.22f), gold, 0.55f, true, false, outline = true)
        HighlightLayer.AUDIO -> WordStyle(onSurface, gold.copy(alpha = 0.14f), gold, 0.16f, false, false)
        HighlightLayer.WRONG -> WordStyle(wrongInk, wrongColor.copy(alpha = 0.25f), wrongColor, 0.45f, true, false)
        HighlightLayer.RECITATION_WORD -> WordStyle(onSurface, accent.copy(alpha = 0.22f), accent, 0.92f, true, false, outline = true)
        HighlightLayer.SELECTION -> WordStyle(onSurface, accent.copy(alpha = 0.22f), accent, 0.45f, true, false)
        // SKIPPED means "no evidence for this word" - the reciter has not got
        // to it, or the audio window has moved past it. It is the ABSENCE of a
        // judgement, and it used to paint wrongColor with a strikethrough: a
        // red wall over ayah the reciter had not even started, which reads as
        // "you got this wrong" and is the opposite of the truth. Red is now
        // reserved for a real WRONG verdict, which resolveLayer only produces
        // for WordStatus.WRONG. No evidence is simply muted.
        HighlightLayer.RECITATION_AYAH ->
            if (judgedAyah) WordStyle(
                // Judged in the archive, detail not in hand: the settled wash a
                // decided word gets, and deliberately not more. No amber (that
                // is the advisory mark, and there is no note here) and no red -
                // an accusation needs this word's own verdict, which is exactly
                // what is missing.
                onSurface, accent.copy(alpha = 0.10f), accent, 0.10f, false, false,
            )
            else if (st == WordStatus.SKIPPED || st == WordStatus.UNKNOWN) WordStyle(
                onSurface.copy(alpha = 0.45f),
                // The advisory mark: an amber wash on a word the engine flagged
                // it could not judge. NEVER on hide-mode words - that would leak
                // which word the app suspects. It never sits under WRONG or
                // CORRECT, because a verdict already settled that word.
                if (advisoryCue && advisory != null) amberColor.copy(alpha = 0.12f) else Color.Transparent,
                if (advisoryCue && advisory != null) amberColor else Color.Transparent,
                if (advisoryCue && advisory != null) 0.12f else 0f,
                false,
                false,
            )
            else WordStyle(onSurface, accent.copy(alpha = 0.10f), accent, 0.10f, false, false)
        HighlightLayer.NONE,
        HighlightLayer.UNSTARTED,
        -> WordStyle(onSurface, Color.Transparent, Color.Transparent, 0f, false, false)
    }
}

private fun fmtClock(ms: Int): String {
    if (ms <= 0) return "0:00"
    val s = ms / 1000
    return f("%d:%02d", s / 60, s % 60)
}

private fun speedLabel(percent: Int): String {
    val v = percent / 100f
    return if (v == v.toInt().toFloat()) "${v.toInt()}×" else "$v×"
}

/**
 * The transport that replaces the recite bar while reference audio is up.
 * Prev/next walk surahs (wrapping the cache on disk or the stream), the
 * slider scrubs, the chip cycles the saved speed, and the thin row under it
 * reports the background offline save honestly rather than silently failing.
 */
@Composable
fun ReferencePlayerBar(
    loading: Boolean,
    paused: Boolean,
    posMs: Int,
    durMs: Int,
    speedPercent: Int,
    cacheProgress: Float?,
    cacheNote: String?,
    onPlayPause: () -> Unit,
    onSeek: (Int) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onCycleSpeed: () -> Unit,
    onDismissNote: () -> Unit,
) {
    var scrub by remember { mutableStateOf<Float?>(null) }
    val shownPos = scrub?.toInt() ?: posMs
    Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrev, enabled = !loading, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.SkipPrevious, "Previous surah", tint = MaterialTheme.colorScheme.onSurface)
            }
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            } else {
                IconButton(onClick = onPlayPause, modifier = Modifier.size(48.dp)) {
                    Icon(
                        if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        if (paused) "Resume" else "Pause",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            IconButton(onClick = onNext, enabled = !loading, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Filled.SkipNext, "Next surah", tint = MaterialTheme.colorScheme.onSurface)
            }
            Text(
                fmtClock(shownPos),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                modifier = Modifier.padding(start = 2.dp),
            )
            Slider(
                value = if (durMs > 0) scrub ?: posMs.toFloat() else 0f,
                onValueChange = { scrub = it },
                onValueChangeFinished = {
                    scrub?.let { onSeek(it.toInt()) }
                    scrub = null
                },
                enabled = durMs > 0,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Text(fmtClock(durMs), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f))
            Spacer(Modifier.width(6.dp))
            Surface(
                shape = Pill,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                modifier = Modifier.clickable(onClick = onCycleSpeed).heightIn(min = 48.dp),
            ) {
                Text(
                    speedLabel(speedPercent),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        if (cacheProgress != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 6.dp, top = 2.dp, bottom = 2.dp),
            ) {
                CircularProgressIndicator(
                    progress = { cacheProgress },
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.5.dp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "Saving this surah for replay (${(cacheProgress * 100).toInt()}%)",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                )
            }
        } else if (cacheNote != null) {
            Text(
                cacheNote,
                fontSize = 11.sp,
                color = wrongColor.copy(alpha = 0.85f),
                modifier = Modifier
                    .padding(start = 6.dp, top = 2.dp, bottom = 2.dp)
                    .clickable(onClick = onDismissNote),
            )
        }
    }
}

@Composable
fun MushafPageView(
    page: MushafPage,
    statusMap: Map<String, WordStatus>,
    hide: Boolean,
    currentKey: String?,
    active: Boolean,
    activeVerse: Int?,
    playOrder: Map<String, Int>,
    playHead: Int,
    onAnchorAyah: (Int, Int) -> Unit = { _, _ -> },
    onSelectAyah: (Int, Int) -> Unit = { _, _ -> },
    onToggleSelectAyah: (Int, Int) -> Unit = { _, _ -> },
    selectionOpen: Boolean = false,
    selectedAyah: String? = null,
    activeWindow: List<Int> = emptyList(),
    scopeSurah: Int = 1,
    advisories: Map<String, Advisory> = emptyMap(),
    // Verdicts the reader has seen this session (see [EarnedVerdicts], passed as
    // its map) and the archive-backed per-ayah verdict counts. Both are consulted
    // only to fill a gap the pruned paint map has left; the live map always wins.
    // `earnedVersion` is a separate argument because the map is one instance for
    // the whole session and cannot be compared to detect a change.
    earned: Map<String, WordStatus> = emptyMap(),
    earnedVersion: Int = 0,
    judgedAyahs: Map<Int, ScopeAyah> = emptyMap(),
    night: Boolean = false,
    pageInk: Color = Color(0xFF505050),
    mat: Color = Color(0xFFF4EAD3),
    accent: Color = accentColor,
    gold: Color = goldColor,
    chromeVisible: Boolean = true,
    onTapChrome: () -> Unit = {},
    playActive: Boolean = false,
    onSeekAyah: (Int, Int) -> Unit = { _, _ -> },
) {
    val ctx = LocalContext.current
    val haptics = LocalHapticFeedback.current
    // Database file IO and SQLite queries belong on IO, never in composition.
    // A failed load is an empty geometry result: the printed page remains
    // readable and hide mode must not guess at word positions.
    val lineGroupsState by produceState<Map<String, List<RectF>>?>(initialValue = null, page.page) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                GlyphCoords.ensure(ctx)
                GlyphCoords.lineGroups(page.page)
            }.getOrElse { emptyMap<String, List<RectF>>() }
        }
    }
    val lineGroups = lineGroupsState ?: emptyMap()
    var loadFailed by remember(page.page) { mutableStateOf(false) }
    val bmpState by produceState<ImageBitmap?>(initialValue = PageImageCache.get(page.page), page.page) {
        if (value == null && !loadFailed) {
            value = withContext(Dispatchers.IO) {
                try {
                    // Pages live in the shared folder (or are bundled); both
                    // are reached through AssetPaths so the APK stays small.
                    val f = com.iqra.quran.data.AssetPaths.pageFile(ctx, page.page)
                    val bmp = if (f.isFile) {
                        BitmapFactory.decodeFile(f.absolutePath)
                    } else {
                        ctx.assets.open(f("pages/%03d.png", page.page)).use { BitmapFactory.decodeStream(it) }
                    }
                    bmp?.asImageBitmap()?.also { PageImageCache.put(page.page, it) }
                } catch (e: Exception) { null }
            }
            if (value == null) loadFailed = true
        }
    }
    val bmp: ImageBitmap? = bmpState
    if (bmp == null) {
        if (loadFailed) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 56.dp),
        ) {
            for (line in page.lines) {
                when (line.type) {
                    "surah-header" -> SurahHeader(line.text ?: "", gold = gold)
                    "basmala" -> Basmala(gold = gold)
                    "text" -> LineText(line.words ?: emptyList(), statusMap, hide, currentKey, active, activeVerse, playOrder, playHead, selectedAyah, activeWindow, scopeSurah, advisories, earned, judgedAyahs, night = night, accent = accent, gold = gold)
                }
            }
        }
        } else {
            Box(
                Modifier.fillMaxSize().background(PAGE_MASK),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = gold)
            }
        }
        return
    }

    val allWords = remember(page.page) { page.lines.flatMap { it.words ?: emptyList() } }
    val cs = MaterialTheme.colorScheme
    // Colour a masked word has to be filled with, sampled from the page itself
    // so it is right for all 604 pages and both themes.
    val paper = remember(page.page, bmp, night, cs.background) {
        pagePaper(bmp, cs.background, night, ctx)
    }

    // Page-only geometry is deterministic and verdict-independent. Build it on
    // IO once per page, rather than re-pairing every box on each engine tick.
    val wordsAndMasksState by produceState<AyahWordsAndMasks?>(initialValue = null, lineGroupsState, allWords) {
        value = withContext(Dispatchers.IO) {
            val groups = lineGroupsState
            if (groups == null) emptyMap()
            else runCatching { buildWordsAndMasks(allWords, groups) }
                .getOrElse { emptyMap<String, Pair<List<MushafWord>, List<WordMask?>>>() }
        }
    }
    val wordsAndMasksByAyah = wordsAndMasksState ?: emptyMap()

    // Orphan ink is the most expensive hide-mode analysis: it walks the full
    // page bitmap. Keep it off the UI thread and recompute only when the page,
    // bitmap, hide setting, or glyph geometry actually changes.
    val orphanInk by produceState<List<RectF>>(emptyList(), page.page, hide, bmp, lineGroupsState) {
        value = withContext(Dispatchers.IO) {
            val bitmap = bmp
            val groups = lineGroupsState
            if (hide && bitmap != null && groups != null) {
                runCatching { pageOrphanInk(bitmap, groups.values.flatten()) }
                    .getOrElse { emptyList<RectF>() }
            } else {
                emptyList()
            }
        }
    }
    val orphansByWord by produceState<Map<String, List<RectF>>>(
        emptyMap(), page.page, hide, orphanInk, wordsAndMasksState,
    ) {
        value = withContext(Dispatchers.IO) {
            runCatching { buildOrphansByWord(hide, orphanInk, wordsAndMasksState ?: emptyMap()) }
                .getOrElse { emptyMap<String, List<RectF>>() }
        }
    }
    val draws = remember(
        page.page, statusMap, advisories, currentKey, playOrder, playHead, activeVerse, hide, selectedAyah, activeWindow, scopeSurah,
        wordsAndMasksByAyah, orphansByWord,
        // earnedVersion rather than earned: the map is the same object for the
        // whole session and would compare equal to itself, so the draw list
        // would never rebuild when a new verdict arrives.
        earned, earnedVersion, judgedAyahs,
    ) {
        buildList {
            val items = ArrayList<Pair<String, MaskedWord>>()
            for ((ak, pair) in wordsAndMasksByAyah) {
                val (words, masks) = pair
                for (i in words.indices) {
                    // Null only if a word ended up with no token at all, which
                    // the count branches rule out; keep the guard so an
                    // unboxed word leaks rather than being drawn with a
                    // neighbour's box.
                    val wm = masks[i] ?: continue
                    val rect = wm.body
                    val w = words[i]
                    val key = "${w.surah}:${w.verse}:${w.wordInVerse}"
                    // The live map first, the reader's own record only to fill
                    // what it has expired. Never the other way round: the live
                    // map is the one that knows a word is being re-judged now.
                    val st = statusMap[key] ?: earned[key]
                    val isCur = key == currentKey
                    val gi = playOrder[key]
                    val isPlayed = gi != null && gi <= playHead
                    val isPlayHead = gi != null && gi == playHead
                    // The wash compares the standing scope's surah too:
                    // ayah numbers repeat in every surah, and on a page
                    // holding three surahs the unqualified compare lit the
                    // neighbouring surahs' ayat in sync with the lock.
                    // key is "$surah:$verse:$word"; a scope-qualified
                    // compare on it is exact and needs no member read.
                    val inScope = key.startsWith("$scopeSurah:")
                    val inActive = if (activeWindow.isEmpty()) activeVerse != null && w.verse == activeVerse else activeWindow.contains(w.verse)
                    val layer = resolveWordLayer(
                        st, isCur, isPlayed, isPlayHead, inActive && inScope, key == selectedAyah,
                        hide, inScope && judgedAyahs[w.verse].judged(),
                    )
                    val style = resolveWordStyle(
                        layer, st ?: WordStatus.SKIPPED, hide, cs.onSurface, cs.background, night,
                        advisory = advisories[key],
                        advisoryCue = !hide && ReaderPrefs.advisoryDisplay(ctx) == ReaderPrefs.AdvisoryDisplay.IN_FLOW,
                        judgedAyah = st == null && !hide && inScope && judgedAyahs[w.verse].judged(),
                        accent = accent,
                        gold = gold,
                    )
                    items.add(key to MaskedWord(rect, style, wm.marks))
                }
            }
            // A word the app shows as recited keeps its ink: the orphan ink
            // near it is not this word's, and taking it would damage a word
            // the reciter got right.
            val revealed = items.filter { !it.second.style.hidden }.map { it.second.rect }
            for ((key, it) in items) {
                add(WordDraw(it.rect, it.style, maskRectOf(it.rect, it.marks, orphansByWord[key].orEmpty(), revealed)))
            }
        }
    }

    // The page is a sheet on a desk, not ink floating on more paper: the desk
    // sits a shade under the sheet, which is what makes the edge visible at
    // all. Before this the whole reader was one flat warm field - the page's
    // margins and the space around it were the same colour, so there was no
    // page boundary to see, only the side lines.
    val desk = remember(mat, night) {
        if (night) lerp(mat, Color.Black, 0.45f)
        else lerp(mat, Color(0xFFB9A98A), 0.45f)
    }
    val edgeInk = if (night) Color.White else Color.Black
    val sheetShape = RoundedCornerShape(2.dp)
    Box(Modifier.fillMaxSize().background(desk)) {
        BoxWithConstraints(
            Modifier.align(Alignment.Center).fillMaxSize().padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            val pageW = minOf(maxWidth, maxHeight * 1024f / 1656f)
            val imgH = pageW * 1656f / 1024f
                // The sheet's edge. The two sides mean two different things:
                //  - the OUTER edge is the cut edge of the paper stack: a lit
                //    sliver and its hairline;
                //  - the GUTTER edge is where the page rolls into the binding:
                //    a soft shadow fading in, plus the 1px fold that marks the
                //    half of the spread (QuranPageLayout.updateView).
                // A rectangle around the page would close the gutter, which is
                // why the reference draws one side only; drawing both sides
                // with the right treatment keeps the book read while giving
                // the page a real edge at the head and foot too.
                val isLeftHalf = page.page % 2 == 0
                val fold = NightPalette.foldColor(night)
                Box(
                    Modifier.width(pageW).height(imgH)
                        .shadow(elevation = 8.dp, shape = sheetShape, clip = false)
                        .clip(sheetShape)
                        .drawBehind {
                            val w = size.width
                            val h = size.height
                            val line = 1.dp.toPx()
                            val band = 14.dp.toPx()
                            val stack = 2.5.dp.toPx()
                            // The sheet itself: the reader's own paper.
                            drawRect(mat)
                            // Gutter: shadow fading away from the binding.
                            val gutterLeft = !isLeftHalf
                            val gx = if (gutterLeft) 0f else w - band
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    0f to edgeInk.copy(alpha = if (night) 0.34f else 0.12f),
                                    0.5f to edgeInk.copy(alpha = if (night) 0.10f else 0.035f),
                                    1f to Color.Transparent,
                                    startX = gx,
                                    endX = gx + band,
                                ),
                                topLeft = androidx.compose.ui.geometry.Offset(gx, 0f),
                                size = androidx.compose.ui.geometry.Size(band, h),
                            )
                            drawRect(
                                color = fold,
                                topLeft = androidx.compose.ui.geometry.Offset(if (gutterLeft) 0f else w - line, 0f),
                                size = androidx.compose.ui.geometry.Size(line, h),
                            )
                            // Outer: the cut edge of the stack.
                            drawRect(
                                color = Color.White.copy(alpha = if (night) 0.06f else 0.65f),
                                topLeft = androidx.compose.ui.geometry.Offset(if (isLeftHalf) 0f else w - stack, 0f),
                                size = androidx.compose.ui.geometry.Size(stack, h),
                            )
                            drawRect(
                                color = edgeInk.copy(alpha = if (night) 0.22f else 0.20f),
                                topLeft = androidx.compose.ui.geometry.Offset(if (isLeftHalf) 0f else w - line, 0f),
                                size = androidx.compose.ui.geometry.Size(line, h),
                            )
                            // Head and foot: the sheet ends instead of fading
                            // into the desk.
                            drawRect(
                                color = edgeInk.copy(alpha = if (night) 0.16f else 0.10f),
                                topLeft = androidx.compose.ui.geometry.Offset(0f, 0f),
                                size = androidx.compose.ui.geometry.Size(w, line),
                            )
                            drawRect(
                                color = edgeInk.copy(alpha = if (night) 0.16f else 0.10f),
                                topLeft = androidx.compose.ui.geometry.Offset(0f, h - line),
                                size = androidx.compose.ui.geometry.Size(w, line),
                            )
                        }
                        .pointerInput(page.page, lineGroups) {
                            fun hit(px: Float, py: Float): Pair<Int, Int>? {
                                val w = size.width.toFloat()
                                val h = size.height.toFloat()
                                if (w <= 0f || h <= 0f) return null
                                val gx = px / w * 1024f
                                val gy = py / h * 1656f
                                for ((groupKey, rects) in lineGroups) {
                                    for (r in rects) {
                                        if (gx in r.left..r.right && gy in r.top..r.bottom) {
                                            val pp = groupKey.split(":")
                                            return pp[0].toInt() to pp[1].toInt()
                                        }
                                    }
                                }
                                return null
                            }
                            // Gesture map - one meaning per gesture, no overlap:
                            //   single tap  -> toggle the chrome; on an ayah it
                            //                  collapses an open selection to that
                            //                  ayah, and while the reference
                            //                  audio is up it seeks there instead
                            //   long press  -> select that ayah / extend a range
                            //   double tap  -> pull the recitation lock to that ayah
                            detectTapGestures(
                                onTap = { offset ->
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    // The modes are state, so the branches never
                                    // fight over one gesture: an open selection
                                    // captures the tap first, then active audio.
                                    val tapped = hit(offset.x, offset.y)
                                    if (tapped != null && selectionOpen) {
                                        onSelectAyah(tapped.first, tapped.second)
                                    } else if (tapped != null && playActive) {
                                        onSeekAyah(tapped.first, tapped.second)
                                    } else {
                                        onTapChrome()
                                    }
                                },
                                onLongPress = { offset ->
                                    hit(offset.x, offset.y)?.let { (s, a) ->
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        // Long-press SELECTS and extends a range.
                                        // Moving the lock is a double-tap now, so
                                        // the two gestures stop competing.
                                        onToggleSelectAyah(s, a)
                                    }
                                },
                                onDoubleTap = { offset ->
                                    hit(offset.x, offset.y)?.let { (s, a) ->
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onAnchorAyah(s, a)
                                    }
                                },
                            )
                        },
                ) {
                Canvas(Modifier.fillMaxSize()) {
                    val sx = size.width / 1024f
                    val sy = size.height / 1656f
                    // Hide mode: like quran_android's HighlightingImageView, the
                    // page is drawn ONCE with every hidden word rect clipped
                    // OUT, so the ink is genuinely gone rather than covered -
                    // which is why the holes then have to be repainted with the
                    // page's own paper below. Ayah markers, surah headers and
                    // the ۞/۩ ornaments are not word rects, so they stay
                    // printed as indicators.
                    val dst = IntSize(size.width.toInt(), size.height.toInt())
                    // quran_android applies a single ColorMatrixColorFilter to the
                    // page: out = adjusted - in per channel, alpha preserved.
                    // High filter quality matters because the default is a
                    // bilinear downscale, which visibly softens the glyphs.
                    val inkF = if (night) {
                        val a = NightPalette.adjustedTextBrightness(
                            ReaderPrefs.textBrightness(ctx), ReaderPrefs.backgroundBrightness(ctx))
                        ColorFilter.colorMatrix(ColorMatrix(
                            floatArrayOf(
                                -1f, 0f, 0f, 0f, a.toFloat(),
                                0f, -1f, 0f, 0f, a.toFloat(),
                                0f, 0f, -1f, 0f, a.toFloat(),
                                0f, 0f, 0f, 1f, 0f,
                            )
                        ))
                    } else null
                    if (hide) {
                        // The Difference clip removes the page from every hidden
                        // word rect, so those pixels are left showing whatever
                        // is UNDER the page - which is the window colour, not
                        // this page's paper, and in day mode that left a cream
                        // rectangle the exact shape of every masked word. Paint
                        // the page's own paper into each hole FIRST, outside the
                        // clip, and the mask becomes invisible. Per rect rather
                        // than one full-page fill because the page chrome the
                        // Modifier's drawBehind laid down (the 1dp fold line and
                        // the side border) lives in the page margins and has
                        // to stay visible.
                        // The mask is the word's own box OUTSET by
                        // HIDDEN_OUTSET_PX, together with every mark the DB
                        // split off from it (see maskRectOf). The outset alone
                        // was not enough: over the whole DB, 96% of the marks
                        // overhang their word by more than 3px and the worst
                        // overhang is 42px, so a hidden word still showed the
                        // strokes above it - the specks. The fill and the clip
                        // must use the same rect, or the fill no longer matches
                        // its own hole.
                        for (d in draws) {
                            if (!d.style.hidden) continue
                            val r = d.mask
                            drawRect(
                                color = paper,
                                topLeft = Offset(r.left * sx, r.top * sy),
                                size = Size(r.width() * sx, r.height() * sy),
                            )
                        }
                        // Then the page itself, minus the holes, then overlays
                        // unclipped below. Markers, headers and the ۞/۩ are not
                        // word rects, so they stay printed.
                        withTransform({
                            for (d in draws) {
                                if (!d.style.hidden) continue
                                val r = d.mask
                                clipRect(
                                    r.left * sx,
                                    r.top * sy,
                                    r.right * sx,
                                    r.bottom * sy,
                                    ClipOp.Difference,
                                )
                            }
                        }) {
                            drawImage(bmp, dstSize = dst, filterQuality = FilterQuality.High, colorFilter = inkF)
                        }
                    } else {
                        drawImage(bmp, dstSize = dst, filterQuality = FilterQuality.High, colorFilter = inkF)
                    }
                    for (d in draws) {
                        val hasTint = d.style.tintAlpha > 0f
                        // An outlined style wants both: a quiet wash to lift the
                        // word off its neighbours and a crisp box that survives
                        // the page's own ink. A fill alone covers the glyphs.
                        val wash = d.style.outline && d.style.bg.alpha > 0f
                        if (!hasTint && !wash) continue
                        val off = Offset(d.rect.left * sx, d.rect.top * sy)
                        val sz = Size(d.rect.width() * sx, d.rect.height() * sy)
                        if (wash) drawRect(d.style.bg, off, sz)
                        if (hasTint) {
                            if (d.style.outline) {
                                drawRect(d.style.tint, off, sz, alpha = d.style.tintAlpha, style = Stroke(width = 2.dp.toPx()))
                            } else {
                                drawRect(d.style.tint, off, sz, alpha = d.style.tintAlpha)
                            }
                        }
                    }
                    // The play-head word is already painted by the loop above:
                    // resolveLayer gives it HighlightLayer.AUDIO_WORD, which
                    // resolveWordStyle tints gold at 0.55 with an outline in
                    // both themes. The old drawPlayHeadWord() added a second,
                    // un-clipped gold rect at 0.55 on top of that, and it could
                    // never fire anyway: it looked the boxes up as
                    // "s:q:${w.line}" while w.line is a 0-based text ordinal
                    // and lineGroups is keyed by the DB's printed line_number
                    // (min 1, no 0 rows), so the lookup missed on every page.
                    // Any replacement has to read from `draws`, which carries
                    // the corrected pairing, not from lineGroups, which would
                    // reintroduce the box sequence this file just fixed.
                }
            }
        }
    }
    val juzNum = remember(page.page) {
        val starts = com.iqra.quran.data.QuranData.JUZ_START_PAGES
        val idx = starts.indexOfFirst { it > page.page }
        if (idx == -1) 30 else idx
    }
    Box(
        Modifier.fillMaxSize(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color.Black.copy(alpha = 0.55f),
            contentColor = Color.White,
            modifier = Modifier.padding(bottom = 72.dp),
        ) {
            Text(
                "Page ${page.page} · Juz $juzNum",
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                fontSize = 11.sp,
                color = Color.White.copy(alpha = 0.9f),
            )
        }
    }
}

@Composable
fun LineText(
    words: List<MushafWord>,
    statusMap: Map<String, WordStatus>,
    hide: Boolean,
    currentKey: String?,
    active: Boolean,
    activeVerse: Int?,
    playOrder: Map<String, Int> = emptyMap(),
    playHead: Int = -1,
    selectedAyah: String? = null,
    activeWindow: List<Int> = emptyList(),
    scopeSurah: Int = 1,
    advisories: Map<String, Advisory> = emptyMap(),
    // Same two sources the page draw uses. This renderer has to agree with it:
    // it exists only when a page bitmap will not load, and a reader who gets
    // one page with the old colouring and the next with the new one would read
    // that as the engine changing its mind.
    earned: Map<String, WordStatus> = emptyMap(),
    judgedAyahs: Map<Int, ScopeAyah> = emptyMap(),
    night: Boolean = false,
    accent: Color = accentColor,
    gold: Color = goldColor,
) {
    if (words.isEmpty()) return
    // This is the only renderer where the app draws the mushaf text itself, so
    // it is the one place the user's text-size setting really lands - the
    // normal path is a page bitmap that cannot be scaled. lineHeight scales with
    // the glyph size because at 23/38 the leading is what makes the mushaf's
    // own line rhythm; hold it fixed and larger text collides with the row above.
    val scale = ReaderPrefs.fontScale(LocalContext.current)
    val roundelVerses = words.filter { it.isVerseEnd }.map { it.verse }
    val inlineContent = roundelVerses.associate { v ->
        "rdl_$v" to InlineTextContent(
            Placeholder((20 * scale).sp, (20 * scale).sp, PlaceholderVerticalAlign.Center),
        ) { VerseRoundel(v, gold) }
    }
    val builder = AnnotatedString.Builder()
    words.forEachIndexed { i, w ->
        val key = "${w.surah}:${w.verse}:${w.wordInVerse}"
        val st = statusMap[key] ?: earned[key]
        val isCur = key == currentKey
        val inScope = key.startsWith("$scopeSurah:")
        val inActiveAyah = inScope && if (activeWindow.isEmpty()) activeVerse != null && w.verse == activeVerse else activeWindow.contains(w.verse)
        val gi = playOrder[key]
        val isPlayed = gi != null && gi <= playHead
        val isPlayHead = gi != null && gi == playHead
        val cs = MaterialTheme.colorScheme
        val layer = resolveWordLayer(
            st, isCur, isPlayed, isPlayHead, inActiveAyah, "${w.surah}:${w.verse}" == selectedAyah,
            hide, inScope && judgedAyahs[w.verse].judged(),
        )
        val style = resolveWordStyle(
            layer, st ?: WordStatus.SKIPPED, hide, cs.onSurface, cs.background, night,
            advisory = advisories[key],
            advisoryCue = !hide && ReaderPrefs.advisoryDisplay(LocalContext.current) == ReaderPrefs.AdvisoryDisplay.IN_FLOW,
            judgedAyah = st == null && !hide && inScope && judgedAyahs[w.verse].judged(),
            accent = accent,
            gold = gold,
        )
        builder.pushStyle(
            SpanStyle(
                // This fallback renders over the reader's tiled paper gradient
                // (Reader's matBrush), NOT over colorScheme.background, so
                // painting a hidden word in `background` left a cream block
                // that stayed faintly legible. style.fg is only ever used for
                // the glyphs, and hidden means no glyphs: keep the word's slot
                // so the line stays justified and the word keeps its place in
                // the recitation order, but draw it transparent.
                color = if (style.hidden) Color.Transparent else style.fg,
                background = style.bg,
                fontWeight = if (style.bold) FontWeight.SemiBold else FontWeight.Normal,
                textDecoration = if (style.strike) TextDecoration.LineThrough else null,
            ),
        )
        builder.append(w.text)
        builder.pop()
        if (w.isVerseEnd) {
            builder.append(" ")
            builder.appendInlineContent("rdl_${w.verse}", " ")
        }
        if (i < words.lastIndex) builder.append(" ")
    }
    Text(
        builder.toAnnotatedString(),
        fontFamily = quranFont,
        fontSize = (23 * scale).sp,
        lineHeight = (38 * scale).sp,
        textAlign = TextAlign.Justify,
        modifier = Modifier.fillMaxWidth(),
        inlineContent = inlineContent,
    )
}

@Composable
fun VerseRoundel(number: Int, gold: Color = goldColor) {
    Box(
        Modifier.padding(horizontal = 4.dp).size(26.dp)
            .border(1.5.dp, gold, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text("$number", fontSize = 12.sp, color = gold, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun SurahHeader(text: String, gold: Color = goldColor) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("﷽", fontSize = 26.sp, color = gold)
        Spacer(Modifier.height(4.dp))
        Text(
            text,
            fontSize = 22.sp,
            fontFamily = quranFont,
            fontWeight = FontWeight.Bold,
            color = gold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(3.dp))
        Box(Modifier.fillMaxWidth(0.6f).height(1.5.dp).background(gold))
    }
}

@Composable
fun Basmala(gold: Color = goldColor) {
    Text(
        "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ",
        fontSize = 22.sp,
        fontFamily = quranFont,
        color = gold,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}
