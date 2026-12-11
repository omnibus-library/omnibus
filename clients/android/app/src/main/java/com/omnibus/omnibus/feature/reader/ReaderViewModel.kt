package com.omnibus.omnibus.feature.reader

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.bookmarks.Bookmark
import com.omnibus.omnibus.data.bookmarks.BookmarkDraft
import com.omnibus.omnibus.data.bookmarks.BookmarksRepository
import com.omnibus.omnibus.data.bookmarks.BookmarksState
import com.omnibus.omnibus.data.highlights.Highlight
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.data.highlights.HighlightDeleteResult
import com.omnibus.omnibus.data.highlights.HighlightDraft
import com.omnibus.omnibus.data.highlights.HighlightNoteResult
import com.omnibus.omnibus.data.highlights.HighlightRecolorResult
import com.omnibus.omnibus.data.highlights.HighlightWriteResult
import com.omnibus.omnibus.data.highlights.HighlightsRepository
import com.omnibus.omnibus.data.highlights.HighlightsState
import com.omnibus.omnibus.data.library.BookResult
import com.omnibus.omnibus.data.library.LibraryRepository
import com.omnibus.omnibus.data.progress.PositionPushThrottle
import com.omnibus.omnibus.data.progress.PositionSaveResult
import com.omnibus.omnibus.data.progress.ProgressRepository
import com.omnibus.omnibus.data.progress.PositionSync
import com.omnibus.omnibus.data.progress.ReadingPosition
import com.omnibus.omnibus.data.progress.ServerPositionResult
import com.omnibus.omnibus.data.reader.ReaderAssetLoaderFactory
import com.omnibus.omnibus.data.reader.ReaderSettings
import com.omnibus.omnibus.data.reader.local.ReaderSettingsStore
import com.omnibus.omnibus.di.ApplicationScope
import com.omnibus.omnibus.di.TimeSource
import com.omnibus.omnibus.feature.library.LibraryUIError
import com.omnibus.omnibus.feature.library.ui.coverIdentity
import com.omnibus.omnibus.feature.reader.note.NoteComposerState
import com.omnibus.omnibus.feature.reader.note.cappedNote
import com.omnibus.omnibus.feature.reader.ui.AnnotationTapData
import com.omnibus.omnibus.feature.reader.ui.ReaderContentsTab
import com.omnibus.omnibus.feature.reader.ui.ReaderEvent
import com.omnibus.omnibus.feature.reader.ui.ReaderIndicators
import com.omnibus.omnibus.feature.reader.ui.ReaderLoadStatus
import com.omnibus.omnibus.feature.reader.ui.RelocateData
import com.omnibus.omnibus.feature.reader.ui.RibbonFrame
import com.omnibus.omnibus.feature.reader.ui.SelectionData
import com.omnibus.omnibus.feature.reader.ui.TocEntry
import com.omnibus.omnibus.ui.components.CoverIdentity
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select

/**
 * Owns the reader's state for one book. The screen reads [uiState], forwards the page's events to
 * [onPageEvent] and sends user intents back. Imperative page commands go out on [commands], so a
 * re-collected state can't re-navigate the page.
 *
 * The book is read when the ViewModel is created, into [ReaderUIState.book].
 *
 * Each movement of the reader is saved locally, and pushed when the throttle allows. Closing or
 * stopping the reader pushes the latest one.
 *
 * The stored reader settings are read once, before the page boots, and then owned here: each
 * change is applied to the page and saved for every book.
 *
 * @property assetLoaderFactory builds the WebView's asset loader for the screen. It isn't state.
 * @property persistScope runs the saves, so a flush outlives this ViewModel.
 * @property startCfi An EPUB CFI to open at, such as a bookmark's, instead of the saved position. It skips the
 *   server read and the sync offer. Progress then saves as for any open, so landing on an earlier bookmark saves
 *   that place as progress, as iOS does.
 */
@HiltViewModel(assistedFactory = ReaderViewModel.Factory::class)
class ReaderViewModel @AssistedInject constructor(
    @Assisted("bookUuid") val bookUuid: String,
    private val libraryRepository: LibraryRepository,
    val assetLoaderFactory: ReaderAssetLoaderFactory,
    private val progressRepository: ProgressRepository,
    private val settingsStore: ReaderSettingsStore,
    private val bookmarksRepository: BookmarksRepository,
    private val highlightsRepository: HighlightsRepository,
    private val timeSource: TimeSource,
    @param:ApplicationScope private val persistScope: CoroutineScope,
    @Assisted("startCfi") private val startCfi: String? = null,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ReaderUIState(
            opening = ReaderOpening.Resolving,
            settingsLoaded = false,
            menuRows = listOf(ReaderMenuRow.Contents, ReaderMenuRow.Bookmarks, ReaderMenuRow.Settings),
            bookmarksStatus = ReaderBookmarksStatus.Loading,
        ),
    )

    /** The reader's state. It changes only through [onPageEvent], the book load and the intents below. */
    val uiState: StateFlow<ReaderUIState> = _uiState.asStateFlow()

    private val _commands = Channel<ReaderCommand>(Channel.BUFFERED)

    /** Commands for the screen to apply to the page. Each is delivered once, to one collector. */
    val commands: Flow<ReaderCommand> = _commands.receiveAsFlow()

    private var bookJob: Job? = null

    /** Spaces unforced pushes of this open's positions. */
    private val throttle = PositionPushThrottle()

    /** The book's saved highlights, as last loaded. A failed or loading read keeps them. */
    private var savedHighlights: List<Highlight> = emptyList()

    /**
     * A highlight made this session, drawn at once. [id] is local, so a failed save can find its row. [text] is the
     * draft's trimmed text, which the highlight menu's Copy takes. [note] is the note saved on it this session, which
     * the menu's Note reads. [saved] completes with the saved row's id, or null when the save failed, so a delete of the
     * row can wait for it.
     */
    private data class SessionHighlight(
        val id: Long,
        val highlight: PageHighlight,
        val text: String?,
        val note: String? = null,
        val saved: CompletableDeferred<Long?> = CompletableDeferred(),
    )

    /** This session's highlights, newest first. They stay until the save fails or the highlight is deleted. */
    private var session: List<SessionHighlight> = emptyList()

    /** The id of the next [SessionHighlight]. */
    private var nextSessionId = 0L

    /** A colour drawn before the server confirms it. [token] tells a recolour's own override from a newer one. */
    private data class PendingRecolor(val color: HighlightColor, val token: Long)

    /** Colours chosen in the highlight menu and not yet answered, by trimmed range. They win over every row. */
    private val recolors = mutableMapOf<String, PendingRecolor>()

    /** The token of the next [PendingRecolor]. */
    private var nextRecolorToken = 0L

    /** Whether the open's landing (its first relocate) has been seen. */
    private var sawFirstRelocate = false

    /** The last position recorded, whether or not it was pushed. */
    private var lastSaved: ReadingPosition? = null

    /** The latest position not yet pushed. Null when everything recorded has gone out. */
    private var pendingPush: ReadingPosition? = null

    /** Where the page booted. */
    private var openingStart: ReaderStart = ReaderStart.Beginning

    /** The percent of the record the open started from, or null. */
    private var openedPercent: Int? = null

    /** Whether the seek for a percent-only opening has been sent. It is sent once, when the page is first ready. */
    private var openingSeekSent = false

    /** Whether a sync offer was accepted or dismissed. Neither re-arms for this open. */
    private var offerSettled = false

    /** Holds back a percent-only open's writes until the reader moves. */
    private var gate = PersistGate(held = false)

    /** Keeps the stored percent from falling while reading forward from the opened position. */
    private var floor = PercentFloor(openedPercent = null)

    init {
        loadSettings()
        loadBook()
        resolveOpening()
        loadBookmarks()
        loadHighlights()
    }

    /** Creates a [ReaderViewModel] for the book with [bookUuid]. */
    @AssistedFactory
    interface Factory {
        fun create(@Assisted("bookUuid") bookUuid: String, @Assisted("startCfi") startCfi: String?): ReaderViewModel
    }

    /**
     * Reduces one event from the page, or from the host about the load status. Synchronous, so the
     * state is up to date as soon as this returns.
     */
    fun onPageEvent(event: ReaderEvent) {
        when (event) {
            is ReaderEvent.Relocate -> {
                // Closes the highlight menu on any move or echo: its rects are stale either way.
                _uiState.update { it.withLocation(event.data).copy(highlightMenu = null) }
                record(event.data)
            }
            is ReaderEvent.Toc -> _uiState.update { it.copy(toc = event.entries) }
            is ReaderEvent.Selection -> _uiState.update { it.copy(selection = event.data) }
            is ReaderEvent.AnnotationTap -> onAnnotationTapped(event.data)
            ReaderEvent.SelectionCleared -> _uiState.update { it.copy(selection = null, adjustingSelection = false) }
            ReaderEvent.ToggleChrome -> onChromeToggled()
            is ReaderEvent.LoadStatusChanged -> {
                _uiState.update {
                    it.copy(
                        loadStatus = event.status,
                        highlightMenu = it.highlightMenu.takeIf { event.status == ReaderLoadStatus.Ready },
                    )
                }
                if (event.status == ReaderLoadStatus.Ready) sendOpeningSeek()
            }
            // Status is ignored: the controller owns load status, and LoadStatusChanged reports it.
            is ReaderEvent.Status,
            // The rest belong to later work (#55, #63), so they leave the state alone.
            ReaderEvent.HostReady,
            is ReaderEvent.ShareText,
            is ReaderEvent.ShareImage,
            is ReaderEvent.TurnRequest,
            is ReaderEvent.HostReply,
            -> Unit
        }
    }

    /** The reader's chrome was shown or hidden. Hiding it also closes the menu. */
    fun onChromeToggled() {
        dismissSelection()
        dismissHighlightMenu()
        _uiState.update { it.withChromeToggled() }
    }

    /** The reader left context mode, by back or by tapping the page. Unlike a toggle, it never turns the chrome on. */
    fun onContextLeft() {
        _uiState.update { it.withContextLeft() }
    }

    /** The reader tapped the menu button. Does nothing unless the chrome is up and has rows. */
    fun onMenuOpened() {
        dismissSelection()
        _uiState.update { it.withMenuOpened() }
    }

    /** The reader tapped outside the open menu, or went back with it open. */
    fun onMenuDismissed() {
        _uiState.update { it.withMenuDismissed() }
    }

    /** The reader chose a row in the menu, which closes the menu and opens that row's sheet. */
    fun onMenuRowChosen(row: ReaderMenuRow) {
        dismissSelection()
        dismissHighlightMenu()
        _uiState.update { it.withMenuRowChosen(row) }
    }

    /** The reader asked for the contents sheet, on its Contents segment. */
    fun onContentsRequested() {
        dismissSelection()
        dismissHighlightMenu()
        _uiState.update { it.withSheet(ReaderSheet.Contents).copy(contentsTab = ReaderContentsTab.Contents) }
    }

    /** The reader asked for the settings sheet. */
    fun onSettingsRequested() {
        dismissSelection()
        dismissHighlightMenu()
        _uiState.update { it.withSheet(ReaderSheet.Settings) }
    }

    /** Clears the selection here and on the page. Does nothing without one. */
    private fun dismissSelection() {
        if (_uiState.value.selection == null) return
        _uiState.update { it.copy(selection = null, adjustingSelection = false) }
        _commands.trySend(ReaderCommand.ClearSelection)
    }

    /** Closes the highlight menu. Does nothing without one. */
    private fun dismissHighlightMenu() {
        _uiState.update { it.copy(highlightMenu = null) }
    }

    /**
     * The reader tapped a highlight on the page. Opens the menu over the highlights the tap landed on, and clears any
     * live selection. Ignored while the chrome is up or a sheet is open.
     */
    private fun onAnnotationTapped(tap: AnnotationTapData) {
        val state = _uiState.value
        if (state.chromeVisible || state.sheet != null) return
        val menu = highlightMenuOf(tap, knownHighlights()) ?: return
        dismissSelection()
        _uiState.update { it.copy(highlightMenu = menu) }
    }

    /** The reader went back with a selection up. */
    fun onSelectionDismissed() = dismissSelection()

    /** The reader copied the selection. The screen has already written the clipboard. */
    fun onSelectionCopied() = dismissSelection()

    /** The reader moved the highlight menu to another highlight it landed on, wrapping at either end. */
    fun onHighlightMenuStepped(delta: Int) {
        _uiState.update { it.copy(highlightMenu = it.highlightMenu?.stepped(delta)) }
    }

    /** The reader dismissed the highlight menu. */
    fun onHighlightMenuDismissed() = dismissHighlightMenu()

    /** The reader copied the highlight. The screen has already written the clipboard. */
    fun onHighlightCopied() = dismissHighlightMenu()

    /**
     * The reader chose Delete in the highlight menu. The menu closes. A highlight with a note asks first, through
     * [ReaderUIState.highlightDeleteConfirmation]; one without is deleted at once.
     */
    fun onHighlightDeleteRequested() {
        val entry = _uiState.value.highlightMenu?.activeEntry ?: return
        dismissHighlightMenu()
        if (entry.hasNote) {
            _uiState.update { it.copy(highlightDeleteConfirmation = HighlightDeleteConfirmation(entry.cfiRange)) }
        } else {
            deleteHighlightAt(entry.cfiRange)
        }
    }

    /** The reader confirmed the delete in the note dialog. */
    fun onHighlightDeleteConfirmed() {
        val confirmation = _uiState.value.highlightDeleteConfirmation ?: return
        _uiState.update { it.copy(highlightDeleteConfirmation = null) }
        deleteHighlightAt(confirmation.cfiRange)
    }

    /** The reader cancelled the note dialog, by Cancel, back or a tap outside it. The highlight stays. */
    fun onHighlightDeleteCancelled() {
        _uiState.update { it.copy(highlightDeleteConfirmation = null) }
    }

    /** The reader chose [action] in the highlight menu. */
    fun onHighlightMenuAction(action: HighlightMenuAction) {
        when (action) {
            // #331 Note
            HighlightMenuAction.Note -> openNoteForHighlight()
            // #333 Quote card
            // #330 Share
            HighlightMenuAction.Share -> dismissHighlightMenu()
            HighlightMenuAction.Copy -> onHighlightCopied()
            HighlightMenuAction.Delete -> onHighlightDeleteRequested()
        }
    }

    /** The reader chose [action] in the selection menu. Delete is never offered there, so it does nothing. */
    fun onSelectionMenuAction(action: HighlightMenuAction) {
        when (action) {
            // #331 Note
            HighlightMenuAction.Note -> openNoteForSelection()
            // #333 Quote card
            // #330 Share
            HighlightMenuAction.Share -> dismissSelection()
            HighlightMenuAction.Copy -> onSelectionCopied()
            HighlightMenuAction.Delete -> Unit
        }
    }

    /** A selection handle was grabbed, so the highlight menu waits for the drag to settle. */
    fun onSelectionHandleGrabbed() {
        _uiState.update { it.copy(adjustingSelection = true) }
    }

    /** A selection handle was let go. */
    fun onSelectionHandleReleased() {
        _uiState.update { it.copy(adjustingSelection = false) }
    }

    /** The reader has seen a notice, so it is cleared. */
    fun onNoticeShown() {
        _uiState.update { it.copy(notice = null) }
    }

    /**
     * The reader chose [color] in the highlight menu. The menu closes. A new colour is drawn at once and saved in the
     * background; a failed save puts the previous colour back and raises [ReaderNotice.HighlightRecolorFailed]. The
     * colour the highlight already has changes nothing.
     */
    fun onHighlightRecolorChosen(color: HighlightColor) {
        val entry = _uiState.value.highlightMenu?.activeEntry ?: return
        dismissHighlightMenu()
        if (color == entry.color) return
        recolorHighlightAt(entry.cfiRange, color)
    }

    /**
     * The reader chose a colour for the selection. The highlight is drawn at once and the selection is cleared. The save
     * runs in the background; a failed one removes the drawn highlight and raises [ReaderNotice.HighlightSaveFailed].
     */
    fun onHighlightColorChosen(color: HighlightColor) {
        val selection = _uiState.value.selection ?: return
        dismissSelection()
        val draft = HighlightDraft.create(bookUuid, selection.cfiRange, color, selection.text) ?: return
        val row = SessionHighlight(++nextSessionId, PageHighlight(draft.cfiRange, color, hasNote = false), draft.text)
        // Newest first, so a range saved again in another colour shows the latest choice.
        session = listOf(row) + session
        publishHighlights()
        viewModelScope.launch {
            when (val result = highlightsRepository.addHighlight(draft)) {
                is HighlightWriteResult.Saved -> row.saved.complete(result.highlight.id)
                is HighlightWriteResult.Failed -> {
                    row.saved.complete(null)
                    session = session.filterNot { it.id == row.id }
                    publishHighlights()
                    _uiState.update { it.copy(notice = ReaderNotice.HighlightSaveFailed) }
                }
            }
        }
    }

    /**
     * The reader chose Note in the highlight menu. The menu closes and the note screen opens for that highlight: in
     * edit mode, filled with the note, when it has one; otherwise a new note.
     */
    private fun openNoteForHighlight() {
        val entry = _uiState.value.highlightMenu?.activeEntry ?: return
        dismissHighlightMenu()
        val existing = entry.note?.takeIf { it.isNotBlank() }
        val composer = NoteComposerState(
            cfiRange = entry.cfiRange,
            quote = entry.text,
            text = existing.orEmpty(),
            existing = existing,
        )
        _uiState.update { it.copy(noteComposer = composer) }
    }

    /**
     * The reader chose Note in the selection menu. The selection is saved as an amber highlight first, as choosing
     * amber does, and the note screen opens at once. Its save waits for that highlight's.
     */
    private fun openNoteForSelection() {
        val selection = _uiState.value.selection ?: return
        val draft = HighlightDraft.create(bookUuid, selection.cfiRange, HighlightColor.Amber, selection.text) ?: return
        onHighlightColorChosen(HighlightColor.Amber)
        val composer = NoteComposerState(cfiRange = draft.cfiRange.trim(), quote = draft.text)
        _uiState.update { it.copy(noteComposer = composer) }
    }

    /**
     * The reader typed in the note field. The text is cut at the server's limit. Ignored while a save or delete is in
     * flight.
     */
    fun onNoteTextChanged(text: String) {
        _uiState.update { state ->
            val composer = state.noteComposer?.takeIf { !it.busy } ?: return@update state
            state.copy(noteComposer = composer.copy(text = cappedNote(text)))
        }
    }

    /**
     * The reader tapped Save. The trimmed note is saved once the highlight has a server id, which for a new selection
     * means waiting for its save. Success draws the note underline and closes the screen; a failure keeps the text and
     * shows the error.
     */
    fun onNoteSaveRequested() {
        val composer = _uiState.value.noteComposer?.takeIf { it.canSave } ?: return
        val cfiRange = composer.cfiRange
        val note = composer.text.trim()
        updateComposer(cfiRange) { it.copy(saving = true, failed = false, deleteFailed = false) }
        viewModelScope.launch {
            val id = savedIdOf(cfiRange)
            if (id == null) {
                // The highlight's own save failed; its notice already showed.
                updateComposer(cfiRange) { it.copy(saving = false, failed = true) }
                return@launch
            }
            when (highlightsRepository.updateHighlightNote(bookUuid, id, note)) {
                HighlightNoteResult.Saved -> {
                    applyNote(cfiRange, id, note)
                    closeComposerFor(cfiRange)
                }
                is HighlightNoteResult.Failed -> updateComposer(cfiRange) { it.copy(saving = false, failed = true) }
            }
        }
    }

    /**
     * The reader tapped close or went back. A note that changes asks first (typed text for a new note, a trimmed change
     * for an existing one); otherwise it closes at once. An open delete dialog is closed instead. Ignored while a save
     * or delete is in flight.
     */
    fun onNoteCloseRequested() {
        val composer = _uiState.value.noteComposer ?: return
        if (composer.busy) return
        when {
            composer.confirmingDelete -> updateComposer(composer.cfiRange) { it.copy(confirmingDelete = false) }
            composer.isChanged -> updateComposer(composer.cfiRange) { it.copy(confirmingDiscard = true) }
            else -> _uiState.update { it.copy(noteComposer = null) }
        }
    }

    /** The reader chose Discard. The note screen closes; the highlight stays. */
    fun onNoteDiscardConfirmed() {
        _uiState.update { it.copy(noteComposer = null) }
    }

    /** The reader chose Keep writing, or dismissed the dialog. */
    fun onNoteDiscardCancelled() {
        _uiState.update { state -> state.copy(noteComposer = state.noteComposer?.copy(confirmingDiscard = false)) }
    }

    /** The reader tapped the trash button. Asks first; only for an existing note with no write in flight. */
    fun onNoteDeleteRequested() {
        val composer = _uiState.value.noteComposer?.takeIf { it.canDelete } ?: return
        updateComposer(composer.cfiRange) { it.copy(confirmingDelete = true) }
    }

    /** The reader chose Cancel, or dismissed the "Delete this note?" dialog. The note stays. */
    fun onNoteDeleteCancelled() {
        _uiState.update { state -> state.copy(noteComposer = state.noteComposer?.copy(confirmingDelete = false)) }
    }

    /**
     * The reader confirmed the delete. The note is removed on the server; success drops the underline and closes the
     * screen, keeping the highlight. A failure keeps the screen and the text, and shows the error.
     */
    fun onNoteDeleteConfirmed() {
        val composer = _uiState.value.noteComposer?.takeIf { it.confirmingDelete && it.canDelete } ?: return
        val cfiRange = composer.cfiRange
        updateComposer(cfiRange) {
            it.copy(confirmingDelete = false, deleting = true, deleteFailed = false, failed = false)
        }
        viewModelScope.launch {
            val id = savedIdOf(cfiRange)
            if (id == null) {
                updateComposer(cfiRange) { it.copy(deleting = false, deleteFailed = true) }
                return@launch
            }
            when (highlightsRepository.updateHighlightNote(bookUuid, id, null)) {
                HighlightNoteResult.Saved -> {
                    applyNote(cfiRange, id, null)
                    closeComposerFor(cfiRange)
                }
                is HighlightNoteResult.Failed -> updateComposer(cfiRange) {
                    it.copy(deleting = false, deleteFailed = true)
                }
            }
        }
    }

    /**
     * Patches the local copies of a highlight after its note was written: the session row and the saved row, both
     * keeping the note the screen will show next. The session row wins over the saved one on the page, so it goes
     * first. A null [note] removes the underline and keeps the highlight.
     */
    private fun applyNote(cfiRange: String, id: Long, note: String?) {
        session = session.map { row ->
            if (row.highlight.cfiRange.trim() == cfiRange) {
                row.copy(highlight = row.highlight.copy(hasNote = note != null), note = note)
            } else {
                row
            }
        }
        savedHighlights = savedHighlights.map { if (it.id == id) it.copy(note = note) else it }
        publishHighlights()
    }

    /** Closes the note screen, but only while it is still the one for [cfiRange]. */
    private fun closeComposerFor(cfiRange: String) {
        _uiState.update { state ->
            if (state.noteComposer?.cfiRange == cfiRange) state.copy(noteComposer = null) else state
        }
    }

    /** Changes the open note screen with [change], only while it is still the one for [cfiRange]. */
    private fun updateComposer(cfiRange: String, change: (NoteComposerState) -> NoteComposerState) {
        _uiState.update { state ->
            val composer = state.noteComposer?.takeIf { it.cfiRange == cfiRange } ?: return@update state
            state.copy(noteComposer = change(composer))
        }
    }

    /** The reader changed a setting in the sheet. The page applies it live, and it is saved for every book. */
    fun onSettingsChanged(settings: ReaderSettings) {
        val next = settings.normalized()
        if (next == _uiState.value.settings) return
        // A reflow or a new theme leaves the menu's rects and colours stale, so it closes.
        _uiState.update { it.copy(settings = next, highlightMenu = null) }
        // Application scope so the save outlives the reader; UNDISPATCHED so rapid taps reach DataStore in order.
        persistScope.launch(start = CoroutineStart.UNDISPATCHED) { settingsStore.save(next) }
    }

    /**
     * Adds a bookmark at the current page, or removes every bookmark there. The menu stays open. The page is recorded
     * as the one tapped, before the repository call, so the ribbon unfurls or furls there.
     */
    fun onBookmarkToggled() {
        val state = _uiState.value
        val onPage = state.pageBookmarks
        if (onPage.isNotEmpty()) {
            _uiState.update { it.copy(bookmarkTapPage = state.pageCfi) }
            onPage.forEach { bookmark -> viewModelScope.launch { bookmarksRepository.removeBookmark(bookmark) } }
            return
        }
        val location = state.location ?: return
        val draft = BookmarkDraft.create(bookUuid, location.cfi, location.chapterTitle) ?: return
        _uiState.update { it.copy(bookmarkTapPage = state.pageCfi) }
        viewModelScope.launch { bookmarksRepository.addBookmark(draft) }
    }

    /**
     * The reader chose a bookmark: closes the sheet, leaves context mode and asks the page to show its position. #58
     * will mark a return point here, before the jump.
     */
    fun onBookmarkChosen(bookmark: Bookmark) {
        _uiState.update { it.copy(sheet = null).withContextLeft() }
        _commands.trySend(ReaderCommand.Display(bookmark.position))
    }

    /** The reader asked to retry a bookmarks load that failed. */
    fun onBookmarksRetryRequested() {
        viewModelScope.launch { bookmarksRepository.refresh(bookUuid) }
    }

    /** The open sheet was dismissed. */
    fun onSheetDismissed() {
        _uiState.update { it.copy(sheet = null) }
    }

    /** A contents entry was chosen: closes the sheet, leaves context mode and asks the page to show the entry. */
    fun onTocEntryChosen(entry: TocEntry) {
        _uiState.update { it.copy(sheet = null).withContextLeft() }
        _commands.trySend(ReaderCommand.Display(entry.href))
    }

    /**
     * The reader is being left. Pushes the latest position if it hasn't gone out. The session (#51)
     * will hook in here too.
     */
    fun onReaderClosed() = flush()

    /** The reader stopped (the app went to the background). Pushes the latest position, as [onReaderClosed]. */
    fun onReaderStopped() = flush()

    /** Backstop for a dismissal that bypasses [onReaderClosed]. The view model's scope is already cancelled here. */
    override fun onCleared() = flush()

    /** Records a movement of the reader for saving. The landing, echoes and an unmoved spot are not movements. */
    private fun record(data: RelocateData) {
        val first = !sawFirstRelocate
        sawFirstRelocate = true
        if (!gate.admit(data)) return
        val percent = floor.percentFor(data)
        val cfi = data.cfi?.takeIf { it.isNotBlank() } ?: return
        if (first || data.echo || cfi == lastSaved?.cfi) return
        persist(
            ReadingPosition(
                bookUuid = bookUuid,
                cfi = cfi,
                percent = percent,
                clientUpdatedAt = timeSource.nowMillis() / 1000,
            ),
        )
    }

    /** Saves [position] locally, and pushes it only when the throttle allows an unforced push. */
    private fun persist(position: ReadingPosition) {
        lastSaved = position
        val push = throttle.shouldPush(force = false, nowMillis = timeSource.nowMillis())
        pendingPush = position
        save(position, push)
    }

    /** Pushes the latest position that hasn't gone out, forced past the throttle. Does nothing when none is pending. */
    private fun flush() {
        val latest = pendingPush ?: return
        throttle.shouldPush(force = true, nowMillis = timeSource.nowMillis())
        save(latest, push = true)
    }

    /** Runs the save in [persistScope] so it finishes even after this view model is cleared. */
    private fun save(position: ReadingPosition, push: Boolean) {
        // Cleared optimistically, so a second flush while this one is in flight sends nothing.
        if (push) pendingPush = null
        persistScope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = progressRepository.savePosition(position, push)
            // A failed or skipped push stays pending, unless something newer is already waiting.
            if (push && result != PositionSaveResult.Pushed && pendingPush == null) pendingPush = position
        }
    }

    /** Sends the seek of a percent-only opening that boots at the cover, once the page is ready. */
    private fun sendOpeningSeek() {
        val start = openingStart as? ReaderStart.AtPercent ?: return
        if (openingSeekSent || start.bootCfi != null) return
        openingSeekSent = true
        gate.onSeekSent()
        _commands.trySend(ReaderCommand.Seek(start.fraction))
    }

    /** The reader chose the offered position. Moves to it once, and the offer is gone for this open. */
    fun onSyncOfferAccepted() {
        val offer = _uiState.value.syncOffer ?: return
        offerSettled = true
        _uiState.update { it.copy(syncOffer = null) }
        // The reader's own choice, so a held percent-only open may now be written.
        gate.release()
        when (val target = offer.target) {
            is ReaderStart.AtCfi -> _commands.trySend(ReaderCommand.Display(target.cfi))
            is ReaderStart.AtPercent -> _commands.trySend(ReaderCommand.Seek(target.fraction))
            ReaderStart.Beginning -> Unit
        }
    }

    /** The reader dismissed the offer. It does not come back for this open. */
    fun onSyncOfferDismissed() {
        if (_uiState.value.syncOffer == null) return
        offerSettled = true
        _uiState.update { it.copy(syncOffer = null) }
    }

    /** Reads the book again after it failed to load. Does nothing in any other state. */
    fun onRetryBookRequested() {
        if (_uiState.value.book is ReaderBookState.Failed) loadBook()
    }

    /**
     * Works out where the page boots. The local position and the server's are read at once, and the
     * server has [PositionSync.OPEN_DEADLINE] to answer. A newer answer in time is the opening
     * position. Otherwise the page opens at the local one, and a newer answer that arrives late is
     * offered (never applied). The book load doesn't wait for this, and this doesn't wait for the book.
     */
    private fun resolveOpening() = viewModelScope.launch {
        // An explicit start (a bookmark) wins: no server read, no sync offer. Progress then saves as for any open.
        val explicit = startCfi?.trim()?.takeIf { PositionSync.isEpubCfi(it) }
        if (explicit != null) {
            begin(ReaderStart.AtCfi(explicit), openedPercent = null)
            return@launch
        }
        // Started before the read, so an answer at exactly the deadline loses the tie and is offered (TC-65).
        val deadline = async { delay(PositionSync.OPEN_DEADLINE) }
        val remote = async { progressRepository.getServerPosition(bookUuid) }
        val local = progressRepository.getLocalPosition(bookUuid)
        val early: ServerPositionResult? = select {
            remote.onAwait { it }
            deadline.onAwait { null }
        }
        deadline.cancel()

        val adopted = (early as? ServerPositionResult.Found)?.position?.takeIf { PositionSync.isNewer(it, local) }
        val start = adopted?.let { readerStartOf(it.cfi, it.derivedCfi, it.percent) }
            ?: readerStartOf(local?.cfi, null, local?.percent)
        begin(start, openedPercent = (adopted?.percent ?: local?.percent)?.takeIf { it > 0 })

        if (adopted != null) {
            // An adopted position is kept on this device, with the server's own clock, and not pushed back.
            val saved = ReadingPosition(
                bookUuid = bookUuid,
                cfi = adopted.cfi?.trim()?.takeIf { PositionSync.isEpubCfi(it) },
                percent = adopted.percent,
                clientUpdatedAt = adopted.orderingClock,
            )
            persistScope.launch(start = CoroutineStart.UNDISPATCHED) { progressRepository.savePosition(saved, push = false) }
        }
        if (early != null) return@launch

        // Late: the read is not cancelled. A newer position that starts somewhere else becomes an offer.
        val record = (remote.await() as? ServerPositionResult.Found)?.position ?: return@launch
        if (!PositionSync.isNewer(record, local)) return@launch
        val target = readerStartOf(record.cfi, record.derivedCfi, record.percent)
        if (target == start || offerSettled) return@launch
        _uiState.update { it.copy(syncOffer = SyncOffer(target)) }
    }

    /** Records where the page boots, and that it is now open. */
    private fun begin(start: ReaderStart, openedPercent: Int?) {
        openingStart = start
        this.openedPercent = openedPercent
        gate = PersistGate(held = start is ReaderStart.AtPercent)
        floor = PercentFloor(openedPercent)
        _uiState.update { it.copy(opening = ReaderOpening.Resolved(start)) }
    }

    /**
     * Reads the stored settings once, before the page boots. Not collected again: the ViewModel owns
     * the settings from here, so a late store emission can't undo a newer tap.
     */
    private fun loadSettings() = viewModelScope.launch {
        val stored = settingsStore.settings.first()
        _uiState.update { it.copy(settings = stored, settingsLoaded = true) }
    }

    /** Collects the book's bookmarks, which re-reads the server on every open, and mirrors them into the state. */
    private fun loadBookmarks() = viewModelScope.launch {
        bookmarksRepository.getBookmarksFlow(bookUuid).collect { state ->
            _uiState.update { it.withBookmarks(state) }
        }
    }

    /**
     * Collects the book's highlights and re-reads the server once, so every open shows other devices' highlights. A
     * failed or loading state keeps what was drawn.
     */
    private fun loadHighlights() {
        viewModelScope.launch {
            highlightsRepository.getHighlightsFlow(bookUuid).collect { state ->
                if (state is HighlightsState.Loaded) {
                    savedHighlights = state.highlights
                    publishHighlights()
                }
            }
        }
        viewModelScope.launch { highlightsRepository.refresh(bookUuid) }
    }

    /**
     * What the highlight menu knows of each drawn highlight, keyed by its trimmed range. A session highlight's text and
     * note are its own; a saved one's come from its row. Read at tap time, as iOS does.
     */
    private fun knownHighlights(): Map<String, KnownHighlight> {
        // The first row for a range wins. Session rows come first, newest first. A null text still counts as a row,
        // which is why this doesn't use putIfAbsent: it replaces a null value. Text and note come from that one row.
        val rows = mutableMapOf<String, Pair<String?, String?>>()
        fun remember(cfi: String, text: String?, note: String?) {
            if (!rows.containsKey(cfi)) rows[cfi] = text to note
        }
        session.forEach { row -> remember(row.highlight.cfiRange.trim(), row.text, row.note) }
        savedHighlights.forEach { row -> row.location?.trim()?.let { remember(it, row.text, row.note) } }
        return _uiState.value.pageHighlights.associate { highlight ->
            val cfi = highlight.cfiRange.trim()
            val (text, note) = rows[cfi] ?: (null to null)
            cfi to KnownHighlight(highlight.color, text, highlight.hasNote, note)
        }
    }

    /**
     * Deletes the drawn highlight at [cfiRange], a trimmed range. The page drops it once the server confirms; a failure
     * keeps it and raises [ReaderNotice.HighlightDeleteFailed]. A session highlight whose save failed has nothing to
     * delete, and its own notice already showed.
     */
    private fun deleteHighlightAt(cfiRange: String) {
        viewModelScope.launch {
            val id = savedIdOf(cfiRange) ?: return@launch
            when (highlightsRepository.deleteHighlight(bookUuid, id)) {
                HighlightDeleteResult.Deleted -> {
                    session = session.filterNot { it.highlight.cfiRange.trim() == cfiRange }
                    recolors.remove(cfiRange)
                    publishHighlights()
                }
                is HighlightDeleteResult.Failed -> _uiState.update { it.copy(notice = ReaderNotice.HighlightDeleteFailed) }
            }
        }
    }

    /** Draws [color] at [cfiRange], a trimmed range, at once, then saves it. Only this call's own override is cleared. */
    private fun recolorHighlightAt(cfiRange: String, color: HighlightColor) {
        val token = ++nextRecolorToken
        recolors[cfiRange] = PendingRecolor(color, token)
        publishHighlights()
        viewModelScope.launch {
            val id = savedIdOf(cfiRange)
            if (id == null) {
                // The save failed: the highlight is gone and its own notice showed.
                clearRecolor(cfiRange, token)
                return@launch
            }
            when (highlightsRepository.recolorHighlight(bookUuid, id, color)) {
                HighlightRecolorResult.Recolored -> {
                    // Patch the local copies before the override goes, so the old colour never shows while the
                    // repository's new list is still on its way to the collector.
                    session = session.map { row ->
                        if (row.highlight.cfiRange.trim() == cfiRange) {
                            row.copy(highlight = row.highlight.copy(color = color))
                        } else {
                            row
                        }
                    }
                    savedHighlights = savedHighlights.map { if (it.id == id) it.copy(color = color) else it }
                    clearRecolor(cfiRange, token)
                }
                is HighlightRecolorResult.Failed -> {
                    clearRecolor(cfiRange, token)
                    _uiState.update { it.copy(notice = ReaderNotice.HighlightRecolorFailed) }
                }
            }
        }
    }

    /** Drops the override at [cfiRange] if it is still the one [token] set, and redraws. */
    private fun clearRecolor(cfiRange: String, token: Long) {
        if (recolors[cfiRange]?.token == token) recolors.remove(cfiRange)
        publishHighlights()
    }

    /**
     * The server id of the highlight the page draws at [cfiRange], picked as [pageHighlightsOf] picks it: the newest
     * session row first, waiting for its save, then the first saved row. Null when its save failed or none is left.
     */
    private suspend fun savedIdOf(cfiRange: String): Long? {
        session.firstOrNull { it.highlight.cfiRange.trim() == cfiRange }?.let { return it.saved.await() }
        return savedHighlights.firstOrNull { it.location?.trim() == cfiRange }?.id
    }

    /**
     * Recomputes what the page draws from the highlights read so far, with any colour not yet confirmed drawn over them.
     * The highlight menu closes when one of its highlights is no longer drawn, such as a session highlight whose save
     * failed.
     */
    private fun publishHighlights() {
        val drawn = pageHighlightsOf(savedHighlights, session.map { row -> row.highlight }).map { highlight ->
            recolors[highlight.cfiRange.trim()]?.let { highlight.copy(color = it.color) } ?: highlight
        }
        val drawnRanges = drawn.mapTo(mutableSetOf()) { it.cfiRange.trim() }
        _uiState.update { state ->
            val menu = state.highlightMenu?.takeIf { menu -> menu.entries.all { it.cfiRange in drawnRanges } }
            state.copy(pageHighlights = drawn, highlightMenu = menu)
        }
    }

    /** Cancels any read in flight and collects the book, so a retry can't land after a newer one. */
    private fun loadBook() {
        bookJob?.cancel()
        _uiState.update { it.copy(book = ReaderBookState.Loading) }
        bookJob = viewModelScope.launch {
            libraryRepository.getBookFlow(bookUuid).collect { result ->
                _uiState.update { it.copy(book = result.toBookState()) }
            }
        }
    }

    private fun BookResult.toBookState(): ReaderBookState = when (this) {
        is BookResult.Success ->
            if (book.hasEpub) {
                ReaderBookState.Ready(title = book.displayTitle, cover = book.coverIdentity())
            } else {
                ReaderBookState.Unavailable(ReaderUnavailableReason.NoEpub)
            }
        BookResult.NotFound -> ReaderBookState.Unavailable(ReaderUnavailableReason.NotFound)
        BookResult.NoServer -> ReaderBookState.Failed(LibraryUIError.NoServer)
        is BookResult.Failure -> ReaderBookState.Failed(LibraryUIError.Failed(error))
    }
}

/** What the reader shows. The defaults are the state before the first page event. */
data class ReaderUIState(
    val book: ReaderBookState = ReaderBookState.Loading,
    val loadStatus: ReaderLoadStatus = ReaderLoadStatus.Loading,
    val location: RelocateData? = null,
    val toc: List<TocEntry> = emptyList(),
    /** Whether the reader is in context mode: the book is zoomed out and the top bar is up. False is focused. */
    val chromeVisible: Boolean = false,
    val settings: ReaderSettings = ReaderSettings(),
    val sheet: ReaderSheet? = null,
    /** Whether the chrome's menu is open. It only opens when the chrome is up and [menuRows] is non-empty. */
    val menuOpen: Boolean = false,
    /**
     * The rows for reader features that exist. The ViewModel offers `Contents`, `Bookmarks` and `Settings`. Empty
     * hides the menu button, which is the default for hand-built states.
     */
    val menuRows: List<ReaderMenuRow> = emptyList(),
    /**
     * False only while the ViewModel reads the stored settings. The page isn't booted until it is
     * true, so its first paint already has them. Defaults to true for previews and hand-built states.
     */
    val settingsLoaded: Boolean = true,
    /**
     * Where the page boots. The default is for previews and tests that build a state by hand; the
     * ViewModel starts at [ReaderOpening.Resolving].
     */
    val opening: ReaderOpening = ReaderOpening.Resolved(ReaderStart.Beginning),
    /** A newer position from another device, offered once the page is ready. Null when there is none to offer. */
    val syncOffer: SyncOffer? = null,
    /** The book's bookmarks in the repository's order, including adds the server has not answered yet. */
    val bookmarks: List<Bookmark> = emptyList(),
    /** Where [bookmarks] stands. The Bookmarks segment shows a loading or error view until it is Loaded. */
    val bookmarksStatus: ReaderBookmarksStatus = ReaderBookmarksStatus.Loaded,
    /** The segment the contents sheet opens on. */
    val contentsTab: ReaderContentsTab = ReaderContentsTab.Contents,
    /**
     * The trimmed CFI of the page the bookmark quick action was last tapped on. It is cleared when the location moves
     * to another page.
     */
    val bookmarkTapPage: String? = null,
    /** What the page draws: this session's highlights, then the saved ones located by an EPUB CFI. */
    val pageHighlights: List<PageHighlight> = emptyList(),
    /** The page's live text selection, or null when there is none. */
    val selection: SelectionData? = null,
    /** Whether a selection handle is held. The menu waits for the drag to settle. */
    val adjustingSelection: Boolean = false,
    /**
     * The menu over the highlights a tap landed on, or null. The screen shows it only on a ready page with the chrome
     * hidden.
     */
    val highlightMenu: HighlightMenu? = null,
    /** A one-off message for the reader, cleared once shown. */
    val notice: ReaderNotice? = null,
    /** The open "Delete this highlight?" dialog, or null. It outlives the menu, which closes when it opens. */
    val highlightDeleteConfirmation: HighlightDeleteConfirmation? = null,
    /** The open note screen, or null. It outlives the menu and the selection, which close when it opens. */
    val noteComposer: NoteComposerState? = null,
) {

    /** The number of bookmarks in the state, so an optimistic add counts at once and a failed one drops off. */
    val bookmarkCount: Int get() = bookmarks.size

    /** The current page's trimmed CFI, or null without one. */
    internal val pageCfi: String? get() = location?.cfi?.trim()?.takeIf { it.isNotEmpty() }

    /** The bookmarks at the current page: a trimmed position equal to the trimmed location CFI. */
    internal val pageBookmarks: List<Bookmark>
        get() {
            val cfi = pageCfi ?: return emptyList()
            return bookmarks.filter { it.position.trim() == cfi }
        }

    /** Whether a bookmark sits at the current page. */
    val isPageBookmarked: Boolean get() = pageBookmarks.isNotEmpty()

    /** What the page's bookmark ribbon shows. */
    internal val ribbonFrame: RibbonFrame
        get() {
            val page = pageCfi
            return RibbonFrame(page = page, shown = isPageBookmarked, tapped = page != null && bookmarkTapPage == page)
        }

    /** Whether a ready book's first page has painted. The chrome, ribbon, page labels and sync banner draw only then. */
    val pageReady: Boolean get() = book is ReaderBookState.Ready && loadStatus == ReaderLoadStatus.Ready

    /** Whether the page is zoomed out into a card: the chrome is up over a ready page. */
    val contextMode: Boolean get() = chromeVisible && pageReady

    /** Whether the sync offer's banner shows: an offer, over a ready page. */
    val syncOfferShown: Boolean get() = syncOffer != null && pageReady

    /**
     * The labels over the page, or null until it is ready. They label the focused page in context mode too, so they
     * never switch inside the card.
     */
    val pageLabels: ReaderIndicators?
        get() {
            val ready = book as? ReaderBookState.Ready ?: return null
            return if (pageReady) ReaderIndicators(location, ready.title, chromeVisible = false) else null
        }

    /** The menu's Contents percent. Null until the book has locations, when the page's percent is a wrong 0. */
    val menuPercent: Int? get() = location?.takeIf { it.totalPages > 0 }?.pct

    /** Whether the highlight menu shows: a settled selection with no handle held, chrome hidden and no sheet. */
    val selectionMenuShown: Boolean
        get() {
            val s = selection ?: return false
            return !s.dragging && !adjustingSelection && s.rects.isNotEmpty() && s.cfiRange != null &&
                !chromeVisible && sheet == null
        }
}

/** Whether the book for the reader could be read. */
sealed interface ReaderBookState {

    /** The book is being read from the library. */
    data object Loading : ReaderBookState

    /**
     * The book can be read. [title] is its display title. [cover] draws the book in the contents
     * sheet's header.
     */
    data class Ready(
        val title: String,
        val cover: CoverIdentity = CoverIdentity(uuid = "", title = title, hasCover = false),
    ) : ReaderBookState

    /** The book is in the library but can't be opened here, or isn't there at all. */
    data class Unavailable(val reason: ReaderUnavailableReason) : ReaderBookState

    /** The read failed. [error] is what the Library screen would show for it. */
    data class Failed(val error: LibraryUIError) : ReaderBookState
}

/** Why a book is [ReaderBookState.Unavailable]. */
enum class ReaderUnavailableReason {
    /** The server has no book with this uuid. */
    NotFound,

    /** The book has no EPUB, so the reader can't open it. */
    NoEpub,
}

/** A sheet the reader can show over the page. */
enum class ReaderSheet { Contents, Settings }

/** Where the book's bookmarks stand, as the Bookmarks segment shows them. */
enum class ReaderBookmarksStatus { Loading, Failed, Loaded }

/**
 * A row in the chrome's menu, each of which opens a [ReaderSheet]. #57 renames `Bookmarks` to
 * `BookmarksAndHighlights` and adds the highlight count.
 */
enum class ReaderMenuRow { Contents, Bookmarks, Settings }

/** A one-off message for the reader, with the text its snackbar shows. */
enum class ReaderNotice(@StringRes val message: Int) {
    HighlightSaveFailed(R.string.reader_highlight_save_failed),
    HighlightDeleteFailed(R.string.reader_highlight_delete_failed),
    HighlightRecolorFailed(R.string.reader_highlight_recolor_failed),
}

/** The note confirmation for deleting the drawn highlight at [cfiRange], a trimmed range. */
data class HighlightDeleteConfirmation(val cfiRange: String)

/**
 * What system back does next, in order: the note screen, the highlight menu, the selection, the sheet, the dropdown,
 * context mode, then the reader itself.
 */
enum class ReaderBackAction {
    CloseNoteComposer,
    DismissHighlightMenu,
    DismissSelection,
    DismissSheet,
    DismissMenu,
    LeaveContext,
    LeaveReader,
}

internal fun ReaderUIState.backAction(): ReaderBackAction = when {
    noteComposer != null -> ReaderBackAction.CloseNoteComposer
    highlightMenu != null -> ReaderBackAction.DismissHighlightMenu
    selection != null -> ReaderBackAction.DismissSelection
    sheet != null -> ReaderBackAction.DismissSheet
    menuOpen -> ReaderBackAction.DismissMenu
    chromeVisible -> ReaderBackAction.LeaveContext
    else -> ReaderBackAction.LeaveReader
}

/** Leaves context mode and closes the dropdown. Idempotent, unlike a toggle. */
internal fun ReaderUIState.withContextLeft(): ReaderUIState = copy(chromeVisible = false, menuOpen = false)

internal fun ReaderUIState.withChromeToggled(): ReaderUIState =
    if (chromeVisible) copy(chromeVisible = false, menuOpen = false) else copy(chromeVisible = true)

internal fun ReaderUIState.withMenuOpened(): ReaderUIState =
    if (chromeVisible && menuRows.isNotEmpty()) copy(menuOpen = true) else this

internal fun ReaderUIState.withMenuDismissed(): ReaderUIState = copy(menuOpen = false)

internal fun ReaderUIState.withSheet(sheet: ReaderSheet): ReaderUIState = copy(sheet = sheet, menuOpen = false)

internal fun ReaderUIState.withMenuRowChosen(row: ReaderMenuRow): ReaderUIState = when (row) {
    ReaderMenuRow.Contents -> withSheet(ReaderSheet.Contents).copy(contentsTab = ReaderContentsTab.Contents)
    ReaderMenuRow.Bookmarks -> withSheet(ReaderSheet.Contents).copy(contentsTab = ReaderContentsTab.Bookmarks)
    ReaderMenuRow.Settings -> withSheet(ReaderSheet.Settings)
}

/** Moves to [data]. A tap recorded on another page is dropped; an echo of the same page keeps it. */
internal fun ReaderUIState.withLocation(data: RelocateData): ReaderUIState {
    val next = copy(location = data)
    val tap = next.bookmarkTapPage ?: return next
    return if (tap == next.pageCfi) next else next.copy(bookmarkTapPage = null)
}

/** Mirrors the repository's [state] into the bookmarks fields. A Loading or Failed state has no rows to show. */
internal fun ReaderUIState.withBookmarks(state: BookmarksState): ReaderUIState = when (state) {
    BookmarksState.Loading -> copy(bookmarks = emptyList(), bookmarksStatus = ReaderBookmarksStatus.Loading)
    BookmarksState.Failed -> copy(bookmarks = emptyList(), bookmarksStatus = ReaderBookmarksStatus.Failed)
    is BookmarksState.Loaded -> copy(bookmarks = state.bookmarks, bookmarksStatus = ReaderBookmarksStatus.Loaded)
}

/** An imperative request for the page, which the screen applies to the controller. */
sealed interface ReaderCommand {
    /** Shows the page at [target], an href from the contents or a CFI. */
    data class Display(val target: String) : ReaderCommand

    /** Jumps to a whole-book [fraction] (0.0 to 1.0), for a percent-only position. */
    data class Seek(val fraction: Double) : ReaderCommand

    /** Drops the page's live selection. */
    data object ClearSelection : ReaderCommand
}
