package com.omnibus.omnibus.feature.stats.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.omnibus.omnibus.ui.theme.OmnibusPalette

/** The accent at [share] of its strength, mixed toward `bg2`: the stats' quieter series colors, as on the web page. */
internal fun OmnibusPalette.series(share: Float): Color = lerp(bg2, accent, share)

/** The series after the accent, for marks that sit beside an accent one. */
internal val OmnibusPalette.secondarySeries: Color
    get() = series(0.65f)
