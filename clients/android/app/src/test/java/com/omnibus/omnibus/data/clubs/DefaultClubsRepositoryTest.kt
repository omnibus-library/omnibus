package com.omnibus.omnibus.data.clubs

import com.omnibus.omnibus.testing.mockAndroidLog
import com.omnibus.omnibus.testing.testOmnibusHttpClient
import com.omnibus.omnibus.testing.unmockAndroidLog
import com.omnibus.omnibus.testing.unreachableUrl
import com.omnibus.omnibus.testing.withScriptedServer
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import kotlinx.coroutines.Dispatchers
import okhttp3.HttpUrl

private const val CLUB = """
    {"id":4,"name":"Tuesday Readers","description":"","visibility":"open","owner":{"user_id":1,"name":"Ada"},
     "member_count":6,"your_role":"member","created_at":100,
     "current_book":{"book":{"id":9,"unique_identifier":"u-9","filename":"a.epub","title":"Dune","formats":null},
                     "started_at":200,"finished_at":null},
     "books_read":3,
     "progress":[{"user_id":1,"state":"reading","percent":42,"last_read_at":300},
                 {"user_id":2,"state":"not_tracked","percent":null,"last_read_at":null}]}
"""

private const val BARE_CLUB = """
    {"id":5,"name":"Quiet","description":"","visibility":"private","owner":{"user_id":1,"name":"Ada"},
     "member_count":1,"your_role":"owner","created_at":100,"current_book":null,"books_read":0,"progress":[]}
"""

class DefaultClubsRepositoryTest : DescribeSpec({

    fun sut(baseUrl: HttpUrl? = null) = DefaultClubsRepository(Dispatchers.Unconfined, testOmnibusHttpClient(baseUrl))

    beforeSpec { mockAndroidLog() }

    afterSpec { unmockAndroidLog() }

    describe("listing the reader's clubs") {

        it("GETs api/clubs and decodes each club's name, members, book and progress") {
            withScriptedServer {
                script.answer(200, "[$CLUB,$BARE_CLUB]")

                val result = sut(url).list()

                val clubs = result.shouldBeInstanceOf<ClubsResult.Success>().clubs
                clubs.map { it.name } shouldBe listOf("Tuesday Readers", "Quiet")
                clubs[0].memberCount shouldBe 6
                clubs[0].currentBook?.uuid shouldBe "u-9"
                clubs[0].progress shouldBe listOf(ClubMember(userId = 1, percent = 42), ClubMember(userId = 2, percent = null))
                clubs[1].currentBook shouldBe null
                nextRequest().let { it.method to it.url.encodedPath } shouldBe ("GET" to "/api/clubs")
            }
        }

        context("when an admin has turned clubs off") {
            // Scenario: home-widgets › Clubs turned off
            it("is Disabled for a 403 whose body is clubs_disabled") {
                withScriptedServer {
                    script.answer(403, "clubs_disabled")

                    sut(url).list() shouldBe ClubsResult.Disabled
                }
            }
        }

        context("when the answer is not that clubs are off") {
            // Scenario: home-widgets › Unknown is not off
            it("fails for any other 403, a 5xx, a 401 or a body that isn't clubs") {
                withScriptedServer {
                    script.answer(403, "forbidden")
                    val forbidden = sut(url).list()
                    script.answer(503, "")
                    val unavailable = sut(url).list()
                    script.answer(401, "")
                    val expired = sut(url).list()
                    script.answer(200, """{"clubs":[]}""")
                    val unexpected = sut(url).list()

                    listOf(forbidden, unavailable, expired, unexpected) shouldBe listOf(
                        ClubsResult.Failure(ClubsError.Http(403)),
                        ClubsResult.Failure(ClubsError.Http(503)),
                        ClubsResult.Failure(ClubsError.SessionExpired),
                        ClubsResult.Failure(ClubsError.UnexpectedResponse),
                    )
                }
            }
        }

        it("fails as unreachable when the server can't be reached") {
            sut(unreachableUrl()).list() shouldBe ClubsResult.Failure(ClubsError.Unreachable)
        }

        it("answers NoServer when no server is saved") {
            sut(baseUrl = null).list() shouldBe ClubsResult.NoServer
        }
    }
})
