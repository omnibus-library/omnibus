//  ClubsCodecTests.swift
//  The club routes' wire contract with `omnibus_shared::clubs`, decoded from JSON
//  literals shaped like the Rust types' serde output, so drift fails here rather
//  than as a blank Clubs screen. Pins every key, both flattened types, and every
//  enum case each way.

import Foundation
import Testing

@testable import omnibus

private func decode<T: Decodable>(_ type: T.Type, _ json: String) throws -> T {
    try JSONDecoder().decode(type, from: Data(json.utf8))
}

private func encodedObject(_ value: some Encodable) throws -> [String: Any] {
    let data = try JSONEncoder().encode(value)
    return try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])
}

private let summaryJSON = """
    "id":7,"name":"Sunday Readers","description":"One book a month.","visibility":"private",
    "owner":{"user_id":1,"name":"Ada","has_avatar":true},"member_count":3,"your_role":"owner",
    "created_at":1790000000,
    "current_book":{"book":{"id":4,"filename":"p.epub","title":"Piranesi","unique_identifier":"u-p",
      "creators":[{"name":"Susanna Clarke"}],"formats":["EPUB"],"book_files":[]},
      "started_at":1791000000,"finished_at":null},
    "books_read":2,
    "progress":[{"user_id":1,"state":"reading","percent":62,"last_read_at":1792000000},
                {"user_id":2,"state":"not_tracked","percent":null,"last_read_at":null}]
    """

struct ClubsCodecTests {
    @Test func clubSummaryDecodesEveryKey() throws {
        let summary = try decode(ClubSummary.self, "{\(summaryJSON)}")
        #expect(summary.id == 7)
        #expect(summary.name == "Sunday Readers")
        #expect(summary.description == "One book a month.")
        #expect(summary.visibility == .private)
        #expect(summary.owner == ClubPerson(userId: 1, name: "Ada", hasAvatar: true))
        #expect(summary.memberCount == 3)
        #expect(summary.yourRole == .owner)
        #expect(summary.createdAt == 1_790_000_000)
        #expect(summary.currentBook?.book.uuid == "u-p")
        #expect(summary.currentBook?.book.bookFiles.isEmpty == true)
        #expect(summary.currentBook?.startedAt == 1_791_000_000)
        #expect(summary.currentBook?.finishedAt == nil)
        #expect(summary.booksRead == 2)
        #expect(summary.progress == [
            ClubMemberProgress(userId: 1, state: .reading, percent: 62, lastReadAt: 1_792_000_000),
            ClubMemberProgress(userId: 2, state: .notTracked, percent: nil, lastReadAt: nil),
        ])
    }

    @Test func clubSummaryDecodesNoCurrentBookBetweenBooks() throws {
        let summary = try decode(
            ClubSummary.self,
            """
            {"id":1,"name":"N","description":"","visibility":"open",
             "owner":{"user_id":1,"name":"Ada","has_avatar":false},"member_count":1,
             "your_role":"none","created_at":1,"current_book":null,"books_read":0,"progress":[]}
            """
        )
        #expect(summary.currentBook == nil)
        #expect(summary.yourRole == .outsider)
        #expect(summary.visibility == .open)
    }

    @Test func clubDecodesTheFlattenedSummaryBesideMembersInvitationsAndBooks() throws {
        let club = try decode(
            Club.self,
            """
            {\(summaryJSON),
             "members":[{"user_id":1,"name":"Ada","has_avatar":true,"is_owner":true,"joined_at":10},
                        {"user_id":2,"name":"Ben","has_avatar":false,"is_owner":false,"joined_at":20}],
             "invitations":[{"user_id":3,"name":"Cy","has_avatar":false,"invited_by":1,"invited_at":30},
                            {"user_id":4,"name":"Di","has_avatar":true,"invited_by":null,"invited_at":40}],
             "past_books":[{"book":{"id":5,"filename":"d.epub","title":"Dune","unique_identifier":"u-d"},
                            "started_at":100,"finished_at":200}],
             "up_next":[{"book":{"id":6,"filename":"b.epub","title":"Babel","unique_identifier":"u-b"},
                         "suggested_by":{"user_id":2,"name":"Ben","has_avatar":false}},
                        {"book":{"id":8,"filename":"h.epub","title":"Hyperion","unique_identifier":"u-h"},
                         "suggested_by":null}]}
            """
        )
        #expect(club.id == 7)
        #expect(club.summary.name == "Sunday Readers")
        #expect(club.members == [
            ClubMember(person: ClubPerson(userId: 1, name: "Ada", hasAvatar: true), isOwner: true, joinedAt: 10),
            ClubMember(person: ClubPerson(userId: 2, name: "Ben", hasAvatar: false), isOwner: false, joinedAt: 20),
        ])
        #expect(club.invitations == [
            ClubPendingInvitation(person: ClubPerson(userId: 3, name: "Cy", hasAvatar: false), invitedBy: 1, invitedAt: 30),
            ClubPendingInvitation(person: ClubPerson(userId: 4, name: "Di", hasAvatar: true), invitedBy: nil, invitedAt: 40),
        ])
        #expect(club.pastBooks.map(\.book.uuid) == ["u-d"])
        #expect(club.pastBooks.first?.finishedAt == 200)
        #expect(club.upNext.map(\.id) == ["u-b", "u-h"])
        #expect(club.upNext.first?.suggestedBy?.name == "Ben")
        #expect(club.upNext.last?.suggestedBy == nil)
    }

    @Test func clubRoundTripsThroughItsOwnEncoding() throws {
        let club = try decode(
            Club.self,
            """
            {\(summaryJSON),
             "members":[{"user_id":1,"name":"Ada","has_avatar":true,"is_owner":true,"joined_at":10}],
             "invitations":[],"past_books":[],"up_next":[]}
            """
        )
        let object = try encodedObject(club)
        // Flattened: the summary's and the member's keys sit at their parents' level.
        #expect(object["your_role"] as? String == "owner")
        let member = try #require((object["members"] as? [[String: Any]])?.first)
        #expect(member["user_id"] as? Int == 1)
        #expect(member["is_owner"] as? Bool == true)
        let again = try JSONDecoder().decode(Club.self, from: JSONEncoder().encode(club))
        #expect(again == club)
    }

    @Test func clubInvitationDecodesItsClubInviterAndTime() throws {
        let invitation = try decode(
            ClubInvitation.self,
            """
            {"club":{\(summaryJSON)},"invited_by":{"user_id":9,"name":"Theo","has_avatar":false},
             "invited_at":1793000000}
            """
        )
        #expect(invitation.id == 7)
        #expect(invitation.invitedBy?.name == "Theo")
        #expect(invitation.invitedAt == 1_793_000_000)
    }

    @Test func clubInvitationDecodesAGoneInviterAsNil() throws {
        let invitation = try decode(
            ClubInvitation.self,
            "{\"club\":{\(summaryJSON)},\"invited_by\":null,\"invited_at\":1}"
        )
        #expect(invitation.invitedBy == nil)
    }

    // MARK: - Enums, every case each way

    @Test(arguments: [
        (ClubVisibility.open, "open"), (.private, "private"),
    ])
    func visibilityMatchesItsWireToken(_ value: ClubVisibility, _ wire: String) throws {
        #expect(value.rawValue == wire)
        #expect(try decode(ClubVisibility.self, "\"\(wire)\"") == value)
    }

    @Test func visibilityCoversEveryWireToken() {
        #expect(Set(ClubVisibility.allCases.map(\.rawValue)) == ["open", "private"])
    }

    @Test(arguments: [
        (ClubRole.owner, "owner"), (.member, "member"), (.invitee, "invitee"),
        (.admin, "admin"), (.outsider, "none"),
    ])
    func roleMatchesItsWireToken(_ value: ClubRole, _ wire: String) throws {
        #expect(value.rawValue == wire)
        #expect(try decode(ClubRole.self, "\"\(wire)\"") == value)
    }

    @Test func roleCoversEveryWireToken() {
        #expect(Set(ClubRole.allCases.map(\.rawValue)) == ["owner", "member", "invitee", "admin", "none"])
    }

    @Test(arguments: [
        (ClubReadingState.reading, "reading"), (.finished, "finished"), (.notTracked, "not_tracked"),
    ])
    func readingStateMatchesItsWireToken(_ value: ClubReadingState, _ wire: String) throws {
        #expect(value.rawValue == wire)
        #expect(try decode(ClubReadingState.self, "\"\(wire)\"") == value)
    }

    @Test func readingStateCoversEveryWireToken() {
        #expect(Set(ClubReadingState.allCases.map(\.rawValue)) == ["reading", "finished", "not_tracked"])
    }

    // MARK: - Request bodies

    @Test func createRequestCarriesNameDescriptionAndVisibility() throws {
        let object = try encodedObject(
            CreateClubRequest(name: "Long Books", description: "One long book.", visibility: .open)
        )
        #expect(object["name"] as? String == "Long Books")
        #expect(object["description"] as? String == "One long book.")
        #expect(object["visibility"] as? String == "open")
    }

    @Test func updateRequestSendsOnlyTheFieldsThatChange() throws {
        let object = try encodedObject(UpdateClubRequest(name: nil, description: "", visibility: .private))
        #expect(object["name"] == nil)
        #expect(object["description"] as? String == "")
        #expect(object["visibility"] as? String == "private")
    }

    @Test func userBookReorderAndAnswerBodiesUseTheServersKeys() throws {
        #expect(try encodedObject(ClubUserRequest(userId: 3))["user_id"] as? Int == 3)
        #expect(try encodedObject(ClubBookRequest(bookUUID: "u-b"))["book_uuid"] as? String == "u-b")
        #expect(
            try encodedObject(ReorderSuggestionsRequest(bookUUIDs: ["a", "b"]))["book_uuids"] as? [String]
                == ["a", "b"]
        )
        #expect(try encodedObject(ClubInvitationAnswer(accept: false))["accept"] as? Bool == false)
    }
}
