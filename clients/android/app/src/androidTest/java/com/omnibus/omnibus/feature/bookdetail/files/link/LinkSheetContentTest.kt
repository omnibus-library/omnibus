package com.omnibus.omnibus.feature.bookdetail.files.link

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.audiobook.formatlink.AlignedAudioFile
import com.omnibus.omnibus.data.audiobook.formatlink.AnchorPair
import com.omnibus.omnibus.data.audiobook.formatlink.BookAlignment
import com.omnibus.omnibus.data.audiobook.formatlink.BookAlignmentResult
import com.omnibus.omnibus.data.audiobook.formatlink.ChapterMatch
import com.omnibus.omnibus.data.audiobook.formatlink.FormatLink
import com.omnibus.omnibus.data.audiobook.formatlink.FormatLinkError
import com.omnibus.omnibus.data.audiobook.formatlink.FormatLinkRepository
import com.omnibus.omnibus.data.audiobook.formatlink.FormatLinkWriteResult
import com.omnibus.omnibus.data.audiobook.formatlink.LinkChoice
import com.omnibus.omnibus.data.audiobook.formatlink.ListeningPlace
import com.omnibus.omnibus.data.network.ConnectivityMonitor
import com.omnibus.omnibus.feature.bookdetail.detailText
import com.omnibus.omnibus.testing.pressBack
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val HOUR = 3600.0

private fun testAlignment(link: FormatLink? = null) = BookAlignment(
    ebookChapterStarts = List(24) { it / 24.0 },
    audioFiles = listOf(
        AlignedAudioFile(1, "Dune (Scott Brick).m4b", 10 * HOUR, emptyList()),
        AlignedAudioFile(2, "Dune (Full Cast).m4b", 10 * HOUR, emptyList()),
    ),
    anchorPairs = listOf(AnchorPair(0.38, 0.4)),
    match = ChapterMatch(22, 24, bySyncPoints = false),
    audioChapterMarks = 24,
    readingPercent = 38,
    listening = ListeningPlace(1, 3 * HOUR + 17 * 60),
    link = link,
)

private fun testLink(stale: Boolean = false, follow: Boolean = true, syncPoints: Int = 0) =
    FormatLink(LinkChoice.Sequence, stale, follow, syncPoints)

/** A server holding one book, whose writes wait on [gate] when there is one, and fail when [failing]. */
private class TestLinkServer(var book: BookAlignment) : FormatLinkRepository {
    var gate: CompletableDeferred<Unit>? = null
    var failing = false
    val confirms = mutableListOf<LinkChoice>()
    var unlinks = 0

    override suspend fun getAlignment(bookUuid: String) = BookAlignmentResult.Success(book)

    override suspend fun confirmLink(bookUuid: String, choice: LinkChoice): FormatLinkWriteResult {
        confirms += choice
        return write { it.copy(link = FormatLink(choice, stale = false, follow = it.link?.follow ?: true, syncPoints = 0)) }
    }

    override suspend fun unlink(bookUuid: String): FormatLinkWriteResult {
        unlinks++
        return write { it.copy(link = null) }
    }

    override suspend fun setFollow(bookUuid: String, enabled: Boolean) =
        write { it.copy(link = it.link?.copy(follow = enabled)) }

    private suspend fun write(change: (BookAlignment) -> BookAlignment): FormatLinkWriteResult {
        gate?.await()
        if (failing) return FormatLinkWriteResult.Failed(FormatLinkError.Unreachable)
        book = change(book)
        return FormatLinkWriteResult.Saved
    }
}

private class TestConnection : ConnectivityMonitor {
    override val isOnline = MutableStateFlow(true)
}

/** The sheet in its window, over the real ViewModel and a fake server. */
class LinkSheetContentTest {

    @get:Rule
    val rule = createComposeRule()

    private val connection = TestConnection()
    private lateinit var server: TestLinkServer
    private lateinit var viewModel: FormatLinkViewModel

    private fun openSheet(link: FormatLink? = null, centered: Boolean = false) {
        server = TestLinkServer(testAlignment(link))
        viewModel = FormatLinkViewModel("uuid-1", server, connection)
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                val state by viewModel.uiState.collectAsState()
                if (state.open) {
                    LinkSheet(
                        state = state,
                        actions = viewModel.sheetActions(),
                        onRequestClose = viewModel::requestClose,
                        onClosed = viewModel::closed,
                        centered = centered,
                    )
                }
            }
        }
        rule.runOnIdle { viewModel.open() }
        rule.onNodeWithTag(LinkTestTags.SHEET).assertIsDisplayed()
    }

    private fun tap(tag: String) {
        rule.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun assertOpen(open: Boolean) {
        rule.waitForIdle()
        assertEquals(open, viewModel.uiState.value.open)
        rule.onAllNodesWithTag(LinkTestTags.SHEET).assertCountEquals(if (open) 1 else 0)
    }

    /** Every way to leave, other than confirming. */
    private val waysOut = mapOf(
        "back" to { rule.pressBack() },
        "✕" to { rule.onNodeWithTag(LinkTestTags.CLOSE).performClick(); Unit },
        "the scrim" to {
            rule.onNodeWithContentDescription("Close sheet").performTouchInput { click(Offset(centerX, top + height * 0.04f)) }
            Unit
        },
        "a swipe" to {
            rule.onNodeWithTag(LinkTestTags.SHEET).performTouchInput {
                swipeDown(startY = top + 10f, endY = bottom + 2_000f, durationMillis = 150)
            }
            Unit
        },
    )

    @Test
    fun theLanesAreOneItemThatSaysEveryValue() {
        openSheet()
        rule.onNodeWithContentDescription(
            "Ebook · 24 chapters. Audiobook · 2 files · 20h. " +
                "You're reading: 38%. Maps to the audio: ≈ 8h. Last listened: 3h 17m",
        ).assertExists()
    }

    @Test
    fun theSheetStandsOnTheBottomOfTheWindowAndLeavesATenthAboveIt() {
        openSheet()
        tap(LinkTestTags.NARRATIONS)
        val window = rule.onNodeWithContentDescription("Close sheet").fetchSemanticsNode().boundsInWindow
        // Material titles the whole sheet, with its drag handle and the navigation bar's space, as a pane.
        val sheet = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))
            .fetchSemanticsNode().boundsInWindow
        assertEquals(window.bottom, sheet.bottom, 1f)
        assertTrue("${sheet.height} of ${window.height}", sheet.height <= window.height * 0.9f + 1f)
    }

    @Test
    fun aNarrationRedrawsTheLaneAndLinksWithThatFile() {
        openSheet()
        rule.onNodeWithTag(LinkTestTags.SEQUENCE).performScrollTo().assertIsSelected()
        tap(LinkTestTags.NARRATIONS)
        rule.onNodeWithTag(LinkTestTags.file(1)).assertIsSelected()
        tap(LinkTestTags.file(2))
        rule.onNodeWithText(detailText(R.string.book_detail_link_note_unsaved)).assertExists()
        rule.onNodeWithContentDescription("Ebook · 24 chapters. Audiobook · Dune (Full Cast).m4b · 10h", substring = true)
            .assertExists()

        tap(LinkTestTags.CONFIRM)
        assertOpen(false)
        assertEquals(listOf<LinkChoice>(LinkChoice.Narration(2)), server.confirms)
    }

    @Test
    fun unlinkAsksFirstAndCountsTheSyncPoints() {
        openSheet(testLink(syncPoints = 3))
        tap(LinkTestTags.ASK_UNLINK)
        rule.onNodeWithText(
            "Your ebook and audiobook will keep separate places again. The 3 sync points you set are discarded.",
        ).assertIsDisplayed()

        rule.onNodeWithTag(LinkTestTags.KEEP).performClick()
        rule.onNodeWithTag(LinkTestTags.CONFIRM).assertExists()
        assertEquals(0, server.unlinks)

        tap(LinkTestTags.ASK_UNLINK)
        tap(LinkTestTags.UNLINK)
        assertOpen(false)
        assertEquals(1, server.unlinks)
        assertEquals(LinkRowState.Offer, viewModel.uiState.value.row)
    }

    @Test
    fun unlinkDoesNotMentionSyncPointsWhenThereAreNone() {
        openSheet(testLink())
        tap(LinkTestTags.ASK_UNLINK)
        rule.onNodeWithText("Your ebook and audiobook will keep separate places again.").assertIsDisplayed()
    }

    @Test
    fun followIsOfferedOnlyWhileSyncIsOn() {
        openSheet(testLink(stale = true))
        rule.onAllNodesWithTag(LinkTestTags.FOLLOW).assertCountEquals(0)
        rule.onNodeWithText(detailText(R.string.book_detail_link_note_stale)).assertExists()
        rule.onNodeWithTag(LinkTestTags.ASK_UNLINK).assertExists()
        tap(LinkTestTags.CONFIRM)
        assertOpen(false)

        rule.runOnIdle { viewModel.open() }
        rule.onNodeWithTag(LinkTestTags.FOLLOW).performScrollTo().assertIsOn()
    }

    @Test
    fun aFailedFollowChangeGoesBackAndSaysWhy() {
        openSheet(testLink(follow = true))
        server.failing = true
        server.gate = CompletableDeferred()
        tap(LinkTestTags.FOLLOW)
        rule.onNodeWithTag(LinkTestTags.FOLLOW).assertIsOff().assertIsNotEnabled()
        server.gate?.complete(Unit)
        rule.onNodeWithTag(LinkTestTags.FOLLOW).assertIsOn().assertIsEnabled()
        rule.onNodeWithText(detailText(R.string.book_detail_link_follow_failed_no_answer)).assertExists()
    }

    @Test
    fun aFailedConfirmKeepsTheSheetAndTheChoice() {
        openSheet()
        server.failing = true
        tap(LinkTestTags.NARRATIONS)
        tap(LinkTestTags.CONFIRM)
        rule.onNodeWithText(detailText(R.string.book_detail_link_confirm_failed_no_answer)).assertExists()
        rule.onNodeWithTag(LinkTestTags.file(1)).assertIsSelected()
        assertOpen(true)
    }

    @Test
    fun offlineDisablesEveryChangeUntilTheConnectionReturns() {
        openSheet(testLink())
        connection.isOnline.value = false
        rule.onNodeWithText("You're offline. Linking needs a connection.").assertExists()
        val changes = listOf(LinkTestTags.CONFIRM, LinkTestTags.FOLLOW, LinkTestTags.ASK_UNLINK)
        changes.forEach { rule.onNodeWithTag(it).assertIsNotEnabled() }
        connection.isOnline.value = true
        changes.forEach { rule.onNodeWithTag(it).assertIsEnabled() }
    }

    @Test
    fun everyWayOutClosesAnUnchangedSheetAtOnce() {
        openSheet()
        waysOut.forEach { (name, leave) ->
            leave()
            rule.waitForIdle()
            assertFalse("$name left the sheet open", viewModel.uiState.value.open)
            rule.runOnIdle { viewModel.open() }
            rule.onNodeWithTag(LinkTestTags.SHEET).assertIsDisplayed()
        }
    }

    @Test
    fun everyWayOutAsksBeforeDroppingAChangedChoice() {
        openSheet()
        tap(LinkTestTags.NARRATIONS)
        waysOut.forEach { (name, leave) ->
            leave()
            rule.waitForIdle()
            assertTrue("$name did not ask", viewModel.uiState.value.confirmingDiscard)
            rule.onNodeWithTag(LinkTestTags.KEEP_CHOOSING).performClick()
            assertOpen(true)
            rule.onNodeWithTag(LinkTestTags.file(1)).assertIsSelected()
        }
        rule.pressBack()
        rule.onNodeWithTag(LinkTestTags.DISCARD).performClick()
        assertOpen(false)
        assertEquals(emptyList<LinkChoice>(), server.confirms)
    }

    @Test
    fun noWayOutWorksWhileALinkIsBeingSaved() {
        openSheet()
        server.gate = CompletableDeferred()
        tap(LinkTestTags.CONFIRM)
        rule.onNodeWithText(detailText(R.string.book_detail_link_saving)).assertExists()
        waysOut.forEach { (name, leave) ->
            leave()
            rule.waitForIdle()
            assertTrue("$name closed the sheet", viewModel.uiState.value.open)
            rule.onNodeWithTag(LinkTestTags.SHEET).assertIsDisplayed()
        }
        server.gate?.complete(Unit)
        assertOpen(false)
    }

    @Test
    fun theWideFormAsksAndClosesTheSameWay() {
        openSheet(centered = true)
        rule.onNodeWithTag(LinkTestTags.DIALOG).assertIsDisplayed()
        tap(LinkTestTags.NARRATIONS)
        rule.pressBack()
        rule.onNodeWithTag(LinkTestTags.KEEP_CHOOSING).performClick()
        tap(LinkTestTags.SEQUENCE)
        rule.pressBack()
        assertOpen(false)
    }
}
