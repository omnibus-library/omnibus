package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import com.omnibus.omnibus.data.bookprogress.BookChapterListResult
import com.omnibus.omnibus.data.bookprogress.BookChaptersResult
import com.omnibus.omnibus.data.bookprogress.BookProgressRepository
import com.omnibus.omnibus.data.bookprogress.BookProgressResult
import com.omnibus.omnibus.data.bookprogress.ReadingSessionsResult
import com.omnibus.omnibus.data.highlights.Highlight
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.data.highlights.HighlightDeleteResult
import com.omnibus.omnibus.data.highlights.HighlightDraft
import com.omnibus.omnibus.data.highlights.HighlightNoteResult
import com.omnibus.omnibus.data.highlights.HighlightRecolorResult
import com.omnibus.omnibus.data.highlights.HighlightWriteResult
import com.omnibus.omnibus.data.highlights.HighlightsRepository
import com.omnibus.omnibus.data.highlights.HighlightsState
import com.omnibus.omnibus.data.library.ProgressRecord
import com.omnibus.omnibus.di.TimeSource
import com.omnibus.omnibus.feature.bookdetail.progress.BookChapter
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf

internal const val TAB_BOOK_UUID = "book-uuid"
internal const val TAB_NOW_MILLIS = 1_793_620_800_000L

/** A highlight in spine document [spine], which [chaptersOf] makes chapter `spine + 1`. */
internal fun tabHighlight(
    id: Long,
    spine: Int,
    color: HighlightColor = HighlightColor.Amber,
    createdAt: Long = id,
    text: String? = "Passage $id",
    note: String? = null,
    at: Int = 2,
) = Highlight(
    id = id,
    text = text,
    note = note,
    color = color,
    location = "epubcfi(/6/${(spine + 1) * 2}!/4/$at,/1:0,/1:5)",
    format = "epub",
    createdAtMillis = createdAt,
    fraction = null,
    spineIndex = spine,
    chapterTitle = null,
)

internal fun chaptersOf(count: Int) = BookChaptersResult.Success(
    ebookChapters = List(count) { BookChapter(it, "Chapter ${it + 1}", it.toFloat() / count, spineIndex = it) },
    audioChapters = emptyList(),
    audioFileId = null,
    audioTotalSeconds = null,
)

/** A highlights repository over a list, which a delete or a recolour changes as the server's confirmation would. */
internal class FakeHighlights(initial: List<Highlight>) : HighlightsRepository {
    val state = MutableStateFlow<HighlightsState>(HighlightsState.Loaded(initial))

    /** Answers a delete; the row leaves the list when it says Deleted. */
    var onDelete: suspend (Long) -> HighlightDeleteResult = { HighlightDeleteResult.Deleted }

    /** Answers a recolour; the row takes the colour when it says Recolored. */
    var onRecolor: suspend (Long, HighlightColor) -> HighlightRecolorResult = { _, _ -> HighlightRecolorResult.Recolored }

    private fun update(change: (List<Highlight>) -> List<Highlight>) {
        state.value = HighlightsState.Loaded(change((state.value as HighlightsState.Loaded).highlights))
    }

    override fun getHighlightsFlow(bookUuid: String): Flow<HighlightsState> = state

    override suspend fun refresh(bookUuid: String) = Unit

    override suspend fun addHighlight(draft: HighlightDraft): HighlightWriteResult = error("not used")

    override suspend fun deleteHighlight(bookUuid: String, id: Long): HighlightDeleteResult =
        onDelete(id).also { if (it is HighlightDeleteResult.Deleted) update { list -> list.filter { h -> h.id != id } } }

    override suspend fun recolorHighlight(bookUuid: String, id: Long, color: HighlightColor): HighlightRecolorResult =
        onRecolor(id, color).also {
            if (it is HighlightRecolorResult.Recolored) {
                update { list -> list.map { h -> if (h.id == id) h.copy(color = color) else h } }
            }
        }

    override suspend fun updateHighlightNote(bookUuid: String, id: Long, note: String?): HighlightNoteResult =
        error("not used")
}

/** A book's progress that answers as scripted at once. */
internal class FakeProgress(
    private val chapters: BookChaptersResult = chaptersOf(3),
    private val chapterList: BookChapterListResult = BookChapterListResult.Success(false, 0, emptyList()),
    private val records: List<ProgressRecord> = emptyList(),
) : BookProgressRepository {
    override fun getBookProgressFlow(bookUuid: String): Flow<BookProgressResult> =
        flowOf(BookProgressResult.Success(records, fromServer = true))

    override suspend fun getChapters(bookUuid: String): BookChaptersResult = chapters

    override suspend fun getChapterList(bookUuid: String): BookChapterListResult = chapterList

    override suspend fun getSessions(bookUuid: String): ReadingSessionsResult = ReadingSessionsResult.Success(emptyList())
}

/** The tab over a real [HighlightsViewModel] and the fakes, in a scrolling column as the book page hosts it. */
internal fun ComposeContentTestRule.setHighlightsTab(
    highlights: FakeHighlights,
    progress: FakeProgress = FakeProgress(),
    onHandlers: (HighlightsViewModel) -> HighlightsHandlers = { it.handlers() },
    rowActions: @androidx.compose.runtime.Composable androidx.compose.foundation.layout.RowScope.(HighlightRowModel, HighlightsViewModel) -> Unit = { _, _ -> },
): HighlightsViewModel {
    val viewModel = HighlightsViewModel(TAB_BOOK_UUID, hasEpub = true, hasPdf = false, highlights, progress, TimeSource { TAB_NOW_MILLIS })
    setContent {
        OmnibusTheme(darkTheme = true) {
            LaunchedEffect(Unit) { viewModel.reload(1) }
            val state by viewModel.uiState.collectAsState()
            Column(Modifier.verticalScroll(rememberScrollState())) {
                HighlightsContent(state, onHandlers(viewModel), rowActions = { row -> rowActions(row, viewModel) })
            }
        }
    }
    return viewModel
}
