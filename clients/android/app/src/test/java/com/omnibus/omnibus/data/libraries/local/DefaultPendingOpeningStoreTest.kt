package com.omnibus.omnibus.data.libraries.local

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.stringPreferencesKey
import com.omnibus.omnibus.data.libraries.PendingOpening
import com.omnibus.omnibus.data.libraries.SwitchKind
import com.omnibus.omnibus.testing.mockAndroidLog
import com.omnibus.omnibus.testing.unmockAndroidLog
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking

/** Runs [block] with a fresh directory holding [FILE_NAME], then deletes the directory. */
private fun withPendingOpeningFile(block: (File) -> Unit) {
    val directory = Files.createTempDirectory("pending-opening").toFile()
    try {
        block(File(directory, FILE_NAME))
    } finally {
        directory.deleteRecursively()
    }
}

/** Opens a store on [file] with its own scope, runs [block] with it, then stops it so the file is released. */
private fun withStore(file: File, block: suspend (DefaultPendingOpeningStore) -> Unit) = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    try {
        block(DefaultPendingOpeningStore(ioDispatcher = Dispatchers.IO, scope = scope, file = { file }))
    } finally {
        scope.coroutineContext.job.cancelAndJoin()
    }
}

/** Writes [values] under their names into [file] through a plain DataStore, then stops that DataStore. */
private fun writePreferences(file: File, values: Map<String, String>) = runBlocking {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    try {
        PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }).updateData { preferences ->
            preferences.toMutablePreferences().apply {
                values.forEach { (name, value) -> this[stringPreferencesKey(name)] = value }
            }
        }
    } finally {
        scope.coroutineContext.job.cancelAndJoin()
    }
}

private const val FILE_NAME = "pending_opening.preferences_pb"

class DefaultPendingOpeningStoreTest : DescribeSpec({

    beforeSpec { mockAndroidLog() }

    afterSpec { unmockAndroidLog() }

    describe("keeping the pending opening") {

        it("#369 TC-11: reads back the saved opening after the store is reopened") {
            withPendingOpeningFile { file ->
                val opening = PendingOpening("library-b", SwitchKind.Switch)
                withStore(file) { it.save(opening) }

                withStore(file) { it.getFlow().first() shouldBe opening }
            }
        }

        it("#369 TC-11: reads null after the opening is cleared") {
            withPendingOpeningFile { file ->
                withStore(file) {
                    it.save(PendingOpening("library-b", SwitchKind.Switch))

                    it.clear()

                    it.getFlow().first().shouldBeNull()
                }
            }
        }

        it("#369 TC-11: reads null when the saved kind is unknown") {
            withPendingOpeningFile { file ->
                writePreferences(file, mapOf("library_id" to "library-b", "kind" to "Nope"))

                withStore(file) { it.getFlow().first().shouldBeNull() }
            }
        }

        it("#369 TC-11: reads null when the library id is missing") {
            withPendingOpeningFile { file ->
                writePreferences(file, mapOf("kind" to "Switch"))

                withStore(file) { it.getFlow().first().shouldBeNull() }
            }
        }

        it("#369 TC-11: reads null from a corrupt file without throwing") {
            withPendingOpeningFile { file ->
                file.writeText("this is not a preferences file")

                withStore(file) { it.getFlow().first().shouldBeNull() }
            }
        }

        // #374
        it("#374 RA-TC-26: reads back a removal's pending opening after the store is reopened") {
            withPendingOpeningFile { file ->
                val opening = PendingOpening("library-b", SwitchKind.RemoveActive, removedLibraryId = "library-a")
                withStore(file) { it.save(opening) }

                withStore(file) { it.getFlow().first() shouldBe opening }
            }
        }

        it("#374 RA-TC-27: reads a null removed library after a plain opening replaces a removal's") {
            withPendingOpeningFile { file ->
                withStore(file) {
                    it.save(PendingOpening("library-a", SwitchKind.RemoveActive, removedLibraryId = "library-c"))

                    it.save(PendingOpening("library-b", SwitchKind.Switch))

                    it.getFlow().first() shouldBe PendingOpening("library-b", SwitchKind.Switch)
                }
            }
        }
    }

    // #3296
    describe("the account-deleted flag") {

        context("when an opening for a deleted account was saved") {
            it("reads it back after the store is reopened") {
                withPendingOpeningFile { file ->
                    val opening = PendingOpening(
                        "library-b",
                        SwitchKind.RemoveActive,
                        removedLibraryId = "library-a",
                        accountDeleted = true,
                    )
                    withStore(file) { it.save(opening) }

                    withStore(file) { it.getFlow().first() shouldBe opening }
                }
            }
        }

        context("when the opening was saved before the flag existed") {
            it("reads the account as not deleted") {
                withPendingOpeningFile { file ->
                    writePreferences(
                        file,
                        mapOf("library_id" to "library-b", "kind" to "RemoveActive", "removed_library_id" to "library-a"),
                    )

                    withStore(file) {
                        it.getFlow().first() shouldBe
                            PendingOpening("library-b", SwitchKind.RemoveActive, removedLibraryId = "library-a")
                    }
                }
            }
        }

        context("when a plain opening replaces one for a deleted account") {
            it("reads the account as not deleted") {
                withPendingOpeningFile { file ->
                    withStore(file) {
                        it.save(PendingOpening("library-a", SwitchKind.RemoveActive, "library-c", accountDeleted = true))

                        it.save(PendingOpening("library-b", SwitchKind.Switch))

                        it.getFlow().first() shouldBe PendingOpening("library-b", SwitchKind.Switch)
                    }
                }
            }
        }

        context("when the opening is cleared") {
            it("forgets the flag") {
                withPendingOpeningFile { file ->
                    withStore(file) {
                        it.save(PendingOpening("library-a", SwitchKind.RemoveActive, "library-c", accountDeleted = true))
                        it.clear()
                    }
                    // A later opening written without the flag, as an older build would write it.
                    writePreferences(file, mapOf("library_id" to "library-b", "kind" to "Switch"))

                    withStore(file) { it.getFlow().first() shouldBe PendingOpening("library-b", SwitchKind.Switch) }
                }
            }
        }
    }
})
