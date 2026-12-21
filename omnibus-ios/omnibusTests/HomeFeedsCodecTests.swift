//  HomeFeedsCodecTests.swift
//  The wire types Home's widgets read beyond what the app already called:
//  the request counts, the series in progress, and two stats figures.
//
//  Hand-mirrored from Rust, so a mistyped CodingKey decodes to a default and
//  the widget reads zero forever; these pin the keys.

import Foundation
import Testing

@testable import omnibus

private func decode<T: Decodable>(_ type: T.Type, _ json: String) throws -> T {
    try JSONDecoder().decode(type, from: Data(json.utf8))
}

private let summaryJSON = """
    {"range":"week","reading_seconds":600,"listening_seconds":0,"sessions":1,
     "active_days":2,"longest_streak_days":9,"current_streak_days":3,
     "books_finished":1,"books_active":1,"as_of_day":"2026-07-12"
    """

@Suite("Home feeds wire contract")
struct HomeFeedsCodecTests {
    @Test("a request summary decodes every state under its own key")
    func requestSummaryDecodesEveryState() throws {
        // A distinct count per state: equal ones would let a swapped key through.
        let summary = try decode(
            RequestSummary.self,
            """
            {"looking":1,"choose":2,"chosen":3,"on_its_way":4,"ready":5,"stuck":6,"cancelled":7}
            """
        )
        #expect(summary == RequestSummary(
            looking: 1, choose: 2, chosen: 3, onItsWay: 4, ready: 5, stuck: 6, cancelled: 7))
    }

    @Test("the request scopes are the wire values")
    func requestScopeRawValuesAreTheWireValues() {
        #expect(RequestScope.allCases.map(\.rawValue) == ["mine", "everyone"])
    }

    @Test("a series in progress decodes its books, reading state and next book")
    func seriesInProgressDecodesItsBooksReadingAndNextBook() throws {
        let series = try decode(
            SeriesInProgress.self,
            """
            {"id":9,"name":"The Expanse","book_count":2,"hidden_from_home":false,
             "books":[{"id":1,"filename":"a.epub","title":"Leviathan Wakes","unique_identifier":"u-1",
                       "series_index":"1"},
                      {"id":2,"filename":"b.epub","title":"Caliban's War","unique_identifier":"u-2",
                       "series_index":"2"}],
             "reading":[{"book_uuid":"u-1","status":"finished","percent":100},
                        {"book_uuid":"u-2","status":"reading","percent":40,"format":"audio","book_file_id":42,
                         "last_read_at":1790000000}],
             "next_book_uuid":"u-2","last_read_at":1790000000}
            """
        )
        #expect(series.id == 9)
        #expect(series.name == "The Expanse")
        #expect(series.books.map(\.uuid) == ["u-1", "u-2"])
        #expect(series.reading == [
            SeriesBookReading(bookUUID: "u-1", status: "finished", percent: 100),
            SeriesBookReading(bookUUID: "u-2", status: "reading", percent: 40, format: .audio, bookFileID: 42),
        ])
        #expect(series.nextBookUUID == "u-2")
        #expect(series.lastReadAt == 1_790_000_000)
    }

    @Test("a series in progress with no reading array decodes it empty")
    func seriesInProgressWithoutReadingDecodesEmpty() throws {
        let series = try decode(
            SeriesInProgress.self,
            """
            {"id":9,"name":"The Expanse","book_count":0,"books":[],"next_book_uuid":"u-1"}
            """
        )
        #expect(series.reading.isEmpty)
        #expect(series.lastReadAt == nil)
    }

    @Test("a stats summary reads books this year and minutes today")
    func statsSummaryReadsBooksThisYearAndMinutesToday() throws {
        let summary = try decode(
            StatsSummary.self,
            summaryJSON + """
                ,"books_this_year":14,"daily_goals":{"minutes_today":32}}
                """
        )
        #expect(summary.booksThisYear == 14)
        #expect(summary.dailyGoals.minutesToday == 32)
    }

    @Test("a stats summary without them decodes both nil")
    func statsSummaryWithoutThemDecodesNil() throws {
        let summary = try decode(StatsSummary.self, summaryJSON + "}")
        #expect(summary.booksThisYear == nil)
        #expect(summary.dailyGoals.minutesToday == nil)
    }

    @Test("a stats summary keeps both through the replica's encode and decode")
    func statsSummaryKeepsBothThroughAnEncodeAndDecode() throws {
        var summary = StatsSummary()
        summary.booksThisYear = 14
        summary.dailyGoals.minutesToday = 32
        let again = try decode(StatsSummary.self, String(decoding: JSONEncoder().encode(summary), as: UTF8.self))
        #expect(again.booksThisYear == 14)
        #expect(again.dailyGoals.minutesToday == 32)
    }
}
