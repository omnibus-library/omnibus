package com.omnibus.omnibus.feature.bookdetail.highlights

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnibus.omnibus.data.bookprogress.BookChapterListResult
import com.omnibus.omnibus.data.bookprogress.BookChaptersResult
import com.omnibus.omnibus.data.bookprogress.BookProgressRepository
import com.omnibus.omnibus.data.bookprogress.BookProgressResult
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.data.highlights.HighlightDeleteResult
import com.omnibus.omnibus.data.highlights.HighlightRecolorResult
import com.omnibus.omnibus.data.highlights.HighlightsRepository
import com.omnibus.omnibus.data.highlights.HighlightsState
import com.omnibus.omnibus.di.TimeSource
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * What the Highlights list shows. [nowMillis] dates the footers and is read when the state is built.
 */
data class HighlightsUIState(
    val content: HighlightsUIContent = HighlightsUIContent.Loading,
    val nowMillis: Long = 0L,
)

/** Whether the tab groups the highlights by chapter or lists them all under the map. */
enum class HighlightsView { Chapters, All }

/** The question whether to delete the highlight with [id]; [inFlight] once the reader said yes and the server hasn't answered. */
data class DeleteUi(val id: Long, val inFlight: Boolean)

/** Something the tab tells the reader that doesn't belong in its list. */
enum class HighlightsMessage { RecolorFailed, DeleteFailed }

/** The search field and what it is searching. [query] is empty until the reader types. */
data class SearchUi(val query: String, val scope: SearchScope)

/** The list's content: loading, failed, or the loaded rows. */
sealed interface HighlightsUIContent {
    /** Nothing loaded yet, or the highlights, the book's structure or the reader's position are still being read. */
    data object Loading : HighlightsUIContent

    /** The highlights could not be read and no list was ever loaded. */
    data object Failed : HighlightsUIContent

    /**
     * The loaded list. It is empty when the book has no highlights.
     *
     * @property rows The highlights that pass the [color] filter, in the [sort] order.
     * @property map The map and the By chapter list, or null for a single-document book and when the structure failed.
     * @property structureFailed The book's chapters couldn't be read, so [rows] stand alone and the list says so.
     * @property jump What the list should bring into view; [HighlightsViewModel.jumpHandled] clears it.
     * @property search The open search field, or null when search is closed.
     * @property deleting The open question about deleting a highlight, or null.
     * @property total The book's highlights before any filter.
     */
    data class Loaded(
        val rows: List<HighlightRowModel>,
        val map: BookMapUi? = null,
        val structureFailed: Boolean = false,
        val jump: JumpTarget? = null,
        val view: HighlightsView = HighlightsView.Chapters,
        val sort: HighlightSort = HighlightSort.Book,
        val color: HighlightColor? = null,
        val search: SearchUi? = null,
        val deleting: DeleteUi? = null,
        val total: Int = rows.size,
    ) : HighlightsUIContent
}

/**
 * Owns the Highlights tab for one book. Highlights come from [HighlightsRepository]. The map's columns come from the
 * book's alignment, else its chapter list, and the reader's marker from its progress; the tab waits for those before it
 * draws, and the open rule runs once when they first arrive.
 *
 * @property bookUuid The book this list shows.
 * @property hasEpub Whether the book has an EPUB, which decides how a book with no table of contents is split.
 * @property hasPdf Whether the book has a PDF. A book with neither has no text, so no chapters to read.
 */
@HiltViewModel(assistedFactory = HighlightsViewModel.Factory::class)
class HighlightsViewModel @AssistedInject constructor(
    @Assisted private val bookUuid: String,
    @Assisted("hasEpub") private val hasEpub: Boolean,
    @Assisted("hasPdf") private val hasPdf: Boolean,
    private val highlightsRepository: HighlightsRepository,
    private val progressRepository: BookProgressRepository,
    private val timeSource: TimeSource,
) : ViewModel() {

    /** Creates a [HighlightsViewModel] for the book with [bookUuid]. */
    @AssistedFactory
    interface Factory {
        fun create(
            bookUuid: String,
            @Assisted("hasEpub") hasEpub: Boolean,
            @Assisted("hasPdf") hasPdf: Boolean,
        ): HighlightsViewModel
    }

    private val structure = MutableStateFlow<StructureLoad>(StructureLoad.Pending)
    private val progress = MutableStateFlow<ProgressAnswer>(ProgressAnswer.Unanswered)
    private val choices = MutableStateFlow(HighlightsChoices())
    private val messageChannel = Channel<HighlightsMessage>(Channel.BUFFERED)

    /** What to tell the reader, each once. */
    val messages: Flow<HighlightsMessage> = messageChannel.receiveAsFlow()

    /** The reload key of the last load, so re-entering composition with the same key does nothing. */
    private var lastLoadedKey: Int? = null
    private var structureJob: Job? = null
    private var progressJob: Job? = null

    private val inputs: StateFlow<HighlightsInputs> = combine(
        highlightsRepository.getHighlightsFlow(bookUuid),
        structure,
        progress,
        ::HighlightsInputs,
    ).stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        HighlightsInputs(HighlightsState.Loading, StructureLoad.Pending, ProgressAnswer.Unanswered),
    )

    init {
        viewModelScope.launch {
            val rule = inputs.mapNotNull(::openRule).first()
            choices.update { if (it.ruleOpen == null) it.copy(ruleOpen = rule.chapters, open = rule.open) else it }
        }
    }

    /** The list's state. It is kept while something collects it. */
    val uiState: StateFlow<HighlightsUIState> = combine(inputs, choices) { inputs, choices ->
        HighlightsUIState(highlightsContent(inputs, choices), timeSource.nowMillis())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HighlightsUIState())

    /** Refreshes for [reloadKey] once. A new key refreshes, and reads the structure if it has not loaded yet. */
    fun reload(reloadKey: Int) {
        if (reloadKey == lastLoadedKey) return
        lastLoadedKey = reloadKey
        refresh()
    }

    /** Refreshes again after a failure, and reads the structure if it has not loaded yet. */
    fun retry() = refresh()

    /** Opens the row with [key] if it is closed, and closes it if it is open. */
    fun toggleChapter(key: RowKey) = choices.update {
        // A search lists its chapters open, so a hand toggle there closes one, and holds while the query changes.
        if (it.query.isBlank()) it.copy(open = it.open.toggled(key)) else it.copy(searchToggled = it.searchToggled.toggled(key))
    }

    /** Expands the row that holds the folded chapters, or folds them again. */
    fun toggleFold() = choices.update { it.copy(foldOpen = !it.foldOpen) }

    /** Lists the highlights by chapter or all together. */
    fun setView(view: HighlightsView) = choices.update { it.copy(view = view, jump = null) }

    /** Orders the All list. */
    fun setSort(sort: HighlightSort) = choices.update { it.copy(sort = sort) }

    /** Shows only the highlights of [color], or every colour for null. */
    fun setColor(color: HighlightColor?) = choices.update { it.copy(color = color) }

    /**
     * By chapter: opens the chapter in map column [column], expanding the fold that holds it, and asks the list to scroll to
     * it. All: sets the sort to book order and asks the list to scroll to the column's first highlight, doing nothing when
     * it has none.
     */
    fun jumpToChapter(column: Int) {
        val loaded = uiState.value.content as? HighlightsUIContent.Loaded ?: return
        val map = loaded.map ?: return
        if (loaded.view == HighlightsView.All) {
            val first = map.columns.getOrNull(column)?.firstId ?: return
            choices.update { it.copy(sort = HighlightSort.Book, jump = JumpTarget.Card(first)) }
            return
        }
        val key = RowKey.Chapter(column)
        val folded = map.folded.any { it.key == key }
        choices.update { it.copy(open = it.open + key, foldOpen = it.foldOpen || folded, jump = JumpTarget.Row(key)) }
    }

    /** Changes the colour of the highlight with [id]; the row follows once the repository's list does. */
    fun recolor(id: Long, color: HighlightColor) {
        viewModelScope.launch {
            if (highlightsRepository.recolorHighlight(bookUuid, id, color) is HighlightRecolorResult.Failed) {
                messageChannel.send(HighlightsMessage.RecolorFailed)
            }
        }
    }

    /** Asks whether to delete the highlight with [id]. */
    fun askDelete(id: Long) = choices.update { it.copy(deleting = DeleteUi(id, inFlight = false)) }

    /** Drops the question, unless the delete is already on its way. */
    fun cancelDelete() = choices.update { if (it.deleting?.inFlight == true) it else it.copy(deleting = null) }

    /** Deletes the highlight in question. The row leaves only once the repository drops it, and a failure keeps it. */
    fun confirmDelete() {
        val asked = choices.value.deleting?.takeIf { !it.inFlight } ?: return
        choices.update { it.copy(deleting = asked.copy(inFlight = true)) }
        viewModelScope.launch {
            val result = highlightsRepository.deleteHighlight(bookUuid, asked.id)
            choices.update { it.copy(deleting = null) }
            if (result is HighlightDeleteResult.Failed) messageChannel.send(HighlightsMessage.DeleteFailed)
        }
    }

    /** Opens the search field. */
    fun openSearch() = choices.update { it.copy(searching = true) }

    /** Searches for [query], which clears the search when it is blank. */
    fun setQuery(query: String) {
        val cleared = query.isBlank() && choices.value.query.isNotBlank()
        choices.update { it.withQuery(query, if (cleared) openRule(inputs.value) else null) }
    }

    /** Empties the query, which lists the chapters the open rule chose again. */
    fun clearQuery() = setQuery("")

    /** Searches passages, notes or both. */
    fun setScope(scope: SearchScope) = choices.update { it.copy(scope = scope) }

    /** Closes the search field and clears its query. */
    fun closeSearch() {
        val rule = openRule(inputs.value).takeIf { choices.value.query.isNotBlank() }
        choices.update { it.withQuery("", rule).copy(searching = false) }
    }

    /** Records that the list has scrolled to what [HighlightsUIContent.Loaded.jump] named. */
    fun jumpHandled() = choices.update { it.copy(jump = null) }

    private fun refresh() {
        viewModelScope.launch { highlightsRepository.refresh(bookUuid) }
        readProgress()
        if (structure.value is StructureLoad.Ready || structureJob?.isActive == true) return
        structureJob = viewModelScope.launch { structure.value = readStructure() }
    }

    /** Reads the position again, so a reader coming back from the book finds the marker where they left it. */
    private fun readProgress() {
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            progressRepository.getBookProgressFlow(bookUuid).collect { result ->
                when {
                    result is BookProgressResult.Success && result.fromServer ->
                        progress.value = ProgressAnswer.Answered(result.records)
                    result is BookProgressResult.Failed && progress.value is ProgressAnswer.Unanswered ->
                        progress.value = ProgressAnswer.Answered(null)
                }
            }
        }
    }

    /**
     * The alignment's chapters, and the chapters route's list only when the alignment gives fewer than two columns. A book
     * with neither an EPUB nor a PDF has no text, so it has no chapters to read and nothing to fail.
     */
    private suspend fun readStructure(): StructureLoad {
        if (!hasEpub && !hasPdf) return StructureLoad.Ready(emptyList(), null)
        val chapters = (progressRepository.getChapters(bookUuid) as? BookChaptersResult.Success)?.ebookChapters
            ?: return StructureLoad.Failed(emptyList())
        val toc = chapters.toMapChapters()
        val list = if ((toc?.size ?: 0) >= 2) null else when (val read = progressRepository.getChapterList(bookUuid)) {
            is BookChapterListResult.Success -> read
            is BookChapterListResult.Failed -> return StructureLoad.Failed(chapters)
        }
        return StructureLoad.Ready(chapters, bookStructure(toc, list, hasEpub))
    }
}

private fun <T> Set<T>.toggled(item: T): Set<T> = if (item in this) this - item else this + item
