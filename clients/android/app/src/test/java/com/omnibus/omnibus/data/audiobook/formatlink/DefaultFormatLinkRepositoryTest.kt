package com.omnibus.omnibus.data.audiobook.formatlink

import com.omnibus.omnibus.testing.dropped
import com.omnibus.omnibus.testing.mockAndroidLog
import com.omnibus.omnibus.testing.randomBoolean
import com.omnibus.omnibus.testing.randomLong
import com.omnibus.omnibus.testing.randomString
import com.omnibus.omnibus.testing.reply
import com.omnibus.omnibus.testing.testOmnibusHttpClient
import com.omnibus.omnibus.testing.unmockAndroidLog
import com.omnibus.omnibus.testing.unreachableUrl
import com.omnibus.omnibus.testing.withMockServer
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultFormatLinkRepositoryTest : DescribeSpec({

    beforeSpec { mockAndroidLog() }
    afterSpec { unmockAndroidLog() }

    fun sut(baseUrl: HttpUrl?, ioDispatcher: CoroutineDispatcher = Dispatchers.Unconfined) = DefaultFormatLinkRepository(
        ioDispatcher = ioDispatcher,
        omnibusHttpClient = testOmnibusHttpClient(baseUrl),
        applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
    )

    /** Every call, as the error it came back with, or null for a success. */
    val calls: Map<String, suspend (FormatLinkRepository, String) -> FormatLinkError?> = mapOf(
        "reading" to { repo, uuid -> (repo.getAlignment(uuid) as? BookAlignmentResult.Failed)?.error },
        "confirming" to { repo, uuid ->
            (repo.confirmLink(uuid, LinkChoice.Sequence) as? FormatLinkWriteResult.Failed)?.error
        },
        "unlinking" to { repo, uuid -> (repo.unlink(uuid) as? FormatLinkWriteResult.Failed)?.error },
        "setting follow" to { repo, uuid -> (repo.setFollow(uuid, true) as? FormatLinkWriteResult.Failed)?.error },
    )

    describe("reading the alignment") {
        it("asks for the book's alignment and reads every part of it") {
            val uuid = randomString()
            withMockServer(reply(200, FULL_ALIGNMENT)) { server ->
                sut(server.url("/")).getAlignment(uuid) shouldBe BookAlignmentResult.Success(
                    BookAlignment(
                        ebookChapterStarts = listOf(0.0, 0.5),
                        audioFiles = listOf(
                            AlignedAudioFile(7, "Dune (Full Cast).m4b", 71_040.0, listOf(0.0, 1800.5)),
                            AlignedAudioFile(8, "Dune.m4b", 75_720.0, emptyList()),
                        ),
                        anchorPairs = listOf(AnchorPair(0.2, 0.3), AnchorPair(0.6, 0.7)),
                        match = ChapterMatch(22, 24, bySyncPoints = false),
                        audioChapterMarks = 26,
                        readingPercent = 38,
                        listening = ListeningPlace(7, 11_820.0),
                        link = FormatLink(LinkChoice.Narration(7), stale = false, follow = true, syncPoints = 3),
                    ),
                )
                val request = server.takeRequest()
                request.method shouldBe "GET"
                request.url.encodedPath shouldBe "/api/books/$uuid/alignment"
            }
        }

        it("reads a book with no link, no measured ebook and no places") {
            withMockServer(reply(200, """{"audio_files":[]}""")) { server ->
                sut(server.url("/")).getAlignment(randomString()) shouldBe
                    BookAlignmentResult.Success(BookAlignment(null, emptyList(), emptyList(), null, 0, null, null, null))
            }
        }

        it("takes sync points as the anchor when the server says so") {
            withMockServer(
                reply(
                    200,
                    """{"audio_files":[],"anchor_match":{"matched":0,"ebook_chapters":24,"confidence":"user_anchored"}}""",
                ),
            ) { server ->
                val result = sut(server.url("/")).getAlignment(randomString())
                result.shouldBeInstanceOf<BookAlignmentResult.Success>().alignment.match shouldBe
                    ChapterMatch(0, 24, bySyncPoints = true)
            }
        }

        it("reads a mode and a confidence it does not know") {
            withMockServer(
                reply(
                    200,
                    """{"audio_files":[],"anchor_match":{"matched":1,"ebook_chapters":2,"confidence":"psychic"},
                        "link":{"mode":"shuffled","stale":false,"confirmed_at":1}}""",
                ),
            ) { server ->
                val alignment = sut(server.url("/")).getAlignment(randomString())
                    .shouldBeInstanceOf<BookAlignmentResult.Success>().alignment
                alignment.link?.choice shouldBe LinkChoice.Sequence
                alignment.match shouldBe ChapterMatch(1, 2, bySyncPoints = false)
            }
        }

        it("reports a body it cannot read as unexpected") {
            withMockServer(reply(200, "<html>")) { server ->
                sut(server.url("/")).getAlignment(randomString()) shouldBe
                    BookAlignmentResult.Failed(FormatLinkError.UnexpectedResponse)
            }
        }
    }

    describe("changing the link") {
        it("confirms a sequence without naming a file") {
            val uuid = randomString()
            withMockServer(reply(204)) { server ->
                sut(server.url("/")).confirmLink(uuid, LinkChoice.Sequence) shouldBe FormatLinkWriteResult.Saved

                val request = server.takeRequest()
                request.method shouldBe "POST"
                request.url.encodedPath shouldBe "/api/books/$uuid/cross-format-link"
                Json.parseToJsonElement(request.body!!.utf8()) shouldBe
                    Json.parseToJsonElement("""{"book_uuid":"$uuid","mode":"sequence"}""")
            }
        }

        it("confirms a narration with its file") {
            val uuid = randomString()
            val fileId = randomLong()
            withMockServer(reply(204)) { server ->
                sut(server.url("/")).confirmLink(uuid, LinkChoice.Narration(fileId))

                Json.parseToJsonElement(server.takeRequest().body!!.utf8()) shouldBe Json.parseToJsonElement(
                    """{"book_uuid":"$uuid","mode":"narrations","primary_book_file_id":$fileId}""",
                )
            }
        }

        it("unlinks with a delete") {
            val uuid = randomString()
            withMockServer(reply(204)) { server ->
                sut(server.url("/")).unlink(uuid) shouldBe FormatLinkWriteResult.Saved

                val request = server.takeRequest()
                request.method shouldBe "DELETE"
                request.url.encodedPath shouldBe "/api/books/$uuid/cross-format-link"
            }
        }

        it("posts the follow setting") {
            val uuid = randomString()
            val enabled = randomBoolean()
            withMockServer(reply(204)) { server ->
                sut(server.url("/")).setFollow(uuid, enabled) shouldBe FormatLinkWriteResult.Saved

                val request = server.takeRequest()
                request.method shouldBe "POST"
                request.url.encodedPath shouldBe "/api/books/$uuid/cross-format-follow"
                Json.parseToJsonElement(request.body!!.utf8()) shouldBe Json.parseToJsonElement("""{"enabled":$enabled}""")
            }
        }

        // The request waits on the scheduler, so it can only reach the server after the cancel.
        it("still sends a change whose caller was cancelled first") {
            val scheduler = TestCoroutineScheduler()
            withMockServer(reply(204)) { server ->
                val repository = sut(server.url("/"), StandardTestDispatcher(scheduler))
                val caller = CoroutineScope(Dispatchers.Unconfined).launch { repository.unlink(randomString()) }

                caller.cancel()
                scheduler.runCurrent()

                server.requestCount shouldBe 1
            }
        }
    }

    calls.forEach { (name, call) ->
        describe("$name when it can't be done") {
            it("reports a typed error for each status, and asks once") {
                checkAll(
                    Exhaustive.of(
                        400 to FormatLinkError.Rejected,
                        401 to FormatLinkError.SessionExpired,
                        404 to FormatLinkError.BookNotFound,
                        409 to FormatLinkError.Conflict,
                        422 to FormatLinkError.Rejected,
                        418 to FormatLinkError.Http(418),
                        500 to FormatLinkError.Http(500),
                        503 to FormatLinkError.Http(503),
                    ),
                ) { (code, error) ->
                    withMockServer(reply(code), reply(200)) { server ->
                        call(sut(server.url("/")), randomString()) shouldBe error
                        server.requestCount shouldBe 1
                    }
                }
            }

            it("reports a server that can't be reached, or drops the connection") {
                call(sut(unreachableUrl()), randomString()) shouldBe FormatLinkError.Unreachable
                withMockServer(dropped()) { server ->
                    call(sut(server.url("/")), randomString()) shouldBe FormatLinkError.Unreachable
                }
            }

            it("reports that no server is saved") {
                call(sut(null), randomString()) shouldBe FormatLinkError.NoServer
            }

            it("asks nothing for a blank uuid") {
                withMockServer { server ->
                    call(sut(server.url("/")), " ") shouldBe FormatLinkError.BookNotFound
                    server.requestCount shouldBe 0
                }
            }
        }
    }
})

private const val FULL_ALIGNMENT = """{
  "link":{"mode":"narrations","primary_book_file_id":7,"stale":false,"confirmed_at":1760000000,"follow":true,"user_anchors":3},
  "anchor_match":{"matched":22,"ebook_chapters":24,"confidence":"anchored"},
  "ebook":{"total_chars":900,"chapters":[
    {"title":"One","percent":0.0,"spine_index":1},{"title":"Two","percent":50.0,"spine_index":2}]},
  "audio_files":[
    {"book_file_id":7,"label":"Frank Herbert/Dune/Dune (Full Cast).m4b","duration_seconds":71040.0,"chapter_starts":[0.0,1800.5]},
    {"book_file_id":8,"label":"Dune.m4b","duration_seconds":75720.0,"chapter_starts":[]}],
  "reading":{"percent":38,"client_updated_at":1},
  "listening":{"book_file_id":7,"seconds":11820.0,"client_updated_at":2},
  "anchor_pairs":[[0.2,0.3],[0.6,0.7]],
  "audio_chapter_marks":26
}"""
