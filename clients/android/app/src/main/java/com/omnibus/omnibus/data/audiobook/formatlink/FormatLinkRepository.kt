package com.omnibus.omnibus.data.audiobook.formatlink

/**
 * Reads and changes the link between a book's ebook and audiobook. A change is configuration, so it is sent once or not
 * at all: never queued, and never retried. Never throws except cancellation.
 */
interface FormatLinkRepository {

    /** How the book's two formats line up, and whether they are linked. */
    suspend fun getAlignment(bookUuid: String): BookAlignmentResult

    /** Links the formats with [choice], or confirms the link again. The server keeps an existing link's follow setting. */
    suspend fun confirmLink(bookUuid: String, choice: LinkChoice): FormatLinkWriteResult

    /** Removes the link and the reader's sync points. Each format keeps its own place. */
    suspend fun unlink(bookUuid: String): FormatLinkWriteResult

    /** Sets whether opening one format picks up where the other left off. */
    suspend fun setFollow(bookUuid: String, enabled: Boolean): FormatLinkWriteResult
}

/** The outcome of reading an alignment. */
sealed interface BookAlignmentResult {
    data class Success(val alignment: BookAlignment) : BookAlignmentResult

    data class Failed(val error: FormatLinkError) : BookAlignmentResult
}

/** The outcome of changing a link. */
sealed interface FormatLinkWriteResult {
    /** The server saved the change (2xx). */
    data object Saved : FormatLinkWriteResult

    /** The server did not save it, or never answered. [error] says why. */
    data class Failed(val error: FormatLinkError) : FormatLinkWriteResult
}

/** Why an alignment was not read, or a link not changed. */
sealed interface FormatLinkError {
    /** No server is configured, so no request was made. */
    data object NoServer : FormatLinkError

    /** The server could not be reached (an IOException). */
    data object Unreachable : FormatLinkError

    /** The server answered 401, so the session has expired. */
    data object SessionExpired : FormatLinkError

    /** The server answered 404, or the book uuid was blank and no request was made. */
    data object BookNotFound : FormatLinkError

    /** The server answered 409: the link is not in a state that takes the change. */
    data object Conflict : FormatLinkError

    /** The server answered 400 or 422, so it rejected the choice. */
    data object Rejected : FormatLinkError

    /** The server answered another non-2xx code. */
    data class Http(val code: Int) : FormatLinkError

    /** Any other failure, such as a body the app did not expect. */
    data object UnexpectedResponse : FormatLinkError
}
