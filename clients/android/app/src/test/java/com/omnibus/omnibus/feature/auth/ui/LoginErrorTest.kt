package com.omnibus.omnibus.feature.auth.ui

import com.omnibus.omnibus.feature.auth.LoginStatus
import com.omnibus.omnibus.feature.auth.isFailure
import com.omnibus.omnibus.testing.randomString
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.enum

class LoginErrorTest : DescribeSpec({

    fun sut(
        status: LoginStatus,
        mode: LoginMode = LoginMode.entries.random(),
        serverAddress: String = "http://${randomString()}",
    ) = loginError(status, mode, serverAddress)

    describe("the sign-in form's inline error") {
        // #372 TC-19: re-sign-in shows the normal sign-in messages.
        it("is shown for every failure and for nothing else") {
            checkAll(Exhaustive.enum<LoginStatus>()) { status ->
                if (status.isFailure) sut(status).shouldNotBeNull() else sut(status).shouldBeNull()
            }
        }

        context("when there were too many attempts") {
            it("speaks of signing in on the sign-in form") {
                sut(LoginStatus.TOO_MANY_ATTEMPTS, mode = LoginMode.LOGIN) shouldBe LoginError.TooManySignInAttempts
            }

            it("speaks of registering on the register form") {
                sut(LoginStatus.TOO_MANY_ATTEMPTS, mode = LoginMode.REGISTER) shouldBe LoginError.TooManyRegisterAttempts
            }
        }

        context("when the server can't be reached") {
            it("names the address without its http://") {
                val host = randomString()

                sut(LoginStatus.SERVER_UNREACHABLE, serverAddress = "http://$host") shouldBe LoginError.Unreachable(host)
            }
        }
    }
})
