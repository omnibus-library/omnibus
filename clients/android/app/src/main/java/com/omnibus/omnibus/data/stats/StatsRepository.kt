package com.omnibus.omnibus.data.stats

/** The signed-in reader's stats. Each call answers with a result rather than an exception. */
interface StatsRepository {

    /** The activity last loaded for the account signed in now, or null when none is saved. Makes no request. */
    suspend fun savedActivity(): ReadingActivity?

    /** Loads the reader's reading activity from the server, and saves it when that succeeds. */
    suspend fun refresh(): ReadingActivityResult
}

/** The outcome of [StatsRepository.refresh]. */
sealed interface ReadingActivityResult {

    /** The reader's [activity]. */
    data class Success(val activity: ReadingActivity) : ReadingActivityResult

    /** No server is saved, so no request was made. */
    data object NoServer : ReadingActivityResult

    /** [error] is why the read failed. The UI layer decides what to show for it. */
    data class Failure(val error: StatsError) : ReadingActivityResult
}

/** Why a stats read failed. */
sealed interface StatsError {

    /** The server could not be reached. */
    data object Unreachable : StatsError

    /** The response could not be decoded, or the request failed for any other reason. */
    data object UnexpectedResponse : StatsError

    /** The server answered 401, so the user must sign in again. */
    data object SessionExpired : StatsError

    /** The server answered with another non-2xx status. */
    data class Http(val code: Int) : StatsError
}
