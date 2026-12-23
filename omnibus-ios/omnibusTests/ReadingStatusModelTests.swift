//  ReadingStatusModelTests.swift
//  The read-status wire contract: the six statuses from a new server, the
//  legacy three from an older one, a record cached before the upgrade, a token
//  this build doesn't know, and both status fields on the way out.

import Foundation
import Testing

@testable import omnibus

@Suite("Reading status models")
struct ReadingStatusModelTests {
    private let decoder = JSONDecoder()

    @Test("a new server's full status and summary decode")
    func decodesTheFullStatusFromANewServer() throws {
        let json = """
        {"book_uuid":"b","status":"reading","reading_status":"dnf","updated_at":10,
         "stopped_at":9,"read_count":2,"has_finished_read":true,
         "chosen":"want_to_read","chosen_at":3}
        """
        let record = try decoder.decode(ReadStatusRecord.self, from: Data(json.utf8))
        #expect(record.effective == .dnf)
        #expect(record.status == .reading)
        #expect(record.stoppedAt == 9)
        #expect(record.readCount == 2)
        #expect(record.finishedBefore)
        #expect(record.chosen == .wantToRead)
        #expect(record.chosenAt == 3)
    }

    @Test("an older server's legacy status stands in for the full one")
    func fallsBackToLegacyStatusFromAnOlderServer() throws {
        let json = #"{"book_uuid":"b","status":"finished","updated_at":10,"finished_at":8}"#
        let record = try decoder.decode(ReadStatusRecord.self, from: Data(json.utf8))
        #expect(record.readingStatus == nil)
        #expect(record.effective == .finished)
        #expect(record.finishedBefore)
        #expect(record.readCount == nil)
    }

    @Test("a record cached before the upgrade still decodes, and a new one round-trips")
    func decodesACachedRecordWrittenBeforeTheUpgrade() throws {
        // The old struct's encoding: four keys, a null finish.
        let old = #"{"book_uuid":"b","status":"reading","updated_at":5,"finished_at":null}"#
        let record = try decoder.decode(ReadStatusRecord.self, from: Data(old.utf8))
        #expect(record.effective == .reading)

        let full = ReadStatusRecord(
            bookUUID: "b", status: .reading, readingStatus: .rereading, updatedAt: 1, startedAt: 2,
            readCount: 3, hasFinishedRead: true
        )
        let again = try decoder.decode(ReadStatusRecord.self, from: try JSONEncoder().encode(full))
        #expect(again == full)
    }

    @Test("a status token this build doesn't know falls back to the legacy status")
    func unknownStatusTokenFallsBackToLegacy() throws {
        let json = #"{"book_uuid":"b","status":"reading","reading_status":"paused","updated_at":1}"#
        let record = try decoder.decode(ReadStatusRecord.self, from: Data(json.utf8))
        #expect(record.readingStatus == nil)
        #expect(record.effective == .reading)
    }

    @Test("a choice sends both status fields, the handle and the time")
    func setReadStatusSendsBothFields() throws {
        let body = SetReadStatus(bookUUID: "b", readingStatus: .wantToRead, readClientID: "h", at: 42)
        let object = try #require(
            JSONSerialization.jsonObject(with: try JSONEncoder().encode(body)) as? [String: Any]
        )
        #expect(object["status"] as? String == "unread")
        #expect(object["reading_status"] as? String == "want_to_read")
        #expect(object["read_client_id"] as? String == "h")
        #expect(object["at"] as? Int == 42)
    }

    @Test("every status maps down to the legacy three the server's way")
    func legacyMapping() {
        let expected: [ReadingStatus: ReadStatus] = [
            .unread: .unread, .wantToRead: .unread, .reading: .reading,
            .rereading: .reading, .dnf: .reading, .finished: .finished,
        ]
        for status in ReadingStatus.allCases { #expect(status.legacy == expected[status]) }
        #expect(ReadingStatus.dnf.accessibilityLabel == "Did not finish")
        #expect(ReadingStatus.allCases.map(\.label)
            == ["Unread", "Want to read", "Reading", "Rereading", "Finished", "DNF"])
    }

    @Test("a read decodes, and an outcome this build doesn't know reads as DNF")
    func readingAttemptDecodes() throws {
        let json = """
        [{"id":7,"client_id":"h","number":2,"started_at":1,"outcome":"open","seconds":60,"origin":"ios"},
         {"id":6,"number":1,"ended_at":5,"outcome":"abandoned","seconds":0,"origin":"kobo"}]
        """
        let reads = try decoder.decode([ReadingAttempt].self, from: Data(json.utf8))
        #expect(reads[0].serverID == 7)
        #expect(reads[0].isOpen)
        #expect(reads[0].hasReading == nil)
        #expect(reads[1].outcome == .dnf)
    }

    @Test("a stats summary without DNF reads decodes them as none")
    func statsSummaryWithoutDnfReads() throws {
        let summary = try decoder.decode(StatsSummary.self, from: Data("{}".utf8))
        #expect(summary.dnfReads.isEmpty)
        let json = #"{"dnf_reads":[{"book_uuid":"b","title":"T","ended_at":9,"furthest_percent":34}]}"#
        let withReads = try decoder.decode(StatsSummary.self, from: Data(json.utf8))
        #expect(withReads.dnfReads.map(\.label) == ["DNF at 34%"])
        #expect(DnfRead(bookUUID: "b", title: "T", endedAt: 1).label == "DNF")
    }
}
