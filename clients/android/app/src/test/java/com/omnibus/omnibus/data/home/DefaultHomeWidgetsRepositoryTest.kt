package com.omnibus.omnibus.data.home

import com.omnibus.omnibus.data.library.LibraryError
import com.omnibus.omnibus.data.library.RecentProgressResult
import com.omnibus.omnibus.data.library.TestLibraryRepository
import com.omnibus.omnibus.data.library.randomResumePoint
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class DefaultHomeWidgetsRepositoryTest : DescribeSpec({

    fun sut(library: TestLibraryRepository = TestLibraryRepository()) = DefaultHomeWidgetsRepository(library)

    val currentRead = HomeItem(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo)

    describe("loading Current Read") {

        context("when the server answers with the books in progress") {
            // Scenario: home-widgets › Two books in progress
            it("is those resume points, in the server's order") {
                val points = listOf(randomResumePoint(), randomResumePoint())
                val library = TestLibraryRepository().apply { defaultRecentProgress = RecentProgressResult.Success(points) }

                sut(library).load(currentRead) shouldBe WidgetResult.Success(WidgetData.CurrentRead(points))
            }

            it("remembers them for the next time Home opens") {
                val points = listOf(randomResumePoint())
                val library = TestLibraryRepository().apply { defaultRecentProgress = RecentProgressResult.Success(points) }
                val repository = sut(library)

                repository.load(currentRead)

                repository.cached(currentRead) shouldBe WidgetData.CurrentRead(points)
            }
        }

        context("when nothing has loaded yet") {
            it("has nothing cached") {
                sut().cached(currentRead) shouldBe null
            }
        }

        context("when the server can't be reached") {
            it("fails, and caches nothing") {
                val library = TestLibraryRepository().apply {
                    defaultRecentProgress = RecentProgressResult.Failure(LibraryError.Unreachable)
                }
                val repository = sut(library)

                repository.load(currentRead) shouldBe WidgetResult.Failure
                repository.cached(currentRead) shouldBe null
            }
        }

        context("when no server is saved") {
            it("reports no server") {
                val library = TestLibraryRepository().apply { defaultRecentProgress = RecentProgressResult.NoServer }

                sut(library).load(currentRead) shouldBe WidgetResult.NoServer
            }
        }
    }
})
