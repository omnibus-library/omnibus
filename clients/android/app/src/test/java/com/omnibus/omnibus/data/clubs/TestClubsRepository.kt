package com.omnibus.omnibus.data.clubs

import kotlinx.coroutines.awaitCancellation

/** In-memory [ClubsRepository] for tests. A list nothing scripted never answers, so the clubs stay unknown. */
class TestClubsRepository(var result: ClubsResult? = null) : ClubsRepository {

    /** How many times [list] was called. */
    var listCalls = 0
        private set

    override suspend fun list(): ClubsResult {
        listCalls++
        return result ?: awaitCancellation()
    }
}
