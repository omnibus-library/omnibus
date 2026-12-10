package com.omnibus.omnibus.data.bookprogress

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.onStart

/**
 * In-memory [BookProgressRepository] for the ViewModel tests. Progress is live: set [progressFor] to emit, and each
 * collection is recorded. Chapters, chapter lists and sessions answer from scripted queues, and never answer when those are empty.
 */
class TestBookProgressRepository : BookProgressRepository {

    private val progress = mutableMapOf<String, MutableStateFlow<BookProgressResult?>>()

    /** The live progress for [bookUuid]. Set `value` to emit; null emits nothing. */
    fun progressFor(bookUuid: String): MutableStateFlow<BookProgressResult?> =
        progress.getOrPut(bookUuid) { MutableStateFlow(null) }

    /** The uuid of every collection of [getBookProgressFlow], in order. */
    val progressCollections = mutableListOf<String>()

    /** The next [getChapters] answers. */
    val chaptersResults = ArrayDeque<BookChaptersResult>()

    /** The uuid of every [getChapters] call, in call order. */
    val chaptersCalls = mutableListOf<String>()

    /** The next [getChapterList] answers. */
    val chapterListResults = ArrayDeque<BookChapterListResult>()

    /** The uuid of every [getChapterList] call, in call order. */
    val chapterListCalls = mutableListOf<String>()

    /** The next [getSessions] answers. */
    val sessionsResults = ArrayDeque<ReadingSessionsResult>()

    /** The uuid of every [getSessions] call, in call order. */
    val sessionsCalls = mutableListOf<String>()

    override fun getBookProgressFlow(bookUuid: String): Flow<BookProgressResult> =
        progressFor(bookUuid).onStart { progressCollections += bookUuid }.filterNotNull()

    override suspend fun getChapters(bookUuid: String): BookChaptersResult {
        chaptersCalls += bookUuid
        return chaptersResults.removeFirstOrNull() ?: awaitCancellation()
    }

    override suspend fun getChapterList(bookUuid: String): BookChapterListResult {
        chapterListCalls += bookUuid
        return chapterListResults.removeFirstOrNull() ?: awaitCancellation()
    }

    override suspend fun getSessions(bookUuid: String): ReadingSessionsResult {
        sessionsCalls += bookUuid
        return sessionsResults.removeFirstOrNull() ?: awaitCancellation()
    }
}
