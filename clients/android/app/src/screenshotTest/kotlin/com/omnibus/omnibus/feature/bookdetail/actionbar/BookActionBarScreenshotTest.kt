package com.omnibus.omnibus.feature.bookdetail.actionbar

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.feature.bookdetail.BookDetailDestination
import com.omnibus.omnibus.feature.bookdetail.shotBook
import com.omnibus.omnibus.feature.library.ui.coverIdentity
import com.omnibus.omnibus.feature.library.ui.isLightGround
import com.omnibus.omnibus.screenshot.Shot
import com.omnibus.omnibus.ui.theme.OmnibusTheme

// Cropped to the bar at a phone's width: the labels show in full and a glyph is a large share of the image.

/** The bar with its round buttons: the main button labelled [label], and [actions] beside it. */
@Composable
private fun BarShot(label: ActionLabel, actions: List<RoundAction>) {
    Shot {
        val book = shotBook()
        Box(Modifier.width(411.dp).padding(16.dp)) {
            BookActionBar(
                model = ActionBarModel.Primary(label, fill = 0.4f, BookDetailDestination.Reader(book.uuid)),
                colors = actionBarColors(book),
                onNavigate = {},
                reducedMotion = true,
                extras = {
                    RoundButtons(
                        actions = actions,
                        listenColors = listenButtonColors(
                            book.coverIdentity().tone,
                            isLightGround(OmnibusTheme.palette.bg0),
                        ),
                        onRead = {},
                        onListen = {},
                        onImmersiveRead = {},
                    )
                },
            )
        }
    }
}

@Composable
private fun ReadingBarShot() {
    val uuid = shotBook().uuid
    BarShot(
        ActionLabel.ContinueReading(chapter = null),
        listOf(
            RoundAction.Listen(true, ListenTarget.Open(BookDetailDestination.Player(uuid, 7L))),
            RoundAction.ImmersiveRead(BookDetailDestination.Reader(uuid), 7L, loadsAudio = true),
        ),
    )
}

/** The main button reading, with Listen and Immersive read beside it. */
@PreviewTest
@PreviewLightDark
@Composable
fun BookActionBarReading() {
    ReadingBarShot()
}

/** The same bar right to left: the badge on Read along sits at the bottom-trailing corner, which is now the left. */
@PreviewTest
@PreviewLightDark
@Composable
fun BookActionBarReadingRtl() {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        ReadingBarShot()
    }
}

/** The main button listening, with Read and Immersive read beside it. */
@PreviewTest
@PreviewLightDark
@Composable
fun BookActionBarListening() {
    val uuid = shotBook().uuid
    BarShot(
        ActionLabel.ContinueListening,
        listOf(
            RoundAction.Read(BookDetailDestination.Reader(uuid)),
            RoundAction.ImmersiveRead(BookDetailDestination.Reader(uuid), 7L, loadsAudio = true),
        ),
    )
}

/** The main button reading, with Listen dimmed because the audiobook can't open offline. */
@PreviewTest
@PreviewLightDark
@Composable
fun BookActionBarListenOffline() {
    val uuid = shotBook().uuid
    BarShot(
        ActionLabel.ContinueReading(chapter = null),
        listOf(
            RoundAction.Listen(false, ListenTarget.Open(BookDetailDestination.Player(uuid, 7L))),
            RoundAction.ImmersiveRead(BookDetailDestination.Reader(uuid), 7L, loadsAudio = false),
        ),
    )
}
