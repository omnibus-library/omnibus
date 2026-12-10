//  ChapterRowsView.swift
//  The By chapter list on a Book Map tab: a row for each chapter with something in it that opens to its
//  cards, the fold holding the chapters behind the open one, a line for the chapters with nothing yet,
//  and the PDF pages and unplaced groups after them. Other readers' notes are listed among a chapter's
//  cards in book order and show as faces on its row, but never in its count. In select mode each row
//  carries a box that ticks the chapter's shown highlights.

import SwiftUI

struct ChapterRowsView<Card: View>: View {
    let map: BookMap
    /// The column the reader is in, if known.
    let readingColumn: Int?
    let browse: HighlightsBrowse
    /// What the sorts read, for listing other readers' notes among a chapter's highlights.
    var index: HighlightIndex? = nil
    /// Who wrote the notes that are not the reader's own, for the faces on their rows.
    var authors: SharedNoteIndex = .none
    /// What the tab lists, singular.
    var noun = "highlight"
    /// Leads each row's accessibility identifier: `<prefix>-chapter-3` for the third chapter.
    var idPrefix = "highlights"
    /// How far above a row a jump has to aim, for the row to land below the pinned tabs rather than under them.
    var jumpClearance: CGFloat = 0
    /// How much of a row's highlights are ticked, in select mode; `nil` outside it.
    var tick: (([Highlight]) -> TickState)? = nil
    var onTick: ([Highlight]) -> Void = { _ in }
    var onToggle: (RowKey) -> Void
    var onFold: () -> Void
    let card: (Highlight) -> Card

    @Environment(\.palette) private var palette

    private var rows: (lead: [MapColumn], folded: [MapColumn]) {
        browse.rows(in: map)
    }

    private var emptyChapters: Int {
        map.columns.filter { $0.isEmpty }.count
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(rows.lead) { column in
                row(.chapter(column.index), title: column.title, highlights: column.highlights, others: column.others)
            }
            if !rows.folded.isEmpty {
                foldRow
            }
            if browse.foldOpen {
                ForEach(rows.folded) { column in
                    row(.chapter(column.index), title: column.title, highlights: column.highlights, others: column.others)
                }
            }
            if browse.countsEmptyChapters, emptyChapters > 0 {
                Text(BookMapRules.emptyChaptersLine(emptyChapters, noun: noun))
                    .font(.ui(15))
                    .foregroundStyle(palette.ink2Color)
                    .padding(.vertical, 14)
            }
            if !map.pdfPages.isEmpty {
                row(.pdfPages, title: "PDF pages", highlights: map.pdfPages)
            }
            if !map.unplaced.isEmpty || !map.othersUnplaced.isEmpty {
                row(.unplaced, title: "Unplaced", highlights: map.unplaced, others: map.othersUnplaced)
            }
        }
    }

    // MARK: - Rows

    private func row(
        _ key: RowKey, title: String, highlights: [Highlight], others: [Highlight] = []
    ) -> some View {
        let open = browse.isOpen(key)
        let people = authors.people(in: highlights + others)
        return VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 0) {
                if let tick, !highlights.isEmpty {
                    box(tick(highlights), title: title) { onTick(highlights) }
                }
                Button {
                    Haptics.select()
                    onToggle(key)
                } label: {
                    header(key, title: title, highlights: highlights, people: people, open: open)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(rowLabel(key, title: title, count: highlights.count, people: people.count))
                .accessibilityValue(open ? "Expanded" : "Collapsed")
                .accessibilityAddTraits(.isHeader)
                .accessibilityIdentifier(rowIdentifier(key))
            }

            if open {
                // Lazy: a chapter can hold hundreds.
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(cards(highlights, others)) { highlight in
                        card(highlight)
                    }
                }
            }
        }
        .jumpAnchor(JumpTarget.row(key), clearance: jumpClearance)
    }

    /// The row's cards in book order: other readers' notes among the reader's own where they sit.
    private func cards(_ highlights: [Highlight], _ others: [Highlight]) -> [Highlight] {
        others.isEmpty ? highlights : HighlightList.sorted(highlights + others, by: .book, index: index)
    }

    private func rowLabel(_ key: RowKey, title: String, count: Int, people: Int) -> String {
        let label = BookMapRules.chapterLabel(title, highlights: count, reading: key == readingKey, noun: noun)
        return people == 0 ? label : "\(label), \(BookMapRules.avatarsLabel(people))"
    }

    private func rowIdentifier(_ key: RowKey) -> String {
        switch key {
        case .chapter(let index): "\(idPrefix)-chapter-\(index + 1)"
        case .pdfPages: "\(idPrefix)-pdf-pages"
        case .unplaced: "\(idPrefix)-unplaced"
        }
    }

    private func header(
        _ key: RowKey, title: String, highlights: [Highlight], people: [ClubPerson], open: Bool
    ) -> some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 2) {
                if key == readingKey {
                    Text("Reading now")
                        .font(.ui(13, weight: .medium))
                        .foregroundStyle(palette.bookText)
                }
                Text(title)
                    .font(.display(24, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
                    .multilineTextAlignment(.leading)
            }
            Spacer(minLength: 8)
            if !people.isEmpty {
                AvatarStack(people: people, size: 18)
            }
            if !highlights.isEmpty {
                colorMix(highlights)
                Text("\(highlights.count)")
                    .font(.ui(15))
                    .foregroundStyle(palette.ink2Color)
            }
            Image(systemName: "chevron.right")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(palette.ink2Color)
                .rotationEffect(.degrees(open ? 90 : 0))
        }
        .padding(.vertical, 14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(Rectangle())
    }

    /// The chapter's box: ticks its shown highlights, and shows when only some are.
    private func box(_ state: TickState, title: String, action: @escaping () -> Void) -> some View {
        Button {
            Haptics.select()
            action()
        } label: {
            Image(systemName: Self.boxSymbol(state))
            .font(.system(size: 21))
            .foregroundStyle(state == .none ? palette.ink3Color : palette.accentColor)
            .frame(width: 44, height: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .padding(.leading, -10)
        .accessibilityLabel("Select \(title)")
        .accessibilityValue(Self.boxValue(state))
    }

    private static func boxSymbol(_ state: TickState) -> String {
        switch state {
        case .all: "checkmark.square.fill"
        case .some: "minus.square.fill"
        case .none: "square"
        }
    }

    private static func boxValue(_ state: TickState) -> String {
        switch state {
        case .all: "All selected"
        case .some: "Some selected"
        case .none: "None selected"
        }
    }

    private var readingKey: RowKey? {
        readingColumn.map { RowKey.chapter($0) }
    }

    /// A row's colours as one small bar, each as long as its share of the row's highlights.
    private func colorMix(_ highlights: [Highlight]) -> some View {
        let barWidth: CGFloat = 44
        return HStack(spacing: 0) {
            ForEach(Array(BookMapRules.colorMix(highlights).enumerated()), id: \.offset) { _, share in
                Rectangle()
                    .fill(share.color.tint)
                    .frame(width: barWidth * CGFloat(share.count) / CGFloat(max(highlights.count, 1)))
            }
        }
        .frame(width: barWidth, height: 4)
        .clipShape(Capsule())
        .accessibilityHidden(true)
    }

    // MARK: - The fold

    private var foldRow: some View {
        let hidden = rows.folded.reduce(0) { $0 + $1.highlights.count }
        return Button {
            Haptics.select()
            onFold()
        } label: {
            HStack(spacing: 8) {
                Text(BookMapRules.foldLine(chapters: rows.folded.count, items: hidden, noun: noun))
                    .foregroundStyle(palette.ink1Color)
                Spacer(minLength: 8)
                Text(browse.foldOpen ? "Hide" : "Show")
                    .foregroundStyle(palette.bookText)
                Image(systemName: "chevron.right")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(palette.bookText)
                    .rotationEffect(.degrees(browse.foldOpen ? 90 : 0))
            }
            .font(.ui(16))
            .frame(minHeight: 44)
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityValue(browse.foldOpen ? "Expanded" : "Collapsed")
        .accessibilityIdentifier("\(idPrefix)-fold")
    }
}
