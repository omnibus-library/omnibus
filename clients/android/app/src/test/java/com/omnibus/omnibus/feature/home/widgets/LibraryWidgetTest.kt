package com.omnibus.omnibus.feature.home.widgets

import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.libraryCoverCount
import com.omnibus.omnibus.data.home.librarySortOf
import com.omnibus.omnibus.data.library.LibrarySort
import com.omnibus.omnibus.data.library.LibrarySortPreference
import com.omnibus.omnibus.data.library.SortDirection
import io.kotest.core.spec.style.DescribeSpec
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
