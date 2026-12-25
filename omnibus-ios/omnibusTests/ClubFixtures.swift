//  ClubFixtures.swift
//  Club values and a `ClubsAPI` fake shared by the club model and flow tests.

import Foundation

@testable import omnibus

/// A `ClubsAPI` whose every call fails unless the test gives it an answer.
func fakeClubsAPI(
    myClubs: @escaping @Sendable () async throws -> [ClubSummary] = { throw FakeFailure() },
    browse: @escaping @Sendable () async throws -> [ClubSummary] = { [] },
    invitations: @escaping @Sendable () async throws -> [ClubInvitation] = { [] },
    answer: @escaping @Sendable (Int64, Bool) async throws -> Void = { _, _ in throw FakeFailure() },
    create: @escaping @Sendable (CreateClubRequest) async throws -> Club = { _ in throw FakeFailure() },
    club: @escaping @Sendable (Int64) async throws -> Club = { _ in throw FakeFailure() },
    update: @escaping @Sendable (Int64, UpdateClubRequest) async throws -> Club = { _, _ in throw FakeFailure() },
    delete: @escaping @Sendable (Int64) async throws -> Void = { _ in throw FakeFailure() },
    join: @escaping @Sendable (Int64) async throws -> Void = { _ in throw FakeFailure() },
    leave: @escaping @Sendable (Int64) async throws -> Void = { _ in throw FakeFailure() },
    removeMember: @escaping @Sendable (Int64, Int64) async throws -> Void = { _, _ in throw FakeFailure() },
    handOver: @escaping @Sendable (Int64, Int64) async throws -> Void = { _, _ in throw FakeFailure() },
    invitable: @escaping @Sendable (Int64, String) async throws -> [ClubPerson] = { _, _ in [] },
    invite: @escaping @Sendable (Int64, Int64) async throws -> Void = { _, _ in throw FakeFailure() },
    cancelInvitation: @escaping @Sendable (Int64, Int64) async throws -> Void = { _, _ in throw FakeFailure() },
    startBook: @escaping @Sendable (Int64, String) async throws -> Void = { _, _ in throw FakeFailure() },
    finishBook: @escaping @Sendable (Int64) async throws -> Void = { _ in throw FakeFailure() },
    suggest: @escaping @Sendable (Int64, String) async throws -> Void = { _, _ in throw FakeFailure() },
    removeSuggestion: @escaping @Sendable (Int64, String) async throws -> Void = { _, _ in throw FakeFailure() },
    reorder: @escaping @Sendable (Int64, [String]) async throws -> Void = { _, _ in throw FakeFailure() },
    chapters: @escaping @Sendable (String) async throws -> [AlignmentEbookChapter] = { _ in [] },
    chapterList: @escaping @Sendable (String) async throws -> ChapterList = { _ in
        ChapterList(hasText: true, spineCount: 0, chapters: [])
    },
    clubNotes: @escaping @Sendable (Int64) async throws -> SharedNotes = { _ in .none },
    bookNotes: @escaping @Sendable (String) async throws -> SharedNotes = { _ in .none },
    pageHighlights: @escaping @Sendable (String, String) async throws -> SharedNotes = { _, _ in throw FakeFailure() },
    myHighlights: @escaping @Sendable (String) async throws -> [Highlight] = { _ in [] },
    readingPosition: @escaping @Sendable (String) async throws -> BookProgress? = { _ in nil },
    setAudience: @escaping @Sendable (Highlight, SetAudience) async throws -> Void = { _, _ in throw FakeFailure() },
    setAudiences: @escaping @Sendable ([Highlight], SetAudience) async throws -> Void = { _, _ in throw FakeFailure() }
) -> ClubsAPI {
    ClubsAPI(
        myClubs: myClubs, browse: browse, invitations: invitations, answer: answer, create: create,
        club: club, update: update, delete: delete, join: join, leave: leave, removeMember: removeMember,
        handOver: handOver, invitable: invitable, invite: invite, cancelInvitation: cancelInvitation,
        startBook: startBook, finishBook: finishBook, suggest: suggest, removeSuggestion: removeSuggestion,
        reorder: reorder, chapters: chapters, chapterList: chapterList, clubNotes: clubNotes,
        bookNotes: bookNotes, pageHighlights: pageHighlights, myHighlights: myHighlights,
        readingPosition: readingPosition, setAudience: setAudience,
        setAudiences: setAudiences
    )
}

/// A store of its own, so one test's availability never reaches another's.
@MainActor
func clubsAvailability() -> ClubsAvailability {
    ClubsAvailability(defaults: UserDefaults(suiteName: "ClubsTests-\(UUID().uuidString)") ?? .standard)
}

/// Records the calls a fake was asked to make, in order.
actor CallLog {
    private(set) var calls: [String] = []

    func record(_ call: String) { calls.append(call) }
}

func clubBook(_ uuid: String, title: String = "Book", formats: [String] = ["EPUB"], files: Bool = true) -> Book {
    var book = Book(id: 1, filename: "\(uuid).epub", title: title, uniqueIdentifier: uuid)
    // A club book is the list projection: formats, never `book_files`.
    book.formats = files ? formats : []
    return book
}

func person(_ id: Int64, _ name: String) -> ClubPerson {
    ClubPerson(userId: id, name: name, hasAvatar: false)
}

func clubSummary(
    id: Int64 = 1,
    name: String = "Sunday Readers",
    role: ClubRole = .owner,
    visibility: ClubVisibility = .private,
    members: Int64 = 3,
    book: Book? = clubBook("u-p", title: "Piranesi"),
    booksRead: Int64 = 0,
    progress: [ClubMemberProgress] = []
) -> ClubSummary {
    ClubSummary(
        id: id, name: name, description: "", visibility: visibility, owner: person(1, "Ada"),
        memberCount: members, yourRole: role, createdAt: 1_790_000_000,
        currentBook: book.map { ClubBook(book: $0, startedAt: 1_791_000_000, finishedAt: nil) },
        booksRead: booksRead, progress: progress
    )
}

func club(
    _ summary: ClubSummary = clubSummary(),
    members: [ClubMember] = [
        ClubMember(person: person(1, "Ada"), isOwner: true, joinedAt: 1),
        ClubMember(person: person(2, "Ben"), isOwner: false, joinedAt: 2),
        ClubMember(person: person(3, "Cy"), isOwner: false, joinedAt: 3),
    ],
    invitations: [ClubPendingInvitation] = []
) -> Club {
    Club(summary: summary, members: members, invitations: invitations, pastBooks: [], upNext: [])
}

func progress(_ user: Int64, _ state: ClubReadingState, _ percent: Int64? = nil, at: Int64? = nil) -> ClubMemberProgress {
    ClubMemberProgress(userId: user, state: state, percent: percent, lastReadAt: at)
}
