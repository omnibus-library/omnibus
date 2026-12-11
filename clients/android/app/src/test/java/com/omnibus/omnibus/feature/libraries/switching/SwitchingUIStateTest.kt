package com.omnibus.omnibus.feature.libraries.switching

import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.libraries.Library
import com.omnibus.omnibus.data.libraries.SwitchKind
import com.omnibus.omnibus.data.libraries.randomLibrary
import com.omnibus.omnibus.testing.randomString
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

/** A library with a name, so its display name is that name. */
private fun named(): Library = randomLibrary().copy(name = randomString())

/** Every kind of switch but the removal of the active library. */
private val switchKinds = Exhaustive.of(SwitchKind.Switch, SwitchKind.Add)

class SwitchingUIStateTest : DescribeSpec({

    describe("the library the title names") {

        context("when the switch syncs or its sync failed") {

            it("#369 TC-24: is the current library, for either stage") {
                val current = named()
                checkAll(Exhaustive.of(SwitchingStage.Syncing, SwitchingStage.SyncFailed)) { stage ->
                    SwitchingUIState(stage = stage, current = current, target = named()).shownLibrary shouldBe current
                }
            }
        }

        context("when the switch lifts or opens") {

            it("#369 TC-24: is the target library, for either stage") {
                val target = named()
                checkAll(Exhaustive.of(SwitchingStage.Lifting, SwitchingStage.Opening)) { stage ->
                    SwitchingUIState(stage = stage, current = named(), target = target).shownLibrary shouldBe target
                }
            }
        }
    }

    describe("the status line") {

        context("when the switch syncs") {

            it("#369 TC-24: reads Syncing with the current library's name") {
                val current = named()
                SwitchingUIState(stage = SwitchingStage.Syncing, current = current, target = named()).status shouldBe
                    SwitchingText(R.string.libraries_switching_syncing, current.name)
            }
        }

        context("when the switch opens the target") {

            it("#369 TC-24: reads Opening with the target's name") {
                val target = named()
                SwitchingUIState(stage = SwitchingStage.Opening, current = named(), target = target).status shouldBe
                    SwitchingText(R.string.libraries_switching_opening, target.name)
            }
        }

        context("when the switch lifts, removes or has not started") {

            it("#369 TC-24: is empty, for each of those stages") {
                checkAll(Exhaustive.of(SwitchingStage.Lifting, SwitchingStage.Removing, null)) { stage ->
                    SwitchingUIState(stage = stage, current = named(), target = named()).status.shouldBeNull()
                }
            }
        }
    }

    describe("the sync failure's copy") {

        context("when the reader is switching libraries") {

            it("#369 TC-24: is titled Couldn't sync with the current library's name, for a switch or an add") {
                val current = named()
                checkAll(switchKinds) { kind ->
                    SwitchingUIState(current = current, target = named(), kind = kind).syncFailed.title shouldBe
                        SwitchingText(R.string.libraries_switching_failed_title, current.name)
                }
            }

            it("#369 TC-24: says the changes may be lost if the reader switches") {
                val current = named()
                SwitchingUIState(current = current, target = named()).syncFailed.body shouldBe
                    SwitchingText(R.string.libraries_switching_failed_body, current.name)
            }

            it("#369 TC-24: offers to stay on the current library") {
                val current = named()
                SwitchingUIState(current = current, target = named()).syncFailed.stay shouldBe
                    SwitchingText(R.string.libraries_switching_stay, current.name)
            }

            it("#369 TC-24: offers to switch anyway") {
                SwitchingUIState(current = named(), target = named()).syncFailed.proceed shouldBe
                    SwitchingText(R.string.libraries_switching_switch_anyway)
            }
        }

        context("when the active library is being removed") {

            it("#374 RA-TC-37: is titled Couldn't sync with the current library's name") {
                val current = named()
                SwitchingUIState(current = current, kind = SwitchKind.RemoveActive).syncFailed.title shouldBe
                    SwitchingText(R.string.libraries_remove_failed_title, current.name)
            }

            it("#374 RA-TC-37: says the changes will be lost if the reader removes it") {
                val current = named()
                SwitchingUIState(current = current, kind = SwitchKind.RemoveActive).syncFailed.body shouldBe
                    SwitchingText(R.string.libraries_remove_failed_body, current.name)
            }

            it("#374 RA-TC-37: offers Cancel in place of staying") {
                SwitchingUIState(current = named(), kind = SwitchKind.RemoveActive).syncFailed.stay shouldBe
                    SwitchingText(R.string.libraries_remove_cancel)
            }

            it("#374 RA-TC-37: offers Remove anyway in place of switching") {
                SwitchingUIState(current = named(), kind = SwitchKind.RemoveActive).syncFailed.proceed shouldBe
                    SwitchingText(R.string.libraries_remove_anyway)
            }
        }
    }

    describe("the pane title") {

        context("when there is a library to open") {

            it("#369 TC-26: announces switching to it, whatever the kind of switch") {
                val target = named()
                checkAll(Exhaustive.of(SwitchKind.Switch, SwitchKind.Add, SwitchKind.RemoveActive)) { kind ->
                    SwitchingUIState(current = named(), target = target, kind = kind).announcement shouldBe
                        SwitchingText(R.string.libraries_switching_announce, target.name)
                }
            }
        }

        context("when the target has not been read yet") {

            it("#369 TC-26: announces switching, for a switch or an add") {
                checkAll(switchKinds) { kind ->
                    SwitchingUIState(current = named(), target = null, kind = kind).announcement shouldBe
                        SwitchingText(R.string.libraries_switching_announce, "")
                }
            }
        }

        context("when the active library is being removed") {

            context("when no library remains") {

                it("#374 RA-TC-41: announces removing it") {
                    val current = named()
                    SwitchingUIState(current = current, target = null, kind = SwitchKind.RemoveActive).announcement shouldBe
                        SwitchingText(R.string.libraries_remove_active_announce, current.name)
                }
            }
        }
    }
})
