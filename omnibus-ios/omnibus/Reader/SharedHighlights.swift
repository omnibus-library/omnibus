//  SharedHighlights.swift
//  Others' highlights in the EPUB reader: which to ask the server for, which to mark, and what a
//  tapped line lists. The glue's `shared-highlights.js` draws them and groups a line's notes by
//  passage, the same way in the web reader.
//
//  Read straight through `APIClient`, never the outbox or the replica (rule 08): they aren't the
//  reader's own, and what each may see changes with where they are. Best effort throughout, so
//  nothing here ever holds up the page.

import Foundation
import Observation
import SwiftUI

/// One of others' highlights as the glue marks it.
struct SharedMark: Codable, Equatable {
    var id: Int64
    var cfi: String
    var createdAt: Int64
    /// The words it was made on, which the glue checks the page's against.
    var text: String
    var hasNote: Bool

    /// `nil` for one with no place in the EPUB, or no words to check it by.
    init?(_ highlight: SharedNote) {
        guard let cfi = highlight.epubCFIRange, ReaderController.isEpubCFI(cfi),
              let text = highlight.text?.nilIfBlank
        else { return nil }
        id = highlight.id
        self.cfi = cfi
        createdAt = highlight.createdAt
        self.text = text
        hasNote = highlight.note?.nilIfBlank != nil
    }
}

/// A tapped dotted line, as the glue reports it.
struct SharedLine: Codable, Equatable {
    struct Passage: Codable, Equatable {
        /// Its words, from the earliest start to the latest end of its highlights.
        var text: String
        /// Its highlights with a note, newest first.
        var ids: [Int64]
    }

    /// Every highlight on the line, newest first.
    var ids: [Int64]
    /// In the order to list them, the ones under the tap first.
    var passages: [Passage]
    /// Its rows on the page, in web-view coordinates.
    var rects: [PageRect]
}

/// What a tapped line lists: its notes under their passages, then the readers who wrote none.
struct SharedLineList: Equatable {
    struct Passage: Equatable, Identifiable {
        let text: String
        let notes: [SharedNote]

        var id: Int64 { notes.first?.id ?? 0 }
    }

    let passages: [Passage]
    /// Each reader once, newest first, leaving out anyone whose note is listed.
    let others: [ClubPerson]

    /// How many readers the line of names spells out before it counts the rest.
    static let named = 3

    /// Fills a line's ids from the highlights held; `nil` when none of them still is.
    init?(_ line: SharedLine, from held: [SharedNote]) {
        let byID = Dictionary(held.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })
        passages = line.passages.compactMap { passage in
            let notes = passage.ids.compactMap { byID[$0] }
            return notes.isEmpty ? nil : Passage(text: passage.text, notes: notes)
        }
        var listed = Set(passages.flatMap(\.notes).map(\.author.userId))
        others = line.ids.compactMap { byID[$0]?.author }.filter { listed.insert($0.userId).inserted }
        if passages.isEmpty, others.isEmpty { return nil }
    }

    /// Whether each passage is quoted over its notes, which one alone needs no telling apart for.
    var quotesPassages: Bool { passages.count > 1 }

    /// `Omar, Priya, Jonah and 2 others highlighted this too`, "too" following listed notes.
    var othersSentence: String {
        var names = others.prefix(Self.named).map { ClubsFlow.firstName($0.name) }
        let rest = others.count - names.count
        if rest > 0 { names.append(rest == 1 ? "1 other" : "\(rest) others") }
        // British English leaves out the comma before "and".
        let list = names.formatted(.list(type: .and).locale(Locale(identifier: "en_GB")))
        return "\(list) highlighted this\(passages.isEmpty ? "" : " too")"
    }
}

/// Others' highlights in the open book, fetched as far as the reader has seen.
@Observable @MainActor
final class SharedHighlightsModel {
    /// Everything the server has answered with this session, whatever the choice, so turning back a
    /// page or changing whose to mark asks nothing.
    private(set) var fetched: [SharedNote] = []
    /// Whose to mark. Nobody's until the account's setting is known, so nothing is asked for too soon.
    private(set) var whose: OthersHighlights = .nobody

    @ObservationIgnored private let bookUUID: String
    @ObservationIgnored private let api: ClubsAPI
    @ObservationIgnored private let isOnline: @MainActor () -> Bool
    /// Where the page on screen ends.
    @ObservationIgnored private var pageEnd: String?
    /// The furthest page end an answer has covered.
    @ObservationIgnored private var reached: String?
    @ObservationIgnored private var isAsking = false

    init(
        bookUUID: String, api: ClubsAPI = .live,
        isOnline: @escaping @MainActor () -> Bool = { Connectivity.shared.isOnline }
    ) {
        self.bookUUID = bookUUID
        self.api = api
        self.isOnline = isOnline
    }

    /// Those the choice includes.
    var shown: [SharedNote] { fetched.filter(whose.includes) }

    /// What the glue is to mark.
    var marks: [SharedMark] { shown.compactMap(SharedMark.init) }

    func choose(_ whose: OthersHighlights) async {
        self.whose = whose
        await catchUp()
    }

    func pageEnds(at cfi: String?) async {
        guard let cfi else { return }
        pageEnd = cfi
        await catchUp()
    }

    /// Ask for what the page shows, when it ends past every page asked about so far. One request at
    /// a time; a page turned meanwhile is asked about after it. A failure keeps the marks shown, and
    /// the next page turned asks again.
    func catchUp() async {
        guard !isAsking else { return }
        isAsking = true
        defer { isAsking = false }
        while let through = unasked {
            guard let answer = try? await api.pageHighlights(bookUUID, through) else { return }
            reached = through
            fetched = answer.notes
        }
    }

    private var unasked: String? {
        guard whose != .nobody, isOnline(), let pageEnd, Self.isPast(pageEnd, reached) else { return nil }
        return pageEnd
    }

    /// Whether a page end lies further into the book than `reached`; one that can't be read never does.
    static func isPast(_ end: String, _ reached: String?) -> Bool {
        guard let end = ChapterLocator.place(cfi: end) else { return false }
        guard let reached = reached.flatMap(ChapterLocator.place) else { return true }
        return reached.lexicographicallyPrecedes(end)
    }
}

/// Keeps the page marked: tells the model where the page ends and whose highlights the account
/// marks, and hands the reader page what comes of it.
struct SharedHighlightsSync: ViewModifier {
    let model: SharedHighlightsModel
    let controller: ReaderController

    @Environment(AppState.self) private var app
    private var connectivity: Connectivity { .shared }

    func body(content: Content) -> some View {
        content
            .onChange(of: app.user?.othersHighlights ?? .everyone, initial: true) { _, whose in
                Task { await model.choose(whose) }
            }
            .onChange(of: controller.location?.endCfi) { _, end in
                Task { await model.pageEnds(at: end) }
            }
            .onChange(of: connectivity.isOnline) { _, _ in Task { await model.catchUp() } }
            .onChange(of: model.marks) { _, marks in controller.setSharedHighlights(marks) }
    }
}
