//  LibraryFilterClause.swift
//  The library filter: a list of clauses whose values OR together and whose
//  clauses AND together, sent to `GET /api/ebooks` and the shelf page as one
//  `?filter=` JSON param, and kept between launches.
//
//  Port of `shared/src/view_filters.rs`; the JSON shape is the server's.

import Foundation
import Observation

/// The book attribute a clause matches. Raw values are the shared wire tokens;
/// declaration order is the facet row's. A `shelf` value is a shelf id; a
/// `status` value a reading-status token, matched against the asking reader.
enum FilterField: String, CaseIterable, Codable, Hashable, Sendable, Identifiable {
    case shelf, tag, genre, author, series, format, status

    var id: Self { self }

    var label: String {
        switch self {
        case .shelf: "Shelf"
        case .tag: "Tag"
        case .genre: "Genre"
        case .author: "Author"
        case .series: "Series"
        case .format: "Format"
        case .status: "Status"
        }
    }

    /// Whether only the server can answer a clause on this field: who is on
    /// which shelf, and the reader's own statuses, aren't in the mirror.
    var isServerOnly: Bool { self == .shelf || self == .status }
}

/// Whether a clause keeps the books that match it or drops them.
enum FilterMode: String, CaseIterable, Codable, Hashable, Sendable {
    case include, exclude

    /// The picker's name for the mode.
    var label: String {
        switch self {
        case .include: "Includes any"
        case .exclude: "Excludes any"
        }
    }
}

/// The shelves a shelf facet is named from, as far as their read has got.
enum ShelfList {
    case loading
    /// The read failed, which says nothing about whether a shelf still exists.
    case failed
    case loaded([ShelfSummary])
}

/// One clause of the library filter.
struct FilterClause: Codable, Hashable, Sendable {
    var field: FilterField
    var mode: FilterMode
    var values: [String]

    /// The server's cap on a clause's values (`MAX_FILTER_VALUES`); past it
    /// the server answers 400.
    static let maxValues = 64

    /// What the clause's facet shows after its field name: "not" ahead of an
    /// exclusion, the first value, and "+N" for the rest. A shelf reads as its
    /// name: "…" while the shelves load, its id if they couldn't be read, and
    /// "unavailable shelf" for an id a loaded list doesn't hold.
    func facetValue(shelves: ShelfList, viewerId: Int64?) -> String {
        guard let first = values.first else { return "" }
        let name = switch field {
        case .format: first.uppercased()
        case .shelf: shelfName(first, in: shelves, viewerId: viewerId)
        case .status: ReadingStatus(rawValue: first)?.label ?? first
        default: first
        }
        let exclusion = mode == .exclude ? "not " : ""
        let more = values.count > 1 ? " +\(values.count - 1)" : ""
        return exclusion + name + more
    }

    /// The clause a facet opens on: the first on `field`, or an empty include
    /// clause when the field has none.
    static func opening(_ field: FilterField, in clauses: [FilterClause]) -> FilterClause {
        clauses.first { $0.field == field } ?? FilterClause(field: field, mode: .include, values: [])
    }

    private func shelfName(_ value: String, in shelves: ShelfList, viewerId: Int64?) -> String {
        let id = value.trimmingCharacters(in: .whitespaces)
        switch shelves {
        case .loading:
            return "…"
        case .failed:
            return "shelf #\(id)"
        case .loaded(let list):
            guard let shelf = list.first(where: { $0.id == Int64(id) }) else { return "unavailable shelf" }
            return FilterOption.shelfLabel(shelf, viewerId: viewerId)
        }
    }

    /// The `?filter=` value: the clauses as the server's compact JSON array, or
    /// `nil` when there are none. Not percent-encoded.
    static func queryValue(_ clauses: [FilterClause]) -> String? {
        guard !clauses.isEmpty else { return nil }
        return json(clauses)
    }

    /// A cache-key fragment naming the clause set, the same whatever order the
    /// clauses or their values were picked in; empty when there are none.
    static func signature(_ clauses: [FilterClause]) -> String {
        guard !clauses.isEmpty else { return "" }
        let canonical = clauses
            .map { FilterClause(field: $0.field, mode: $0.mode, values: $0.values.sorted()) }
            .sorted { (json([$0]) ?? "") < (json([$1]) ?? "") }
        return json(canonical) ?? String(describing: canonical)
    }

    private static func json(_ clauses: [FilterClause]) -> String? {
        let encoder = JSONEncoder()
        // Sorted keys happen to be the server's own field order, and a slash
        // stays a slash, so the text is exactly what `serde_json` would write.
        encoder.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
        return (try? encoder.encode(clauses)).map { String(decoding: $0, as: UTF8.self) }
    }
}

/// The library filter's clauses, kept in `UserDefaults` like the sort so they
/// survive a relaunch.
///
/// Stored one JSON string per clause, and decoded per clause, so a field token
/// a later build no longer knows costs the reader that one clause, not all.
struct LibraryFilterPreference: Equatable, Sendable {
    var clauses: [FilterClause] = []

    static let key = "omnibus.library.filterClauses"

    static func load(from defaults: UserDefaults = .standard) -> LibraryFilterPreference {
        let decoder = JSONDecoder()
        let stored = defaults.stringArray(forKey: key) ?? []
        return LibraryFilterPreference(
            clauses: stored.compactMap { try? decoder.decode(FilterClause.self, from: Data($0.utf8)) }
        )
    }

    func save(to defaults: UserDefaults = .standard) {
        let encoder = JSONEncoder()
        let stored = clauses.compactMap { clause in
            (try? encoder.encode(clause)).map { String(decoding: $0, as: UTF8.self) }
        }
        defaults.set(stored, forKey: Self.key)
    }
}

/// Why a filtered library read had no answer: the mirror can't evaluate a
/// shelf clause, and the server didn't answer — or the read was the Offline
/// view, which only the mirror answers.
enum LibraryFilterError: LocalizedError {
    case needsConnection
    /// A shelf or status clause under the Offline view, which only the mirror answers.
    case shelfOnDevice

    static let connectionNotice =
        "Filters need a connection to the server. Clear them to browse what's on this device."

    var errorDescription: String? {
        switch self {
        case .needsConnection:
            Self.connectionNotice
        case .shelfOnDevice:
            "Shelf and Status filters can't be combined with the Offline view: it only knows what's on this device. Clear them to browse your downloads."
        }
    }

    /// What a filtered read that failed with nothing to show should say: an
    /// unreachable server means the filter can't be answered here.
    static func message(for error: Error) -> String {
        if let api = error as? APIError, api.isRecoverableOffline { return connectionNotice }
        return error.localizedDescription
    }
}

/// The library filter's one in-memory copy, shared by the library and every
/// shelf page, and written through to `LibraryFilterPreference` on each change.
/// Cleared on a sign-out, an account switch and a server change.
@Observable
@MainActor
final class LibraryFilterStore {
    static let shared = LibraryFilterStore()

    private(set) var clauses: [FilterClause]
    /// Where each change is written; `nil` for a store that lives only in memory.
    private let defaults: UserDefaults?

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        // A filter saved before one clause per field can hold more on a field.
        clauses = Self.onePerField(LibraryFilterPreference.load(from: defaults).clauses)
    }

    /// A store that starts on `clauses` and never touches `UserDefaults`, so editing a
    /// filter somewhere other than the library leaves the library's own untouched.
    init(clauses: [FilterClause]) {
        defaults = nil
        self.clauses = Self.onePerField(clauses)
    }

    /// The first clause on each field, in field order, so the list's order
    /// never changes what it means.
    nonisolated static func onePerField(_ clauses: [FilterClause]) -> [FilterClause] {
        FilterField.allCases.compactMap { field in clauses.first { $0.field == field } }
    }

    /// Makes `clause` its field's only clause; one with no values clears the field.
    func apply(_ clause: FilterClause) {
        let rest = clauses.filter { $0.field != clause.field }
        replace(with: Self.onePerField(clause.values.isEmpty ? rest : [clause] + rest))
    }

    /// Drops the clause on `field`.
    func clear(_ field: FilterField) {
        replace(with: clauses.filter { $0.field != field })
    }

    func clear() {
        replace(with: [])
    }

    private func replace(with next: [FilterClause]) {
        // Every write is a reload for whoever observes the list, so an unchanged one is skipped.
        guard next != clauses else { return }
        clauses = next
        if let defaults { LibraryFilterPreference(clauses: next).save(to: defaults) }
    }
}
