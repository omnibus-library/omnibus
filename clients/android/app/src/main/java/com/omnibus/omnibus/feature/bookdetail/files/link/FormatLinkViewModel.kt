package com.omnibus.omnibus.feature.bookdetail.files.link

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.omnibus.omnibus.data.audiobook.formatlink.BookAlignment
import com.omnibus.omnibus.data.audiobook.formatlink.BookAlignmentResult
import com.omnibus.omnibus.data.audiobook.formatlink.FormatLinkError
import com.omnibus.omnibus.data.audiobook.formatlink.FormatLinkRepository
import com.omnibus.omnibus.data.audiobook.formatlink.FormatLinkWriteResult
import com.omnibus.omnibus.data.audiobook.formatlink.LinkChoice
import com.omnibus.omnibus.data.network.ConnectivityMonitor
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A change to the link. */
internal enum class LinkAction { Confirm, Unlink, Follow }

/** Why a change failed, as far as the reader is told. */
internal enum class LinkFailureReason {
    /** Nothing answered. */
    NoAnswer,

    /** The server's book or link is not what the sheet showed. */
    BookChanged,

    Other,
}

/** A change that failed. It shows beside what was pressed. */
internal data class LinkFailure(val action: LinkAction, val reason: LinkFailureReason)

/**
 * The link row and the Position sync sheet for one book.
 *
 * @property row What the Files tab's row says.
 * @property isOnline Whether the device is online. Offline, every change is disabled.
 * @property open Whether the sheet is showing.
 * @property closing True while an open sheet slides away.
 * @property alignment What the sheet draws, or null while it isn't known.
 * @property loadFailed Whether the last read failed. It only shows while [alignment] is null.
 * @property choice How the audio files fit together, as it stands on the sheet.
 * @property choiceChanged Whether [choice] differs from what the sheet opened on, so closing would drop it.
 * @property askingUnlink Whether the sheet is asking before it unlinks.
 * @property saving The change being saved. Only one runs at a time.
 * @property follow The follow switch: the setting being saved, or else the saved one. Null when there is no switch.
 * @property failure The last change that failed, until the next one starts or the sheet closes.
 * @property confirmingDiscard Whether the sheet is asking before it drops a changed choice.
 */
internal data class FormatLinkUIState(
    val row: LinkRowState = LinkRowState.Offer,
    val isOnline: Boolean = true,
    val open: Boolean = false,
    val closing: Boolean = false,
    val alignment: BookAlignment? = null,
    val loadFailed: Boolean = false,
    val choice: LinkChoice = LinkChoice.Sequence,
    val choiceChanged: Boolean = false,
    val askingUnlink: Boolean = false,
    val saving: LinkAction? = null,
    val follow: Boolean? = null,
    val failure: LinkFailure? = null,
    val confirmingDiscard: Boolean = false,
) {
    /** Whether the sheet takes changes: there is something to change, a server to ask, and nothing being saved. */
    val canChange: Boolean get() = alignment != null && isOnline && saving == null && !closing

    /** Whether the sheet must stay: a confirm or an unlink is being saved. A follow change doesn't hold it. */
    val busy: Boolean get() = saving == LinkAction.Confirm || saving == LinkAction.Unlink

    /** Whether the book's link is on record, stale or not. */
    val linked: Boolean get() = alignment?.link != null
}

/**
 * Owns the link between one book's ebook and audiobook: the row, the sheet, and the changes the reader makes there. One
 * change runs at a time, sent once and never queued, because a link is configuration. Every change is followed by a
 * read, so the sheet ends on what the server holds even when the change got no answer.
 *
 * @property bookUuid The book the link is for.
 */
@HiltViewModel(assistedFactory = FormatLinkViewModel.Factory::class)
internal class FormatLinkViewModel @AssistedInject constructor(
    @Assisted private val bookUuid: String,
    private val repository: FormatLinkRepository,
    connectivityMonitor: ConnectivityMonitor,
) : ViewModel() {

    private val _uiState = MutableStateFlow(FormatLinkUIState())

    /** The row and the sheet. It changes only through the intents below. */
    val uiState: StateFlow<FormatLinkUIState> = _uiState.asStateFlow()

    /** The choice the reader made on the open sheet, or null while the saved one stands. */
    private var picked: LinkChoice? = null

    private var reading: Job? = null

    /** Whether the link changed since the alignment was read, so a closing sheet may keep drawing it but a new one may not. */
    private var outdated = false

    init {
        viewModelScope.launch {
            connectivityMonitor.isOnline.collect { online ->
                val cameBack = online && !_uiState.value.isOnline
                _uiState.update { it.copy(isOnline = online) }
                // A read that failed offline has nothing else to bring it back.
                if (cameBack && _uiState.value.loadFailed) load()
            }
        }
    }

    /** Reads the link again. Ignored while a change is being saved, as a read follows every change. */
    fun load() {
        if (_uiState.value.saving != null) return
        reading?.cancel()
        _uiState.update { it.copy(loadFailed = false) }
        reading = viewModelScope.launch {
            when (val result = repository.getAlignment(bookUuid)) {
                is BookAlignmentResult.Success -> show(result.alignment)
                is BookAlignmentResult.Failed -> _uiState.update { it.copy(loadFailed = true) }
            }
        }
    }

    /** Opens the sheet on the saved choice, and reads the link again behind it. */
    fun open() {
        if (_uiState.value.open) return
        picked = null
        _uiState.update { it.copy(open = true).withChoice() }
        load()
    }

    /** Picks "One book, in sequence". */
    fun pickSequence() = pick(LinkChoice.Sequence)

    /** Picks "Different narrations", on the saved file, or the first when none is saved or it is gone. */
    fun pickNarrations() {
        val alignment = _uiState.value.alignment ?: return
        if (_uiState.value.choice is LinkChoice.Narration) return
        val saved = savedChoice(alignment) as? LinkChoice.Narration
        pick(saved ?: LinkChoice.Narration((alignment.audioFiles.firstOrNull() ?: return).id))
    }

    /** Picks the narration to sync. */
    fun pickNarration(fileId: Long) = pick(LinkChoice.Narration(fileId))

    /** Links the formats with the choice on the sheet. The sheet closes when that works, and says why when it doesn't. */
    fun confirm() {
        val state = _uiState.value
        save(LinkAction.Confirm, send = { repository.confirmLink(bookUuid, state.choice) }) {
            it.settled(LinkRowState.Linked)
        }
    }

    /** Asks before unlinking. */
    fun askToUnlink() = _uiState.update {
        if (it.canChange && it.linked) it.copy(askingUnlink = true, failure = null) else it
    }

    /** Goes back to the sheet with the link kept. */
    fun keepLinked() = _uiState.update { if (it.busy) it else it.copy(askingUnlink = false, failure = null) }

    /** Removes the link. Ignored unless the sheet has asked. */
    fun unlink() {
        if (!_uiState.value.askingUnlink) return
        save(LinkAction.Unlink, send = { repository.unlink(bookUuid) }) { it.settled(LinkRowState.Offer) }
    }

    /** Turns following on or off. The switch shows [enabled] while it is saved, and goes back if that fails. */
    fun setFollow(enabled: Boolean) {
        if (_uiState.value.follow.let { it == null || it == enabled }) return
        save(
            LinkAction.Follow,
            send = { repository.setFollow(bookUuid, enabled) },
            starting = { it.copy(follow = enabled) },
        ) { state ->
            state.copy(alignment = state.alignment?.let { it.copy(link = it.link?.copy(follow = enabled)) })
        }
    }

    /**
     * The reader asked to close the sheet, by ✕, the scrim, Back or a swipe. A changed choice asks first, and nothing
     * happens while a confirm or an unlink is being saved.
     */
    fun requestClose() = _uiState.update {
        when {
            !it.open || it.busy || it.closing -> it
            it.choiceChanged -> it.copy(confirmingDiscard = true)
            else -> it.copy(closing = true)
        }
    }

    /** Closes the sheet and drops the changed choice. */
    fun discard() = _uiState.update { it.copy(confirmingDiscard = false, closing = true) }

    /** Keeps the sheet open, with the changed choice. */
    fun keepChoosing() = _uiState.update { it.copy(confirmingDiscard = false) }

    /** The sheet has gone. */
    fun closed() {
        picked = null
        _uiState.update {
            it.copy(
                open = false,
                closing = false,
                alignment = it.alignment.takeUnless { outdated },
                askingUnlink = false,
                confirmingDiscard = false,
                failure = null,
            ).withChoice()
        }
    }

    private fun pick(choice: LinkChoice) {
        if (_uiState.value.run { alignment == null || busy || closing }) return
        picked = choice
        _uiState.update { it.copy(failure = null).withChoice() }
    }

    private fun show(alignment: BookAlignment) {
        outdated = false
        _uiState.update {
            it.copy(
                row = linkRowState(alignment.link),
                alignment = alignment,
                loadFailed = false,
                // A sheet on its way out keeps the step it was on.
                askingUnlink = it.askingUnlink && (it.closing || alignment.link != null),
            ).withSavedFollow().withChoice()
        }
    }

    /** Runs one change. [saved] is applied when the server took it; a failure puts the saved follow setting back. */
    private fun save(
        action: LinkAction,
        send: suspend () -> FormatLinkWriteResult,
        starting: (FormatLinkUIState) -> FormatLinkUIState = { it },
        saved: (FormatLinkUIState) -> FormatLinkUIState,
    ) {
        if (!_uiState.value.canChange) return
        // It began before the change, so its answer may not hold it.
        reading?.cancel()
        _uiState.update { starting(it.copy(saving = action, failure = null)) }
        viewModelScope.launch {
            val result = send()
            if (result == FormatLinkWriteResult.Saved && action != LinkAction.Follow) outdated = true
            _uiState.update { state ->
                val after = when (result) {
                    FormatLinkWriteResult.Saved -> saved(state)
                    is FormatLinkWriteResult.Failed ->
                        state.copy(failure = LinkFailure(action, result.error.reason())).withSavedFollow()
                }
                after.copy(saving = null)
            }
            load()
        }
    }

    /** The state after a confirm or an unlink: the row shows it at once and the sheet closes. */
    private fun FormatLinkUIState.settled(row: LinkRowState) = copy(row = row, closing = true)

    /** The state with the follow switch back on the saved setting. A stale link has no switch. */
    private fun FormatLinkUIState.withSavedFollow() =
        copy(follow = alignment?.link?.takeUnless { it.stale }?.follow)

    /** The state with the choice worked out again: the reader's, while its file is still in the book, or the saved one. */
    private fun FormatLinkUIState.withChoice(): FormatLinkUIState {
        val book = alignment ?: return copy(choice = LinkChoice.Sequence, choiceChanged = false)
        val saved = savedChoice(book)
        val choice = picked?.takeIf { it.fits(book) } ?: saved
        return copy(choice = choice, choiceChanged = choice != saved)
    }

    private fun LinkChoice.fits(book: BookAlignment) =
        book.audioFiles.size > 1 && (this !is LinkChoice.Narration || book.audioFiles.any { it.id == fileId })

    private fun FormatLinkError.reason(): LinkFailureReason = when (this) {
        FormatLinkError.NoServer, FormatLinkError.Unreachable -> LinkFailureReason.NoAnswer
        FormatLinkError.BookNotFound, FormatLinkError.Conflict, FormatLinkError.Rejected -> LinkFailureReason.BookChanged
        FormatLinkError.SessionExpired, is FormatLinkError.Http, FormatLinkError.UnexpectedResponse ->
            LinkFailureReason.Other
    }

    /** Creates the ViewModel for one book. */
    @AssistedFactory
    interface Factory {
        fun create(bookUuid: String): FormatLinkViewModel
    }
}
