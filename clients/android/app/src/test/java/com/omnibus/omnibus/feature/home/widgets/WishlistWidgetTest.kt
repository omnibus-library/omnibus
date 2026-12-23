package com.omnibus.omnibus.feature.home.widgets

import com.omnibus.omnibus.data.library.randomBook
import com.omnibus.omnibus.data.wishlist.WantedBook
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class WishlistWidgetTest : DescribeSpec({

    describe("the wishlist's summary") {

        it("counts the books wanted and how many of them are now in the library") {
            val books = listOf(
                WantedBook(randomBook(), arrived = true),
                WantedBook(randomBook(), arrived = false),
                WantedBook(randomBook(), arrived = true),
            )

            wishlistSummary(books) shouldBe WishlistSummary(wanted = 3, arrived = 2)
        }

        it("is empty for a reader who wants nothing") {
            wishlistSummary(emptyList()) shouldBe WishlistSummary(wanted = 0, arrived = 0)
        }
    }
})
