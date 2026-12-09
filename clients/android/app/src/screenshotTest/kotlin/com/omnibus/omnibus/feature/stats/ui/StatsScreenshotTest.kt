package com.omnibus.omnibus.feature.stats.ui

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.feature.stats.StatsUIState
import com.omnibus.omnibus.screenshot.Shot

@Composable
private fun Page(uiState: StatsUIState) {
    Shot {
        StatsContent(
            uiState = uiState,
            onRefresh = {},
            onRetry = {},
            onSelectRange = {},
            onRetryRange = {},
            onOpenBook = {},
        )
    }
}

@PreviewTest
@Preview(name = "Phone", widthDp = 360, heightDp = 900)
@Preview(name = "Phone dark", widthDp = 360, heightDp = 900, uiMode = Configuration.UI_MODE_NIGHT_YES)
// Room for one card but two tiles.
@Preview(name = "Phone wide", widthDp = 411, heightDp = 900)
@Preview(name = "Phone wide dark", widthDp = 411, heightDp = 900, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 800, heightDp = 700)
@Preview(name = "Unfolded dark", widthDp = 800, heightDp = 700, uiMode = Configuration.UI_MODE_NIGHT_YES)
// The recap packs tiles and cards together, and general stats sit two to a row.
@Preview(name = "Tablet", widthDp = 1200, heightDp = 1100)
@Preview(name = "Tablet dark", widthDp = 1200, heightDp = 1100, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StatsLoaded() {
    Page(shotLoaded())
}

@PreviewTest
@Preview(name = "Phone", widthDp = 360, heightDp = 900)
@Preview(name = "Phone dark", widthDp = 360, heightDp = 900, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 800, heightDp = 700)
@Preview(name = "Unfolded dark", widthDp = 800, heightDp = 700, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StatsLoading() {
    Page(shotLoading())
}

@PreviewTest
@Preview(name = "Phone", widthDp = 360, heightDp = 900)
@Preview(name = "Phone dark", widthDp = 360, heightDp = 900, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 800, heightDp = 700)
@Preview(name = "Unfolded dark", widthDp = 800, heightDp = 700, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StatsRangeLoading() {
    Page(shotRangeLoading())
}

@PreviewTest
@Preview(name = "Phone", widthDp = 360, heightDp = 900)
@Preview(name = "Phone dark", widthDp = 360, heightDp = 900, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 800, heightDp = 700)
@Preview(name = "Unfolded dark", widthDp = 800, heightDp = 700, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StatsRangeFailed() {
    Page(shotRangeFailed())
}

@PreviewTest
@Preview(name = "Phone", widthDp = 360, heightDp = 640)
@Preview(name = "Phone dark", widthDp = 360, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 800, heightDp = 640)
@Preview(name = "Unfolded dark", widthDp = 800, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StatsPageFailed() {
    Page(shotPageFailed())
}

@PreviewTest
@Preview(name = "Phone", widthDp = 360, heightDp = 640)
@Preview(name = "Phone dark", widthDp = 360, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 800, heightDp = 640)
@Preview(name = "Unfolded dark", widthDp = 800, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StatsNewReader() {
    Page(shotNewReader())
}
