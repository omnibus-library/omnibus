package com.omnibus.omnibus.feature.libraries.deleteaccount

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omnibus.omnibus.ui.theme.OmnibusPalette

/** The sizes and derived colours of the Delete account button and its dialog. */
internal object DeleteAccountDefaults {
    /** The smallest a button may be, so it can be hit. */
    val MinButtonHeight = 48.dp

    /** The outline of the Delete account button, in the danger colour. */
    val ButtonBorder = 1.dp

    /** The spinner beside Deleting, and the width of its stroke. */
    val SpinnerSize = 16.dp
    val SpinnerStroke = 2.dp

    /** The mono label over each list of what is removed or kept: its size and letter spacing. */
    val ListLabelSize = 11.sp
    val ListLabelSpacing = 1.sp

    /** Type sizes, read through the theme's text styles. */
    const val TitleSize = 24
    const val BodySize = 16
    const val ListSize = 15
    const val HintSize = 14

    private const val TINT_ALPHA = 0.12f
    private const val DISABLED_ALPHA = 0.38f

    /** The danger colour as a faint tint behind the button, so it reads as more serious than Remove library. */
    fun tint(palette: OmnibusPalette): Color = palette.badText.copy(alpha = TINT_ALPHA)

    /** [color] faded as a disabled button's label is. */
    fun disabled(color: Color): Color = color.copy(alpha = DISABLED_ALPHA)
}
