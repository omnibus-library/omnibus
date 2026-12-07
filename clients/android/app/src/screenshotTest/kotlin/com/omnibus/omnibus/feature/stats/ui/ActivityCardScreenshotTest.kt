package com.omnibus.omnibus.feature.stats.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.data.stats.ReadingActivity
import com.omnibus.omnibus.feature.stats.activityGrid
import com.omnibus.omnibus.screenshot.Shot

/** [cards] in a general stats grid, as the page lays them out. */
@Composable
private fun GeneralGrid(cards: @Composable (Modifier) -> Unit) {
    Shot {
        ProvideStatsSurface(pageCardSurface()) {
            StatsGrid(minWidth = CARD_MIN_WIDTH, modifier = Modifier.padding(20.dp)) { item -> cards(item) }
        }
    }
}

@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ActivityCardPhone() {
    GeneralGrid { ActivityCard(activityGrid(shotActivity()), it) }
}

@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ActivityCardEmpty() {
    GeneralGrid { ActivityCard(activityGrid(ReadingActivity(SHOT_LAST_DAY, 0L, emptyMap())), it) }
}

@PreviewTest
@Preview(name = "Light", widthDp = 800)
@Preview(name = "Dark", widthDp = 800, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ActivityCardBesideTallerCard() {
    GeneralGrid { item ->
        ActivityCard(activityGrid(shotActivity()), item)
        Box(item.height(300.dp).statsCard())
    }
}

@PreviewTest
@Preview(name = "Light", widthDp = 560)
@Preview(name = "Dark", widthDp = 560, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ActivityCardWiderThanChart() {
    GeneralGrid { ActivityCard(activityGrid(shotActivity()), it) }
}

@PreviewTest
@Preview(name = "Light", widthDp = 360)
@Preview(name = "Dark", widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ActivityCardLoading() {
    GeneralGrid { ActivityCard(null, it) }
}

@PreviewTest
@Preview(name = "Light", widthDp = 200)
@Preview(name = "Dark", widthDp = 200, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ActivityLegendShot() {
    Shot { ActivityLegend(Modifier.padding(12.dp)) }
}
