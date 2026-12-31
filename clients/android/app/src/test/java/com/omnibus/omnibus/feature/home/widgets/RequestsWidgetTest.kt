package com.omnibus.omnibus.feature.home.widgets

import com.omnibus.omnibus.data.requests.RequestScope
import com.omnibus.omnibus.data.requests.RequestState
import com.omnibus.omnibus.data.requests.RequestSummary
import com.omnibus.omnibus.data.requests.RequestViewer
import com.omnibus.omnibus.data.requests.randomRequestListing
import com.omnibus.omnibus.data.requests.randomRequestViewer
import com.omnibus.omnibus.feature.requests.RequestGroupKey
import com.omnibus.omnibus.feature.requests.RequestTone
import com.omnibus.omnibus.feature.requests.RequestWording
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

private val Chooser = RequestViewer(id = 1, canStart = true, canChoose = true)
private val NonChooser = RequestViewer(id = 1, canStart = true, canChoose = false)

private val Empty = RequestSummary(looking = 0, choose = 0, chosen = 0, onItsWay = 0, ready = 0, stuck = 0, cancelled = 0)

class RequestsWidgetTest : DescribeSpec({

    describe("the pie of request counts") {

        context("when one request is Chosen and one is On its way") {
            // Scenario: home-widgets › Chosen folds in
            it("counts both in On its way") {
                val pie = requestsPie(Empty.copy(chosen = 1, onItsWay = 1), Chooser)

                pie shouldBe listOf(PieSlice(RequestGroupKey.OnItsWay, 2))
            }
        }

        context("when the only request is cancelled") {
            // Scenario: home-widgets › Cancelled stays out
            it("has no slices, so the widget shows its empty state") {
                requestsPie(Empty.copy(cancelled = 1), Chooser) shouldBe emptyList()
            }
        }

        context("when requests are in every state") {
            it("makes a slice for each group the Requests page uses, in its order, cancelled left out") {
                val summary = RequestSummary(looking = 1, choose = 2, chosen = 3, onItsWay = 4, ready = 5, stuck = 6, cancelled = 7)

                requestsPie(summary, Chooser) shouldBe listOf(
                    PieSlice(RequestGroupKey.NeedsYou, 2),
                    PieSlice(RequestGroupKey.OnItsWay, 7),
                    PieSlice(RequestGroupKey.Looking, 1),
                    PieSlice(RequestGroupKey.Stuck, 6),
                    PieSlice(RequestGroupKey.Ready, 5),
                )
            }

            it("tones them as the Requests page does") {
                val summary = RequestSummary(looking = 1, choose = 2, chosen = 3, onItsWay = 4, ready = 5, stuck = 6, cancelled = 7)

                requestsPie(summary, Chooser).map { it.group.tone } shouldBe
                    listOf(RequestTone.Accent, RequestTone.Ink1, RequestTone.Ink1, RequestTone.Bad, RequestTone.Ok)
            }
        }

        context("when a request waits on a version and the reader can't choose") {
            it("counts it as Looking, as the Requests page files it") {
                val pie = requestsPie(Empty.copy(looking = 1, choose = 2), NonChooser)

                pie shouldBe listOf(PieSlice(RequestGroupKey.Looking, 3))
            }
        }

        context("when the reader can choose") {
            it("counts a request waiting on a version as Needs you") {
                requestsPie(Empty.copy(choose = 2), Chooser) shouldBe listOf(PieSlice(RequestGroupKey.NeedsYou, 2))
            }
        }
    }

    describe("the newest requests the widget lists") {
        val mine = randomRequestViewer().let { viewer ->
            viewer to List(3) { randomRequestListing().let { it.copy(request = it.request.copy(userId = viewer.id)) } }
        }
        val others = List(2) { randomRequestListing().let { it.copy(request = it.request.copy(userId = mine.first.id + 1)) } }
        val newestFirst = listOf(others[0], mine.second[0], others[1], mine.second[1], mine.second[2])

        context("when the scope is Mine") {
            it("is the viewer's own, newest first") {
                requestsListing(newestFirst, RequestScope.Mine, mine.first, limit = 3) shouldBe mine.second
            }
        }

        context("when the scope is Everyone") {
            // Scenario: home-widgets › Switch to Everyone
            it("is every reader's, newest first") {
                requestsListing(newestFirst, RequestScope.Everyone, mine.first, limit = 3) shouldBe newestFirst.take(3)
            }
        }

        context("when there are more than the widget has room for") {
            it("stops at the limit") {
                requestsListing(newestFirst, RequestScope.Everyone, mine.first, limit = 2).size shouldBe 2
            }
        }
    }

    describe("where a listed request stands") {
        val wording = RequestWording()
        fun listed(state: RequestState, progress: Double? = null) = randomRequestListing().let {
            it.copy(request = it.request.copy(state = state, progress = progress))
        }

        it("is the pick it waits on, for a reader who can choose") {
            requestStatus(listed(RequestState.Choose), Chooser, wording) shouldBe "Choose a version"
        }

        it("is the word for its group when it waits on someone else's pick") {
            requestStatus(listed(RequestState.Choose), NonChooser, wording) shouldBe "Looking"
        }

        it("is On its way with the percent while it downloads") {
            requestStatus(listed(RequestState.OnItsWay, progress = 0.68), Chooser, wording) shouldBe "On its way · 68%"
        }

        it("is just On its way before the download reports") {
            requestStatus(listed(RequestState.OnItsWay, progress = null), Chooser, wording) shouldBe "On its way"
        }

        it("is the word for any other group") {
            requestStatus(listed(RequestState.Ready), Chooser, wording) shouldBe "Ready"
        }
    }

    describe("the scope option") {
        it("reads an unknown value as Mine") {
            RequestScope.fromWire("household") shouldBe RequestScope.Mine
        }
    }
})
