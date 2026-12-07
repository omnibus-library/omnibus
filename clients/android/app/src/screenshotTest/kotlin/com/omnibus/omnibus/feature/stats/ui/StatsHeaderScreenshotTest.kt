package com.omnibus.omnibus.feature.stats.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.data.stats.StatsSummary
import com.omnibus.omnibus.screenshot.Shot

/** The header for [overall] inside the page gutter, so a 412dp phone gives the 372dp header the spec names. */
@Composable
private fun Header(overall: StatsSummary?) {
    Shot { StatsHeader(overall, SHOT_LAST_DAY, Modifier.padding(20.dp)) }
}

/** A reader six days into a run, whose longest is 14 days. */
private fun onARun() = shotOverall(shotRunActivity()).copy(currentRunDays = 6, longestRunDays = 14)

@PreviewTest
@Preview(name = "Phone", widthDp = 412)
@Preview(name = "Phone dark", widthDp = 412, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 728)
@Preview(name = "Unfolded dark", widthDp = 728, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StatsHeaderOnARun() {
    Header(onARun())
}

@PreviewTest
@Preview(name = "Phone", widthDp = 412)
@Preview(name = "Phone dark", widthDp = 412, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 728)
@Preview(name = "Unfolded dark", widthDp = 728, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StatsHeaderNoRun() {
    // The run ended three days ago: the last three days are idle.
    val activity = shotRunActivity().let { it.copy(secondsByDay = it.secondsByDay - (0L..2L).map { SHOT_LAST_DAY - it }) }
    Header(shotOverall(activity).copy(currentRunDays = 0, longestRunDays = 14))
}

@PreviewTest
@Preview(name = "Phone", widthDp = 412)
@Preview(name = "Phone dark", widthDp = 412, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StatsHeaderLongestRun() {
    Header(onARun().copy(longestRunDays = 6))
}

@PreviewTest
@Preview(name = "Phone", widthDp = 412)
@Preview(name = "Phone dark", widthDp = 412, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Unfolded", widthDp = 728)
@Preview(name = "Unfolded dark", widthDp = 728, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun StatsHeaderLoading() {
    Header(null)
}
