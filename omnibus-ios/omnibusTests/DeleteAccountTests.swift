//  DeleteAccountTests.swift
//  Deleting your own account: how long a locked account is told to wait, what
//  a refused delete says under the password field, and when Delete is offered.
//
//  The server answers a lockout with a 429 whose `Retry-After` is the only
//  place the wait lives, so it has to survive the trip into `APIError`.

import Foundation
import Testing

@testable import omnibus

private let accountPath = "/api/auth/account"

private func response(
    status: Int = 429, path: String = accountPath, retryAfter: String?
) throws -> HTTPURLResponse {
    let url = try #require(URL(string: "https://books.example.org\(path)"))
    return try #require(
        HTTPURLResponse(
            url: url, statusCode: status, httpVersion: "HTTP/1.1",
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

@Suite("APIClient.httpFailure")
struct HTTPFailureTests {
    @Test("returns the wait for a 429 with Retry-After on the delete route")
    func returnsTheWaitForA429WithRetryAfterOnTheDeleteRoute() throws {
        let body = Data("Account locked after too many failed password attempts".utf8)
        let error = APIClient.httpFailure(try response(retryAfter: "600"), data: body)
        guard case let .tooManyRequests(wait, message) = error else {
            Issue.record("expected tooManyRequests, got \(error)")
            return
        }
        #expect(wait == 600)
        #expect(message == "Account locked after too many failed password attempts")
    }

    @Test("keeps a 429 with Retry-After on another route as http")
    func keepsA429WithRetryAfterOnAnotherRouteAsHTTP() throws {
        let error = APIClient.httpFailure(
            try response(path: "/api/requests", retryAfter: "30"), data: Data()
        )
        guard case let .http(status, _) = error else {
            Issue.record("expected http, got \(error)")
            return
        }
        #expect(status == 429)
    }

    @Test("keeps a 429 without Retry-After on the delete route as http")
    func keepsA429WithoutRetryAfterOnTheDeleteRouteAsHTTP() throws {
        let error = APIClient.httpFailure(try response(retryAfter: nil), data: Data())
        guard case let .http(status, _) = error else {
            Issue.record("expected http, got \(error)")
            return
        }
        #expect(status == 429)
    }

    @Test("carries the server's text for another status on the delete route")
    func carriesTheServersTextForAnotherStatusOnTheDeleteRoute() throws {
        let body = Data("Cannot remove the last administrator".utf8)
        let error = APIClient.httpFailure(try response(status: 409, retryAfter: nil), data: body)
        guard case let .http(status, message) = error else {
            Issue.record("expected http, got \(error)")
            return
        }
        #expect(status == 409)
        #expect(message == "Cannot remove the last administrator")
    }
}

@Suite("DeleteAccountSheet.canConfirm")
struct CanConfirmTests {
    @Test("waits for a password")
    func waitsForAPassword() {
        #expect(!DeleteAccountSheet.canConfirm(password: "", isDeleting: false))
    }

    @Test("accepts a typed password")
    func acceptsATypedPassword() {
        #expect(DeleteAccountSheet.canConfirm(password: "hunter2", isDeleting: false))
    }

    @Test("waits out a delete already in flight")
    func waitsOutADeleteAlreadyInFlight() {
        #expect(!DeleteAccountSheet.canConfirm(password: "hunter2", isDeleting: true))
    }
}

@Suite("DeleteAccountRefusal.from")
struct DeleteAccountRefusalTests {
    @Test("returns the server message as a password error for a 403")
    func returnsTheServerMessageAsAPasswordErrorForA403() {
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

    @Test("returns the server message as a plain error for the last administrator")
    func returnsTheServerMessageAsAPlainErrorForTheLastAdministrator() {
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
