package com.omnibus.omnibus.feature.bookdetail.files.details

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.omnibus.omnibus.R
import com.omnibus.omnibus.feature.bookdetail.detailText
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

/** The Details list at the end of the Files tab: how values are copied and read out. */
class BookDetailsTest {

    @get:Rule
    val rule = createComposeRule()

    private val tags = BookDetailsTestTags

    private fun show(items: List<DetailItem>) {
        rule.setContent {
            OmnibusTheme(darkTheme = true) { BookDetails(items, Modifier.fillMaxWidth()) }
        }
        rule.waitForIdle()
    }

    // TC-7 (AC3): a value cut on screen is still read out whole. BookDetailsScreenshotTest shows the cut.
    @Test
    fun tc7_aCutValueIsReadOutWhole() {
        val long = "Start_" + "x".repeat(300) + "_end.epub"
        show(listOf(DetailItem(DetailRow.Files, long)))

        rule.onNodeWithTag(tags.row(DetailRow.Files))
            .assertContentDescriptionEquals(detailText(R.string.book_detail_details_row_description, "Files", long))
    }

    @Test
    fun theFilesRowIsReadAsFilesThenEveryFilename() {
        show(listOf(DetailItem(DetailRow.Files, listOf("Piranesi.epub", "Piranesi.m4b"))))

        rule.onNodeWithTag(tags.row(DetailRow.Files)).assertContentDescriptionEquals(
            detailText(R.string.book_detail_details_row_description, "Files", "Piranesi.epub, Piranesi.m4b"),
        )
        shownLines().assertCountEquals(2)
        rule.onNodeWithTag(tags.toggle(DetailRow.Files)).assertDoesNotExist()
    }

    @Test
    fun fourFilesShowAllFourAndNoButton() {
        show(listOf(DetailItem(DetailRow.Files, files(4))))

        shownLines().assertCountEquals(4)
        rule.onNodeWithTag(tags.toggle(DetailRow.Files)).assertDoesNotExist()
    }

    @Test
    fun thirteenFilesShowFourUntilViewAllIsPressed() {
        show(listOf(DetailItem(DetailRow.Files, files(13))))
        val toggle = rule.onNodeWithTag(tags.toggle(DetailRow.Files), useUnmergedTree = true)

        shownLines().assertCountEquals(4)
        toggle.assertTextEquals("View all 13 files")

        toggle.performClick()
        shownLines().assertCountEquals(13)
        toggle.assertTextEquals("Show fewer")

        toggle.performClick()
        shownLines().assertCountEquals(4)
        toggle.assertTextEquals("View all 13 files")
    }

    @Test
    fun aCollapsedRowIsStillReadWithEveryFilename() {
        val names = files(13)
        show(listOf(DetailItem(DetailRow.Files, names)))

        rule.onNodeWithTag(tags.row(DetailRow.Files)).assertContentDescriptionEquals(
            detailText(R.string.book_detail_details_row_description, "Files", names.joinToString(", ")),
        )
    }

    @Test
    fun aRowComposedAgainStartsCollapsed() {
        var onScreen by mutableStateOf(true)
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                if (onScreen) BookDetails(listOf(DetailItem(DetailRow.Files, files(13))), Modifier.fillMaxWidth())
            }
        }
        rule.onNodeWithTag(tags.toggle(DetailRow.Files), useUnmergedTree = true).performClick()
        shownLines().assertCountEquals(13)

        onScreen = false
        rule.waitForIdle()
        onScreen = true
        rule.waitForIdle()

        shownLines().assertCountEquals(4)
    }

    /** The lines the Files row shows. */
    private fun shownLines() = rule.onNodeWithTag(tags.value(DetailRow.Files), useUnmergedTree = true).onChildren()

    /** [count] part names, in part order. */
    private fun files(count: Int) = List(count) { "Part ${it + 1}.mp3" }

    // TC-8 (AC3)
    @Test
    fun tc8_copyingFromACutValueStoresAllOfIt() {
        val clipboard = RecordingClipboard()

        runBlocking {
            WholeValueClipboard(clipboard, "Start_whole_end.epub")
                .setClipEntry(ClipEntry(ClipData.newPlainText(null, "Start_wh…ole_end.epub")))
        }

        assertEquals("Start_whole_end.epub", clipboard.stored?.clipData?.getItemAt(0)?.text?.toString())
    }

    /** A clipboard that keeps what it is given. */
    private class RecordingClipboard : Clipboard {
        var stored: ClipEntry? = null

        override suspend fun getClipEntry(): ClipEntry? = stored

        override suspend fun setClipEntry(clipEntry: ClipEntry?) {
            stored = clipEntry
        }

        override val nativeClipboard: ClipboardManager
            get() = InstrumentationRegistry.getInstrumentation().targetContext
                .getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    }
}
