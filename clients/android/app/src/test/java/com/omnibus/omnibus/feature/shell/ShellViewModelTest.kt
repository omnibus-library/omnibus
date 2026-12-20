package com.omnibus.omnibus.feature.shell

import com.omnibus.omnibus.data.home.local.TestHomePreferencesStore
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class ShellViewModelTest : DescribeSpec({

    beforeSpec { Dispatchers.setMain(UnconfinedTestDispatcher()) }
    afterSpec { Dispatchers.resetMain() }

    describe("the tabs the shell shows") {

        // Scenario: home-screen › Toggle on
        it("are the bar with Home when Start on Library is off") {
            ShellViewModel(TestHomePreferencesStore(initialStartOnLibrary = false)).bar.value shouldBe ShellTab.Bar
        }

        // Scenario: home-screen › Toggle on
        it("are the old bar when Start on Library is on") {
            ShellViewModel(TestHomePreferencesStore(initialStartOnLibrary = true)).bar.value shouldBe ShellTab.LibraryFirstBar
        }

        it("follow the setting when the reader changes it") {
            val home = TestHomePreferencesStore()
            val vm = ShellViewModel(home)

            kotlinx.coroutines.runBlocking { home.saveStartOnLibrary(true) }

            vm.bar.value shouldBe ShellTab.LibraryFirstBar
        }
    }
})
