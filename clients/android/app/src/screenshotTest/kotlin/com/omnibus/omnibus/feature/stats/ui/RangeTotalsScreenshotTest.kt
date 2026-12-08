package com.omnibus.omnibus.feature.stats.ui

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.data.stats.StatsRange
import com.omnibus.omnibus.feature.stats.RecapState
import com.omnibus.omnibus.feature.stats.rangeLabel
import com.omnibus.omnibus.screenshot.Shot

/** Tall enough for the whole recap at each width, so no row is cut off. */
private const val PHONE_HEIGHT = 2600
private const val SMALL_TABLET_HEIGHT = 1800
private const val UNFOLDED_HEIGHT = 1000

@Composable
private fun Recap(range: StatsRange, recap: RecapState) {
    Shot {
        RangeRecap(
            range = range,
            label = rangeLabel(range, SHOT_LAST_DAY),
            recap = recap,
            onSelectRange = {},
            onRetryRange = {},
        )
    }
}

@PreviewTest
@Preview(name = "Phone", widthDp = 360, heightDp = PHONE_HEIGHT)
@Preview(name = "Phone dark", widthDp = 360, heightDp = PHONE_HEIGHT, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 800, heightDp = UNFOLDED_HEIGHT)
@Preview(name = "Unfolded dark", widthDp = 800, heightDp = UNFOLDED_HEIGHT, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun RangeTotalsMonth() {
    Recap(StatsRange.Month, RecapState.Loaded(shotMonth()))
}

@PreviewTest
@Preview(name = "Phone", widthDp = 360, heightDp = PHONE_HEIGHT)
@Preview(name = "Phone dark", widthDp = 360, heightDp = PHONE_HEIGHT, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 800, heightDp = UNFOLDED_HEIGHT)
@Preview(name = "Unfolded dark", widthDp = 800, heightDp = UNFOLDED_HEIGHT, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun RangeTotalsLifetime() {
    Recap(StatsRange.Lifetime, RecapState.Loaded(shotOverall()))
}

@PreviewTest
@Preview(name = "Phone", widthDp = 360, heightDp = PHONE_HEIGHT)
@Preview(name = "Phone dark", widthDp = 360, heightDp = PHONE_HEIGHT, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 800, heightDp = UNFOLDED_HEIGHT)
@Preview(name = "Unfolded dark", widthDp = 800, heightDp = UNFOLDED_HEIGHT, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun RangeTotalsLoading() {
    Recap(StatsRange.Month, RecapState.Loading)
}

/** A small tablet's width, where a tile shares a row with the reading clock and the standouts split 3, 2 and 2. */
@PreviewTest
@Preview(name = "Small tablet", widthDp = 600, heightDp = SMALL_TABLET_HEIGHT)
@Preview(name = "Small tablet dark", widthDp = 600, heightDp = SMALL_TABLET_HEIGHT, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun RangeTotalsSmallTablet() {
    Recap(StatsRange.Month, RecapState.Loaded(shotMonth()))
}
