package com.omnibus.omnibus.feature.stats.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.feature.stats.StatsUIState
import com.omnibus.omnibus.screenshot.Shot

/** 15 March 2026, in days since 1970-01-01. */
private const val LAST_DAY = 20_527L

private const val BUSIEST = 14_400L

/** Fixed activity, so the references never change with the random fixtures. */
private fun filledActivity(): ReadingActivity {
    // A spread of shades with gaps, from one minute, the faintest a day can look, up to the busiest day.
    val shades = listOf(60L, 0L, 3_600L, 0L, 0L, 7_200L, 900L, 0L, 10_800L, BUSIEST, 0L)
    val spread = (0 until 182).associate { LAST_DAY - it to shades[(it * 3) % shades.size] }
    // The newest column ends one minute beside empty days, to compare the two.
    val newest = mapOf(LAST_DAY to 60L, LAST_DAY - 1 to 0L, LAST_DAY - 2 to BUSIEST, LAST_DAY - 3 to 0L)
    return ReadingActivity(LAST_DAY, BUSIEST, (spread + newest).filterValues { it > 0 })
}

@Composable
private fun Page(activity: ReadingActivity) {
    StatsContent(uiState = StatsUIState(activity = activity), onRefresh = {}, onRetry = {})
}

@PreviewTest
@Preview(name = "Light", widthDp = 360, heightDp = 420)
@Preview(name = "Dark", widthDp = 360, heightDp = 420, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StatsFilled() {
    Shot { Page(filledActivity()) }
}

@PreviewTest
@Preview(name = "Light", widthDp = 360, heightDp = 420)
@Preview(name = "Dark", widthDp = 360, heightDp = 420, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StatsEmpty() {
    Shot { Page(ReadingActivity(LAST_DAY, busiestDaySeconds = 0L, secondsByDay = emptyMap())) }
}

@PreviewTest
@Preview(name = "Light", widthDp = 200)
@Preview(name = "Dark", widthDp = 200, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StatsLegend() {
    Shot { ActivityLegend(Modifier.padding(12.dp)) }
}

@PreviewTest
@Preview(name = "Wide", widthDp = 840, heightDp = 420)
@Preview(name = "Wide dark", widthDp = 840, heightDp = 420, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StatsWide() {
    Shot { Page(filledActivity()) }
}
