package com.omnibus.omnibus.feature.stats.ui

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.data.stats.StatsRange
import com.omnibus.omnibus.feature.stats.RecapState
import com.omnibus.omnibus.feature.stats.rangeLabel
import com.omnibus.omnibus.screenshot.Shot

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
@Preview(name = "Phone", widthDp = 360)
@Preview(name = "Phone dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 800)
@Preview(name = "Unfolded dark", widthDp = 800, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun RangeTotalsMonth() {
    Recap(StatsRange.Month, RecapState.Loaded(shotMonth()))
}

@PreviewTest
@Preview(name = "Phone", widthDp = 360)
@Preview(name = "Phone dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 800)
@Preview(name = "Unfolded dark", widthDp = 800, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun RangeTotalsLifetime() {
    Recap(StatsRange.Lifetime, RecapState.Loaded(shotOverall()))
}

@PreviewTest
@Preview(name = "Phone", widthDp = 360)
@Preview(name = "Phone dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 800)
@Preview(name = "Unfolded dark", widthDp = 800, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun RangeTotalsLoading() {
    Recap(StatsRange.Month, RecapState.Loading)
}
