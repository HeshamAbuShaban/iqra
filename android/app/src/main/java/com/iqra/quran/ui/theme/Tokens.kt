package com.iqra.quran.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import com.iqra.quran.R
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/**
 * The app's design tokens, in one place.
 *
 * WHY THIS FILE EXISTS
 * --------------------
 * The tokens used to live as top-level `val`s inside a 2,865-line MainActivity,
 * and three colour systems had grown alongside them:
 *
 *   1. `darkMushafScheme()`  - the app-wide scheme, always dark
 *   2. `lightReaderScheme()` - a separate light scheme for the reader only
 *   3. twenty literals local to LiveMode.kt
 *
 * So the recitation screen was violet and cyan while the rest of the app was teal
 * and gold, and the same five word statuses were rendered from five different
 * literals in two files. Nothing about that looked like a deliberate choice,
 * because it was not one.
 *
 * The palette itself is not new. Teal and gold on near-black was already the app
 * - `accentColor` and `goldColor` - and it is the register the subject belongs to:
 * illuminated manuscript, gold leaf on a dark ground, a colour of night. The fix
 * was never a better colour. It was one colour.
 *
 * Themes are described declaratively and resolved by [iqraTheme], so a theme is a
 * value that can be chosen in Settings and previewed rather than a constant that
 * has to be recompiled to change.
 */

/**
 * The named themes a user can pick. Order is the order they appear in Settings.
 * The names are resource ids: the theme row is user-facing and the app speaks
 * two languages. The id is the storage contract (ReaderPrefs.themeId); the
 * enum name is never shown.
 */
enum class IqraTheme(val id: Int, val labelRes: Int, val blurbRes: Int) {
    /** Teal and gold on near-black. The original identity, and the default. */
    NightGarden(0, R.string.theme_night_garden, R.string.theme_night_garden_blurb),

    /** Cooler and quieter: the same light, further away. */
    InkAndSilver(1, R.string.theme_ink_silver, R.string.theme_ink_silver_blurb),

    /** Warmer, more parchment. Gentler contrast for evening reading. */
    Parchment(2, R.string.theme_parchment, R.string.theme_parchment_blurb),

    /** Highest contrast. For bright light or a screen you are squinting at. */
    HighContrast(3, R.string.theme_high_contrast, R.string.theme_high_contrast_blurb),

    /** Fancy light: warm ivory paper, ink, teal, gold; no glare. */
    FancyLight(4, R.string.theme_fancy_light, R.string.theme_fancy_light_blurb),
    ;

    companion object {
        fun from(id: Int): IqraTheme = entries.firstOrNull { it.id == id } ?: NightGarden
    }
}

/**
 * Everything that can change with the theme.
 *
 * Kept as one flat set of plain values rather than as a Material `ColorScheme`,
 * because two thirds of the interface - the charts, the horizon, the word colours -
 * are drawn on a `Canvas` and never consult `MaterialTheme` at all. A scheme that
 * only carried scheme colours would have left every hand-drawn surface unable to
 * follow the theme.
 */
data class IqraColors(
    /** The page itself. The darkest thing in the app. */
    val ground: Color,
    /** A panel sitting on the ground. One step up. */
    val surface: Color,
    /** A panel sitting on a panel. */
    val surfaceHigh: Color,
    /** A hairline. Must stay subtle; a bright divider is a drawn box. */
    val hairline: Color,

    /** The single accent. Used for progress, focus and the word "you". */
    val accent: Color,
    /** A dimmer form of [accent], for fills behind accent text. */
    val accentSoft: Color,
    /** The second accent: gold. Scripture, marks, illumination. */
    val gold: Color,
    /** A brighter gold, for the lit edge of something. */
    val goldBright: Color,

    /** Primary text. */
    val ink: Color,
    /** Secondary text: labels, units, captions. */
    val inkMuted: Color,
    /** Tertiary: axis ticks, disabled affordances. */
    val inkFaint: Color,

    /** A word was heard and matched. */
    val wordGood: Color,
    /** A word was heard and was wrong. */
    val wordBad: Color,
    /** The model declined to judge. Never counted against the reciter. */
    val wordUnknown: Color,
    /** The word being recited right now. */
    val wordCurrent: Color,

    /** Chart line 1 - accuracy. */
    val series1: Color,
    /** Chart line 2 - pace. */
    val series2: Color,
    /** A good thing in a chart. */
    val chartGood: Color,
    /** A bad thing in a chart. */
    val chartBad: Color,
    /** The empty half of a heatmap cell. */
    val chartEmpty: Color,
) {
    /**
     * Whether this palette is a light page. `iqraScheme` needs this to choose
     * Material's light or dark defaults for every role it does not set; a
     * palette called "light" that still resolved those from the dark scheme
     * left purple M3 defaults and dark-theme ripples on an ivory screen.
     */
    val isLight: Boolean get() = ground.luminance() > 0.5f
}

/**
 * Shapes. Every corner in the app comes from here.
 *
 * These are `Shape`s and not bare radii, because that is what every call site
 * actually wants - a `RoundedCornerShape`, not a `Dp` it has to wrap itself.
 * The first version of this object held Dp values, mirroring the old
 * `CardRadius = RoundedCornerShape(16.dp)` / `Pill = RoundedCornerShape(50)`
 * constants it replaced, and every consumer failed to compile with
 * "actual type is Dp, but Shape was expected".
 *
 * Before `chip` and `cta` existed, the app carried ten inline radii between
 * 10 and 32dp for these two jobs alone - Settings chips at 16, Choose's mode
 * chips at 12, its CTA at 28, three other "primary" treatments each with
 * their own number. Two tokens now: a chip is 16, a full-width primary
 * action is a 56dp-high pill (28 radius).
 */
object IqraShape {
    val card = RoundedCornerShape(18.dp)
    /** 50% on a shape makes a stadium, which is what "pill" has to mean. */
    val pill = RoundedCornerShape(percent = 50)
    /** A list row or a compact panel. */
    val row = RoundedCornerShape(14.dp)
    /** A text field, a grid cell, a compact control. */
    val field = RoundedCornerShape(12.dp)
    /** A selectable chip in a FlowRow: 16dp, the radius six of the app's chip implementations had already converged on. */
    val chip = RoundedCornerShape(16.dp)
}



/** Every theme's colours, resolved once here. */
object IqraPalettes {

    val nightGarden = IqraColors(
        ground = Color(0xFF070B0C),
        surface = Color(0xFF0F1A1A),
        surfaceHigh = Color(0xFF162424),
        hairline = Color(0xFF1B2E2A),
        accent = Color(0xFF2BB6A0),
        accentSoft = Color(0x1F2BB6A0),
        gold = Color(0xFFD9B36B),
        goldBright = Color(0xFFF2DDA8),
        ink = Color(0xFFEAF3EE),
        inkMuted = Color(0xFF93A8A0),
        inkFaint = Color(0xFF6E837C),
        wordGood = Color(0xFFF2EFE4),
        wordBad = Color(0xFFF08A80),
        wordUnknown = Color(0xFF7E8C86),
        wordCurrent = Color(0xFFF2DDA8),
        series1 = Color(0xFF2BB6A0),
        series2 = Color(0xFFD9B36B),
        chartGood = Color(0xFF2BB6A0),
        chartBad = Color(0xFFE0625A),
        chartEmpty = Color(0x14FFFFFF),
    )

    val inkAndSilver = IqraColors(
        ground = Color(0xFF0A0C10),
        surface = Color(0xFF131720),
        surfaceHigh = Color(0xFF1B202B),
        hairline = Color(0xFF202735),
        accent = Color(0xFF7FA8C9),
        accentSoft = Color(0x1F7FA8C9),
        gold = Color(0xFFD8DEE8),
        goldBright = Color(0xFFF4F7FB),
        ink = Color(0xFFEDF1F7),
        inkMuted = Color(0xFF97A3B4),
        inkFaint = Color(0xFF6E7A8C),
        wordGood = Color(0xFFEDF1F7),
        wordBad = Color(0xFFE58C82),
        wordUnknown = Color(0xFF7C8899),
        wordCurrent = Color(0xFFF4F7FB),
        series1 = Color(0xFF7FA8C9),
        series2 = Color(0xFFD8DEE8),
        chartGood = Color(0xFF7FA8C9),
        chartBad = Color(0xFFE58C82),
        chartEmpty = Color(0x14FFFFFF),
    )

    val parchment = IqraColors(
        ground = Color(0xFF12100C),
        surface = Color(0xFF1D1A13),
        surfaceHigh = Color(0xFF262117),
        hairline = Color(0xFF2B2618),
        accent = Color(0xFFC79A5B),
        accentSoft = Color(0x22C79A5B),
        gold = Color(0xFFE3C079),
        goldBright = Color(0xFFF7E7BE),
        ink = Color(0xFFEFE6D4),
        inkMuted = Color(0xFFA99B84),
        inkFaint = Color(0xFF837A6A),
        wordGood = Color(0xFFEFE6D4),
        wordBad = Color(0xFFDD9084),
        wordUnknown = Color(0xFF8C8371),
        wordCurrent = Color(0xFFF7E7BE),
        series1 = Color(0xFFC79A5B),
        series2 = Color(0xFFE3C079),
        chartGood = Color(0xFFC79A5B),
        chartBad = Color(0xFFDD9084),
        chartEmpty = Color(0x14FFFFFF),
    )

    val fancyLight = IqraColors(
        // Warm ivory paper, not pure white; ink not pure black; quiet teal +
        // gold accents; subtle panel steps; no gradients, no glow. One light
        // `lightColorScheme`. Word states remain semantic.
        ground = Color(0xFFF6F1E7),
        surface = Color(0xFFFFFDF7),
        // A raised state must be visible against the ground, and #F0E8D8 was
        // 1.08:1 from it. #EDE4CF is 1.13:1 and is still meant to be paired
        // with a hairline, never used as a shadow substitute.
        surfaceHigh = Color(0xFFEDE4CF),
        hairline = Color(0xFFD8CCB5),
        accent = Color(0xFF0F766E),
        accentSoft = Color(0x1F0F766E),
        gold = Color(0xFF9A6700),
        goldBright = Color(0xFFB8860B),
        ink = Color(0xFF1C1A17),
        inkMuted = Color(0xFF5C574D),
        // 5.42:1 on surface, 4.90:1 on ground. The old #8A8274 was 3.74:1 on
        // surface and 3.38:1 on ground: a decorative value used for real small
        // labels, which is why the light theme's captions read as grey smudges.
        inkFaint = Color(0xFF6F685C),
        wordGood = Color(0xFF184D3B),
        wordBad = Color(0xFFB3261E),
        wordUnknown = Color(0xFF6F685C),
        wordCurrent = Color(0xFF8A5A00),
        series1 = Color(0xFF0F766E),
        series2 = Color(0xFF9A6700),
        chartGood = Color(0xFF0F766E),
        chartBad = Color(0xFFC2410C),
        chartEmpty = Color(0x14000000),
    )

    val highContrast = IqraColors(
        ground = Color(0xFF000000),
        surface = Color(0xFF0C1416),
        surfaceHigh = Color(0xFF152024),
        hairline = Color(0x40FFFFFF),
        accent = Color(0xFF5BE8CE),
        accentSoft = Color(0x335BE8CE),
        gold = Color(0xFFFFD98A),
        goldBright = Color(0xFFFFF0C8),
        ink = Color(0xFFFFFFFF),
        inkMuted = Color(0xFFC3D0CE),
        inkFaint = Color(0xFF93A5A2),
        wordGood = Color(0xFFFFFFFF),
        wordBad = Color(0xFFFF9E92),
        wordUnknown = Color(0xFFB4C0BD),
        wordCurrent = Color(0xFFFFD98A),
        series1 = Color(0xFF5BE8CE),
        series2 = Color(0xFFFFD98A),
        chartGood = Color(0xFF5BE8CE),
        chartBad = Color(0xFFFF9E92),
        chartEmpty = Color(0x1FFFFFFF),
    )

    fun of(theme: IqraTheme): IqraColors = when (theme) {
        IqraTheme.NightGarden -> nightGarden
        IqraTheme.InkAndSilver -> inkAndSilver
        IqraTheme.Parchment -> parchment
        IqraTheme.HighContrast -> highContrast
        IqraTheme.FancyLight -> fancyLight
    }
}

/**
 * The colours the recitation screen draws with.
 *
 * Separate from [IqraColors] on purpose, and this is the correction of the violet
 * mistake. The recite screen is the one place in the app with no page, no text
 * block and no list - just a ground and one luminous form - so it needs its own
 * values for the *light*, while the words and chrome keep following the theme.
 *
 * It used to declare violet, cyan and blue of its own, which is why that screen
 * looked like it belonged to a different app. Everything below is derived from the
 * theme's own accent and gold, so a theme change moves the light with it.
 */
data class LiveColors(
    val ground: Color,
    /** The body of the form: a deep, dark version of the accent. */
    val body: Color,
    /** The body where it is thickest. */
    val bodyDeep: Color,
    /** The crest. Gold, because that is what a lit edge looks like. */
    val crest: Color,
    /** The crest at its brightest, when the voice is loud and high. */
    val crestHot: Color,
    /** The mist inside the form. */
    val mist: Color,
    /** The sacred-geometry lattice behind everything. Barely there on purpose. */
    val lattice: Color,
    /** The light's colour while the engine is thinking. */
    val waiting: Color,
    val ink: Color,
    val inkMuted: Color,
    val inkFaint: Color,
    /** The floating control bar. */
    val bar: Color,
)

/**
 * Build [LiveColors] from a theme.
 *
 * The hue relationships are fixed and the values are tuned per theme rather than
 * derived arithmetically, because "accent darkened to 12%" is not the same hue
 * relationship in teal as it is in slate and the difference is visible at exactly
 * the size this form occupies.
 */
fun liveColorsFor(c: IqraColors): LiveColors = LiveColors(
    ground = c.ground,
    body = mix(c.accent, c.ground, 0.78f),
    bodyDeep = mix(c.accent, c.ground, 0.88f),
    crest = c.gold,
    crestHot = c.goldBright,
    mist = mix(c.accent, c.gold, 0.35f),
    // 3.5% is deliberate, and it was 7% first. The lattice is a texture, not a
    // pattern. At 7% on a near-black ground it read as geometric wallpaper and
    // dominated the screen - the exact opposite of a background that recedes.
    lattice = c.gold.copy(alpha = 0.022f),
    waiting = mix(c.accent, c.gold, 0.20f),
    ink = c.ink,
    inkMuted = c.inkMuted,
    inkFaint = c.inkFaint,
    bar = c.surfaceHigh.copy(alpha = 0.92f),
)

/** Linear mix in ARGB. Short enough that a colour library would not earn its keep. */
fun mix(a: Color, b: Color, t: Float): Color {
    val u = t.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * u,
        green = a.green + (b.green - a.green) * u,
        blue = a.blue + (b.blue - a.blue) * u,
        alpha = a.alpha + (b.alpha - a.alpha) * u,
    )
}

// ---- wiring --------------------------------------------------------------

/**
 * The active theme, and the light the recitation screen draws with.
 *
 * A `staticCompositionLocalOf` rather than reading `MaterialTheme.colorScheme`,
 * because most of the interesting surfaces in this app are drawn on a `Canvas` and
 * never consult the scheme. CompositionLocal means a chart, the horizon and a word
 * all read the same object, so a theme change moves all of them together.
 */
val LocalIqraColors = androidx.compose.runtime.staticCompositionLocalOf {
    IqraPalettes.nightGarden
}
val LocalLiveColors = androidx.compose.runtime.staticCompositionLocalOf {
    liveColorsFor(IqraPalettes.nightGarden)
}

/**
 * Material's own scheme, derived from the same colours, for stock components.
 *
 * The base scheme follows the palette, not the app's history. Every explicit
 * role below is shared, but the roles left unset (containers, tonal elevation,
 * ripples, disabled states) come from `lightColorScheme` on a light page and
 * `darkColorScheme` on a dark one. FancyLight was resolving those from the dark
 * scheme, which is how a purple `primaryContainer` and dark ripples appeared on
 * ivory.
 */
fun iqraScheme(c: IqraColors): androidx.compose.material3.ColorScheme {
    val base = if (c.isLight) {
        androidx.compose.material3.lightColorScheme()
    } else {
        androidx.compose.material3.darkColorScheme()
    }
    return base.copy(
        primary = c.accent,
        onPrimary = c.ground,
        secondary = c.gold,
        onSecondary = c.ground,
        background = c.ground,
        onBackground = c.ink,
        surface = c.surface,
        onSurface = c.ink,
        surfaceVariant = c.surfaceHigh,
        // AlertDialog and the sheet group read these, not `surface`. Left unset
        // they fall back to M3 defaults, which is why the dialog over the recite
        // screen was grey-purple on a warm theme.
        surfaceContainer = c.surface,
        surfaceContainerHigh = c.surfaceHigh,
        surfaceContainerHighest = c.surfaceHigh,
        surfaceContainerLow = c.surface,
        surfaceContainerLowest = c.ground,
        surfaceBright = c.surfaceHigh,
        surfaceDim = c.ground,
        surfaceTint = c.accent,
        // The container roles. Leaving these unset does not make them neutral - it
        // makes them M3's defaults, which are purple. The Continue card uses
        // secondaryContainer, so with these missing it came out grey-purple on a
        // warm theme and looked like a bug rather than an oversight.
        secondaryContainer = c.accent.copy(alpha = 0.14f),
        onSecondaryContainer = c.accent,
        tertiary = c.gold,
        onTertiary = c.ground,
        tertiaryContainer = c.gold.copy(alpha = 0.16f),
        onTertiaryContainer = c.gold,
        errorContainer = c.chartBad.copy(alpha = 0.16f),
        onErrorContainer = c.chartBad,
        inverseSurface = c.ink,
        inverseOnSurface = c.ground,
        inversePrimary = c.accent,
        scrim = Color.Black,
        onSurfaceVariant = c.inkMuted,
        outline = c.hairline,
        outlineVariant = c.hairline,
        error = c.chartBad,
        onError = c.ground,
    )
}

/**
 * The UI face: IBM Plex Sans Arabic - comfortable at the app's small sizes,
 * with clean Western digits, and a quiet companion to Amiri. The Qur'an face
 * stays Amiri (MainActivity's quranFont): one face per job, never one face
 * for everything - the single default face strained the eye across every
 * surface, which is what the user asked to end.
 */
val UiFont = androidx.compose.ui.text.font.FontFamily(
    androidx.compose.ui.text.font.Font(com.iqra.quran.R.font.ibmplexsansarabic_regular, androidx.compose.ui.text.font.FontWeight.Normal),
    androidx.compose.ui.text.font.Font(com.iqra.quran.R.font.ibmplexsansarabic_medium, androidx.compose.ui.text.font.FontWeight.Medium),
    androidx.compose.ui.text.font.Font(com.iqra.quran.R.font.ibmplexsansarabic_semibold, androidx.compose.ui.text.font.FontWeight.SemiBold),
)

/** Every Material style carries the UI face, so a Text without an explicit
 *  fontFamily inherits it and no surface is left on the system face. */
fun uiTypography(): androidx.compose.material3.Typography {
    val base = androidx.compose.material3.Typography()
    return androidx.compose.material3.Typography(
        displayLarge = base.displayLarge.copy(fontFamily = UiFont),
        displayMedium = base.displayMedium.copy(fontFamily = UiFont),
        displaySmall = base.displaySmall.copy(fontFamily = UiFont),
        headlineLarge = base.headlineLarge.copy(fontFamily = UiFont),
        headlineMedium = base.headlineMedium.copy(fontFamily = UiFont),
        headlineSmall = base.headlineSmall.copy(fontFamily = UiFont),
        titleLarge = base.titleLarge.copy(fontFamily = UiFont),
        titleMedium = base.titleMedium.copy(fontFamily = UiFont),
        titleSmall = base.titleSmall.copy(fontFamily = UiFont),
        bodyLarge = base.bodyLarge.copy(fontFamily = UiFont),
        bodyMedium = base.bodyMedium.copy(fontFamily = UiFont),
        bodySmall = base.bodySmall.copy(fontFamily = UiFont),
        labelLarge = base.labelLarge.copy(fontFamily = UiFont),
        labelMedium = base.labelMedium.copy(fontFamily = UiFont),
        labelSmall = base.labelSmall.copy(fontFamily = UiFont),
    )
}
