package com.omnibus.omnibus.data.stats.local

import com.omnibus.omnibus.data.stats.ReadingActivity

/** In-memory [ReadingActivityStore] for tests. [read] answers [stored], which [save] leaves alone, and saves are recorded. */
class TestReadingActivityStore : ReadingActivityStore {

    var currentAccount: ActivityAccount? = null

    var stored: ReadingActivity? = null

    /** Every [save] call, in call order. */
    val saves = mutableListOf<Pair<ActivityAccount, ReadingActivity>>()

    override suspend fun account(): ActivityAccount? = currentAccount

    override suspend fun read(): ReadingActivity? = stored

    override suspend fun save(account: ActivityAccount, activity: ReadingActivity) {
        saves += account to activity
    }
}
