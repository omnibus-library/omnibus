package com.omnibus.omnibus.data.stats

/** The signed-in reader's stats. Each call answers with a result rather than an exception. */
interface StatsRepository {

    /** Loads the reader's stats for [range] from the server. Nothing is kept on the device. */
    suspend fun load(range: StatsRange): StatsResult

    /** Today on the device's calendar, as days since 1970-01-01. Makes no request. */
    fun today(): Long
}

/** The outcome of [StatsRepository.load]. */
sealed interface StatsResult {

    /** The reader's stats for the range asked for. */
    data class Success(val summary: StatsSummary) : StatsResult

    /** No server is saved, so no request was made. */
    data object NoServer : StatsResult

    /** [error] is why the read failed. The UI layer decides what to show for it. */
    data class Failure(val error: StatsError) : StatsResult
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
