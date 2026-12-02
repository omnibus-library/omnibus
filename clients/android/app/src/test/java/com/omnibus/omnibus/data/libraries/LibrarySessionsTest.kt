package com.omnibus.omnibus.data.libraries

import app.cash.turbine.test
import com.omnibus.omnibus.data.libraries.local.LibraryTokenStore
import com.omnibus.omnibus.data.libraries.local.TestLibraryTokenStore
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow

class LibrarySessionsTest : DescribeSpec({

    describe("the signed-out libraries") {
        it("#372 TC-1: a library is signed out only with a username and no token") {
            checkAll(Exhaustive.of<String?>(null, "", " ", "hoon")) { username ->
                checkAll(Exhaustive.of<String?>(null, "", " ", "token")) { token ->
                    val library = randomLibrary().copy(username = username)
                    val tokens = TestLibraryTokenStore(token?.let { mapOf(library.id to it) } ?: emptyMap())
                    val sessions = DefaultLibrarySessions(TestLibrariesRepository(listOf(library)), tokens)

                    val signedOut = !username.isNullOrBlank() && token.isNullOrBlank()
                    sessions.getSignedOutLibraryIdsFlow().first() shouldBe
                        if (signedOut) setOf(library.id) else emptySet()
                }
            }
        }

        it("#372 TC-2: follows tokens saved and cleared, and libraries added and removed") {
            val first = randomLibrary().copy(username = "hoon")
            val second = randomLibrary().copy(username = "mum")
            val repository = TestLibrariesRepository(listOf(first))
            val tokens = TestLibraryTokenStore()
            val sessions = DefaultLibrarySessions(repository, tokens)

            sessions.getSignedOutLibraryIdsFlow().test {
                awaitItem() shouldBe setOf(first.id)

                tokens.save(first.id, "token")
                awaitItem() shouldBe emptySet()

                tokens.clear(first.id)
                awaitItem() shouldBe setOf(first.id)

                repository.libraries.value = listOf(first, second)
                awaitItem() shouldBe setOf(first.id, second.id)

                repository.remove(second.id)
                awaitItem() shouldBe setOf(first.id)
            }
        }

        it("#372 TC-3: an empty set when there are no libraries, or a store can't be read") {
            val noLibraries = DefaultLibrarySessions(TestLibrariesRepository(), TestLibraryTokenStore())
            noLibraries.getSignedOutLibraryIdsFlow().first() shouldBe emptySet()

            val unreadableLibraries = object : LibrariesRepository by TestLibrariesRepository() {
                override fun getLibrariesFlow(): Flow<List<Library>> = flow { throw IOException("disk") }
            }
            DefaultLibrarySessions(unreadableLibraries, TestLibraryTokenStore())
                .getSignedOutLibraryIdsFlow().test {
                    awaitItem() shouldBe emptySet()
                    awaitComplete()
                }

            val library = randomLibrary().copy(username = "hoon")
            val unreadableTokens = object : LibraryTokenStore by TestLibraryTokenStore() {
                override fun getTokenFlow(libraryId: String): Flow<String?> = flow { throw IOException("disk") }
            }
            DefaultLibrarySessions(TestLibrariesRepository(listOf(library)), unreadableTokens)
                .getSignedOutLibraryIdsFlow().test {
                    awaitItem() shouldBe emptySet()
                    awaitComplete()
                }
        }

        it("#372 TC-4: clearing the active library's token signs out only that library") {
            val active = randomLibrary().copy(username = "hoon", isActive = true)
            val other = randomLibrary().copy(username = "mum", isActive = false)
            val third = randomLibrary().copy(username = "dad", isActive = false)
            val tokens = TestLibraryTokenStore(
                mapOf(active.id to "a", other.id to "b", third.id to "c"),
            )
            val sessions = DefaultLibrarySessions(TestLibrariesRepository(listOf(active, other, third)), tokens)

            tokens.clear(active.id)

            sessions.getSignedOutLibraryIdsFlow().first() shouldBe setOf(active.id)
            tokens.getTokenFlow(other.id).first() shouldBe "b"
            tokens.getTokenFlow(third.id).first() shouldBe "c"
        }
    }
})
