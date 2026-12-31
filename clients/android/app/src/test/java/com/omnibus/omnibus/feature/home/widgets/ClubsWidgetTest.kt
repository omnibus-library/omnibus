package com.omnibus.omnibus.feature.home.widgets

import com.omnibus.omnibus.data.clubs.ClubMember
import com.omnibus.omnibus.data.clubs.randomClub
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.library.randomBook
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

private const val VIEWER = 7L

class ClubsWidgetTest : DescribeSpec({

    val club = randomClub().copy(
        memberCount = 5,
        currentBook = randomBook(),
        progress = listOf(ClubMember(2, 10), ClubMember(VIEWER, 64), ClubMember(3, null)),
    )

    describe("a club's card at 1×1") {
        // Scenario: home-widgets › 1×1
        it("is the club's name and the reader's own percent, with no member count or bars") {
            clubCard(club, VIEWER, WidgetSize.OneByOne) shouldBe
                ClubCard(name = club.name, memberCount = null, book = club.currentBook, viewerPercent = 64, bars = emptyList())
        }
    }

    describe("a club's card at 2×1 and 3×1") {
        it("adds the member count and still has no bars") {
            listOf(WidgetSize.TwoByOne, WidgetSize.ThreeByOne).forEach { size ->
                val card = clubCard(club, VIEWER, size)

                card.memberCount shouldBe 5
                card.bars shouldBe emptyList()
            }
        }

        it("adds the members' pictures, the reader's own first") {
            listOf(WidgetSize.TwoByOne, WidgetSize.ThreeByOne).forEach { size ->
                clubCard(club, VIEWER, size).members shouldBe listOf(VIEWER, 2L, 3L)
            }
        }
    }

    describe("a club's card at 2×2 and 3×2") {
        // Scenario: home-widgets › 2×2
        it("has a bar for each member, the reader's own first") {
            listOf(WidgetSize.TwoByTwo, WidgetSize.ThreeByTwo).forEach { size ->
                clubCard(club, VIEWER, size).bars shouldBe listOf(
                    ClubBar(VIEWER, isViewer = true, percent = 64),
                    ClubBar(2, isViewer = false, percent = 10),
                    ClubBar(3, isViewer = false, percent = null),
                )
            }
        }
    }

    describe("a club with no progress for the reader") {
        it("has no percent for them") {
            val others = club.copy(progress = listOf(ClubMember(2, 10)))

            clubCard(others, VIEWER, WidgetSize.OneByOne).viewerPercent shouldBe null
        }
    }

    describe("a club with no current book") {
        it("has no book for the cover or the wash") {
            clubCard(club.copy(currentBook = null, progress = emptyList()), VIEWER, WidgetSize.TwoByTwo).book shouldBe null
        }
    }
})
