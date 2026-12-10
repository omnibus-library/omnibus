package com.omnibus.omnibus.data.highlights

import kotlinx.coroutines.flow.Flow

/** A highlight's colour, as the server's lowercase token names it. */
enum class HighlightColor { Amber, Green, Blue, Rose, Violet }

/** The server's and the page glue's lowercase name for this colour. */
val HighlightColor.token: String get() = name.lowercase()

/**
 * A passage the reader kept.
 *
 * @property text The passage, or null when the highlight has no text (one made on another device).
 * @property note The reader's note on the passage, or null when there is none.
 * @property location The server's `epub_cfi_range`; null for an unresolved Kobo anchor.
 * @property format "epub" or "pdf", from the [location] prefix; null when unknown.
 * @property createdAtMillis When the highlight was made, in epoch milliseconds.
 * @property fraction How far through the book the highlight's spine document starts, 0..1; null when the server can't
 *   place it. The server measures this to the start of the document, so a chapter that starts mid-document resolves to
 *   the first chapter in that document.
 * @property spineIndex The 0-based spine document the highlight is in, as `GET api/ebooks/{uuid}/chapters` numbers them;
 *   null when the server can't read the [location].
 * @property chapterTitle The server's name for the chapter the highlight is in, or null when it has none.
 */
data class Highlight(
    val id: Long,
    val text: String?,
    val note: String?,
    val color: HighlightColor,
    val location: String?,
    val format: String?,
    val createdAtMillis: Long?,
    val fraction: Float? = null,
    val spineIndex: Int? = null,
    val chapterTitle: String? = null,
)

/** One book's highlights, as the repository knows them. Every failure is a state, so nothing is thrown. */
sealed interface HighlightsState {
    /** No answer yet, or a fetch is in flight. */
    data object Loading : HighlightsState

    /** The last fetch failed and no list was ever loaded. */
    data object Failed : HighlightsState

    /** The book's highlights in the server's reading order, at most 1,000. */
    data class Loaded(val highlights: List<Highlight>) : HighlightsState
}

/** The longest note the server accepts, in code points. */
const val HIGHLIGHT_NOTE_MAX_LENGTH = 4096

/** The reader's highlights per book. Every failure is a state, so nothing throws except cancellation. */
interface HighlightsRepository {

    /**
     * Hot state for [bookUuid]. The first collection fetches when nothing has loaded. A loaded list is never replaced by
     * Loading or Failed.
     */
    fun getHighlightsFlow(bookUuid: String): Flow<HighlightsState>

    /** Fetches [bookUuid]'s highlights again, joining a fetch already in flight, and returns when that fetch ends. */
    suspend fun refresh(bookUuid: String)

    /**
     * Saves [draft] on the server in the application scope, so leaving the reader cannot cancel it, and adds the saved row
     * to a loaded list. Writes reach the server in call order.
     */
    suspend fun addHighlight(draft: HighlightDraft): HighlightWriteResult

    /**
     * Deletes the highlight with server [id] in [bookUuid] in the application scope, so leaving the reader cannot cancel
     * it, and drops it from a loaded list. Ordered after any create for the book. A 404 counts as deleted.
     */
    suspend fun deleteHighlight(bookUuid: String, id: Long): HighlightDeleteResult

    /**
     * Changes the colour of the highlight with server [id] in [bookUuid] to [color] in the application scope, so leaving the
     * reader cannot cancel it, and replaces the colour in a loaded list once the server confirms. Ordered after any earlier
     * write for the book.
     */
    suspend fun recolorHighlight(bookUuid: String, id: Long, color: HighlightColor): HighlightRecolorResult

    /**
     * Sets the note on the highlight with server [id] in [bookUuid] to [note] in the application scope, so leaving the
     * reader cannot cancel it, and replaces the note in a loaded list once the server confirms. A null [note] removes
     * it. Ordered after any earlier write for the book.
     */
    suspend fun updateHighlightNote(bookUuid: String, id: Long, note: String?): HighlightNoteResult
}

/** The outcome of a highlight create. A failed create leaves the loaded list as it was. */
sealed interface HighlightWriteResult {
    /** The server accepted the create. [highlight] is the server's row. */
    data class Saved(val highlight: Highlight) : HighlightWriteResult

    /** The create did not reach the server. [error] says why. */
    data class Failed(val error: HighlightError) : HighlightWriteResult
}

/** The outcome of a highlight delete. A failed delete leaves the loaded list as it was. */
sealed interface HighlightDeleteResult {
    /** The server deleted the row, or had no such row (404). */
    data object Deleted : HighlightDeleteResult

    /** The delete did not take. [error] says why. */
    data class Failed(val error: HighlightError) : HighlightDeleteResult
}

/** The outcome of a highlight recolour. A failed recolour leaves the loaded list as it was. */
sealed interface HighlightRecolorResult {
    /** The server changed the colour. */
    data object Recolored : HighlightRecolorResult

    /** The recolour did not take. [error] says why; a 404 is `Http(404)`. */
    data class Failed(val error: HighlightError) : HighlightRecolorResult
}

/** The outcome of a note write. A failed write leaves the loaded list as it was. */
sealed interface HighlightNoteResult {
    /** The server stored the note. */
    data object Saved : HighlightNoteResult

    /** The write did not take. [error] says why; a 400 is `Rejected` and a 404 is `Http(404)`. */
    data class Failed(val error: HighlightError) : HighlightNoteResult
}

/** Why a highlight write (a create, a delete, a recolour or a note) failed. */
sealed interface HighlightError {
    /** No server is configured, so no request was made. */
    data object NoServer : HighlightError

    /** The server could not be reached (an IOException). */
    data object Unreachable : HighlightError

    /** The server answered 401, so the session has expired. */
    data object SessionExpired : HighlightError

    /**
     * The server answered 404 to a create, or the book uuid was blank and no request was made. A delete never returns it.
     */
    data object BookNotFound : HighlightError

    /** The server answered 400, so it rejected the highlight's fields or the note's length. */
    data object Rejected : HighlightError

    /** The server answered another non-2xx code. */
    data class Http(val code: Int) : HighlightError

    /** A 2xx body that does not decode, or any other unexpected failure. */
    data object UnexpectedResponse : HighlightError
}
