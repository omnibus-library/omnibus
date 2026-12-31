package com.omnibus.omnibus.feature.home

import androidx.compose.ui.graphics.Color
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetData
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.library.Book
import com.omnibus.omnibus.feature.library.continuePointsOf
import com.omnibus.omnibus.feature.library.ui.continueCardColors
import com.omnibus.omnibus.ui.theme.Oklch

/**
 * The book the top of Home takes its tone from: the book the first widget shows, when that widget is about one book.
 *
 * @param items The widgets Home shows, in layout order.
 * @param states Where each widget's data stands.
 * @param shownPage The page the first widget has settled on, for a widget that swipes between books.
 */
fun leadingWashBook(items: List<HomeItem>, states: Map<WidgetKind, WidgetState<WidgetData>>, shownPage: Int): Book? {
    val first = items.firstOrNull() ?: return null
    val data = (states[first.kind] as? WidgetState.Loaded)?.value
    return when (data) {
        is WidgetData.CurrentRead -> continuePointsOf(data.points).getOrNull(shownPage)?.book
        is WidgetData.Clubs -> data.clubs.getOrNull(shownPage)?.currentBook
        else -> null
    }
}

/** The colour the wash starts from at the top of Home: the Continue card's rule for a tone on a light or dark ground. */
fun homeWashColors(tone: Oklch, lightGround: Boolean): Color = continueCardColors(tone, lightGround).baseStart
