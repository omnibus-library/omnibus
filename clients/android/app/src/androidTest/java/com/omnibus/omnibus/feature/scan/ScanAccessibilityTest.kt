package com.omnibus.omnibus.feature.scan

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.scan.ScanOutcome
import com.omnibus.omnibus.data.search.LibraryHit
import com.omnibus.omnibus.feature.scan.camera.CameraAvailability
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ScanAccessibilityTest {

    @get:Rule
    val rule = createComposeRule()

    /** A stage to check, named so a failure says which. */
    private class Step(val name: String, val stage: ScanStage, val camera: FakeBarcodeCamera = FakeBarcodeCamera())

    /** Composes each step in turn, each from scratch, and runs [check] on it once Compose is idle. */
    private fun stepThrough(steps: List<Step>, check: (name: String) -> Unit) {
        var current by mutableStateOf(steps.first())
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                key(current.name) {
                    ScanScreenContent(
                        uiState = ScanUIState(stage = current.stage),
                        camera = current.camera,
                        actions = ScanActions(),
                        wide = false,
                        reducedMotion = true,
                    )
                }
            }
        }
        steps.forEach { step ->
            rule.runOnIdle { current = step }
            rule.waitForIdle()
            check(step.name)
        }
    }

    /** Every node a reader can click or toggle on the stage is at least 48 dp high and wide. */
    private fun assertEveryTargetIsAtLeast48dp(stage: String) {
        val minimumPx = with(rule.density) { 48.dp.toPx() }
        val targets = rule.onAllNodes(hasClickAction()).fetchSemanticsNodes()
        assertTrue("$stage: the stage has no clickable nodes to check", targets.isNotEmpty())
        targets.forEach { node ->
            // The layout size, not the part inside the window: a stage that scrolls clips its lower targets on a small screen.
            val size = node.size
            assertTrue(
                "$stage: a target is ${size.width} x ${size.height} px, below $minimumPx px",
                size.height >= minimumPx && size.width >= minimumPx,
            )
        }
    }

    // TC-42 (#317, #335, #336)
    @Test
    fun tc42_everyStagesTargetsAreAtLeast48dp() {
        val book = scanBook()
        val record = scanRecord()
        val hit = LibraryHit("book-1", "The Overstory", "Richard Powers", null, listOf("EPUB"), null, null)
        val unresolved = ScanStage.Outcome(ScanOutcome.Unresolved, "9781635575636", FoundVia.Scan)
        val steps = listOf(
            Step(
                "viewfinder",
                ScanStage.Viewfinder(lookupFailed = LookupFailure("9780393636529", FoundVia.Scan)),
                FakeBarcodeCamera(hasFlash = true),
            ),
            Step("manual", ScanStage.Manual(text = "978-0-306-40615-7")),
            Step(
                "camera unavailable",
                ScanStage.Viewfinder(),
                FakeBarcodeCamera(availability = CameraAvailability.PermanentlyDenied),
            ),
            Step("in library", ScanStage.Outcome(ScanOutcome.InLibraryUnowned(book), "9780393636529", FoundVia.Scan)),
            Step("on wishlist", ScanStage.Outcome(ScanOutcome.OnWishlist(book), "9780393636529", FoundVia.Scan)),
            Step("not in library", ScanStage.Outcome(ScanOutcome.NotInLibrary(record), "9781635575636", FoundVia.Scan)),
            Step(
                "one close match",
                ScanStage.Outcome(ScanOutcome.CloseMatch(listOf(book), record), "9781635575636", FoundVia.Scan),
            ),
            Step(
                "several close matches",
                ScanStage.Outcome(
                    ScanOutcome.CloseMatch(listOf(scanBook(uuid = "book-1"), scanBook(uuid = "book-2")), record),
                    "9781635575636",
                    FoundVia.Scan,
                    wishlistedCandidates = setOf("book-1"),
                ),
            ),
            Step("unresolved", unresolved),
            Step("title search", ScanStage.TitleSearch(query = "dune", results = listOf(record))),
            Step(
                "library picker",
                ScanStage.LibraryPicker(query = "over", hits = listOf(hit), total = 1, returnTo = unresolved),
            ),
            Step(
                "checked in",
                ScanStage.Success(book.title, SuccessCover.Library(book), book.uuid, SuccessKind.CheckedIn),
            ),
            Step(
                "wishlisted",
                ScanStage.Success(record.title, SuccessCover.Provider(record), "wish-1", SuccessKind.Wishlisted),
            ),
        )

        stepThrough(steps, ::assertEveryTargetIsAtLeast48dp)
    }

    // TC-43 (#317, #335)
    @Test
    fun tc43_everyStagesTitleIsAPoliteHeading() {
        val book = scanBook()
        val unresolved = ScanStage.Outcome(ScanOutcome.Unresolved, "9781635575636", FoundVia.Scan)
        val steps = listOf(
            Step("viewfinder", ScanStage.Viewfinder()),
            Step("outcome", ScanStage.Outcome(ScanOutcome.AlreadyOwned(book), "9780393636529", FoundVia.Scan)),
            Step(
                "close match",
                ScanStage.Outcome(ScanOutcome.CloseMatch(listOf(book), scanRecord()), "9781635575636", FoundVia.Scan),
            ),
            Step("unresolved", unresolved),
            Step("title search", ScanStage.TitleSearch()),
            Step("library picker", ScanStage.LibraryPicker(returnTo = unresolved)),
            Step(
                "success",
                ScanStage.Success(book.title, SuccessCover.Library(book), book.uuid, SuccessKind.CheckedIn),
            ),
        )

        stepThrough(steps) { stage ->
            val title = rule.onNodeWithTag(ScanTestTags.TITLE, useUnmergedTree = true).fetchSemanticsNode().config
            assertTrue("$stage: the title is a heading", SemanticsProperties.Heading in title)
            assertEquals("$stage: the title's live region", LiveRegionMode.Polite, title.getOrNull(SemanticsProperties.LiveRegion))
            when (stage) {
                "viewfinder" -> rule.onNodeWithTag(ScanTestTags.VIEWFINDER, useUnmergedTree = true).assert(
                    SemanticsMatcher.expectValue(
                        SemanticsProperties.ContentDescription,
                        listOf(scanText(R.string.scan_viewfinder_description)),
                    ),
                )
                // The merged tree is what TalkBack reads: the canvas sits under a node that clears semantics, so it isn't in it.
                "success" -> rule.onNodeWithTag(ScanTestTags.CELEBRATION).assertDoesNotExist()
            }
        }
    }
}
