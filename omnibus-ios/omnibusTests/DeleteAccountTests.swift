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
