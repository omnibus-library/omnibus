package com.omnibus.omnibus.feature.bookdetail.highlights

import app.cash.turbine.test
import com.omnibus.omnibus.data.bookprogress.BookChapterListResult
import com.omnibus.omnibus.data.bookprogress.BookChaptersResult
import com.omnibus.omnibus.data.bookprogress.BookProgressError
import com.omnibus.omnibus.data.bookprogress.BookProgressRepository
import com.omnibus.omnibus.data.bookprogress.BookProgressResult
import com.omnibus.omnibus.data.bookprogress.ReadingSessionsResult
import com.omnibus.omnibus.data.bookprogress.TestBookProgressRepository
import com.omnibus.omnibus.data.highlights.Highlight
import com.omnibus.omnibus.data.highlights.HighlightDeleteResult
import com.omnibus.omnibus.data.highlights.HighlightError
import com.omnibus.omnibus.data.highlights.HighlightRecolorResult
import com.omnibus.omnibus.data.highlights.HighlightColor
import com.omnibus.omnibus.data.highlights.HighlightsRepository
import com.omnibus.omnibus.data.highlights.HighlightsState
import com.omnibus.omnibus.data.highlights.TestHighlightsRepository
import com.omnibus.omnibus.data.highlights.randomHighlight
import com.omnibus.omnibus.data.bookprogress.readingRecord
import com.omnibus.omnibus.data.library.ProgressRecord
import com.omnibus.omnibus.di.TimeSource
import com.omnibus.omnibus.feature.bookdetail.progress.BookChapter
import com.omnibus.omnibus.testing.CollectingScope
import com.omnibus.omnibus.testing.TestTimeSource
import com.omnibus.omnibus.testing.randomBoolean
import com.omnibus.omnibus.testing.randomLong
import com.omnibus.omnibus.testing.randomString
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

/** A highlight [twoChapters] places in chapter 2. */
private fun placeable(): Highlight = randomHighlight().copy(format = "epub", location = "epubcfi(/6/4)", fraction = 0.6f)

private fun chaptersOf(count: Int) = BookChaptersResult.Success(
    ebookChapters = List(count) { BookChapter(it, "Chapter ${it + 1}", it.toFloat() / count, spineIndex = it) },
    audioChapters = emptyList(),
    audioFileId = null,
    audioTotalSeconds = null,
)

private fun twoChapters() = chaptersOf(2)

/** A highlight at the start of spine document [spine], which [chaptersOf] makes chapter `spine + 1`. */
private fun onSpine(id: Long, spine: Int): Highlight = randomHighlight().copy(
    id = id,
    format = "epub",
    location = "epubcfi(/6/${(spine + 1) * 2}!/4/2,/1:0,/1:5)",
    spineIndex = spine,
    fraction = null,
    createdAtMillis = id,
)

/** [count] highlights in spine document [spine], with ids from [from]. */
private fun inSpine(spine: Int, count: Int, from: Long = spine * 1_000L): List<Highlight> =
    List(count) { onSpine(from + it, spine) }

/** A book whose chapters read and whose progress answered with [records], as a screen that has loaded sees it. */
private fun ready(
    uuid: String,
    chapters: BookChaptersResult = twoChapters(),
    records: List<ProgressRecord> = emptyList(),
): TestBookProgressRepository = TestBookProgressRepository().apply {
    chaptersResults.addLast(chapters)
    progressFor(uuid).value = BookProgressResult.Success(records, fromServer = true)
}

/** A chapters source whose first call waits on [gate]. */
private class GatedBookProgress(private val gate: CompletableDeferred<Unit>) : BookProgressRepository {
    val chapterCalls = mutableListOf<String>()

    override fun getBookProgressFlow(bookUuid: String): Flow<BookProgressResult> = emptyFlow()

    override suspend fun getChapters(bookUuid: String): BookChaptersResult {
        chapterCalls += bookUuid
        gate.await()
        return twoChapters()
    }

    override suspend fun getChapterList(bookUuid: String): BookChapterListResult = awaitCancellation()

    override suspend fun getSessions(bookUuid: String): ReadingSessionsResult =
        ReadingSessionsResult.Success(emptyList())
}

/** A progress source whose reads answer with the [records] it holds when each read starts. */
private class MovableProgress(var records: List<ProgressRecord>, private val chapters: BookChaptersResult) :
    BookProgressRepository {

    override fun getBookProgressFlow(bookUuid: String): Flow<BookProgressResult> =
        flow { emit(BookProgressResult.Success(records, fromServer = true)) }

    override suspend fun getChapters(bookUuid: String): BookChaptersResult = chapters

    override suspend fun getChapterList(bookUuid: String): BookChapterListResult = awaitCancellation()

    override suspend fun getSessions(bookUuid: String): ReadingSessionsResult = ReadingSessionsResult.Success(emptyList())
}

/** Runs [block] with [vm]'s state kept active, as a subscribed screen would. */
private inline fun collecting(vm: HighlightsViewModel, block: HighlightsViewModel.() -> Unit) {
    val scope = CollectingScope()
    scope.collect(vm.uiState)
    try {
        vm.block()
    } finally {
        scope.cancel()
    }
}

private fun HighlightsViewModel.loaded() = uiState.value.content.shouldBeInstanceOf<HighlightsUIContent.Loaded>()

private fun HighlightsViewModel.rows() = loaded().rows

private fun HighlightsViewModel.map() = checkNotNull(loaded().map) { "the map should have loaded" }

private fun BookMapUi.open(index: Int) = (lead + folded).single { it.key == RowKey.Chapter(index) }.open

@OptIn(ExperimentalCoroutinesApi::class)
class HighlightsViewModelTest : DescribeSpec({

    beforeSpec { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    afterSpec { Dispatchers.resetMain() }

    fun sut(
        bookUuid: String = randomString(),
        repository: HighlightsRepository = TestHighlightsRepository(),
        progress: BookProgressRepository = TestBookProgressRepository(),
        timeSource: TimeSource = TestTimeSource(randomLong()),
        hasEpub: Boolean = true,
        hasPdf: Boolean = randomBoolean(),
    ) = HighlightsViewModel(bookUuid, hasEpub, hasPdf, repository, progress, timeSource)

    describe("the list state") {

        context("when the highlights could not be read") {
            it("TC-27: shows the failed state") {
                val uuid = randomString()
                val repository = TestHighlightsRepository()
                repository.seed(uuid, HighlightsState.Failed)

                collecting(sut(uuid, repository)) {
                    uiState.value.content shouldBe HighlightsUIContent.Failed
                }
            }
        }

        context("when the highlights have loaded") {
            it("TC-27: lists the rows in book order") {
                val uuid = randomString()
                val highlights = listOf(onSpine(1, 2), onSpine(2, 0), onSpine(3, 1))
                val repository = TestHighlightsRepository()
                repository.seed(uuid, HighlightsState.Loaded(highlights))

                collecting(sut(uuid, repository, ready(uuid, chaptersOf(3)))) {
                    reload(1)

                    rows().map { it.id } shouldBe listOf(2L, 3L, 1L)
                }
            }
        }

        context("when its fields are blank") {
            it("TC-28: reads as absent") {
                val uuid = randomString()
                val repository = TestHighlightsRepository()
                repository.seed(uuid, HighlightsState.Loaded(listOf(randomHighlight().copy(text = "  ", note = ""))))

                collecting(sut(uuid, repository, ready(uuid))) {
                    reload(1)

                    rows().single().text shouldBe null
                    rows().single().note shouldBe null
                }
            }
        }

        context("when the chapters have loaded") {
            it("TC-29: numbers the rows it can place") {
                val uuid = randomString()
                val repository = TestHighlightsRepository()
                repository.seed(uuid, HighlightsState.Loaded(listOf(placeable())))

                collecting(sut(uuid, repository, ready(uuid))) {
                    reload(1)

                    rows().single().chapterNumber shouldBe 2
                }
            }
        }

        context("when the chapters could not be read") {
            it("TC-29: keeps the rows with no numbers") {
                val uuid = randomString()
                val repository = TestHighlightsRepository()
                repository.seed(uuid, HighlightsState.Loaded(listOf(placeable())))

                collecting(sut(uuid, repository, ready(uuid, BookChaptersResult.Failed(BookProgressError.Unreachable)))) {
                    reload(1)

                    loaded().structureFailed shouldBe true
                    rows().single().chapterNumber shouldBe null
                }
            }
        }
    }

    describe("reloading") {

        it("TC-30: refreshes once per key") {
            val uuid = randomString()
            val repository = TestHighlightsRepository()
            val vm = sut(uuid, repository)

            vm.reload(1)
            vm.reload(1)
            vm.reload(2)

            repository.refreshCalls shouldBe listOf(uuid, uuid)
        }

        context("when the key is new") {

            context("when the chapters failed") {
                it("TC-31: tries them again") {
                    val uuid = randomString()
                    val repository = TestHighlightsRepository()
                    repository.seed(uuid, HighlightsState.Loaded(listOf(placeable())))
                    val progress = TestBookProgressRepository()
                    progress.chaptersResults.addLast(BookChaptersResult.Failed(BookProgressError.Unreachable))
                    progress.chaptersResults.addLast(twoChapters())
                    progress.progressFor(uuid).value = BookProgressResult.Success(emptyList(), fromServer = true)

                    collecting(sut(uuid, repository, progress)) {
                        reload(1)
                        reload(2)

                        rows().single().chapterNumber shouldBe 2
                    }
                }
            }

            context("when the chapters are still being read") {
                it("TC-31: does not ask twice") {
                    val gated = GatedBookProgress(CompletableDeferred())
                    val vm = sut(progress = gated)

                    vm.reload(1)
                    vm.reload(2)

                    gated.chapterCalls.size shouldBe 1
                }
            }
        }
    }

    describe("retrying") {

        context("when the highlights failed") {
            context("when the refresh succeeds") {
                it("TC-32: shows the list") {
                    val uuid = randomString()
                    val highlight = randomHighlight()
                    val repository = TestHighlightsRepository()
                    repository.seed(uuid, HighlightsState.Failed)
                    repository.refreshResults.addLast(HighlightsState.Loaded(listOf(highlight)))

                    collecting(sut(uuid, repository, ready(uuid))) {
                        retry()

                        rows().map { it.id } shouldBe listOf(highlight.id)
                    }
                }
            }
        }
    }

    describe("waiting for the structure") {
        fun loadedWith(uuid: String, highlights: List<Highlight> = inSpine(0, 2)) =
            TestHighlightsRepository().apply { seed(uuid, HighlightsState.Loaded(highlights)) }

        context("while the chapters are being read") {
            it("shows Loading") {
                val uuid = randomString()
                val progress = GatedBookProgress(CompletableDeferred())

                collecting(sut(uuid, loadedWith(uuid), progress)) {
                    reload(1)

                    uiState.value.content shouldBe HighlightsUIContent.Loading
                }
            }
        }

        context("when the chapters have read but the progress has not answered") {
            it("shows Loading") {
                val uuid = randomString()
                val progress = TestBookProgressRepository().apply { chaptersResults.addLast(chaptersOf(3)) }

                collecting(sut(uuid, loadedWith(uuid), progress)) {
                    reload(1)

                    uiState.value.content shouldBe HighlightsUIContent.Loading
                }
            }

            it("shows the map once the server answers") {
                val uuid = randomString()
                val progress = TestBookProgressRepository().apply { chaptersResults.addLast(chaptersOf(3)) }

                collecting(sut(uuid, loadedWith(uuid), progress)) {
                    reload(1)
                    progress.progressFor(uuid).value = BookProgressResult.Success(emptyList(), fromServer = true)

                    map().columns.size shouldBe 3
                }
            }

            context("when only the device's own position has arrived") {
                it("shows Loading") {
                    val uuid = randomString()
                    val progress = TestBookProgressRepository().apply { chaptersResults.addLast(chaptersOf(3)) }
                    progress.progressFor(uuid).value = BookProgressResult.Success(emptyList(), fromServer = false)

                    collecting(sut(uuid, loadedWith(uuid), progress)) {
                        reload(1)

                        uiState.value.content shouldBe HighlightsUIContent.Loading
                    }
                }
            }
        }

        context("when the highlights failed") {
            it("shows the failed state without waiting for the structure") {
                val uuid = randomString()
                val repository = TestHighlightsRepository().apply { seed(uuid, HighlightsState.Failed) }

                collecting(sut(uuid, repository, GatedBookProgress(CompletableDeferred()))) {
                    reload(1)

                    uiState.value.content shouldBe HighlightsUIContent.Failed
                }
            }
        }
    }

    describe("choosing the book's structure") {
        fun loadedWith(uuid: String, highlights: List<Highlight> = inSpine(0, 2)) =
            TestHighlightsRepository().apply { seed(uuid, HighlightsState.Loaded(highlights)) }

        context("when the alignment gives two chapters with their spine documents") {
            it("reads no chapter list") {
                val uuid = randomString()
                val progress = ready(uuid, chaptersOf(2))

                collecting(sut(uuid, loadedWith(uuid), progress)) {
                    reload(1)

                    progress.chapterListCalls shouldBe emptyList()
                }
            }
        }

        context("when the alignment gives fewer than two chapters") {
            it("reads the chapter list once") {
                val uuid = randomString()
                val progress = ready(uuid, chaptersOf(1)).apply {
                    chapterListResults.addLast(BookChapterListResult.Success(hasText = true, spineCount = 4, chapters = emptyList()))
                }

                collecting(sut(uuid, loadedWith(uuid), progress)) {
                    reload(1)
                    reload(2)

                    progress.chapterListCalls shouldBe listOf(uuid)
                }
            }

            it("draws a column for each section of an EPUB the list has no chapters for") {
                val uuid = randomString()
                val progress = ready(uuid, chaptersOf(0)).apply {
                    chapterListResults.addLast(BookChapterListResult.Success(hasText = true, spineCount = 4, chapters = emptyList()))
                }

                collecting(sut(uuid, loadedWith(uuid), progress, hasEpub = true)) {
                    reload(1)

                    map().columns.map { it.title } shouldBe listOf("Section 1", "Section 2", "Section 3", "Section 4")
                }
            }
        }

        context("when a chapter has no spine document") {
            it("reads the chapter list") {
                val uuid = randomString()
                val withoutSpine = chaptersOf(3).copy(ebookChapters = chaptersOf(3).ebookChapters.map { it.copy(spineIndex = null) })
                val progress = ready(uuid, withoutSpine)

                collecting(sut(uuid, loadedWith(uuid), progress)) {
                    reload(1)

                    progress.chapterListCalls shouldBe listOf(uuid)
                }
            }
        }

        context("when the chapters can't be read") {
            it("lists the highlights in book order with no map, and says so") {
                val uuid = randomString()
                val highlights = listOf(onSpine(1, 2), onSpine(2, 0))
                val progress = ready(uuid, BookChaptersResult.Failed(BookProgressError.Unreachable))

                collecting(sut(uuid, loadedWith(uuid, highlights), progress)) {
                    reload(1)

                    loaded().structureFailed shouldBe true
                    loaded().map shouldBe null
                    rows().map { it.id } shouldBe listOf(2L, 1L)
                }
            }
        }

        context("when the chapter list can't be read") {
            it("lists the highlights with no map, and says so") {
                val uuid = randomString()
                val progress = ready(uuid, chaptersOf(1)).apply {
                    chapterListResults.addLast(BookChapterListResult.Failed(BookProgressError.Http(500)))
                }

                collecting(sut(uuid, loadedWith(uuid), progress)) {
                    reload(1)

                    loaded().structureFailed shouldBe true
                    loaded().map shouldBe null
                }
            }

            it("keeps the chapter numbers the alignment gave") {
                val uuid = randomString()
                val progress = ready(uuid, chaptersOf(1)).apply {
                    chapterListResults.addLast(BookChapterListResult.Failed(BookProgressError.Http(500)))
                }

                collecting(sut(uuid, loadedWith(uuid, listOf(placeable())), progress)) {
                    reload(1)

                    rows().single().chapterNumber shouldBe 1
                }
            }
        }

        context("when the book has no EPUB and no PDF") {
            fun noText(uuid: String, chapters: BookChaptersResult) =
                sut(uuid, loadedWith(uuid), ready(uuid, chapters), hasEpub = false, hasPdf = false)

            it("reads no chapter list") {
                val uuid = randomString()
                val progress = ready(uuid, chaptersOf(1))

                collecting(sut(uuid, loadedWith(uuid), progress, hasEpub = false, hasPdf = false)) {
                    reload(1)

                    progress.chapterListCalls shouldBe emptyList()
                }
            }

            it("lists the highlights with no map") {
                val uuid = randomString()

                collecting(noText(uuid, chaptersOf(1))) {
                    reload(1)

                    loaded().map shouldBe null
                    rows().size shouldBe 2
                }
            }

            context("when the chapters read would fail") {
                it("says nothing about chapters") {
                    val uuid = randomString()

                    collecting(noText(uuid, BookChaptersResult.Failed(BookProgressError.Unreachable))) {
                        reload(1)

                        loaded().structureFailed shouldBe false
                    }
                }
            }
        }

        context("when the book is one document") {
            it("lists the highlights in book order with no map and no failure") {
                val uuid = randomString()
                val progress = ready(uuid, chaptersOf(1)).apply {
                    chapterListResults.addLast(BookChapterListResult.Success(hasText = true, spineCount = 1, chapters = emptyList()))
                }

                collecting(sut(uuid, loadedWith(uuid, listOf(onSpine(1, 0), onSpine(2, 0))), progress)) {
                    reload(1)

                    loaded().map shouldBe null
                    loaded().structureFailed shouldBe false
                    rows().map { it.id } shouldBe listOf(1L, 2L)
                }
            }
        }
    }

    describe("the reader's marker") {
        val inChapterTwo = readingRecord(50.0, 1, cfi = "epubcfi(/6/4!/4/2)")

        it("sits in the chapter the reading position is in") {
            val uuid = randomString()
            val repository = TestHighlightsRepository().apply { seed(uuid, HighlightsState.Loaded(inSpine(0, 2))) }

            collecting(sut(uuid, repository, ready(uuid, chaptersOf(3), listOf(inChapterTwo)))) {
                reload(1)

                map().mark?.column shouldBe 1
            }
        }

        it("names the book's percent") {
            val uuid = randomString()
            val repository = TestHighlightsRepository().apply { seed(uuid, HighlightsState.Loaded(inSpine(0, 2))) }

            collecting(sut(uuid, repository, ready(uuid, chaptersOf(3), listOf(inChapterTwo)))) {
                reload(1)

                map().mark?.percent shouldBe 50
            }
        }

        context("when the reader reads on and the page reloads") {
            it("moves the marker to where they got to") {
                val uuid = randomString()
                val repository = TestHighlightsRepository().apply { seed(uuid, HighlightsState.Loaded(inSpine(0, 2))) }
                val progress = MovableProgress(listOf(readingRecord(10.0, 1, cfi = "epubcfi(/6/2!/4/2)")), chaptersOf(3))

                collecting(sut(uuid, repository, progress)) {
                    reload(1)
                    val before = map().mark?.column
                    progress.records = listOf(readingRecord(70.0, 2, cfi = "epubcfi(/6/6!/4/2)"))
                    reload(2)

                    before shouldBe 0
                    map().mark?.column shouldBe 2
                }
            }
        }

        context("when the progress read failed") {
            fun failed(uuid: String) = ready(uuid, chaptersOf(3)).apply {
                progressFor(uuid).value = BookProgressResult.Failed(BookProgressError.Unreachable, listOf(inChapterTwo))
            }

            it("draws no marker, though the device knew a position") {
                val uuid = randomString()
                val repository = TestHighlightsRepository().apply { seed(uuid, HighlightsState.Loaded(inSpine(0, 2))) }

                collecting(sut(uuid, repository, failed(uuid))) {
                    reload(1)

                    map().mark shouldBe null
                }
            }

            context("when the book has 30 highlights") {
                it("opens the first chapter with highlights") {
                    val uuid = randomString()
                    val repository = TestHighlightsRepository()
                        .apply { seed(uuid, HighlightsState.Loaded(inSpine(1, 15) + inSpine(2, 15))) }

                    collecting(sut(uuid, repository, failed(uuid))) {
                        reload(1)

                        map().open(1) shouldBe true
                        map().open(2) shouldBe false
                    }
                }
            }
        }
    }

    describe("opening chapters") {
        val inChapterTwo = readingRecord(50.0, 1, cfi = "epubcfi(/6/4!/4/2)")

        /** 30 highlights, 10 in each of three chapters, with the reader in the second. */
        fun thirty(uuid: String) = TestHighlightsRepository().apply {
            seed(uuid, HighlightsState.Loaded(inSpine(0, 10) + inSpine(1, 10) + inSpine(2, 10)))
        }

        context("when the book has fewer than 30 highlights") {
            it("opens every chapter with highlights") {
                val uuid = randomString()
                val repository = TestHighlightsRepository()
                    .apply { seed(uuid, HighlightsState.Loaded(inSpine(0, 5) + inSpine(1, 5) + inSpine(2, 5))) }

                collecting(sut(uuid, repository, ready(uuid, chaptersOf(3), listOf(inChapterTwo)))) {
                    reload(1)

                    listOf(0, 1, 2).map { map().open(it) } shouldBe listOf(true, true, true)
                }
            }
        }

        context("when the book has 30 highlights") {
            fun opened(uuid: String) = sut(uuid, thirty(uuid), ready(uuid, chaptersOf(3), listOf(inChapterTwo)))

            it("leads with the reader's chapter, open, and folds the others") {
                val uuid = randomString()

                collecting(opened(uuid)) {
                    reload(1)

                    map().lead.map { it.key } shouldBe listOf(RowKey.Chapter(1))
                    map().open(1) shouldBe true
                    map().folded.map { it.key } shouldBe listOf(RowKey.Chapter(0), RowKey.Chapter(2))
                }
            }

            it("counts the highlights behind the fold") {
                val uuid = randomString()

                collecting(opened(uuid)) {
                    reload(1)

                    map().folded.sumOf { it.count } shouldBe 20
                }
            }

            it("keeps the fold closed until it is expanded") {
                val uuid = randomString()

                collecting(opened(uuid)) {
                    reload(1)

                    map().foldOpen shouldBe false
                }
            }

            context("when the fold is expanded") {
                it("lists the folded chapters closed, in book order") {
                    val uuid = randomString()

                    collecting(opened(uuid)) {
                        reload(1)
                        toggleFold()

                        map().foldOpen shouldBe true
                        map().folded.map { it.key to it.open } shouldBe listOf(
                            RowKey.Chapter(0) to false,
                            RowKey.Chapter(2) to false,
                        )
                    }
                }
            }

            context("when a closed chapter is toggled") {
                it("opens it, leaving the others as they were") {
                    val uuid = randomString()

                    collecting(opened(uuid)) {
                        reload(1)
                        toggleChapter(RowKey.Chapter(2))

                        listOf(0, 1, 2).map { map().open(it) } shouldBe listOf(false, true, true)
                    }
                }
            }

            context("when an open chapter is toggled") {
                it("closes it without reordering the rows") {
                    val uuid = randomString()

                    collecting(opened(uuid)) {
                        reload(1)
                        toggleChapter(RowKey.Chapter(1))

                        map().open(1) shouldBe false
                        map().lead.map { it.key } shouldBe listOf(RowKey.Chapter(1))
                    }
                }
            }
        }

        it("applies the rule once, when the structure first loads") {
            val uuid = randomString()
            val repository = TestHighlightsRepository()
                .apply { seed(uuid, HighlightsState.Loaded(inSpine(0, 5) + inSpine(1, 5) + inSpine(2, 5))) }

            collecting(sut(uuid, repository, ready(uuid, chaptersOf(3), listOf(inChapterTwo)))) {
                reload(1)
                repository.seed(uuid, HighlightsState.Loaded(inSpine(0, 15) + inSpine(1, 15) + inSpine(2, 15)))

                listOf(0, 1, 2).map { map().open(it) } shouldBe listOf(true, true, true)
            }
        }

        it("counts the chapters that have no highlights") {
            val uuid = randomString()
            val repository = TestHighlightsRepository().apply { seed(uuid, HighlightsState.Loaded(inSpine(1, 3))) }

            collecting(sut(uuid, repository, ready(uuid, chaptersOf(4)))) {
                reload(1)

                map().emptyChapters shouldBe 3
            }
        }
    }

    describe("jumping to a chapter") {
        val inChapterTwo = readingRecord(50.0, 1, cfi = "epubcfi(/6/4!/4/2)")

        fun thirty(uuid: String) = TestHighlightsRepository().apply {
            seed(uuid, HighlightsState.Loaded(inSpine(0, 10) + inSpine(1, 10) + inSpine(2, 10)))
        }

        context("when the chapter is closed") {
            it("opens it, leaving the others as they were") {
                val uuid = randomString()

                collecting(sut(uuid, thirty(uuid), ready(uuid, chaptersOf(3), listOf(inChapterTwo)))) {
                    reload(1)
                    jumpToChapter(2)

                    listOf(0, 1, 2).map { map().open(it) } shouldBe listOf(false, true, true)
                }
            }

            it("expands the fold that holds it") {
                val uuid = randomString()

                collecting(sut(uuid, thirty(uuid), ready(uuid, chaptersOf(3), listOf(inChapterTwo)))) {
                    reload(1)
                    jumpToChapter(2)

                    map().foldOpen shouldBe true
                }
            }

            it("asks the list to bring its row into view") {
                val uuid = randomString()

                collecting(sut(uuid, thirty(uuid), ready(uuid, chaptersOf(3), listOf(inChapterTwo)))) {
                    reload(1)
                    jumpToChapter(2)

                    loaded().jump shouldBe JumpTarget.Row(RowKey.Chapter(2))
                }
            }
        }

        context("when the list has scrolled to the row") {
            it("stops asking") {
                val uuid = randomString()

                collecting(sut(uuid, thirty(uuid), ready(uuid, chaptersOf(3), listOf(inChapterTwo)))) {
                    reload(1)
                    jumpToChapter(2)
                    jumpHandled()

                    loaded().jump shouldBe null
                }
            }
        }
    }

    describe("choosing a colour") {
        /** Rose in chapter 1, amber and rose in chapter 2, amber in chapter 3. */
        fun coloured(uuid: String) = TestHighlightsRepository().apply {
            seed(
                uuid,
                HighlightsState.Loaded(
                    listOf(
                        onSpine(1, 0).copy(color = HighlightColor.Rose),
                        onSpine(2, 1).copy(color = HighlightColor.Amber),
                        onSpine(3, 1).copy(color = HighlightColor.Rose),
                        onSpine(4, 2).copy(color = HighlightColor.Amber),
                    ),
                ),
            )
        }

        it("counts every highlight before one is chosen") {
            val uuid = randomString()

            collecting(sut(uuid, coloured(uuid), ready(uuid, chaptersOf(3)))) {
                reload(1)

                loaded().total shouldBe 4
            }
        }

        it("narrows the rows to that colour") {
            val uuid = randomString()

            collecting(sut(uuid, coloured(uuid), ready(uuid, chaptersOf(3)))) {
                reload(1)
                setColor(HighlightColor.Rose)

                rows().map { it.id } shouldBe listOf(1L, 3L)
            }
        }

        it("narrows the map's columns to that colour") {
            val uuid = randomString()

            collecting(sut(uuid, coloured(uuid), ready(uuid, chaptersOf(3)))) {
                reload(1)
                setColor(HighlightColor.Rose)

                map().columns.map { it.colors } shouldBe listOf(
                    listOf(HighlightColor.Rose),
                    listOf(HighlightColor.Rose),
                    emptyList(),
                )
            }
        }

        it("narrows each chapter row's count and cards to that colour") {
            val uuid = randomString()

            collecting(sut(uuid, coloured(uuid), ready(uuid, chaptersOf(3)))) {
                reload(1)
                setColor(HighlightColor.Rose)

                map().lead.map { it.count to it.rows.map { row -> row.id } } shouldBe listOf(
                    1 to listOf(1L),
                    1 to listOf(3L),
                )
            }
        }

        it("counts the chapters the colour leaves empty") {
            val uuid = randomString()

            collecting(sut(uuid, coloured(uuid), ready(uuid, chaptersOf(3)))) {
                reload(1)
                setColor(HighlightColor.Rose)

                map().emptyChapters shouldBe 1
            }
        }

        it("keeps the open rule's chapters, so the rows do not reorder") {
            val uuid = randomString()

            collecting(sut(uuid, coloured(uuid), ready(uuid, chaptersOf(3)))) {
                reload(1)
                setColor(HighlightColor.Rose)

                map().open(0) shouldBe true
                map().open(1) shouldBe true
            }
        }

        context("when All is chosen again") {
            it("lists every highlight") {
                val uuid = randomString()

                collecting(sut(uuid, coloured(uuid), ready(uuid, chaptersOf(3)))) {
                    reload(1)
                    setColor(HighlightColor.Rose)
                    setColor(null)

                    rows().size shouldBe 4
                }
            }
        }

        context("when the book is one document") {
            it("narrows the plain list to that colour") {
                val uuid = randomString()
                val repository = coloured(uuid)
                val progress = ready(uuid, chaptersOf(1)).apply {
                    chapterListResults.addLast(BookChapterListResult.Success(hasText = true, spineCount = 1, chapters = emptyList()))
                }

                collecting(sut(uuid, repository, progress)) {
                    reload(1)
                    setColor(HighlightColor.Amber)

                    rows().map { it.id } shouldBe listOf(2L, 4L)
                }
            }
        }
    }

    describe("choosing the view and the sort") {
        fun dated(uuid: String) = TestHighlightsRepository().apply {
            seed(
                uuid,
                HighlightsState.Loaded(
                    listOf(
                        onSpine(1, 0).copy(createdAtMillis = 300),
                        onSpine(2, 1).copy(createdAtMillis = 100),
                        onSpine(3, 2).copy(createdAtMillis = 200),
                        // Later in chapter 1 than highlight 1, though older.
                        onSpine(4, 0).copy(location = "epubcfi(/6/2!/4/10,/1:0,/1:5)", createdAtMillis = 100),
                    ),
                ),
            )
        }

        it("starts on By chapter, in book order") {
            val uuid = randomString()

            collecting(sut(uuid, dated(uuid), ready(uuid, chaptersOf(3)))) {
                reload(1)

                loaded().view shouldBe HighlightsView.Chapters
                loaded().sort shouldBe HighlightSort.Book
            }
        }

        it("lists the rows by the sort chosen") {
            val uuid = randomString()

            collecting(sut(uuid, dated(uuid), ready(uuid, chaptersOf(3)))) {
                reload(1)
                setView(HighlightsView.All)
                setSort(HighlightSort.Newest)

                loaded().view shouldBe HighlightsView.All
                rows().map { it.id } shouldBe listOf(1L, 3L, 4L, 2L)
            }
        }

        it("keeps the map in book order whatever the sort") {
            val uuid = randomString()

            collecting(sut(uuid, dated(uuid), ready(uuid, chaptersOf(3)))) {
                reload(1)
                setSort(HighlightSort.Oldest)

                map().columns.map { it.firstId } shouldBe listOf(1L, 2L, 3L)
            }
        }
    }

    describe("jumping to a chapter in the All view") {
        fun twoEach(uuid: String) = TestHighlightsRepository().apply {
            seed(uuid, HighlightsState.Loaded(inSpine(0, 2) + inSpine(1, 2) + inSpine(2, 2)))
        }

        it("sets the sort to book order") {
            val uuid = randomString()

            collecting(sut(uuid, twoEach(uuid), ready(uuid, chaptersOf(3)))) {
                reload(1)
                setView(HighlightsView.All)
                setSort(HighlightSort.Newest)
                jumpToChapter(1)

                loaded().sort shouldBe HighlightSort.Book
            }
        }

        it("asks the list to bring the chapter's first highlight into view") {
            val uuid = randomString()

            collecting(sut(uuid, twoEach(uuid), ready(uuid, chaptersOf(3)))) {
                reload(1)
                setView(HighlightsView.All)
                jumpToChapter(2)

                loaded().jump shouldBe JumpTarget.Card(2_000L)
            }
        }

        it("leaves the chapters' open state as it was") {
            val uuid = randomString()

            collecting(sut(uuid, twoEach(uuid), ready(uuid, chaptersOf(3)))) {
                reload(1)
                toggleChapter(RowKey.Chapter(2))
                setView(HighlightsView.All)
                jumpToChapter(2)

                map().open(2) shouldBe false
            }
        }

        context("when the view changes before the list has scrolled") {
            it("forgets the jump") {
                val uuid = randomString()

                collecting(sut(uuid, twoEach(uuid), ready(uuid, chaptersOf(3)))) {
                    reload(1)
                    setView(HighlightsView.All)
                    jumpToChapter(2)
                    setView(HighlightsView.Chapters)

                    loaded().jump shouldBe null
                }
            }
        }

        context("when the chapter has no visible highlights") {
            it("does nothing") {
                val uuid = randomString()
                val repository = TestHighlightsRepository()
                    .apply { seed(uuid, HighlightsState.Loaded(inSpine(0, 2))) }

                collecting(sut(uuid, repository, ready(uuid, chaptersOf(3)))) {
                    reload(1)
                    setView(HighlightsView.All)
                    setSort(HighlightSort.Newest)
                    jumpToChapter(2)

                    loaded().jump shouldBe null
                    loaded().sort shouldBe HighlightSort.Newest
                }
            }
        }
    }

    describe("searching") {
        /** The passage and note of each highlight, in the chapter [spine]. */
        fun found(id: Long, spine: Int, text: String?, note: String? = null) =
            onSpine(id, spine).copy(text = text, note = note, color = HighlightColor.Amber)

        fun book(uuid: String, vararg highlights: Highlight) = TestHighlightsRepository()
            .apply { seed(uuid, HighlightsState.Loaded(highlights.toList())) }

        val mixed = arrayOf(
            found(1, 0, "The fire spreads"),
            found(2, 1, "Rain falls", note = "fire imagery again"),
            found(3, 1, "Rain again"),
            found(4, 2, "A fire in the mines"),
        )

        it("is closed until it is opened") {
            val uuid = randomString()

            collecting(sut(uuid, book(uuid, *mixed), ready(uuid, chaptersOf(3)))) {
                reload(1)

                loaded().search shouldBe null
            }
        }

        it("opens with an empty query, listing the highlights as before") {
            val uuid = randomString()

            collecting(sut(uuid, book(uuid, *mixed), ready(uuid, chaptersOf(3)))) {
                reload(1)
                openSearch()

                loaded().search shouldBe SearchUi(query = "", scope = SearchScope.Both)
                rows().size shouldBe 4
            }
        }

        context("when the query is not blank") {
            fun searched(uuid: String, query: String, scope: SearchScope = SearchScope.Both): HighlightsViewModel =
                sut(uuid, book(uuid, *mixed), ready(uuid, chaptersOf(3))).also {
                    // The caller collects it, so the intents below land on a live state.
                    it.reload(1)
                    it.openSearch()
                    it.setScope(scope)
                    it.setQuery(query)
                }

            it("lists only the highlights that match, in the passage or the note") {
                val uuid = randomString()

                collecting(searched(uuid, "FIRE")) {
                    rows().map { it.id } shouldBe listOf(1L, 2L, 4L)
                }
            }

            context("when searching notes") {
                it("drops a passage-only match") {
                    val uuid = randomString()

                    collecting(searched(uuid, "fire", SearchScope.Notes)) {
                        rows().map { it.id } shouldBe listOf(2L)
                    }
                }

                it("marks nothing in the passage") {
                    val uuid = randomString()

                    collecting(searched(uuid, "fire", SearchScope.Notes)) {
                        rows().single().textMarks shouldBe emptyList()
                    }
                }
            }

            context("when searching passages") {
                it("drops a note-only match") {
                    val uuid = randomString()

                    collecting(searched(uuid, "fire", SearchScope.Passages)) {
                        rows().map { it.id } shouldBe listOf(1L, 4L)
                    }
                }
            }

            it("lists only the chapters with a match") {
                val uuid = randomString()

                collecting(searched(uuid, "fire")) {
                    map().lead.map { it.key } shouldBe listOf(RowKey.Chapter(0), RowKey.Chapter(1), RowKey.Chapter(2))
                    map().lead.single { it.key == RowKey.Chapter(1) }.rows.map { it.id } shouldBe listOf(2L)
                }
            }

            it("hides the fold row and the line about empty chapters") {
                val uuid = randomString()

                collecting(searched(uuid, "mines")) {
                    map().folded shouldBe emptyList()
                    map().emptyChapters shouldBe 0
                }
            }

            it("carries each column's match count, and none for a column without") {
                val uuid = randomString()

                collecting(searched(uuid, "fire")) {
                    map().columns.map { it.matches } shouldBe listOf(1, 1, 1)
                }
            }

            it("counts a column with no match as zero") {
                val uuid = randomString()

                collecting(searched(uuid, "mines")) {
                    map().columns.map { it.matches } shouldBe listOf(0, 0, 1)
                }
            }

            it("summarises the matches and the chapters they are in") {
                val uuid = randomString()

                collecting(searched(uuid, "fire")) {
                    map().summary shouldBe SearchSummary(matches = 3, chapters = 3)
                }
            }

            it("keeps every column's marks, so the map still shows the whole book") {
                val uuid = randomString()

                collecting(searched(uuid, "mines")) {
                    map().columns.map { it.colors.size } shouldBe listOf(1, 2, 1)
                }
            }

            it("opens every chapter with a match") {
                val uuid = randomString()

                collecting(searched(uuid, "fire")) {
                    map().lead.map { it.open } shouldBe listOf(true, true, true)
                }
            }

            it("marks the match in the passage and in the note") {
                val uuid = randomString()

                collecting(searched(uuid, "fire")) {
                    rows().first { it.id == 1L }.textMarks shouldBe listOf(4..7)
                    rows().first { it.id == 2L }.noteMarks shouldBe listOf(0..3)
                }
            }

            context("when only a spoiler holds the word") {
                it("lists nothing") {
                    val uuid = randomString()
                    val repository = book(uuid, found(1, 0, "Rain", note = "a ||secret|| b"))

                    collecting(sut(uuid, repository, ready(uuid, chaptersOf(3)))) {
                        reload(1)
                        openSearch()
                        setQuery("secret")

                        rows() shouldBe emptyList()
                    }
                }
            }

            context("when a colour is chosen") {
                it("lists only the highlights of that colour that match") {
                    val uuid = randomString()
                    val repository = book(
                        uuid,
                        found(1, 0, "The fire spreads").copy(color = HighlightColor.Rose),
                        found(2, 1, "A fire in the mines").copy(color = HighlightColor.Blue),
                    )

                    collecting(sut(uuid, repository, ready(uuid, chaptersOf(3)))) {
                        reload(1)
                        openSearch()
                        setColor(HighlightColor.Rose)
                        setQuery("fire")

                        rows().map { it.id } shouldBe listOf(1L)
                    }
                }
            }
        }

        context("when a chapter is toggled by hand while searching") {
            it("holds as the reader keeps typing") {
                val uuid = randomString()

                collecting(sut(uuid, book(uuid, *mixed), ready(uuid, chaptersOf(3)))) {
                    reload(1)
                    openSearch()
                    setQuery("fi")
                    toggleChapter(RowKey.Chapter(0))
                    setQuery("fire")

                    map().lead.first { it.key == RowKey.Chapter(0) }.open shouldBe false
                    map().lead.first { it.key == RowKey.Chapter(2) }.open shouldBe true
                }
            }
        }

        describe("clearing it") {
            /** 30 highlights, ten per chapter, with the reader in chapter 2: the rule opens only chapter 2. */
            fun thirty(uuid: String) = TestHighlightsRepository().apply {
                seed(
                    uuid,
                    HighlightsState.Loaded(
                        (inSpine(0, 10) + inSpine(1, 10) + inSpine(2, 10)).map { it.copy(text = "fire", note = null) },
                    ),
                )
            }
            val inChapterTwo = readingRecord(50.0, 1, cfi = "epubcfi(/6/4!/4/2)")

            fun sut30(uuid: String) = sut(uuid, thirty(uuid), ready(uuid, chaptersOf(3), listOf(inChapterTwo)))

            it("lists the chapters the open rule chose again") {
                val uuid = randomString()

                collecting(sut30(uuid)) {
                    reload(1)
                    openSearch()
                    setQuery("fire")
                    toggleChapter(RowKey.Chapter(0))
                    clearQuery()

                    map().lead.map { it.key } shouldBe listOf(RowKey.Chapter(1))
                    map().open(1) shouldBe true
                    map().open(0) shouldBe false
                }
            }

            it("folds the other chapters again") {
                val uuid = randomString()

                collecting(sut30(uuid)) {
                    reload(1)
                    toggleFold()
                    openSearch()
                    setQuery("fire")
                    clearQuery()

                    map().foldOpen shouldBe false
                }
            }

            it("forgets the toggles made during the search") {
                val uuid = randomString()

                collecting(sut30(uuid)) {
                    reload(1)
                    openSearch()
                    setQuery("fire")
                    toggleChapter(RowKey.Chapter(1))
                    clearQuery()
                    setQuery("fire")

                    map().lead.first { it.key == RowKey.Chapter(1) }.open shouldBe true
                }
            }

            context("when the field is emptied by typing") {
                it("lists the chapters the open rule chose again") {
                    val uuid = randomString()

                    collecting(sut30(uuid)) {
                        reload(1)
                        openSearch()
                        setQuery("fire")
                        setQuery("")

                        map().lead.map { it.key } shouldBe listOf(RowKey.Chapter(1))
                    }
                }
            }

            it("leaves the search open") {
                val uuid = randomString()

                collecting(sut30(uuid)) {
                    reload(1)
                    openSearch()
                    setQuery("fire")
                    clearQuery()

                    loaded().search shouldBe SearchUi(query = "", scope = SearchScope.Both)
                }
            }
        }

        describe("going back") {
            it("closes the search and clears the query") {
                val uuid = randomString()

                collecting(sut(uuid, book(uuid, *mixed), ready(uuid, chaptersOf(3)))) {
                    reload(1)
                    openSearch()
                    setQuery("fire")
                    closeSearch()

                    loaded().search shouldBe null
                    rows().size shouldBe 4
                }
            }
        }
    }

    describe("recolouring a highlight") {
        fun two(uuid: String) = TestHighlightsRepository().apply {
            seed(uuid, HighlightsState.Loaded(listOf(onSpine(1, 0).copy(color = HighlightColor.Amber), onSpine(2, 1))))
        }

        context("when the server confirms") {
            it("changes the row's colour once the list updates") {
                val uuid = randomString()
                val repository = two(uuid).apply { onRecolor = { _, _, _ -> HighlightRecolorResult.Recolored } }

                collecting(sut(uuid, repository, ready(uuid, chaptersOf(3)))) {
                    reload(1)
                    recolor(1, HighlightColor.Violet)

                    rows().first { it.id == 1L }.color shouldBe HighlightColor.Violet
                }
            }

            it("asks the repository to recolour that highlight") {
                val uuid = randomString()
                val repository = two(uuid).apply { onRecolor = { _, _, _ -> HighlightRecolorResult.Recolored } }

                collecting(sut(uuid, repository, ready(uuid, chaptersOf(3)))) {
                    recolor(1, HighlightColor.Violet)

                    repository.recolors shouldBe listOf(1L to HighlightColor.Violet)
                }
            }
        }

        context("when the recolour fails") {
            it("keeps the colour and says so") {
                val uuid = randomString()
                val before = onSpine(1, 0).copy(color = HighlightColor.Amber)
                val repository = TestHighlightsRepository().apply {
                    seed(uuid, HighlightsState.Loaded(listOf(before)))
                    onRecolor = { _, _, _ -> HighlightRecolorResult.Failed(HighlightError.Unreachable) }
                }
                val vm = sut(uuid, repository, ready(uuid, chaptersOf(3)))

                collecting(vm) {
                    reload(1)
                    recolor(1, HighlightColor.Violet)

                    rows().single().color shouldBe HighlightColor.Amber
                    vm.messages.test { awaitItem() shouldBe HighlightsMessage.RecolorFailed }
                }
            }
        }
    }

    describe("deleting a highlight") {
        fun two(uuid: String) = TestHighlightsRepository().apply {
            seed(uuid, HighlightsState.Loaded(listOf(onSpine(1, 0), onSpine(2, 1))))
        }

        it("asks first, without sending anything") {
            val uuid = randomString()
            val repository = two(uuid)

            collecting(sut(uuid, repository, ready(uuid, chaptersOf(3)))) {
                reload(1)
                askDelete(1)

                loaded().deleting shouldBe DeleteUi(id = 1, inFlight = false)
                repository.deletes shouldBe emptyList()
            }
        }

        context("when the reader cancels") {
            it("closes the question and deletes nothing") {
                val uuid = randomString()
                val repository = two(uuid)

                collecting(sut(uuid, repository, ready(uuid, chaptersOf(3)))) {
                    reload(1)
                    askDelete(1)
                    cancelDelete()

                    loaded().deleting shouldBe null
                    repository.deletes shouldBe emptyList()
                }
            }
        }

        context("when the reader confirms") {
            it("removes the row once the repository drops it, and closes the question") {
                val uuid = randomString()
                val repository = two(uuid).apply { onDelete = { _, _ -> HighlightDeleteResult.Deleted } }

                collecting(sut(uuid, repository, ready(uuid, chaptersOf(3)))) {
                    reload(1)
                    askDelete(1)
                    confirmDelete()

                    rows().map { it.id } shouldBe listOf(2L)
                    loaded().deleting shouldBe null
                }
            }

            context("while the request is out") {
                fun inFlight(uuid: String, gate: CompletableDeferred<Unit>) = two(uuid).apply {
                    onDelete = { _, _ ->
                        gate.await()
                        HighlightDeleteResult.Deleted
                    }
                }

                it("keeps the row, and the question open and marked in flight") {
                    val uuid = randomString()

                    collecting(sut(uuid, inFlight(uuid, CompletableDeferred()), ready(uuid, chaptersOf(3)))) {
                        reload(1)
                        askDelete(1)
                        confirmDelete()

                        rows().map { it.id } shouldBe listOf(1L, 2L)
                        loaded().deleting shouldBe DeleteUi(id = 1, inFlight = true)
                    }
                }

                it("ignores a cancel") {
                    val uuid = randomString()

                    collecting(sut(uuid, inFlight(uuid, CompletableDeferred()), ready(uuid, chaptersOf(3)))) {
                        reload(1)
                        askDelete(1)
                        confirmDelete()
                        cancelDelete()

                        loaded().deleting shouldBe DeleteUi(id = 1, inFlight = true)
                    }
                }

                it("sends one delete however often it is confirmed") {
                    val uuid = randomString()
                    val repository = inFlight(uuid, CompletableDeferred())

                    collecting(sut(uuid, repository, ready(uuid, chaptersOf(3)))) {
                        reload(1)
                        askDelete(1)
                        confirmDelete()
                        confirmDelete()

                        repository.deletes shouldBe listOf(1L)
                    }
                }
            }
        }

        context("when the delete fails") {
            fun failing(uuid: String) = two(uuid).apply {
                onDelete = { _, _ -> HighlightDeleteResult.Failed(HighlightError.Http(500)) }
            }

            it("keeps the row") {
                val uuid = randomString()

                collecting(sut(uuid, failing(uuid), ready(uuid, chaptersOf(3)))) {
                    reload(1)
                    askDelete(1)
                    confirmDelete()

                    rows().map { it.id } shouldBe listOf(1L, 2L)
                }
            }

            it("closes the question") {
                val uuid = randomString()

                collecting(sut(uuid, failing(uuid), ready(uuid, chaptersOf(3)))) {
                    reload(1)
                    askDelete(1)
                    confirmDelete()

                    loaded().deleting shouldBe null
                }
            }

            it("says so") {
                val uuid = randomString()
                val vm = sut(uuid, failing(uuid), ready(uuid, chaptersOf(3)))

                collecting(vm) {
                    reload(1)
                    askDelete(1)
                    confirmDelete()

                    vm.messages.test { awaitItem() shouldBe HighlightsMessage.DeleteFailed }
                }
            }
        }
    }
})
