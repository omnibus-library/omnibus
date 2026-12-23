package com.omnibus.omnibus.data.series

import com.omnibus.omnibus.data.auth.remote.AuthClientMetadataInterceptor
import com.omnibus.omnibus.data.auth.remote.TestClientInfo
import com.omnibus.omnibus.data.network.OmnibusHttpClient
import com.omnibus.omnibus.data.network.OmnibusNetworkInterceptor
import com.omnibus.omnibus.data.network.TestAuthTokenProvider
import com.omnibus.omnibus.data.network.TestServerBaseUrlProvider
import com.omnibus.omnibus.testing.mockAndroidLog
import com.omnibus.omnibus.testing.randomLong
import com.omnibus.omnibus.testing.randomString
import com.omnibus.omnibus.testing.reply
import com.omnibus.omnibus.testing.unmockAndroidLog
import com.omnibus.omnibus.testing.unreachableUrl
import com.omnibus.omnibus.testing.withMockServer
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeTypeOf
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of
import kotlinx.coroutines.Dispatchers
import okhttp3.HttpUrl

/** [value] as a JSON string, or JSON null. */
private fun quoted(value: String?): String = value?.let { "\"$it\"" } ?: "null"

/** A series response holding [books], in that order. */
private fun seriesBody(vararg books: String): String = """{"books":[${books.joinToString(",")}]}"""

/** This member as the server writes it. */
private fun SeriesMember.toJson(): String =
    """{"unique_identifier":${quoted(uuid)},"filename":"${randomString()}","title":${quoted(title)},""" +
        """"series_index":${quoted(seriesIndex)},"cover_url":${quoted(coverUrl)},"accent":${quoted(accent)}}"""

/** A book whose order and uuid are all a test cares about. */
private fun bookWithIndex(uuid: String, seriesIndex: String?): String =
    randomSeriesMember().copy(uuid = uuid, seriesIndex = seriesIndex).toJson()

class DefaultSeriesRepositoryTest : DescribeSpec({

    fun sut(baseUrl: HttpUrl? = null): DefaultSeriesRepository = DefaultSeriesRepository(
        ioDispatcher = Dispatchers.Unconfined,
        omnibusHttpClient = OmnibusHttpClient(
            baseUrlProvider = TestServerBaseUrlProvider(baseUrl = baseUrl),
            authTokenProvider = TestAuthTokenProvider(),
            omnibusNetworkInterceptor = OmnibusNetworkInterceptor(),
            authClientMetadataInterceptor = AuthClientMetadataInterceptor(TestClientInfo()),
        ),
    )

    /** The members the server's answer [body] reads as. */
    suspend fun membersOf(body: String): List<SeriesMember> = withMockServer { server ->
        server.enqueue(reply(200, body))
        sut(server.url("/")).getSeries(randomLong()).shouldBeTypeOf<SeriesResult.Success>().members
    }

    beforeSpec { mockAndroidLog() }

    afterSpec { unmockAndroidLog() }

    describe("reading a series") {

        it("#104 TC-1: maps every book field") {
            val member = randomSeriesMember()

            membersOf(seriesBody(member.toJson())) shouldBe listOf(member)
        }

        context("when a book has no unique identifier") {

            it("#104 TC-2: uses its id as the uuid") {
                val id = randomLong()

                val members = membersOf(seriesBody("""{"id":$id,"unique_identifier":null,"filename":"${randomString()}"}"""))

                members.single().uuid shouldBe id.toString()
            }
        }

        it("#104 TC-3: uses the filename as the title regardless of how the title is absent") {
            val filename = randomString()

            checkAll(Exhaustive.of("\"\"", "\"   \"", "null")) { title ->
                val members = membersOf(seriesBody("""{"filename":"$filename","title":$title}"""))

                members.single().title shouldBe filename
            }
        }

        context("when a book has no cover URL") {

            it("#104 TC-4: says it has no cover") {
                val member = randomSeriesMember().copy(coverUrl = null)

                membersOf(seriesBody(member.toJson())).single().hasCover shouldBe false
            }
        }

        context("when a book has a cover URL") {

            it("#104 TC-4: says it has a cover") {
                val member = randomSeriesMember().copy(coverUrl = "/covers/${randomString()}.jpg")

                membersOf(seriesBody(member.toJson())).single().hasCover shouldBe true
            }
        }

        it("#104 TC-5: sorts the books by their numeric series index") {
            val members = membersOf(
                seriesBody(
                    bookWithIndex("tenth", "10"),
                    bookWithIndex("second", "2"),
                    bookWithIndex("between", "1.5"),
                    bookWithIndex("first", "1"),
                ),
            )

            members.map { it.uuid } shouldBe listOf("first", "between", "second", "tenth")
        }

        it("#104 TC-6: puts missing and non-numeric indexes last, in the server's order") {
            val members = membersOf(
                seriesBody(
                    bookWithIndex("roman", "II"),
                    bookWithIndex("missing", null),
                    bookWithIndex("second", "2"),
                    bookWithIndex("empty", ""),
                    bookWithIndex("first", "1"),
                    bookWithIndex("word", "Omnibus"),
                ),
            )

            members.map { it.uuid } shouldBe listOf("first", "second", "roman", "missing", "empty", "word")
        }

        it("#104 TC-7: keeps equal indexes in the server's order") {
            val members = membersOf(
                seriesBody(
                    bookWithIndex("a", "2"),
                    bookWithIndex("b", "1"),
                    bookWithIndex("c", "2"),
                    bookWithIndex("d", "2"),
                ),
            )

            members.map { it.uuid } shouldBe listOf("b", "a", "c", "d")
        }

        it("#104 TC-8: is an empty success regardless of how the books are absent") {
            checkAll(Exhaustive.of("""{"books":[]}""", "{}")) { body ->
                membersOf(body) shouldBe emptyList()
            }
        }

        it("#104 TC-8: ignores keys it does not know") {
            val member = randomSeriesMember()

            val body = """{"sort":"${randomString()}","reading":{"x":1},"books":[${member.toJson()}]}"""

            membersOf(body) shouldBe listOf(member)
        }

        it("#104 TC-9: asks for the series by its id") {
            withMockServer { server ->
                val id = randomLong()
                server.enqueue(reply(200, "{}"))

                sut(server.url("/")).getSeries(id)

                val request = server.takeRequest()
                request.method shouldBe "GET"
                request.url.encodedPath shouldBe "/api/series/$id"
            }
        }

        it("#104 TC-10, TC-11, TC-12: reports each failure status as its own error") {
            withMockServer { server ->
                checkAll(
                    Exhaustive.of(
                        401 to SeriesError.SessionExpired,
                        404 to SeriesError.NotFound,
                        403 to SeriesError.Http(403),
                        500 to SeriesError.Http(500),
                    ),
                ) { (code, error) ->
                    server.enqueue(reply(code))

                    sut(server.url("/")).getSeries(randomLong()) shouldBe SeriesResult.Failure(error)
                }
            }
        }

        context("when the server cannot be reached") {

            it("#104 TC-13: reports Unreachable") {
                sut(unreachableUrl()).getSeries(randomLong()) shouldBe SeriesResult.Failure(SeriesError.Unreachable)
            }
        }

        it("#104 TC-14: reports UnexpectedResponse regardless of how the body is unreadable") {
            withMockServer { server ->
                checkAll(Exhaustive.of("not json", "[]", "", """{"books":"nope"}""")) { body ->
                    server.enqueue(reply(200, body))

                    sut(server.url("/")).getSeries(randomLong()) shouldBe
                        SeriesResult.Failure(SeriesError.UnexpectedResponse)
                }
            }
        }

        context("when no server is saved") {

            it("#104 TC-15: reports NoServer") {
                sut().getSeries(randomLong()) shouldBe SeriesResult.NoServer
            }
        }
    }

    /** The details the server's answer [body] reads as. */
    suspend fun detailsOf(body: String): SeriesDetails = withMockServer { server ->
        server.enqueue(reply(200, body))
        sut(server.url("/")).getSeriesDetails(randomLong()).shouldBeTypeOf<SeriesDetailsResult.Success>().details
    }

    describe("reading the series details") {

        it("#349 TC-9: returns the books in the server's order, not re-sorted") {
            val details = detailsOf(
                """{"books":[{"id":3,"series_index":"3"},{"id":1,"series_index":"1"},{"id":2,"series_index":"2.5"}]}""",
            )

            details.books.map { it.id } shouldBe listOf(3L, 1L, 2L)
        }

        it("#349 TC-9: returns the series name") {
            val name = randomString()

            detailsOf("""{"name":"$name","books":[]}""").name shouldBe name
        }

        it("#349 TC-9: decodes each book as the library does") {
            val details = detailsOf(
                """{"books":[{"id":7,"unique_identifier":"u7","filename":"f.epub","title":"Title",""" +
                    """"cover_url":"/c.jpg","accent":"#ff0000","formats":["epub","m4b"],""" +
                    """"series_index":"2.5","has_physical":true}]}""",
            )

            val book = details.books.single()
            book.uuid shouldBe "u7"
            book.title shouldBe "Title"
            book.coverUrl shouldBe "/c.jpg"
            book.accent shouldBe "#ff0000"
            book.formats shouldBe listOf("epub", "m4b")
            book.seriesIndex shouldBe "2.5"
            book.hasPhysical shouldBe true
        }

        it("#349 TC-9: decodes a series whose extra keys the page ignores") {
            val details = detailsOf(
                """{"id":4,"name":"Dune","sort":"title","book_count":1,"reading":{"x":1},"hidden_from_home":true,""" +
                    """"books":[{"id":1,"hidden_from_home":true,"series_index":"1"}]}""",
            )

            details.name shouldBe "Dune"
            details.books.map { it.id } shouldBe listOf(1L)
        }

        it("#349 TC-10: reports each failure status as its own error") {
            withMockServer { server ->
                checkAll(
                    Exhaustive.of(
                        401 to SeriesError.SessionExpired,
                        404 to SeriesError.NotFound,
                        429 to SeriesError.Http(429),
                        500 to SeriesError.Http(500),
                        503 to SeriesError.Http(503),
                    ),
                ) { (code, error) ->
                    server.enqueue(reply(code))

                    sut(server.url("/")).getSeriesDetails(randomLong()) shouldBe SeriesDetailsResult.Failure(error)
                }
            }
        }

        context("when the server cannot be reached") {

            it("#349 TC-11: reports Unreachable") {
                sut(unreachableUrl()).getSeriesDetails(randomLong()) shouldBe
                    SeriesDetailsResult.Failure(SeriesError.Unreachable)
            }
        }

        context("when the answer is not a series") {

            it("#349 TC-11: reports UnexpectedResponse") {
                withMockServer { server ->
                    checkAll(Exhaustive.of("not json", "[]", """{"books":"nope"}""")) { body ->
                        server.enqueue(reply(200, body))

                        sut(server.url("/")).getSeriesDetails(randomLong()) shouldBe
                            SeriesDetailsResult.Failure(SeriesError.UnexpectedResponse)
                    }
                }
            }
        }

        context("when no server is saved") {

            it("#349 TC-11: reports NoServer") {
                sut().getSeriesDetails(randomLong()) shouldBe SeriesDetailsResult.NoServer
            }
        }
    }

    describe("the series in progress") {
        val body = """
            [{"id":4,"name":"The Expanse","sort":null,"book_count":2,
              "books":[{"id":1,"unique_identifier":"b-1","filename":"1.epub","title":"Leviathan Wakes","series_index":"1","formats":null},
                       {"id":2,"unique_identifier":"b-2","filename":"2.epub","title":"Caliban's War","series_index":"2"}],
              "reading":[{"book_uuid":"b-1","status":"finished","reading_status":"finished","percent":100},
                         {"book_uuid":"b-2","status":"reading","reading_status":"reading","percent":12}],
              "hidden_from_home":false,"next_book_uuid":"b-2","last_read_at":99}]
        """

        it("GETs api/series/in-progress, with each book's status and the book to open next") {
            withMockServer(reply(200, body)) { server ->
                val result = sut(server.url("/")).inProgress()

                val series = (result as SeriesInProgressResult.Success).series.single()
                series.id shouldBe 4
                series.name shouldBe "The Expanse"
                series.books.map { it.uuid } shouldBe listOf("b-1", "b-2")
                series.read shouldBe setOf("b-1")
                series.started shouldBe setOf("b-1", "b-2")
                series.nextBookUuid shouldBe "b-2"
                server.takeRequest().url.encodedPath shouldBe "/api/series/in-progress"
            }
        }

        it("counts a book with no reading entry as neither read nor started") {
            val bare = """[{"id":4,"name":"S","books":[{"id":1,"unique_identifier":"b-1","filename":"1"}],"next_book_uuid":"b-1"}]"""

            withMockServer(reply(200, bare)) { server ->
                val series = (sut(server.url("/")).inProgress() as SeriesInProgressResult.Success).series.single()

                listOf(series.read, series.started) shouldBe listOf(emptySet<String>(), emptySet<String>())
            }
        }

        it("fails for a 401, and for a body that isn't a list of series") {
            withMockServer(reply(401), reply(200, """{"series":[]}""")) { server ->
                val repository = sut(server.url("/"))

                listOf(repository.inProgress(), repository.inProgress()) shouldBe listOf(
                    SeriesInProgressResult.Failure(SeriesError.SessionExpired),
                    SeriesInProgressResult.Failure(SeriesError.UnexpectedResponse),
                )
            }
        }

        it("answers NoServer when no server is saved") {
            sut(baseUrl = null).inProgress() shouldBe SeriesInProgressResult.NoServer
        }
    }
})
