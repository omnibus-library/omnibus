//  ReadRulesTests.swift
//  The Swift port of the server's read-status rules: `derive` against the same
//  table as `db/src/read_status/tests/derive.rs`, a choice per row of the
//  choice table, a delete per case of the reading-log spec, and what a moving
//  position predicts.

import Foundation
import Testing

@testable import omnibus

private func read(
    _ id: Int64?, _ outcome: ReadOutcome, start: Int64? = nil, end: Int64? = nil,
    client: String? = nil, hasReading: Bool? = nil
) -> ReadingAttempt {
    ReadingAttempt(
        serverID: id, clientID: client, startedAt: start, endedAt: end, outcome: outcome,
        hasReading: hasReading
    )
}

@Suite("Read rules: derive")
struct ReadRulesDeriveTests {
    private func derive(_ reads: [ReadingAttempt], _ chosen: (ReadingStatus, Int64)? = nil) -> ReadingStatus {
        ReadRules.derive(reads, chosen: chosen)
    }

    @Test func derivesUnreadWithNoReadsAndNoChoice() {
        #expect(derive([]) == .unread)
    }

    @Test func derivesReadingWhenAReadIsOpen() {
        #expect(derive([read(1, .open)]) == .reading)
    }

    @Test func derivesRereadingWhenAnOpenReadFollowsAFinish() {
        #expect(derive([read(1, .finished, end: 10), read(2, .open)]) == .rereading)
        #expect(derive([read(1, .finished, end: 10), read(2, .dnf, end: 20), read(3, .open)]) == .rereading)
    }

    @Test func derivesTheLatestClosedOutcome() {
        #expect(derive([read(1, .finished, end: 10), read(2, .dnf, end: 20)]) == .dnf)
        #expect(derive([read(1, .dnf, end: 10), read(2, .finished, end: 20)]) == .finished)
    }

    @Test func derivesAChoiceMadeAfterTheLatestClose() {
        #expect(derive([read(1, .finished, end: 10)], (.unread, 20)) == .unread)
        #expect(derive([], (.wantToRead, 5)) == .wantToRead)
    }

    @Test func ignoresAChoiceOlderThanTheLatestClose() {
        #expect(derive([read(1, .finished, end: 20)], (.wantToRead, 10)) == .finished)
    }

    @Test func letsAChoiceWinASameSecondTie() {
        #expect(derive([read(1, .dnf, end: 20)], (.unread, 20)) == .unread)
    }

    @Test func letsAnOpenReadOutrankANewerChoice() {
        #expect(derive([read(1, .open)], (.unread, 99)) == .reading)
    }

    @Test func ordersAnUndatedCloseBeforeDatedOnes() {
        #expect(derive([read(1, .dnf, end: 10), read(2, .finished)]) == .dnf)
        #expect(derive([read(1, .finished)], (.unread, 0)) == .unread)
    }
}

@Suite("Read rules: choices")
struct ReadRulesChooseTests {
    private func choose(
        _ status: ReadingStatus, _ reads: [ReadingAttempt], chosen: (ReadingStatus, Int64)? = nil,
        now: Int64 = 100, handle: String? = "h"
    ) -> (status: ReadingStatus, outcome: ReadRules.Outcome) {
        let outcome = ReadRules.predictChoose(status, reads: reads, chosen: chosen, now: now, handle: handle)
        return (ReadRules.derive(outcome.reads, chosen: outcome.choice), outcome)
    }

    @Test func choosingReadingOnAFinishedBookOpensAReread() {
        let result = choose(.reading, [read(1, .finished, end: 10)])
        #expect(result.status == .rereading)
        #expect(result.outcome.reads.first?.clientID == "h")
        #expect(result.outcome.reads.first?.startedAt == 100)
    }

    @Test func choosingRereadingOnABookNeverFinishedOpensAReading() {
        #expect(choose(.rereading, []).status == .reading)
    }

    @Test func choosingReadingWhileAReadIsOpenAddsNothing() {
        #expect(choose(.reading, [read(1, .open)]).outcome.reads.count == 1)
    }

    @Test func choosingFinishedClosesTheOpenRead() {
        let result = choose(.finished, [read(1, .open, start: 50, hasReading: true)])
        #expect(result.status == .finished)
        #expect(result.outcome.reads.first?.endedAt == 100)
    }

    @Test func choosingFinishedOverAnEmptyRereadRestoresTheEarlierFinish() {
        let earlier = read(1, .finished, end: 10)
        let result = choose(.finished, [read(nil, .open, start: 90, client: "g", hasReading: false), earlier])
        #expect(result.status == .finished)
        #expect(result.outcome.reads.map(\.serverID) == [1])
        #expect(result.outcome.reads.first?.endedAt == 10)
    }

    @Test func finishedThenUnreadThenFinishedKeepsTheFirstFinish() {
        let first = choose(.finished, [], now: 10)
        let unread = choose(.unread, first.outcome.reads, chosen: first.outcome.choice, now: 20)
        #expect(unread.status == .unread)
        let again = choose(.finished, unread.outcome.reads, chosen: unread.outcome.choice, now: 30)
        #expect(again.status == .finished)
        #expect(again.outcome.reads.count == 1)
        #expect(again.outcome.reads.first?.endedAt == 10)
        #expect(again.outcome.chosen == nil)
    }

    @Test func choosingDnfOnABookNeverOpenedRecordsAnUndatedStart() {
        let result = choose(.dnf, [])
        #expect(result.status == .dnf)
        #expect(result.outcome.reads.first?.startedAt == nil)
        #expect(result.outcome.reads.first?.endedAt == 100)
    }

    @Test func choosingDnfClosesAnEmptyOpenReadRatherThanRemovingIt() {
        let result = choose(.dnf, [read(nil, .open, start: 90, hasReading: false)])
        #expect(result.outcome.reads.first?.outcome == .dnf)
    }

    @Test func choosingUnreadOnAReadWithNoReadingLeavesNoRead() {
        let opened = choose(.reading, [])
        let back = choose(.unread, opened.outcome.reads, chosen: opened.outcome.choice)
        #expect(back.outcome.reads.isEmpty)
        #expect(back.status == .unread)
    }

    @Test func choosingUnreadAfterReadingClosesTheReadAsDnf() {
        let result = choose(.unread, [read(1, .open, start: 50)])
        #expect(result.outcome.reads.first?.outcome == .dnf)
        #expect(result.status == .unread)
    }

    @Test func choosingWantToReadKeepsFinishedReads() {
        let result = choose(.wantToRead, [read(1, .finished, end: 10)])
        #expect(result.status == .wantToRead)
        #expect(result.outcome.reads.count == 1)
    }

    @Test func aHandleAReadAlreadyCarriesIsNotWrittenOntoASecond() {
        let result = choose(.finished, [read(1, .dnf, end: 10, client: "h")])
        #expect(result.outcome.reads.count == 2)
        #expect(result.outcome.reads.filter { $0.clientID == "h" }.count == 1)
    }

    @Test func choosingFinishedOverAnEmptyReadWithAFreshHandleNamesTheFinish() {
        let empty = read(nil, .open, start: 5, client: "h1", hasReading: false)
        let fresh = ReadRules.predictChoose(.finished, reads: [empty], chosen: nil, now: 20, handle: "h2")
        #expect(fresh.reads.map(\.outcome) == [.finished])
        #expect(fresh.reads.first?.clientID == "h2")
        // The removed read's own handle is spent on the server, so it never names the finish.
        let spent = ReadRules.predictChoose(.finished, reads: [empty], chosen: nil, now: 20, handle: "h1")
        #expect(spent.reads.first?.clientID == nil)
    }

    @Test func aHandleMovesOnBeforeAWriteThatMayRecordAReadWhileAListedReadCarriesIt() {
        let closed = [read(1, .finished, end: 10, client: "h")]
        let open = [read(1, .open, start: 10, client: "h")]
        for status in [nil] + ReadingStatus.allCases.map(Optional.some) {
            #expect(ReadRules.needsFreshHandle("h", reads: closed, choosing: status), "closed, \(String(describing: status))")
            #expect(!ReadRules.needsFreshHandle("other", reads: closed, choosing: status))
            let leavesOpen = status?.isOpen ?? true
            #expect(ReadRules.needsFreshHandle("h", reads: open, choosing: status) == !leavesOpen, "open, \(String(describing: status))")
        }
        #expect(!ReadRules.needsFreshHandle("h", reads: [], choosing: .reading))
    }
}

@Suite("Read rules: deletes and activity")
struct ReadRulesDeleteTests {
    private func afterDelete(
        _ doomed: ReadingAttempt, _ reads: [ReadingAttempt], chosen: (ReadingStatus, Int64)? = nil
    ) -> ReadingStatus {
        ReadRules.derive(ReadRules.predictDelete(doomed, reads: reads), chosen: chosen)
    }

    @Test func deletingTheOpenRereadReturnsToFinished() {
        let open = read(2, .open)
        #expect(afterDelete(open, [open, read(1, .finished, end: 10)]) == .finished)
    }

    @Test func deletingTheOnlyReadReturnsToUnread() {
        let only = read(1, .finished, end: 10)
        #expect(afterDelete(only, [only]) == .unread)
    }

    @Test func deletingTheOpenReadAfterADnfReturnsToDnf() {
        let open = read(2, .open)
        #expect(afterDelete(open, [open, read(1, .dnf, end: 10)]) == .dnf)
    }

    @Test func deletingFallsBackToAChosenWantToRead() {
        let open = read(1, .open, start: 20)
        #expect(afterDelete(open, [open], chosen: (.wantToRead, 10)) == .wantToRead)
    }

    @Test func startingThenDeletingOfflineLeavesNoReadInTheReplica() {
        let opened = ReadRules.predictChoose(.reading, reads: [], chosen: nil, now: 5, handle: "h")
        let started = try! #require(opened.reads.first)
        #expect(ReadOutbox.deletePath(started) == "/api/reads/client/h")
        let left = ReadRules.predictDelete(started, reads: opened.reads)
        #expect(left.isEmpty)
        #expect(ReadRules.derive(left, chosen: nil) == .unread)
    }

    @Test func numbersCloseUpAfterADelete() {
        let reads = ReadRules.numbered([
            read(1, .finished, start: 1, end: 2), read(2, .dnf, start: 3, end: 4), read(3, .open, start: 5),
        ])
        #expect(reads.map(\.number) == [3, 2, 1])
        let left = ReadRules.predictDelete(reads[1], reads: reads)
        #expect(left.map(\.serverID) == [3, 1])
        #expect(left.map(\.number) == [2, 1])
    }

    @Test func aMovingPositionOpensAReadOnAWantToReadBook() {
        let reads = ReadRules.predictActivity(
            status: .wantToRead, reads: [], chosen: (.wantToRead, 10), moved: true, forward: false,
            now: 20, handle: "h"
        )
        #expect(reads?.first?.isOpen == true)
        #expect(ReadRules.derive(reads ?? [], chosen: (.wantToRead, 10)) == .reading)
    }

    @Test func aMoveOlderThanTheChoiceOpensNothing() {
        #expect(ReadRules.predictActivity(
            status: .unread, reads: [], chosen: (.unread, 30), moved: true, forward: true, now: 20, handle: nil
        ) == nil)
    }

    @Test func noTimeOrMoveAlonePredictsARereadOnAFinishedBook() {
        // Real reading on a finished book needs the server's view of the
        // sitting and the position since the finish; the device predicts nothing.
        for (moved, forward) in [(true, true), (false, true), (true, false)] {
            #expect(ReadRules.predictActivity(
                status: .finished, reads: [read(1, .finished, end: 10)], chosen: nil,
                moved: moved, forward: forward, now: 99, handle: "h"
            ) == nil)
            #expect(ReadRules.predictActivity(
                status: .dnf, reads: [read(1, .dnf, end: 10)], chosen: nil,
                moved: moved, forward: forward, now: 99, handle: "h"
            ) == nil)
        }
    }

    @Test func aForwardMoveMarksTheOpenReadAsReadIn() {
        let opened = ReadRules.predictChoose(.reading, reads: [], chosen: nil, now: 5, handle: "h")
        let marked = ReadRules.predictActivity(
            status: .reading, reads: opened.reads, chosen: nil, moved: true, forward: true, now: 6, handle: "h"
        )
        #expect(marked?.first?.hasReading == true)
        // Read in, Unread now closes it as DNF rather than removing it.
        let back = ReadRules.predictChoose(.unread, reads: marked ?? [], chosen: nil, now: 7, handle: nil)
        #expect(back.reads.first?.outcome == .dnf)
    }

    @Test func aStandInListFollowsTheSummaryRecord() {
        let record = ReadStatusRecord(
            bookUUID: "b", status: .finished, readingStatus: .finished, updatedAt: 1, finishedAt: 10,
            readCount: 1, hasFinishedRead: true
        )
        let reads = ReadRules.synthesized(from: record)
        let reread = ReadRules.predictChoose(.reading, reads: reads, chosen: nil, now: 20, handle: "h")
        #expect(ReadRules.derive(reread.reads, chosen: nil) == .rereading)
    }
}
