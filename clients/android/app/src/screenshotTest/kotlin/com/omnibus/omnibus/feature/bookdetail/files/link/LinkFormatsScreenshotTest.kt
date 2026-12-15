package com.omnibus.omnibus.feature.bookdetail.files.link

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.data.audiobook.formatlink.AlignedAudioFile
import com.omnibus.omnibus.data.audiobook.formatlink.AnchorPair
import com.omnibus.omnibus.data.audiobook.formatlink.BookAlignment
import com.omnibus.omnibus.data.audiobook.formatlink.ChapterMatch
import com.omnibus.omnibus.data.audiobook.formatlink.FormatLink
import com.omnibus.omnibus.data.audiobook.formatlink.LinkChoice
import com.omnibus.omnibus.data.audiobook.formatlink.ListeningPlace
import com.omnibus.omnibus.screenshot.Shot
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius

private const val HOUR = 3600.0
private const val MINUTE = 60.0

/** [count] chapters of uneven length, as starts from 0 to 1. */
private fun chapters(count: Int) = List(count) { (it + (it % 3) * 0.2) / count }

private fun audioFile(id: Long, name: String, seconds: Double, chapters: Int) =
    AlignedAudioFile(id, name, seconds, chapters(chapters).map { it * seconds })

private val OneFile = listOf(audioFile(1, "Dune.m4b", 11 * HOUR + 20 * MINUTE, 24))

private val ThreeFiles = listOf(
    audioFile(1, "Dune 1.m4b", 3 * HOUR + 50 * MINUTE, 8),
    audioFile(2, "Dune 2.m4b", 3 * HOUR + 50 * MINUTE, 8),
    audioFile(3, "Dune 3.m4b", 3 * HOUR + 40 * MINUTE, 8),
)

private val TwoNarrations = listOf(
    audioFile(1, "Dune (Scott Brick).m4b", 21 * HOUR + 2 * MINUTE, 24),
    audioFile(2, "Dune (Full Cast).m4b", 19 * HOUR + 44 * MINUTE, 24),
)

/** Dune at 38% in the ebook and 3h 17m in the audio, with 22 of 24 chapters matched. */
private fun dune(
    files: List<AlignedAudioFile> = OneFile,
    link: FormatLink? = null,
    listening: ListeningPlace? = ListeningPlace(1, 3 * HOUR + 17 * MINUTE),
) = BookAlignment(
    ebookChapterStarts = chapters(24),
    audioFiles = files,
    anchorPairs = listOf(AnchorPair(0.2, 0.22), AnchorPair(0.38, 0.4105), AnchorPair(0.8, 0.82)),
    match = ChapterMatch(22, 24, bySyncPoints = false),
    audioChapterMarks = 24,
    readingPercent = 38,
    listening = listening,
    link = link,
)

private fun linked(stale: Boolean = false, syncPoints: Int = 0) =
    FormatLink(LinkChoice.Sequence, stale = stale, follow = true, syncPoints = syncPoints)

private fun sheet(alignment: BookAlignment) = FormatLinkUIState(
    open = true,
    alignment = alignment,
    follow = alignment.link?.takeUnless { it.stale }?.follow,
)

/** The sheet's body on the sheet's ground, without the window a preview can't draw. */
@Composable
private fun SheetShot(state: FormatLinkUIState) = Shot {
    Surface(
        color = OmnibusTheme.palette.bg1,
        shape = RoundedCornerShape(topStart = Radius.xl, topEnd = Radius.xl),
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    ) {
        LinkSheetContent(state, LinkSheetActions(), Modifier.padding(top = 20.dp))
    }
}

@PreviewTest
@PreviewLightDark
@Composable
private fun RowsShot() = Shot {
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        LinkRowState.entries.forEach { LinkRow(it, onClick = {}) }
    }
}

@PreviewTest
@PreviewLightDark
@Composable
private fun NotLinkedShot() = SheetShot(sheet(dune()))

@PreviewTest
@PreviewLightDark
@Composable
private fun SequenceShot() = SheetShot(sheet(dune(files = ThreeFiles)))

@PreviewTest
@PreviewLightDark
@Composable
private fun NarrationsShot() = SheetShot(
    sheet(dune(files = TwoNarrations, listening = ListeningPlace(1, 4 * HOUR + 38 * MINUTE)))
        .copy(choice = LinkChoice.Narration(1), choiceChanged = true),
)

@PreviewTest
@PreviewLightDark
@Composable
private fun LinkedShot() = SheetShot(sheet(dune(link = linked())))

@PreviewTest
@PreviewLightDark
@Composable
private fun UnlinkAsksShot() = SheetShot(sheet(dune(link = linked(syncPoints = 3))).copy(askingUnlink = true))

@PreviewTest
@PreviewLightDark
@Composable
private fun StaleOfflineShot() = SheetShot(sheet(dune(link = linked(stale = true))).copy(isOnline = false))

@PreviewTest
@PreviewLightDark
@Composable
private fun ConfirmFailedShot() = SheetShot(
    sheet(dune()).copy(failure = LinkFailure(LinkAction.Confirm, LinkFailureReason.NoAnswer)),
)

/** A book opened in neither format, whose EPUB isn't measured and whose audio has no chapters. */
@PreviewTest
@PreviewLightDark
@Composable
private fun NothingToCompareShot() = SheetShot(
    sheet(
        dune(files = listOf(audioFile(1, "Dune.m4b", 11 * HOUR + 20 * MINUTE, 0)), listening = null).copy(
            ebookChapterStarts = null,
            anchorPairs = emptyList(),
            match = null,
            audioChapterMarks = 0,
            readingPercent = null,
        ),
    ),
)

@PreviewTest
@PreviewLightDark
@Composable
private fun LoadFailedShot() = SheetShot(FormatLinkUIState(open = true, loadFailed = true))

@PreviewTest
@Preview(widthDp = 840)
@Composable
private fun WideShot() = Shot(darkTheme = true) {
    Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.TopCenter) {
        LinkDialogCard(sheet(dune()), LinkSheetActions())
    }
}
