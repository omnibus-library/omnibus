package com.omnibus.omnibus.feature.libraries.remove

import com.omnibus.omnibus.R
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

/** The open states before the sync has failed. */
private val confirmStates = Exhaustive.of(RemoveLibraryState.Confirming, RemoveLibraryState.Syncing)

/** The open states after the sync has failed. */
private val failedStates = Exhaustive.of(RemoveLibraryState.SyncFailed, RemoveLibraryState.RemovingAnyway)

class RemoveLibraryStateTest : DescribeSpec({

    describe("the remove dialog's copy") {

        context("when the sync has not failed") {

            it("#373 TC-22: is titled Remove with the name, whether or not the sync runs") {
                checkAll(confirmStates) { state -> state.title shouldBe R.string.libraries_remove_confirm_title }
            }

            it("#373 TC-22: says the library is signed out and its data deleted, whether or not the sync runs") {
                checkAll(confirmStates) { state -> state.body shouldBe R.string.libraries_remove_confirm_body }
            }

            it("#373 TC-22: offers Remove, whether or not the sync runs") {
                checkAll(confirmStates) { state -> state.confirmLabel shouldBe R.string.libraries_remove_confirm }
            }
        }

        context("when the sync has failed") {

            it("#373 TC-23: is titled Couldn't sync with the name, whether or not the removal runs") {
                checkAll(failedStates) { state -> state.title shouldBe R.string.libraries_remove_failed_title }
            }

            it("#373 TC-23: says unsynced changes will be lost, whether or not the removal runs") {
                checkAll(failedStates) { state -> state.body shouldBe R.string.libraries_remove_failed_body }
            }

            it("#373 TC-23: offers Remove anyway, whether or not the removal runs") {
                checkAll(failedStates) { state -> state.confirmLabel shouldBe R.string.libraries_remove_anyway }
            }
        }
    }

    describe("whether the dialog offers Remove anyway") {

        context("when the sync has not failed") {

            it("#373 TC-22: does not") {
                checkAll(confirmStates) { state -> state.offersRemoveAnyway shouldBe false }
            }
        }

        context("when the sync has failed") {

            it("#373 TC-23: does") {
                checkAll(failedStates) { state -> state.offersRemoveAnyway shouldBe true }
            }
        }
    }

    describe("whether a removal is running") {

        context("when the sync or the removal anyway runs") {

            it("#373 TC-24: is running, so the dialog shows Removing") {
                checkAll(Exhaustive.of(RemoveLibraryState.Syncing, RemoveLibraryState.RemovingAnyway)) { state ->
                    state.isRemoving shouldBe true
                }
            }
        }

        context("when the dialog waits for a choice") {

            it("#373 TC-24: is not running") {
                checkAll(Exhaustive.of(RemoveLibraryState.Confirming, RemoveLibraryState.SyncFailed)) { state ->
                    state.isRemoving shouldBe false
                }
            }
        }
    }
})
