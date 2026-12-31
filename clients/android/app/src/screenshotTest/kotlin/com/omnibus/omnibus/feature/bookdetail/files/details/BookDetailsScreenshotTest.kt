package com.omnibus.omnibus.feature.bookdetail.files.details

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.screenshot.Shot

@PreviewTest
@PreviewLightDark
@Composable
fun BookDetailsRows() {
    BookDetailsShot(
        listOf(
            DetailItem(DetailRow.Publisher, "Spencer Blackett"),
            DetailItem(DetailRow.Language, "English"),
            DetailItem(DetailRow.Files, listOf("hound.epub", "hound.m4b")),
        ),
    )
}

@PreviewTest
@PreviewLightDark
@Composable
fun BookDetailsOneRow() {
    BookDetailsShot(listOf(DetailItem(DetailRow.Files, "hound.epub")))
}

/** A long value is cut in the middle, on two lines. */
@PreviewTest
@PreviewLightDark
@Composable
fun BookDetailsLongValue() {
    BookDetailsShot(listOf(DetailItem(DetailRow.Files, "Start_" + "x".repeat(300) + "_end.epub")))
}

/** Each file wraps on its own: a part's name long enough for two lines keeps its part number. */
@PreviewTest
@PreviewLightDark
@Composable
fun BookDetailsLongFilenames() {
    BookDetailsShot(
        listOf(
            DetailItem(
                DetailRow.Files,
                listOf(
                    "A Crown of Swords.epub",
                    "A Crown of Swords - Part 01 of 12 (Unabridged).mp3",
                    "A Crown of Swords - Part 02 of 12 (Unabridged).mp3",
                ),
            ),
        ),
    )
}

/** More than four files: the first four under "View all 13 files". Composed anew, the row is collapsed. */
@PreviewTest
@PreviewLightDark
@Composable
fun BookDetailsManyFilesCollapsed() {
    BookDetailsShot(
        listOf(
            DetailItem(DetailRow.Publisher, "Tor Books"),
            DetailItem(
                DetailRow.Files,
                listOf("A Crown of Swords.epub") + List(12) { "A Crown of Swords - Part ${it + 1}.mp3" },
            ),
        ),
    )
}

@Composable
private fun BookDetailsShot(items: List<DetailItem>) {
    Shot {
        BookDetails(items, Modifier.fillMaxWidth())
    }
}
