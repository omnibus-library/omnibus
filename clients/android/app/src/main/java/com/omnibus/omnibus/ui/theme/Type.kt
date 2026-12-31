package com.omnibus.omnibus.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.R

/**
 * Cormorant Garamond, the display face shared with the iOS and web clients. Bundles Normal, Medium, and SemiBold,
 * and a Normal and a Medium italic that [FontStyle.Italic] text resolves to.
 */
val DisplayFontFamily = FontFamily(
    Font(R.font.cormorant_garamond_regular, FontWeight.Normal),
    Font(R.font.cormorant_garamond_medium, FontWeight.Medium),
    Font(R.font.cormorant_garamond_semibold, FontWeight.SemiBold),
    Font(R.font.cormorant_garamond_italic, FontWeight.Normal, FontStyle.Italic),
    Font(R.font.cormorant_garamond_medium_italic, FontWeight.Medium, FontStyle.Italic),
)

/** Instrument Sans, the UI face shared with the iOS and web clients. Bundles Normal, Medium, and SemiBold. */
val UiFontFamily = FontFamily(
    Font(R.font.instrument_sans_regular, FontWeight.Normal),
    Font(R.font.instrument_sans_medium, FontWeight.Medium),
    Font(R.font.instrument_sans_semibold, FontWeight.SemiBold),
)

/** Space Mono, for addresses, numerals, and keys. Only Regular is bundled. */
val MonoFontFamily = FontFamily(Font(R.font.space_mono_regular))

/**
 * Grenze Gotisch, the blackletter face of library monograms. Only SemiBold is bundled; it is the static instance,
 * since minSdk 24 can't set a variable font's weight.
 */
val MonogramFontFamily = FontFamily(Font(R.font.grenze_gotisch_semibold, FontWeight.SemiBold))

/**
 * A complete [TextStyle] in [DisplayFontFamily], so it replaces rather than merges with
 * `LocalTextStyle` (whose Material letter spacing would otherwise leak in). Display text uses
 * lining figures so numerals sit on the baseline next to the Garamond lowercase.
 *
 * @param size Font size in sp.
 */
fun displayTextStyle(size: TextUnit, color: Color, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = DisplayFontFamily,
    fontWeight = weight,
    fontSize = size,
    color = color,
    fontFeatureSettings = "lnum",
)

/** Whole-sp overload of [displayTextStyle]. */
fun displayTextStyle(size: Int, color: Color, weight: FontWeight = FontWeight.Normal) =
    displayTextStyle(size.sp, color, weight)

/**
 * A complete [TextStyle] in [UiFontFamily]; see [displayTextStyle].
 *
 * @param size Font size in sp. Fractional sizes are needed for the design's 12.5 and 13.5 labels.
 */
fun uiTextStyle(size: TextUnit, weight: FontWeight, color: Color) = TextStyle(
    fontFamily = UiFontFamily,
    fontWeight = weight,
    fontSize = size,
    color = color,
)

/** Whole-sp overload of [uiTextStyle]. */
fun uiTextStyle(size: Int, weight: FontWeight, color: Color) = uiTextStyle(size.sp, weight, color)

/**
 * A complete [TextStyle] in [MonoFontFamily]; see [displayTextStyle].
 *
 * @param size Font size in sp.
 */
fun monoTextStyle(size: TextUnit, color: Color) = TextStyle(
    fontFamily = MonoFontFamily,
    fontSize = size,
    color = color,
)

/** Whole-sp overload of [monoTextStyle]. */
fun monoTextStyle(size: Int, color: Color) = monoTextStyle(size.sp, color)

/**
 * A small [monoTextStyle] with the 6% tracking of an eyebrow or a trailing label. Callers set the text in capitals.
 * Space Mono Bold isn't bundled, so a bold label draws in Regular.
 */
fun monoLabelStyle(size: TextUnit, color: Color) = monoTextStyle(size, color).copy(letterSpacing = 0.06.em)

// Set of Material typography styles to start with
val Typography = Typography(
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
        letterSpacing = 0.5.sp
    )
    /* Other default text styles to override
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = 0.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    )
    */
)