//  ChapterRowsView.swift
//  The By chapter list on the Highlights tab: a row for each chapter with highlights that opens to its
//  cards, the fold holding the chapters behind the open one, a line for the chapters with nothing yet,
//  and the PDF pages and unplaced groups after them.

import SwiftUI

struct ChapterRowsView<Card: View>: View {
    let map: BookMap
    let rows: (lead: [MapColumn], folded: [MapColumn])
    /// The column the reader is in, if known.
    let readingColumn: Int?
    let browse: HighlightsBrowse
    /// Whether to count the chapters with no highlights; a search leaves them out of the list altogether.
    var countsEmptyChapters = true
    /// How far above a row a jump has to aim, for the row to land below the pinned tabs rather than under them.
    var jumpClearance: CGFloat = 0
    var onToggle: (RowKey) -> Void
    var onFold: () -> Void
    let card: (Highlight) -> Card

    @Environment(\.palette) private var palette

    private var emptyChapters: Int {
        map.columns.filter { $0.highlights.isEmpty }.count
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(rows.lead) { column in
                row(.chapter(column.index), title: column.title, highlights: column.highlights)
            }
            if !rows.folded.isEmpty {
                foldRow
            }
            if browse.foldOpen {
                ForEach(rows.folded) { column in
                    row(.chapter(column.index), title: column.title, highlights: column.highlights)
                }
            }
            if countsEmptyChapters, emptyChapters > 0 {
                Text("\(emptyChapters) more chapter\(emptyChapters == 1 ? "" : "s"), no highlights yet")
                    .font(.ui(15))
                    .foregroundStyle(palette.ink2Color)
                    .padding(.vertical, 14)
            }
            if !map.pdfPages.isEmpty {
                row(.pdfPages, title: "PDF pages", highlights: map.pdfPages)
            }
            if !map.unplaced.isEmpty {
                row(.unplaced, title: "Unplaced", highlights: map.unplaced)
            }
        }
    }

    // MARK: - Rows

    private func row(_ key: RowKey, title: String, highlights: [Highlight]) -> some View {
        let open = browse.isOpen(key)
        return VStack(alignment: .leading, spacing: 0) {
            Button {
                Haptics.select()
                onToggle(key)
            } label: {
                header(key, title: title, highlights: highlights, open: open)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(BookMapRules.chapterLabel(title, highlights: highlights.count))
            .accessibilityValue(open ? "Expanded" : "Collapsed")
            .accessibilityAddTraits(.isHeader)

            if open {
                // Lazy: a chapter can hold hundreds.
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(highlights) { highlight in
                        card(highlight)
                    }
                }
            }
        }
        .background(alignment: .top) {
            Color.clear
                .frame(height: jumpClearance)
                .alignmentGuide(.top) { $0[.bottom] }
                .id(JumpTarget.row(key))
        }
    }

    private func header(_ key: RowKey, title: String, highlights: [Highlight], open: Bool) -> some View {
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
            colorMix(highlights)
            Text("\(highlights.count)")
                .font(.ui(15))
                .foregroundStyle(palette.ink2Color)
            Image(systemName: "chevron.right")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(palette.ink2Color)
                .rotationEffect(.degrees(open ? 90 : 0))
        }
        .padding(.vertical, 14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(Rectangle())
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
                Text(
                    "\(StatsFormat.counted(Int64(rows.folded.count), "other chapter")) · "
                        + StatsFormat.counted(Int64(hidden), "highlight")
                )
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
    }
}
