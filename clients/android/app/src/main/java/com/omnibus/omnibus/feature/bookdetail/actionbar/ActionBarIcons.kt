package com.omnibus.omnibus.feature.bookdetail.actionbar

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

private const val BOOK_LEFT_PAGE = "M12 6.5C10.4 5.2 8 4.5 4.5 4.5H3v13.5h1.5c3.5 0 5.9.7 7.5 2"
private const val BOOK_RIGHT_PAGE = "M12 6.5c1.6-1.3 4-2 7.5-2H21v13.5h-1.5c-3.5 0-5.9.7-7.5 2"
private const val BOOK_SPINE = "M12 6.5v13.5"
private const val BOOK_STROKE = 1.8f
private const val BOOK_SCALE = 22f / 24f
private const val BADGE_SCALE = 12f / 24f

// Copied from res/drawable/ic_category_audiobooks.xml, whose 24 by 24 art spans 3 to 21 on both axes.
private const val HEADPHONES =
    "M3,14h3a2,2 0 0,1 2,2v3a2,2 0 0,1 -2,2H5a2,2 0 0,1 -2,-2v-7a9,9 0 0,1 18,0v7a2,2 0 0,1 -2,2h-1" +
        "a2,2 0 0,1 -2,-2v-3a2,2 0 0,1 2,-2h3"

// The viewport rectangle and a circle of diameter 17 near its bottom-trailing corner, wound the other way so the
// non-zero clip leaves the circle empty.
private const val BADGE_CUT_OUT = "M0 0H28V28H0ZM28 19.5a8.5 8.5 0 1 0-17 0a8.5 8.5 0 1 0 17 0Z"

private fun ImageVector.Builder.addStroke(pathData: String, width: Float): ImageVector.Builder = addPath(
    pathData = addPathNodes(pathData),
    fill = null,
    stroke = SolidColor(Color.White),
    strokeLineWidth = width,
    strokeLineCap = StrokeCap.Round,
    strokeLineJoin = StrokeJoin.Round,
)

private fun ImageVector.Builder.addBook(): ImageVector.Builder = this
    .addStroke(BOOK_LEFT_PAGE, BOOK_STROKE)
    .addStroke(BOOK_RIGHT_PAGE, BOOK_STROKE)
    .addStroke(BOOK_SPINE, BOOK_STROKE)

/** The open book for the reading labels, drawn in code from the design's 24 by 24 path. */
internal val OpenBookIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ActionBarOpenBook",
        defaultWidth = 21.dp,
        defaultHeight = 21.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    )
        .addBook()
        .build()
}

/** The open book with a headphones badge in a round cut-out at its bottom-trailing corner, for Read along. */
internal val ReadAlongIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ActionBarReadAlong",
        defaultWidth = 28.dp,
        defaultHeight = 28.dp,
        viewportWidth = 28f,
        viewportHeight = 28f,
        autoMirror = true,
    )
        .addGroup(clipPathData = addPathNodes(BADGE_CUT_OUT))
        .addGroup(scaleX = BOOK_SCALE, scaleY = BOOK_SCALE)
        .addBook()
        .clearGroup()
        .clearGroup()
        // Centred on the cut-out, with the stroke widened so the scaled headphones weigh as much as the book.
        .addGroup(scaleX = BADGE_SCALE, scaleY = BADGE_SCALE, translationX = 13.5f, translationY = 13.5f)
        .addStroke(HEADPHONES, BOOK_STROKE * BOOK_SCALE / BADGE_SCALE)
        .build()
}
