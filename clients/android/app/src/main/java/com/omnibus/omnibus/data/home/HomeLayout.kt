package com.omnibus.omnibus.data.home

import com.omnibus.omnibus.data.library.LibrarySort
import com.omnibus.omnibus.data.library.LibrarySortPreference
import com.omnibus.omnibus.data.library.SortDirection
import com.omnibus.omnibus.data.requests.RequestScope

/** The version stored with a layout. A stored layout with a newer version can't be read and resets. */
const val HOME_LAYOUT_VERSION = 2

/** Home's grid is always this many cells wide. */
const val HOME_COLUMNS = 3

/** The lowest row a stored widget may sit at, so a damaged layout can't ask for a grid too tall to draw. */
const val HOME_MAX_ROW = 1000

/**
 * A widget's footprint on Home's grid.
 *
 * @property key The token stored in the layout. Keep it stable.
 */
enum class WidgetSize(val key: String, val columns: Int, val rows: Int) {
    OneByOne("1x1", 1, 1),
    TwoByOne("2x1", 2, 1),
    ThreeByOne("3x1", 3, 1),
    TwoByTwo("2x2", 2, 2),
    ThreeByTwo("3x2", 3, 2),
    ;

    companion object {

        /** The sizes a one-line shortcut widget comes in. */
        val Strip: List<WidgetSize> = listOf(OneByOne, TwoByOne, ThreeByOne)

        /** The size whose [key] is [raw], or null when none matches. */
        fun fromKey(raw: String?): WidgetSize? = entries.firstOrNull { it.key == raw }
    }
}

/**
 * The widgets Home offers, in the order Add a Widget lists them.
 *
 * @property key The token stored in the layout. Keep it stable.
 * @property sizes The sizes the widget comes in, smallest first.
 */
enum class WidgetKind(val key: String, val sizes: List<WidgetSize>) {
    CurrentRead("current_read", WidgetSize.entries),
    Clubs("clubs", WidgetSize.entries),
    Requests("requests", WidgetSize.entries),
    Wishlist("wishlist", WidgetSize.entries),
    Stats("stats", WidgetSize.entries),
    Library("library", WidgetSize.entries),
    Shelves("shelves", WidgetSize.entries),
    Series("series", WidgetSize.entries),
    Search("search", WidgetSize.Strip),
    Scanner("scanner", WidgetSize.Strip),
    ;

    companion object {

        /** The kind whose [key] is [raw], or null when none matches. */
        fun fromKey(raw: String?): WidgetKind? = entries.firstOrNull { it.key == raw }
    }
}

/** Whether the widget reads a feed. Search and Scanner are shortcuts, so they never load. */
val WidgetKind.hasFeed: Boolean
    get() = this != WidgetKind.Search && this != WidgetKind.Scanner

/**
 * The one setting a widget offers, picked from the Options row of its size sheet.
 *
 * @property key The key the value is stored under in [HomeItem.options].
 * @property values Every value the setting takes, in menu order.
 * @property default What the setting reads as when nothing, or a value this app doesn't know, is stored.
 */
data class WidgetOption(val key: String, val values: List<String>, val default: String)

private val RequestsScope = WidgetOption("scope", RequestScope.entries.map { it.wire }, default = RequestScope.Mine.wire)

private val StatsFigureOption = WidgetOption(
    key = "figure",
    values = StatsFigure.entries.map { it.key },
    default = StatsFigure.MinutesToday.key,
)

/** The widget's setting, or null for a widget that has none. */
val WidgetKind.option: WidgetOption?
    get() = when (this) {
        WidgetKind.Requests -> RequestsScope
        WidgetKind.Stats -> StatsFigureOption
        WidgetKind.Library ->
            WidgetOption("sort", LibrarySort.entries.map { it.apiName }, default = LibrarySort.NewestAdded.apiName)

        else -> null
    }

/**
 * The sort and direction a Library widget reads its covers in, and hands to the Library when tapped. Names run A to Z and
 * dates newest first, so the widget and the Library it opens show the same order.
 */
fun librarySortOf(item: HomeItem): LibrarySortPreference {
    val sort = LibrarySort.fromApiName(item.optionValue()) ?: LibrarySort.NewestAdded
    val direction = when (sort) {
        LibrarySort.Title, LibrarySort.Author, LibrarySort.Series -> SortDirection.Asc
        else -> SortDirection.Desc
    }
    return LibrarySortPreference(sort, direction)
}

/** One widget on Home: its kind, size and the value it holds for its [option], keyed as stored. */
data class HomeItem(val kind: WidgetKind, val size: WidgetSize, val options: Map<String, String> = emptyMap())

/** What this item's setting reads as: the stored value when its kind knows it, else the default. Null when the kind has no setting. */
fun HomeItem.optionValue(): String? =
    kind.option?.let { option -> options[option.key]?.takeIf { it in option.values } ?: option.default }

/** A widget at a cell of the grid: [column] (0 to 2) and [row] (0 and down) of its top leading cell. */
data class Placement(val item: HomeItem, val column: Int, val row: Int)

/**
 * A reader's Home, kept on the device.
 *
 * @property placements The widgets with their cells, each kind at most once, in the order they were saved. Unavailable kinds stay in the list.
 * @property seen Every kind this layout has met, so a kind added by an update is told apart from a removed one.
 * @property lastSizes The size a removed widget had, so Add a Widget starts on it.
 */
data class HomeLayout(
    val placements: List<Placement>,
    val seen: Set<WidgetKind>,
    val lastSizes: Map<WidgetKind, WidgetSize>,
) {

    /** The widgets in saved order, without their cells. */
    val items: List<HomeItem> get() = placements.map { it.item }
}

/** The outcome of reading a stored layout. */
sealed interface DecodedLayout {

    /**
     * The layout read, and the kinds the app offers that it has never met, which wait in Add a Widget.
     *
     * @property upgraded Whether the stored text had no cells, so the layout was placed on reading and wants saving back.
     */
    data class Loaded(val layout: HomeLayout, val newKinds: Set<WidgetKind>, val upgraded: Boolean) : DecodedLayout

    /** The stored text can't be read as a layout of a version this app knows. */
    data object Reset : DecodedLayout
}

/**
 * The facts that decide whether a widget's feature is available.
 *
 * @property clubsDisabled True only when the server said clubs are off. Unknown is not off.
 * @property bookRequests Whether the server has book requests on.
 * @property hasCamera Whether the device has a camera.
 */
data class AvailabilityContext(val clubsDisabled: Boolean, val bookRequests: Boolean, val hasCamera: Boolean)

/** Whether [kind]'s feature is available. Rendering, Add a Widget and the Starting Set go through this; the stored layout never does. */
fun available(kind: WidgetKind, context: AvailabilityContext): Boolean = when (kind) {
    WidgetKind.Clubs -> !context.clubsDisabled
    WidgetKind.Requests -> context.bookRequests
    WidgetKind.Scanner -> context.hasCamera
    else -> true
}

/**
 * What Home shows: [layout]'s widgets whose feature is available, in reading order. Each keeps its saved cell when it fits
 * among those already kept, taken in saved order, so a hidden widget's cells stay empty. The rest, a widget whose cells
 * another took or that was saved outside the grid, go in the same order to their first gap.
 */
fun visiblePlacements(layout: HomeLayout, context: AvailabilityContext): List<Placement> {
    val kept = mutableListOf<Placement>()
    val displaced = mutableListOf<HomeItem>()
    for (placement in layout.placements.filter { available(it.item.kind, context) }) {
        if (fits(kept, placement)) kept += placement else displaced += placement.item
    }
    for (item in displaced) kept += firstGap(kept, item)
    return kept.inReadingOrder()
}

/** These placements row first, then column. */
fun List<Placement>.inReadingOrder(): List<Placement> = sortedWith(compareBy({ it.row }, { it.column }))

/** The rows [placements] cover, counted from row 0. */
fun usedRows(placements: List<Placement>): Int = placements.maxOfOrNull { it.row + it.item.size.rows } ?: 0

private fun Placement.overlaps(other: Placement): Boolean =
    column < other.column + other.item.size.columns && other.column < column + item.size.columns &&
        row < other.row + other.item.size.rows && other.row < row + item.size.rows

private fun Placement.isClearOf(others: List<Placement>): Boolean =
    column >= 0 && row >= 0 && column + item.size.columns <= HOME_COLUMNS && others.none { overlaps(it) }

/** Whether [candidate] fits among [placements]: inside the 3 columns, at row 0 or below, and clear of every other kind. Its own kind's placement doesn't count. */
fun fits(placements: List<Placement>, candidate: Placement): Boolean =
    candidate.isClearOf(placements.filter { it.item.kind != candidate.item.kind })

/** The first cell in reading order where [item] fits among [placements], else column 0 of the row under the last row. */
fun firstGap(placements: List<Placement>, item: HomeItem): Placement {
    val rows = usedRows(placements)
    for (row in 0 until rows) {
        for (column in 0..HOME_COLUMNS - item.size.columns) {
            val candidate = Placement(item, column, row)
            if (candidate.isClearOf(placements)) return candidate
        }
    }
    return Placement(item, column = 0, row = rows)
}

/** Places each of [items], in order, at its first gap among those before it. */
fun pack(items: List<HomeItem>): List<Placement> = items.fold(emptyList()) { placed, item -> placed + firstGap(placed, item) }

/** The kinds Add a Widget lists: every available kind not on [layout], in the order of [WidgetKind]. */
fun addable(layout: HomeLayout, context: AvailabilityContext): List<WidgetKind> {
    val placed = layout.items.map { it.kind }.toSet()
    return WidgetKind.entries.filter { it !in placed && available(it, context) }
}

private val StartingItems = listOf(
    HomeItem(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo),
    HomeItem(WidgetKind.Clubs, WidgetSize.TwoByOne),
    HomeItem(WidgetKind.Requests, WidgetSize.OneByOne),
    HomeItem(WidgetKind.Wishlist, WidgetSize.OneByOne),
    HomeItem(WidgetKind.Stats, WidgetSize.TwoByOne),
    HomeItem(WidgetKind.Shelves, WidgetSize.ThreeByOne),
)

/**
 * The layout a reader with none starts with: the Starting Set less what [context] makes unavailable. Only the available
 * kinds are marked seen, so one that comes back later waits in Add a Widget as new.
 */
fun startingSet(context: AvailabilityContext): HomeLayout {
    val offered = WidgetKind.entries.filter { available(it, context) }.toSet()
    return HomeLayout(
        placements = pack(StartingItems.filter { it.kind in offered }),
        seen = offered,
        lastSizes = emptyMap(),
    )
}
