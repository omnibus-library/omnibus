package com.omnibus.omnibus.feature.libraries.deleteaccount

import com.omnibus.omnibus.R
import com.omnibus.omnibus.testing.randomString
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.collection
import io.kotest.property.exhaustive.of

class DeleteAccountStateTest : DescribeSpec({

    describe("the Delete account button") {
        context("when the password field is empty") {
            // Scenario: account-deletion › Button waits for a password
            it("is disabled") {
                DeleteAccountState.Confirming(password = "").canDelete shouldBe false
            }
        }

        context("when a password is entered") {
            it("is enabled") {
                DeleteAccountState.Confirming(password = randomString()).canDelete shouldBe true
            }
        }

        context("while the account is being deleted") {
            it("is disabled") {
                DeleteAccountState.Deleting(password = randomString()).canDelete shouldBe false
            }
        }
    }

    describe("the minutes to wait after a lock") {
        it("rounds the seconds up to whole minutes") {
            val cases = listOf(60L to 1, 61L to 2, 120L to 2, 600L to 10, 601L to 11)
            checkAll(Exhaustive.collection(cases)) { (seconds, minutes) ->
                lockedMinutes(seconds) shouldBe minutes
            }
        }

        it("reads one minute for a wait of a second or none") {
            checkAll(Exhaustive.of(0L, 1L)) { seconds ->
                lockedMinutes(seconds) shouldBe 1
            }
        }

        it("caps a wait too long to count at the largest number of minutes") {
            lockedMinutes(Long.MAX_VALUE) shouldBe Int.MAX_VALUE
        }
    }

    describe("the copy of a refusal") {
        it("picks the string for each refusal that has no count") {
            val host = randomString()
            val cases = listOf(
                DeleteAccountError.IncorrectPassword to DeleteAccountText.Plain(R.string.libraries_delete_account_incorrect_password),
                DeleteAccountError.TooManyAttempts to DeleteAccountText.Plain(R.string.login_error_too_many_register_attempts),
                DeleteAccountError.LastAdmin to DeleteAccountText.Plain(R.string.libraries_delete_account_last_admin),
                DeleteAccountError.ServerError to DeleteAccountText.Plain(R.string.login_error_server),
            )
            checkAll(Exhaustive.collection(cases)) { (error, text) ->
                error.text(host) shouldBe text
            }
        }

        it("picks the plural for a lock, counted by its minutes") {
            val host = randomString()

            DeleteAccountError.Locked(minutes = 10).text(host) shouldBe
                DeleteAccountText.Count(R.plurals.libraries_delete_account_locked, 10)
        }

        context("when the server can't be reached") {
            it("names the host") {
                val host = randomString()

                DeleteAccountError.Unreachable.text(host) shouldBe
                    DeleteAccountText.Plain(R.string.login_error_unreachable, host)
            }
        }
    }
})
