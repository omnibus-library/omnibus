package com.omnibus.omnibus.feature.shell

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe

class ShellTabTest : DescribeSpec({

    describe("the tabs in the bar") {

        // Scenario: home-screen › Signing in lands on Home
        it("are Home, Library, Search and You, in that order") {
            ShellTab.Bar shouldBe listOf(ShellTab.Home, ShellTab.Library, ShellTab.Search, ShellTab.You)
        }

        // Scenario: home-screen › Library removed from Home
        it("keep Library whichever widgets Home holds, because the bar is not built from Home's layout") {
            listOf(ShellTab.bar(startOnLibrary = false), ShellTab.bar(startOnLibrary = true)).map { ShellTab.Library in it } shouldBe listOf(true, true)
        }

        context("when Start on Library is off") {
            it("is the bar with Home in it") {
                ShellTab.bar(startOnLibrary = false) shouldBe ShellTab.Bar
            }
        }

        context("when Start on Library is on") {
            // Scenario: home-screen › Toggle on
            it("is Library, Search, Stats and You, with no Home") {
                ShellTab.bar(startOnLibrary = true) shouldBe
                    listOf(ShellTab.Library, ShellTab.Search, ShellTab.Stats, ShellTab.You)
            }
        }
    }
})
