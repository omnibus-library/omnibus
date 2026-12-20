package com.omnibus.omnibus.data.home.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.omnibus.omnibus.data.library.local.FailingPreferencesDataStore
import com.omnibus.omnibus.data.library.local.TestPreferencesDataStore
import com.omnibus.omnibus.testing.mockAndroidLog
import com.omnibus.omnibus.testing.randomString
import com.omnibus.omnibus.testing.unmockAndroidLog
import io.kotest.assertions.throwables.shouldNotThrowAny
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job

class DefaultHomePreferencesStoreTest : DescribeSpec({

    fun sut(dataStore: DataStore<Preferences> = TestPreferencesDataStore()) = DefaultHomePreferencesStore(dataStore)

    beforeSpec { mockAndroidLog() }

    afterSpec { unmockAndroidLog() }

    describe("reading the stored layout") {

        context("when nothing is stored") {
            it("is null") {
                sut().layout.first() shouldBe null
            }
        }

        context("when the app restarts") {
            // Scenario: home-layout-editing › Offline edit
            it("is the layout saved before") {
                val dir = createTempDirectory("home-layout-test").toFile()
                val file = File(dir, "home_preferences.preferences_pb")
                val json = randomString()
                try {
                    val firstScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                    sut(PreferenceDataStoreFactory.create(scope = firstScope, produceFile = { file })).saveLayout(json)
                    firstScope.coroutineContext.job.cancelAndJoin()

                    val secondScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                    val reopened = sut(PreferenceDataStoreFactory.create(scope = secondScope, produceFile = { file }))

                    reopened.layout.first() shouldBe json
                    secondScope.coroutineContext.job.cancelAndJoin()
                } finally {
                    dir.deleteRecursively()
                }
            }
        }

        context("when the read fails") {
            it("is null") {
                sut(FailingPreferencesDataStore()).layout.first() shouldBe null
            }
        }
    }

    describe("saving the layout") {

        context("when the write fails") {
            it("does not throw") {
                shouldNotThrowAny { sut(FailingPreferencesDataStore()).saveLayout(randomString()) }
            }
        }
    }

    describe("the Start on Library setting") {

        context("when nothing is stored") {
            // Scenario: home-screen › Toggle is per device
            it("is off") {
                sut().startOnLibrary.first() shouldBe false
            }
        }

        context("when it is turned on and the app restarts") {
            // Scenario: home-screen › Toggle is per device
            it("is still on") {
                val dir = createTempDirectory("home-start-test").toFile()
                val file = File(dir, "home_preferences.preferences_pb")
                try {
                    val firstScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                    sut(PreferenceDataStoreFactory.create(scope = firstScope, produceFile = { file })).saveStartOnLibrary(true)
                    firstScope.coroutineContext.job.cancelAndJoin()

                    val secondScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
                    val reopened = sut(PreferenceDataStoreFactory.create(scope = secondScope, produceFile = { file }))

                    reopened.startOnLibrary.first() shouldBe true
                    secondScope.coroutineContext.job.cancelAndJoin()
                } finally {
                    dir.deleteRecursively()
                }
            }
        }

        it("leaves the layout as it was when it is saved") {
            val store = sut()
            store.saveLayout("layout")

            store.saveStartOnLibrary(true)

            store.layout.first() shouldBe "layout"
        }

        it("is off when the read fails, and a failed write doesn't throw") {
            sut(FailingPreferencesDataStore()).startOnLibrary.first() shouldBe false
            shouldNotThrowAny { sut(FailingPreferencesDataStore()).saveStartOnLibrary(true) }
        }
    }
})
