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
            (ShellTab.Library in ShellTab.Bar) shouldBe true
        }
    }
})
