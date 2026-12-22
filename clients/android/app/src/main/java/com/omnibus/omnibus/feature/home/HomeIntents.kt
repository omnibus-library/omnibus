package com.omnibus.omnibus.feature.home

import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.library.LibrarySortPreference

/**
 * Everything a tap on Home can ask for: the view model's intents, which [HomeScreen] fills in, and the shell's
 * destinations, which the shell does. Each defaults to nothing, so a preview needs none.
 */
internal data class HomeIntents(
    val onResume: (cardId: String) -> Unit = {},
    val onRetry: (HomeItem) -> Unit = {},
    val onPageShown: (WidgetKind, page: Int) -> Unit = { _, _ -> },
    val onAddRequest: () -> Unit = {},
    val onStartEditing: () -> Unit = {},
    val onDone: () -> Unit = {},
    val onRemove: (WidgetKind) -> Unit = {},
    val onResize: (WidgetKind, WidgetSize) -> Unit = { _, _ -> },
    val onSetOption: (WidgetKind, key: String, value: String) -> Unit = { _, _, _ -> },
    val onAdd: (WidgetKind, WidgetSize) -> Unit = { _, _ -> },
    /** Loads a widget that isn't on Home, at a size, for Add a Widget's size page to draw. */
    val onPreview: (WidgetKind, WidgetSize) -> Unit = { _, _ -> },
    /** Lets go of that preview once the size page closes. */
    val onEndPreview: (WidgetKind) -> Unit = {},
    /** Moves a widget onto the cells at a column and a row. */
    val onMove: (WidgetKind, column: Int, row: Int) -> Unit = { _, _, _ -> },
    /** Opens the reader for a book, at the saved position. */
    val onOpenReader: (bookUuid: String) -> Unit = {},
    /** Opens the player for a book, at the given file or the saved one when it is null. */
    val onOpenPlayer: (bookUuid: String, bookFileId: Long?) -> Unit = { _, _ -> },
    val onOpenBook: (uuid: String) -> Unit = {},
    val onOpenLibrary: () -> Unit = {},
    /** Opens the Library tab ordered the way a Library widget shows its covers. */
    val onOpenLibrarySorted: (LibrarySortPreference) -> Unit = {},
    val onOpenRequests: () -> Unit = {},
    val onOpenRequest: (bookUuid: String) -> Unit = {},
    val onOpenClubs: () -> Unit = {},
    val onOpenStats: () -> Unit = {},
    val onOpenShelves: () -> Unit = {},
    val onOpenShelf: (shelfId: Long) -> Unit = {},
    val onOpenWishlist: () -> Unit = {},
    val onOpenSeriesList: () -> Unit = {},
    val onOpenSeries: (seriesId: Long, name: String) -> Unit = { _, _ -> },
    /** Opens the Search tab with its field focused. */
    val onOpenSearch: () -> Unit = {},
    val onOpenScanner: () -> Unit = {},
)
