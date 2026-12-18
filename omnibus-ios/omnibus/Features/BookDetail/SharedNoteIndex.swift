//  SharedNoteIndex.swift
//  Other readers' notes as the Book Map holds them. A shared note becomes a highlight-shaped item —
//  no anchor to open, placed by the spine document and chapter title the server filed it under —
//  so the map, the chapter rows, the search and the card take it as they take the reader's own.
//  Who wrote it, and where in its document the passage sits (its range, else its book position),
//  are looked up here by its id, so it sorts among the reader's own rather than after them.

import Foundation

extension SharedNote {
    /// The note as the Book Map lists it. Its id is its highlight's, so it never clashes with one of yours.
    var asHighlight: Highlight {
        Highlight(
            id: id, bookUUID: bookUUID, epubCFIRange: nil, color: color, note: note, text: text,
            clientID: nil, createdAt: createdAt, spineIndex: spineIndex, chapterTitle: chapterTitle,
            audience: audience, audienceClubs: clubs, byAssistant: byAssistant
        )
    }
}

struct SharedNoteIndex {
    static let none = SharedNoteIndex([])

    /// The notes as highlights, in the order the server sent them: book order.
    let items: [Highlight]
    /// What the sorts and the search read off them, each passage's place in its document included.
    let index: HighlightIndex
    private let notes: [Int64: SharedNote]

    init(_ list: [SharedNote]) {
        items = list.map(\.asHighlight)
        index = HighlightIndex(
            items,
            positions: Dictionary(list.map { ($0.id, $0.bookPositionBp) }, uniquingKeysWith: { _, last in last }),
            ranges: Dictionary(
                list.compactMap { note in note.epubCFIRange.map { (note.id, $0) } },
                uniquingKeysWith: { _, last in last }
            )
        )
        notes = Dictionary(list.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })
    }

    var isEmpty: Bool { items.isEmpty }

    /// The shared note behind `highlight`; `nil` for one of the reader's own.
    func note(_ highlight: Highlight) -> SharedNote? {
        notes[highlight.id]
    }

    /// Who wrote `highlight`; `nil` for one of the reader's own.
    func author(of highlight: Highlight) -> ClubPerson? {
        notes[highlight.id]?.author
    }

    /// Whose notes `list` holds, each person once, in the order their notes come.
    func people(in list: [Highlight]) -> [ClubPerson] {
        var seen: [ClubPerson] = []
        for highlight in list {
            guard let author = author(of: highlight), !seen.contains(where: { $0.userId == author.userId })
            else { continue }
            seen.append(author)
        }
        return seen
    }
}
