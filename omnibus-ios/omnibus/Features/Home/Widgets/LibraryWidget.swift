//  LibraryWidget.swift
//  The library at a glance: how many books it holds and a row or two of the
//  newest covers, in the sort the widget was given. Tapping opens the Library
//  in that same sort.

import SwiftUI

/// How many covers a Library widget draws: none at 1x1, then a row or two of four to six.
func libraryCoverCount(size: WidgetSize) -> Int {
    switch size {
    case .oneByOne: 0
    case .twoByOne: 4
    case .threeByOne: 6
    case .twoByTwo: 8
    case .threeByTwo: 12
    }
}

/// "1,284 books", and from 2x2 "1,284 books · 312 audiobooks".
func libraryCountLine(_ data: LibraryData, size: WidgetSize) -> String {
    let books = counted(data.total, "book")
    guard size.rows > 1, let audiobooks = data.audiobooks else { return books }
    return "\(books) \u{b7} \(counted(audiobooks, "audiobook"))"
}

private func counted(_ count: Int64, _ unit: String) -> String {
    "\(count.formatted()) \(unit)\(count == 1 ? "" : "s")"
}

/// Opens the Library on the tab, in the sort a widget shows.
@MainActor
func openLibrary(sorted sort: LibrarySortPreference) {
    Presentation.shared.requestedLibrarySort = sort
    Presentation.shared.requestedTab = .library
}

struct LibraryWidget: View {
    let item: HomeItem
    let state: WidgetState<LibraryData>
    let retry: () -> Void

    @Environment(\.palette) private var palette

    private var sort: LibrarySortPreference { librarySort(of: item) }

    var body: some View {
        WidgetFrame(
            item: item, state: state,
            trailing: { _ in item.size == .oneByOne ? nil : .label(sort.sort.label) },
            open: open, retry: retry
        ) { data in
            if data.total == 0 && data.books.isEmpty {
                WidgetNudge(text: "No books yet", open: open)
            } else {
                Button(action: open) { content(data) }
                    .buttonStyle(.plain)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel("\(libraryCountLine(data, size: item.size)), \(sort.sort.label)")
            }
        }
    }

    private func open() { openLibrary(sorted: sort) }

    @ViewBuilder
    private func content(_ data: LibraryData) -> some View {
        switch item.size {
        case .oneByOne:
            VStack(alignment: .leading, spacing: 1) {
                Spacer(minLength: 0)
                Text(data.total.formatted())
                    .font(.display(30, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                Text(data.total == 1 ? "book" : "books")
                    .font(.ui(12))
                    .foregroundStyle(palette.ink2Color)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        default:
            VStack(alignment: .leading, spacing: 8) {
                Text(libraryCountLine(data, size: item.size))
                    .font(.ui(item.size.rows > 1 ? 12 : 11))
                    .foregroundStyle(palette.ink2Color)
                    .lineLimit(1)
                covers(data.books)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
    }

    /// The newest covers in rows of four (two columns) or six (three), as large as the card lets every row be.
    private func covers(_ books: [Book]) -> some View {
        let shown = Array(books.prefix(libraryCoverCount(size: item.size)))
        let perRow = item.size.columns == 2 ? 4 : 6
        let rows = stride(from: 0, to: shown.count, by: perRow).map { Array(shown[$0..<min($0 + perRow, shown.count)]) }
        let gap: CGFloat = 8
        return GeometryReader { space in
            let byWidth = (space.size.width - gap * CGFloat(perRow - 1)) / CGFloat(perRow)
            let byHeight = (space.size.height - gap * CGFloat(max(rows.count - 1, 0))) / CGFloat(max(rows.count, 1)) * 2 / 3
            VStack(alignment: .leading, spacing: gap) {
                ForEach(rows.indices, id: \.self) { row in
                    HStack(spacing: gap) {
                        ForEach(rows[row]) { book in
                            BookCover(identity: CoverIdentity(book), size: .sm, cornerRadius: 3)
                                .frame(width: max(0, min(byWidth, byHeight)))
                        }
                    }
                }
            }
        }
    }
}
