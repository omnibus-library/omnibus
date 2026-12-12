//  DeleteAccountTests.swift
//  Deleting your own account: how long a locked account is told to wait, and
//  what a refused delete says under the password field.
//
//  The server answers a lockout with a 429 whose `Retry-After` is the only
//  place the wait lives, and `APIClient` used to drop response headers, so the
//  wait has to survive the trip into `APIError`.

import Foundation
import Testing

@testable import omnibus

private func response(retryAfter: String?) throws -> HTTPURLResponse {
    let url = try #require(URL(string: "https://books.example.org/api/auth/account"))
    return try #require(
        HTTPURLResponse(
            url: url, statusCode: 429, httpVersion: "HTTP/1.1",
            headerFields: retryAfter.map { ["Retry-After": $0] }
        )
    )
}

private struct StubFailure: LocalizedError {
    var errorDescription: String? { "Disk is full." }
}

@Suite("APIClient.retryAfter")
struct RetryAfterTests {
    @Test("returns seconds from a numeric header")
    func returnsSecondsFromANumericHeader() throws {
        #expect(APIClient.retryAfter(try response(retryAfter: "600")) == 600)
    }

    @Test(
        "returns nil when the header is missing or not a number",
        arguments: [nil, "", "Wed, 21 Oct 2026 07:28:00 GMT", "soon", "1.5"] as [String?]
    )
    func returnsNilWhenTheHeaderIsMissingOrNotANumber(_ header: String?) throws {
        #expect(APIClient.retryAfter(try response(retryAfter: header)) == nil)
    }
}

@Suite("DeleteAccountRefusal.from")
struct DeleteAccountRefusalTests {
    @Test("shows the server message and marks the password for a 403")
    func showsTheServerMessageAndMarksThePasswordForA403() {
        let refusal = DeleteAccountRefusal.from(
            APIError.http(status: 403, message: "Password is incorrect.")
        )
        #expect(refusal == DeleteAccountRefusal(message: "Password is incorrect.", isPasswordError: true))
    }

    @Test(
        "shows the wait in whole minutes for a locked account",
        arguments: [
            (600, "10 minutes"), (61, "2 minutes"), (60, "1 minute"), (30, "1 minute"), (0, "1 minute"),
        ]
    )
    func showsTheWaitInWholeMinutesForALockedAccount(seconds: Int, wait: String) {
        let refusal = DeleteAccountRefusal.from(
            APIError.tooManyRequests(
                retryAfter: seconds, message: "Account locked after too many failed password attempts"
            )
        )
        let message = "Your account is locked after too many failed password attempts. Try again in \(wait)."
        #expect(refusal == DeleteAccountRefusal(message: message, isPasswordError: false))
    }

    @Test("asks to wait a minute for a 429 without a wait")
    func asksToWaitAMinuteForA429WithoutAWait() {
        let refusal = DeleteAccountRefusal.from(
            APIError.http(status: 429, message: "rate limit exceeded")
        )
        let message = "Too many attempts. Wait a minute and try again."
        #expect(refusal == DeleteAccountRefusal(message: message, isPasswordError: false))
    }

    @Test("shows the server message and leaves the password unmarked for the last administrator")
    func showsTheServerMessageForTheLastAdministrator() {
        let refusal = DeleteAccountRefusal.from(
            APIError.http(status: 409, message: "Cannot remove the last administrator")
        )
        let message = "Cannot remove the last administrator"
        #expect(refusal == DeleteAccountRefusal(message: message, isPasswordError: false))
    }

    @Test("shows nothing once the session is gone")
    func showsNothingOnceTheSessionIsGone() {
        #expect(DeleteAccountRefusal.from(APIError.unauthorized) == nil)
    }

    @Test("shows the error description for any other failure")
    func showsTheErrorDescriptionForAnyOtherFailure() {
        #expect(
            DeleteAccountRefusal.from(APIError.offline)
                == DeleteAccountRefusal(message: "You're offline.", isPasswordError: false)
        )
        #expect(
            DeleteAccountRefusal.from(StubFailure())
                == DeleteAccountRefusal(message: "Disk is full.", isPasswordError: false)
        )
    }
}
