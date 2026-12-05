//  ShelvesCodecTests.swift
//  The shelf list's wire contract with `omnibus_shared::shelves`, decoded from
//  JSON literals so a server that sends a kind this app can't read costs only
//  that shelf.

import Foundation
import Testing

@testable import omnibus

private func decode<T: Decodable>(_ type: T.Type, _ json: String) throws -> T {
    try JSONDecoder().decode(type, from: Data(json.utf8))
}

struct ShelvesCodecTests {
    @Test func shelfListDropsAShelfOfAKindThisAppCannotRead() throws {
        let list = try decode(
            ShelfSummaryList.self,
            """
            [{"id":1,"owner_user_id":7,"owner_username":"ana","kind":"wishlist",
              "name":"ana's Wishlist","visibility":"public","accent":null,"book_count":3},
             {"id":2,"owner_user_id":7,"owner_username":"ana","kind":"manual",
              "name":"Faves","visibility":"private","accent":null,"book_count":5}]
            """
        )
        #expect(list.shelves.map(\.id) == [2])
        #expect(list.shelves.map(\.name) == ["Faves"])
    }
}
