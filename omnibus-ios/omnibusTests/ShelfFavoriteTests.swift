//  ShelfFavoriteTests.swift
//  The favorite flag on the wire: read when the server sends it, absent from
//  an older one, and sent with every new shelf the create sheet builds.

import Foundation
import Testing

@testable import omnibus

private func decode<T: Decodable>(_ type: T.Type, _ json: String) throws -> T {
    try JSONDecoder().decode(type, from: Data(json.utf8))
}

private func encoded(_ request: CreateShelfRequest) throws -> [String: Any] {
    let data = try JSONEncoder().encode(request)
    return try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
}

private func sheetRequest(kind: ShelfKind = .manual, favorite: Bool) -> CreateShelfRequest {
    CreateShelfSheet.request(
        kind: kind, name: "Reread", description: " ", visibility: .private, matchMode: .all,
        rules: [ShelfRule(field: .tag, op: .is, value: "")], bookUUIDs: ["b1"], favorite: favorite
    )
}

struct ShelfFavoriteTests {
    @Test func shelfListReadsEachShelfsFavoriteFlag() throws {
        let list = try decode(
            ShelfSummaryList.self,
            """
            [{"id":1,"owner_user_id":7,"owner_username":"ana","kind":"manual",
              "name":"Faves","visibility":"private","accent":null,"book_count":5,"favorite":true},
             {"id":2,"owner_user_id":7,"owner_username":"ana","kind":"smart",
              "name":"Later","visibility":"public","accent":null,"book_count":0,"favorite":false}]
            """
        )
        #expect(list.shelves.map(\.favorite) == [true, false])
    }

    @Test @MainActor func anOlderServersShelfDecodesWithNoFlag() throws {
        let shelf = try decode(
            Shelf.self,
            """
            {"id":1,"owner_user_id":7,"owner_username":"ana","kind":"manual","name":"Faves",
             "visibility":"private","accent":null,"rules":[],"book_count":5}
            """
        )
        #expect(shelf.favorite == nil)
        #expect(ShelfDetailView.summary(shelf).favorite == nil)
    }

    @Test @MainActor func shelfDetailCarriesItsFlagIntoTheSummaryTheHeaderReads() throws {
        let shelf = try decode(
            Shelf.self,
            """
            {"id":1,"owner_user_id":7,"owner_username":"ana","kind":"manual","name":"Faves",
             "visibility":"private","accent":null,"rules":[],"book_count":5,"favorite":true}
            """
        )
        #expect(ShelfDetailView.summary(shelf).favorite == true)
    }

    @Test func createRequestSendsFavoriteOnByDefault() throws {
        let request = CreateShelfRequest(kind: .manual, name: "Reread")
        #expect(try encoded(request)["favorite"] as? Bool == true)
    }

    @Test func createSheetSendsTheTogglesState() throws {
        #expect(try encoded(sheetRequest(favorite: true))["favorite"] as? Bool == true)
        #expect(try encoded(sheetRequest(favorite: false))["favorite"] as? Bool == false)
    }

    @Test func createSheetKeepsStartingBooksOnAHandPickedShelfAndRulesOnASmartOne() {
        let manual = sheetRequest(kind: .manual, favorite: true)
        #expect(manual.bookUUIDs == ["b1"])
        #expect(manual.rules.isEmpty)
        #expect(manual.description == nil)

        let smart = sheetRequest(kind: .smart, favorite: true)
        #expect(smart.bookUUIDs.isEmpty)
        #expect(smart.matchMode == .all)
        // The one condition is blank, so nothing is sent.
        #expect(smart.rules.isEmpty)
    }
}
