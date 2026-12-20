package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.requests.RequestViewer
import com.omnibus.omnibus.feature.home.HomeIntents
import com.omnibus.omnibus.feature.home.WidgetState

/** Draws [item]'s widget from its [state], filling the cell the grid gives it. */
@Composable
internal fun HomeWidget(
    item: HomeItem,
    state: WidgetState<WidgetData>,
    viewer: RequestViewer,
    intents: HomeIntents,
    modifier: Modifier = Modifier,
) {
    when (item.kind) {
        WidgetKind.CurrentRead -> CurrentReadWidget(item, state, intents, modifier)

        WidgetKind.Requests -> RequestsWidget(item, state, viewer, intents, modifier)

        WidgetKind.Clubs -> ClubsWidget(item, state, viewer, intents, modifier)

        WidgetKind.Stats -> StatsWidget(item, state, intents, modifier)

        WidgetKind.Library -> LibraryWidget(item, state, intents, modifier)

        WidgetKind.Shelves -> ShelvesWidget(item, state, intents, modifier)

        WidgetKind.Wishlist -> WishlistWidget(item, state, intents, modifier)

        WidgetKind.Series -> SeriesWidget(item, state, intents, modifier)

        // Kinds are added as their widgets land, and until then they show their loading frame.
        else -> WidgetFrame(item.kind, item.size, WidgetState.Loading, onRetry = {}, modifier = modifier) {}
    }
}
