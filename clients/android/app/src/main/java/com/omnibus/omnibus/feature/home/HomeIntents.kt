package com.omnibus.omnibus.feature.home

import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetKind

/** Everything a tap on Home can ask for: the view model's intents and the shell's destinations. Each defaults to nothing. */
internal data class HomeIntents(
    val onResume: (cardId: String) -> Unit = {},
    val onRetry: (HomeItem) -> Unit = {},
    val onPageShown: (WidgetKind, page: Int) -> Unit = { _, _ -> },
    val onOpenBook: (uuid: String) -> Unit = {},
    val onOpenLibrary: () -> Unit = {},
    val onOpenRequests: () -> Unit = {},
    val onOpenRequest: (bookUuid: String) -> Unit = {},
    val onAddRequest: () -> Unit = {},
    val onOpenClubs: () -> Unit = {},
    val onOpenStats: () -> Unit = {},
)
