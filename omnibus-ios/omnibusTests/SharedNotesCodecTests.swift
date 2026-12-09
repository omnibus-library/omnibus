//  SharedNotesCodecTests.swift
//  The shared-note wire contract with `omnibus_shared::shared_notes` and the
//  audience fields `omnibus_shared::highlight` grew, decoded from JSON literals
//  shaped like the Rust types' serde output. Pins every key and every audience
//  each way, and that a replica written before the new keys still decodes.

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

private let noteJSON = """
    {"id":12,"book_uuid":"u-p","author":{"user_id":2,"name":"Maya Lin","has_avatar":true},
     "by_assistant":true,"audience":"club","club":{"id":7,"name":"Sunday Readers"},
     "color":"blue","text":"The Beauty of the House","note":"**Yes.**","note_html":"<p><strong>Yes.</strong></p>",
     "spine_index":3,"chapter_title":"Part One","book_position_bp":4501,"created_at":1792000000}
    """

struct SharedNotesCodecTests {
    @Test func sharedNoteDecodesEveryKey() throws {
        let note = try decode(SharedNote.self, noteJSON)
        #expect(note.id == 12)
        #expect(note.bookUUID == "u-p")
        #expect(note.author == ClubPerson(userId: 2, name: "Maya Lin", hasAvatar: true))
        #expect(note.byAssistant)
        #expect(note.audience == .club)
        #expect(note.club == NoteClub(id: 7, name: "Sunday Readers"))
        #expect(note.color == .blue)
        #expect(note.text == "The Beauty of the House")
        #expect(note.note == "**Yes.**")
        #expect(note.noteHtml == "<p><strong>Yes.</strong></p>")
        #expect(note.spineIndex == 3)
        #expect(note.chapterTitle == "Part One")
        #expect(note.bookPositionBp == 4501)
        #expect(note.createdAt == 1_792_000_000)
    }

    @Test func sharedNoteDecodesAnEveryoneNoteWithNoClubTextOrPlace() throws {
        let note = try decode(
            SharedNote.self,
            """
            {"id":1,"book_uuid":"u","author":{"user_id":3,"name":"J","has_avatar":false},
             "by_assistant":false,"audience":"everyone","club":null,"color":"amber","text":null,
             "note":null,"note_html":null,"spine_index":null,"chapter_title":null,
             "book_position_bp":10000,"created_at":1}
            """
        )
        #expect(note.audience == .everyone)
        #expect(note.club == nil)
        #expect(note.text == nil)
        #expect(note.spineIndex == nil)
        #expect(note.bookPositionBp == 10_000)
    }

    @Test func sharedNotesDecodesTheNotesAndTheLockedCount() throws {
        let notes = try decode(SharedNotes.self, #"{"notes":[\#(noteJSON)],"locked_count":4}"#)
        #expect(notes.notes.map(\.id) == [12])
        #expect(notes.lockedCount == 4)
    }

    @Test func noteAudienceDecodesAndEncodesEveryCase() throws {
        for (wire, audience) in [("private", NoteAudience.private), ("club", .club), ("everyone", .everyone)] {
            #expect(try decode(NoteAudience.self, "\"\(wire)\"") == audience)
            #expect(String(decoding: try JSONEncoder().encode(audience), as: UTF8.self) == "\"\(wire)\"")
        }
        #expect(NoteAudience.allCases.count == 3)
    }

    @Test func setAudienceEncodesItsClubUnderClubId() throws {
        let object = try encodedObject(SetAudience.club(7))
        #expect(object["audience"] as? String == "club")
        #expect((object["club_id"] as? NSNumber)?.int64Value == 7)
        #expect(try encodedObject(SetAudience.everyone)["audience"] as? String == "everyone")
        #expect(try decode(SetAudience.self, #"{"audience":"private"}"#) == .onlyMe)
    }

    @Test func bulkSetAudienceEncodesTheIdsAndTheAudience() throws {
        let object = try encodedObject(BulkSetAudience(highlightIds: [3, 4], target: .club(9)))
        #expect((object["highlight_ids"] as? [NSNumber])?.map(\.int64Value) == [3, 4])
        #expect(object["audience"] as? String == "club")
        #expect((object["club_id"] as? NSNumber)?.int64Value == 9)
    }

    @Test func highlightDecodesItsAudienceChapterAndAssistantMark() throws {
        let highlight = try decode(
            Highlight.self,
            """
            {"id":5,"book_uuid":"u","epub_cfi_range":"epubcfi(/6/4!/4/2,/1:0,/1:9)","color":"rose",
             "note":null,"text":"x","client_id":"c","created_at":2,"spine_index":1,
             "chapter_title":"Part Two","percent_through_book":12.5,"audience":"club",
             "audience_club_id":7,"by_assistant":true}
            """
        )
        #expect(highlight.audience == .club)
        #expect(highlight.audienceClubId == 7)
        #expect(highlight.byAssistant)
        #expect(highlight.spineIndex == 1)
        #expect(highlight.chapterTitle == "Part Two")
        #expect(highlight.audienceTarget == .club(7))
    }

    @Test func highlightWithoutTheNewKeysReadsAsPrivateAndYours() throws {
        // A replica written before shared notes has none of these keys.
        let highlight = try decode(
            Highlight.self,
            #"{"id":5,"book_uuid":"u","epub_cfi_range":null,"color":"amber","note":null,"text":null,"created_at":2}"#
        )
        #expect(highlight.audience == .private)
        #expect(highlight.audienceClubId == nil)
        #expect(!highlight.byAssistant)
        #expect(highlight.audienceTarget == .onlyMe)
    }

    @Test func highlightRoundTripsThroughTheReplica() throws {
        var highlight = Highlight(
            id: 5, bookUUID: "u", epubCFIRange: nil, color: .green, note: nil, text: "t",
            clientID: "c", createdAt: 2
        )
        highlight.audience = .everyone
        highlight.byAssistant = true
        let back = try JSONDecoder().decode(Highlight.self, from: JSONEncoder().encode(highlight))
        #expect(back == highlight)
    }

    @Test func createHighlightSendsAClubAudienceAndLeavesOnlyMeOut() throws {
        let shared = CreateHighlight(
            bookUUID: "u", epubCFIRange: "epubcfi(/6/4)", color: .amber, text: nil, audience: .club(7)
        )
        let audience = try #require(try encodedObject(shared)["audience"] as? [String: Any])
        #expect(audience["audience"] as? String == "club")
        #expect((audience["club_id"] as? NSNumber)?.int64Value == 7)

        let mine = CreateHighlight(
            bookUUID: "u", epubCFIRange: "epubcfi(/6/4)", color: .amber, text: nil, audience: .onlyMe
        )
        #expect(try encodedObject(mine)["audience"] == nil)
    }
}
