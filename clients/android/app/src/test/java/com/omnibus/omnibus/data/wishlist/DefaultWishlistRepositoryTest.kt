package com.omnibus.omnibus.data.wishlist

import app.cash.turbine.test
import com.omnibus.omnibus.data.auth.remote.AuthClientMetadataInterceptor
import com.omnibus.omnibus.data.auth.remote.TestClientInfo
import com.omnibus.omnibus.data.network.OmnibusHttpClient
import com.omnibus.omnibus.data.network.OmnibusNetworkInterceptor
import com.omnibus.omnibus.data.network.TestAuthTokenProvider
import com.omnibus.omnibus.data.network.TestServerBaseUrlProvider
import com.omnibus.omnibus.testing.ScriptedServer
import com.omnibus.omnibus.testing.dropped
import com.omnibus.omnibus.testing.mockAndroidLog
import com.omnibus.omnibus.testing.nextRequest
import com.omnibus.omnibus.testing.pausedDispatcher
import com.omnibus.omnibus.testing.randomBoolean
import com.omnibus.omnibus.testing.randomLong
import com.omnibus.omnibus.testing.randomString
import com.omnibus.omnibus.testing.reply
import com.omnibus.omnibus.testing.unmockAndroidLog
import com.omnibus.omnibus.testing.withScriptedServer
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestDispatcher
import mockwebserver3.MockResponse
import okhttp3.HttpUrl

/** This entry as the server writes it, with its time in seconds. */
private fun WishlistEntry.toBody(): String = listOfNotNull(
    "\"id\":$id",
    addedAtMillis?.let { "\"added_at\":${it / 1_000L}" },
    source?.let { "\"source\":\"${it.name.lowercase()}\"" },
).joinToString(prefix = "{", postfix = "}", separator = ",")

private fun reply(entry: WishlistEntry): MockResponse = reply(200, entry.toBody())

/** A successful removal's answer. */
private fun removed(): MockResponse = reply(200, """{"book_deleted":${randomBoolean()}}""")

class DefaultWishlistRepositoryTest : DescribeSpec({

    // By default everything runs unconfined on the calling thread, so the state has settled when a call returns.
    fun sut(
        baseUrl: HttpUrl? = null,
        applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        ioDispatcher: CoroutineDispatcher = Dispatchers.Unconfined,
    ): DefaultWishlistRepository = DefaultWishlistRepository(
        ioDispatcher = ioDispatcher,
        omnibusHttpClient = OmnibusHttpClient(
            baseUrlProvider = TestServerBaseUrlProvider(baseUrl = baseUrl),
            authTokenProvider = TestAuthTokenProvider(),
            omnibusNetworkInterceptor = OmnibusNetworkInterceptor(),
            authClientMetadataInterceptor = AuthClientMetadataInterceptor(TestClientInfo()),
        ),
        applicationScope = applicationScope,
    )

    /** A [sut] that runs HTTP on real threads, which lets a test hold a request open. */
    fun ScriptedServer.threadedSut(): DefaultWishlistRepository = sut(url, scope, Dispatchers.IO)

    /** Reads [entry] for [uuid], so the book is on the wishlist, and takes that request from the server's queue. */
    suspend fun ScriptedServer.load(repository: WishlistRepository, uuid: String, entry: WishlistEntry) {
        script.answer("GET", reply(entry))
        repository.refresh(uuid)
        nextRequest()
    }

    /** [load] for a repository whose IO runs on [io], which holds each request until the test runs it. */
    fun ScriptedServer.load(repository: WishlistRepository, io: TestDispatcher, uuid: String, entry: WishlistEntry) {
        script.answer("GET", reply(entry))
        scope.launch(Dispatchers.Unconfined) { repository.refresh(uuid) }
        io.scheduler.runCurrent()
    }

    beforeSpec { mockAndroidLog() }

    afterSpec { unmockAndroidLog() }

    describe("reading the wishlist entry") {

        context("when nothing is known") {

            it("#119 TC-1: emits Unknown, then the server's answer") {
                withScriptedServer {
                    val entry = randomWishlistEntry()
                    val gate = CountDownLatch(1)
                    script.answer("GET", reply(entry), gate)

                    threadedSut().getWishlistFlow(randomString()).test {
                        awaitItem() shouldBe WishlistState.Unknown
                        gate.countDown()
                        awaitItem() shouldBe WishlistState.Present(entry)
                    }
                }
            }
        }

        context("when the server's answer is null") {

            it("#119 TC-2: is Absent") {
                withScriptedServer {
                    script.answer("GET", reply(200, "null"))

                    sut(url).getWishlistFlow(randomString()).first() shouldBe WishlistState.Absent
                }
            }
        }

        it("#119 TC-3: reads a source token regardless of its case, leaving any other as no source") {
            withScriptedServer {
                val entry = randomWishlistEntry()

                checkAll(
                    Exhaustive.of(
                        "\"detail\"" to WishlistSource.Detail,
                        "\"manual\"" to WishlistSource.Manual,
                        "\"search\"" to WishlistSource.Search,
                        "\"scan\"" to WishlistSource.Scan,
                        "\"SCAN\"" to WishlistSource.Scan,
                        "\"hardcover\"" to null,
                    ),
                ) { (token, source) ->
                    val body = entry.copy(source = null).toBody().replaceFirst("{", """{"source":$token,""")
                    script.answer("GET", reply(200, body))

                    sut(url).getWishlistFlow(randomString()).first() shouldBe
                        WishlistState.Present(entry.copy(source = source))
                }
            }
        }

        it("#119 TC-3: maps the time from seconds to milliseconds, leaving a missing one as none") {
            withScriptedServer {
                checkAll(
                    Exhaustive.of(
                        randomWishlistEntry().copy(addedAtMillis = randomLong(0L..2_000_000_000L) * 1_000L),
                        randomWishlistEntry().copy(addedAtMillis = null),
                    ),
                ) { entry ->
                    script.answer("GET", reply(entry))

                    sut(url).getWishlistFlow(randomString()).first() shouldBe WishlistState.Present(entry)
                }
            }
        }

        it("#119 TC-4: is Failed regardless of how the read goes wrong") {
            withScriptedServer {
                checkAll(
                    Exhaustive.of(
                        reply(401),
                        reply(404),
                        reply(500),
                        dropped(),
                        reply(200, "not json"),
                        reply(200, "[1,2]"),
                    ),
                ) { failure ->
                    script.answer("GET", failure)

                    sut(url).getWishlistFlow(randomString()).first() shouldBe WishlistState.Failed
                }
            }
        }

        context("when no server is saved") {

            it("#119 TC-4: is Failed") {
                sut().getWishlistFlow(randomString()).first() shouldBe WishlistState.Failed
            }
        }

        context("when the uuid is blank") {

            it("#119 TC-5: is Failed without asking the server, regardless of the blank") {
                withScriptedServer {
                    checkAll(Exhaustive.of("", "   ")) { uuid ->
                        sut(url).getWishlistFlow(uuid).first() shouldBe WishlistState.Failed

                        server.requestCount shouldBe 0
                    }
                }
            }
        }

        it("#119 TC-6: asks for the book with its uuid as one encoded path segment") {
            withScriptedServer {
                script.answer("GET", reply(randomWishlistEntry()))

                sut(url).refresh("book one")

                val request = nextRequest()
                request.method shouldBe "GET"
                request.url.encodedPath shouldBe "/api/physical/book%20one/wishlist"
            }
        }

        context("when a read is in flight") {

            it("#119 TC-7, TC-9: shares it with another caller") {
                withScriptedServer {
                    val uuid = randomString()
                    val gate = CountDownLatch(1)
                    script.answer("GET", reply(randomWishlistEntry()), gate)
                    val repository = threadedSut()

                    val first = scope.async(start = CoroutineStart.UNDISPATCHED) { repository.refresh(uuid) }
                    nextRequest()
                    val second = scope.async(start = CoroutineStart.UNDISPATCHED) { repository.refresh(uuid) }
                    gate.countDown()
                    listOf(first, second).awaitAll()

                    server.requestCount shouldBe 1
                }
            }
        }

        context("when the entry is known") {

            it("#119 TC-7: reads nothing more from the server for a new collector") {
                withScriptedServer {
                    val uuid = randomString()
                    val repository = sut(url)
                    load(repository, uuid, randomWishlistEntry())

                    repository.getWishlistFlow(uuid).first()

                    server.requestCount shouldBe 1
                }
            }

            context("when refreshed") {
                it("#119 TC-9: takes the new answer") {
                    withScriptedServer {
                        val uuid = randomString()
                        val repository = sut(url)
                        load(repository, uuid, randomWishlistEntry())
                        script.answer("GET", reply(200, "null"))

                        repository.refresh(uuid)

                        repository.getWishlistFlow(uuid).first() shouldBe WishlistState.Absent
                    }
                }
            }

            context("when a refresh fails") {

                it("#119 TC-9: keeps it") {
                    withScriptedServer {
                        val uuid = randomString()
                        val entry = randomWishlistEntry()
                        val repository = sut(url)
                        load(repository, uuid, entry)
                        script.answer("GET", reply(500))

                        repository.refresh(uuid)

                        repository.getWishlistFlow(uuid).first() shouldBe WishlistState.Present(entry)
                    }
                }
            }
        }

        context("when the last read failed") {

            it("#119 TC-8: reads again for a new collector") {
                withScriptedServer {
                    val uuid = randomString()
                    val entry = randomWishlistEntry()
                    val repository = sut(url)
                    script.answer("GET", reply(500))
                    repository.refresh(uuid)
                    script.answer("GET", reply(entry))

                    repository.getWishlistFlow(uuid).first() shouldBe WishlistState.Present(entry)
                }
            }
        }

        context("when the collector is cancelled") {

            it("#119 TC-15: lets the read finish") {
                withScriptedServer {
                    val uuid = randomString()
                    val entry = randomWishlistEntry()
                    val io = pausedDispatcher()
                    script.answer("GET", reply(entry))
                    val repository = sut(url, ioDispatcher = io)

                    val collector = scope.launch(Dispatchers.Unconfined) { repository.getWishlistFlow(uuid).collect {} }
                    collector.cancel()
                    io.scheduler.runCurrent()

                    repository.cachedState(uuid) shouldBe WishlistState.Present(entry)
                    server.requestCount shouldBe 1
                }
            }
        }
    }

    describe("the state held right now") {

        context("when nothing has been read") {

            it("is Unknown without asking the server") {
                withScriptedServer {
                    sut(url).cachedState(randomString()) shouldBe WishlistState.Unknown

                    server.requestCount shouldBe 0
                }
            }
        }

        context("when an entry has been read") {

            it("is that entry") {
                withScriptedServer {
                    val uuid = randomString()
                    val entry = randomWishlistEntry()
                    val repository = sut(url)
                    load(repository, uuid, entry)

                    repository.cachedState(uuid) shouldBe WishlistState.Present(entry)
                }
            }
        }
    }

    describe("forgetting the wishlist entry") {

        context("when a read is in flight") {

            it("#317 TC-34: a read that was in flight can't bring back the answer it forgot") {
                withScriptedServer {
                    val uuid = randomString()
                    val gate = CountDownLatch(1)
                    val repository = threadedSut()
                    load(repository, uuid, randomWishlistEntry())
                    script.answer("GET", reply(randomWishlistEntry()), gate)

                    val read = scope.async { repository.refresh(uuid) }
                    nextRequest()
                    repository.invalidate(uuid)
                    gate.countDown()
                    read.await()

                    repository.cachedState(uuid) shouldBe WishlistState.Unknown
                }
            }

            it("#317 TC-34: the next collector fetches the entry again rather than joining the forgotten read") {
                withScriptedServer {
                    val uuid = randomString()
                    val io = pausedDispatcher()
                    val repository = sut(url, ioDispatcher = io)
                    load(repository, io, uuid, randomWishlistEntry())
                    script.answer("GET", reply(randomWishlistEntry()))
                    script.answer("GET", reply(200, "null"))

                    val read = scope.async(Dispatchers.Unconfined) { repository.refresh(uuid) }
                    repository.invalidate(uuid)
                    val collected = scope.async(Dispatchers.Unconfined) {
                        repository.getWishlistFlow(uuid).first { it == WishlistState.Absent }
                    }
                    io.scheduler.runCurrent()

                    read.isCompleted shouldBe true
                    collected.isCompleted shouldBe true
                    server.requestCount shouldBe 3
                }
            }
        }
    }

    describe("removing from the wishlist") {

        it("#119 TC-6: sends a DELETE with the uuid as one encoded path segment") {
            withScriptedServer {
                script.answer("DELETE", removed())

                sut(url).removeFromWishlist("book one")

                val request = nextRequest()
                request.method shouldBe "DELETE"
                request.url.encodedPath shouldBe "/api/physical/book%20one/wishlist"
            }
        }

        it("#119 TC-10, TC-11: reads whether the book was deleted, defaulting to not") {
            withScriptedServer {
                checkAll(
                    Exhaustive.of(
                        """{"book_deleted":true}""" to true,
                        """{"book_deleted":false}""" to false,
                        "{}" to false,
                    ),
                ) { (body, bookDeleted) ->
                    script.answer("DELETE", reply(200, body))

                    sut(url).removeFromWishlist(randomString()) shouldBe WishlistRemovalResult.Removed(bookDeleted)
                }
            }
        }

        context("when the removal succeeds") {

            it("#119 TC-10: moves the state to Absent") {
                withScriptedServer {
                    val uuid = randomString()
                    val repository = sut(url)
                    load(repository, uuid, randomWishlistEntry())
                    script.answer("DELETE", removed())

                    repository.removeFromWishlist(uuid)

                    repository.getWishlistFlow(uuid).first() shouldBe WishlistState.Absent
                }
            }
        }

        context("when the removal fails") {

            it("#119 TC-12: reports each failure as its own error") {
                withScriptedServer {
                    checkAll(
                        Exhaustive.of(
                            reply(401) to WishlistError.SessionExpired,
                            reply(404) to WishlistError.BookNotFound,
                            reply(500) to WishlistError.Http(500),
                            dropped() to WishlistError.Unreachable,
                            reply(200, "not json") to WishlistError.UnexpectedResponse,
                        ),
                    ) { (failure, error) ->
                        script.answer("DELETE", failure)

                        sut(url).removeFromWishlist(randomString()) shouldBe WishlistRemovalResult.Failed(error)
                    }
                }
            }

            it("#119 TC-12: leaves the entry in place") {
                withScriptedServer {
                    val uuid = randomString()
                    val entry = randomWishlistEntry()
                    val repository = sut(url)
                    load(repository, uuid, entry)
                    script.answer("DELETE", reply(500))

                    repository.removeFromWishlist(uuid)

                    repository.getWishlistFlow(uuid).first() shouldBe WishlistState.Present(entry)
                }
            }
        }

        context("when no server is saved") {

            it("#119 TC-12: fails with NoServer") {
                sut().removeFromWishlist(randomString()) shouldBe WishlistRemovalResult.Failed(WishlistError.NoServer)
            }
        }

        context("when the uuid is blank") {

            it("fails with BookNotFound without asking the server") {
                withScriptedServer {
                    sut(url).removeFromWishlist(" ") shouldBe WishlistRemovalResult.Failed(WishlistError.BookNotFound)

                    server.requestCount shouldBe 0
                }
            }
        }

        context("when a read started before the removal") {

            it("#119 TC-13: does not bring the entry back") {
                withScriptedServer {
                    val uuid = randomString()
                    val gate = CountDownLatch(1)
                    script.answer("GET", reply(randomWishlistEntry()), gate)
                    script.answer("DELETE", removed())
                    val repository = threadedSut()

                    val read = scope.async { repository.refresh(uuid) }
                    nextRequest()
                    repository.removeFromWishlist(uuid)
                    gate.countDown()
                    read.await()

                    repository.getWishlistFlow(uuid).first() shouldBe WishlistState.Absent
                }
            }
        }

        context("when the caller is cancelled") {

            it("#119 TC-14: lets the removal finish") {
                withScriptedServer {
                    val uuid = randomString()
                    val io = pausedDispatcher()
                    val repository = sut(url, ioDispatcher = io)
                    load(repository, io, uuid, randomWishlistEntry())
                    script.answer("DELETE", removed())

                    val caller = scope.launch(Dispatchers.Unconfined) { repository.removeFromWishlist(uuid) }
                    caller.cancel()
                    io.scheduler.runCurrent()

                    repository.cachedState(uuid) shouldBe WishlistState.Absent
                }
            }
        }
    }

    describe("the books the reader wants") {
        val wanted = """
            [{"book":{"id":1,"unique_identifier":"u-1","filename":"a.epub","title":"Dune","formats":null},
              "added_at":1,"wanted_by":[{"id":3,"name":"Jordan"}],"holdings":[]},
             {"book":{"id":2,"unique_identifier":"u-2","filename":"b.epub","title":"Emma"},
              "added_at":2,"wanted_by":[{"id":3,"name":"Jordan"}],"holdings":[{"format":"EPUB","count":1}]}]
        """

        it("GETs api/wishlists, marking a book the library holds as arrived") {
            withScriptedServer {
                script.answer(200, wanted)

                val result = sut(url).wanted()

                val books = (result as WishlistListResult.Success).books
                books.map { it.book.uuid to it.arrived } shouldBe listOf("u-1" to false, "u-2" to true)
                nextRequest().url.toString().substringAfter("/api/") shouldBe "wishlists"
            }
        }

        it("fails for a 401 and for a body that isn't the wishlist") {
            withScriptedServer {
                script.answer(401, "")
                val expired = sut(url).wanted()
                script.answer(200, """{"books":[]}""")
                val unexpected = sut(url).wanted()

                listOf(expired, unexpected) shouldBe listOf(
                    WishlistListResult.Failed(WishlistError.SessionExpired),
                    WishlistListResult.Failed(WishlistError.UnexpectedResponse),
                )
            }
        }

        it("answers NoServer when no server is saved") {
            sut(baseUrl = null).wanted() shouldBe WishlistListResult.NoServer
        }
    }
})
