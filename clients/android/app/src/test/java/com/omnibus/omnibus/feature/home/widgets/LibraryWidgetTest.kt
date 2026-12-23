package com.omnibus.omnibus.feature.home.widgets

import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.libraryCoverCount
import com.omnibus.omnibus.data.home.librarySortOf
import com.omnibus.omnibus.data.library.LibrarySort
import com.omnibus.omnibus.data.library.LibrarySortPreference
import com.omnibus.omnibus.data.library.SortDirection
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.comparables.shouldBeLessThanOrEqualTo
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe

private fun library(sort: String? = null) =
    HomeItem(WidgetKind.Library, WidgetSize.TwoByOne, sort?.let { mapOf("sort" to it) } ?: emptyMap())

class LibraryWidgetTest : DescribeSpec({

    describe("the sort a Library widget reads its covers in") {

        it("is Newest Added, newest first, when none is picked") {
            librarySortOf(library()) shouldBe LibrarySortPreference(LibrarySort.NewestAdded, SortDirection.Desc)
        }

        it("is the sort picked, with names running A to Z and dates newest first") {
            LibrarySort.entries.associate { it.apiName to librarySortOf(library(it.apiName)) } shouldBe mapOf(
                "title" to LibrarySortPreference(LibrarySort.Title, SortDirection.Asc),
                "author" to LibrarySortPreference(LibrarySort.Author, SortDirection.Asc),
                "series" to LibrarySortPreference(LibrarySort.Series, SortDirection.Asc),
                "recently_interacted" to LibrarySortPreference(LibrarySort.RecentlyInteracted, SortDirection.Desc),
                "last_updated" to LibrarySortPreference(LibrarySort.LastUpdated, SortDirection.Desc),
                "newest_added" to LibrarySortPreference(LibrarySort.NewestAdded, SortDirection.Desc),
            )
        }

        it("is Newest Added for a sort this app doesn't know") {
            librarySortOf(library("shoe_size")) shouldBe LibrarySortPreference(LibrarySort.NewestAdded, SortDirection.Desc)
        }
    }

    describe("the width of a Library widget's covers") {
        context("when the widget is a 3×2") {
            context("when the phone is 412dp wide, which leaves the covers 344dp by 165dp") {
                val cover = libraryCoverWidth(width = 344.dp, room = 165.dp, columns = 6, rows = 2)

                it("fills the width with the six covers and the 8dp between them") {
                    (cover * 6 + 8.dp * 5).value shouldBe (344f plusOrMinus 0.5f)
                }

                it("leaves both rows of 2:3 covers and the 8dp between them inside the room") {
                    (cover * 1.5f * 2 + 8.dp).value shouldBeLessThanOrEqualTo 165f
                }
            }
        }

        context("when the room is shorter than the width would use") {
            it("is as wide as 2:3 covers in the room's height allow") {
                libraryCoverWidth(width = 344.dp, room = 46.dp, columns = 6, rows = 1).value shouldBe (30.67f plusOrMinus 0.01f)
            }
        }
    }

    describe("the covers a Library widget shows") {
        it("is 4, 6, 8 and 12 from 2×1, 3×1, 2×2 and 3×2, and none at 1×1") {
            WidgetSize.entries.associateWith { libraryCoverCount(it) } shouldBe mapOf(
                WidgetSize.OneByOne to 0,
                WidgetSize.TwoByOne to 4,
                WidgetSize.ThreeByOne to 6,
                WidgetSize.TwoByTwo to 8,
                WidgetSize.ThreeByTwo to 12,
            )
        }
    }
})
