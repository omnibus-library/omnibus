//  BookMapView.swift
//  The map card on the Highlights tab: the whole book as columns, each as wide as its share and
//  marked with its highlights, the reader's place on it, and the "Jump to chapter" menu that does
//  the jumping on a phone — the columns themselves are too small a target for a finger. Where the
//  page is wide, each column is a button of its own.

import SwiftUI

struct BookMapView: View {
    let map: BookMap
    let mark: ReaderMark?
    /// The line a search leaves in the card.
    var summary: String?
    /// Whether a search is narrowing the map: the columns holding no match are dimmed, and the rest
    /// carry how many they hold.
    var searching = false
    /// Whether choosing a chapter jumps to it. Off while the search field is up, which lists rows only.
    var jumps = true
    var onJump: (Int) -> Void

    @Environment(\.palette) private var palette
    @Environment(\.horizontalSizeClass) private var sizeClass

    private static let plateHeight: CGFloat = 64
    /// Room above the plates for the marker's label.
    private static let labelRoom: CGFloat = 26

    /// Room below the plates for the column numbers, or for the match counts, which may take two lines.
    private var numberRoom: CGFloat { searching ? 30 : 18 }

    /// Where the page is wide a column is a button, named for its chapter; on a phone it is decoration
    /// and the "Jump to chapter" menu does the jumping.
    private var columnsAreButtons: Bool { jumps && sizeClass == .regular }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            GeometryReader { proxy in
                columns(width: proxy.size.width)
            }
            .frame(height: Self.labelRoom + Self.plateHeight + numberRoom)
            .accessibilityHidden(!columnsAreButtons)

            if summary != nil || showsJump {
                HStack {
                    if let summary {
                        Text(summary)
                            .font(.ui(14))
                            .foregroundStyle(palette.ink1Color)
                            .padding(.vertical, 12)
                    }
                    Spacer(minLength: 0)
                    if showsJump { jumpMenu }
                }
            }
        }
        .padding(.horizontal, 16)
        .padding(.top, 8)
        .padding(.bottom, 4)
        .background(
            RoundedRectangle(cornerRadius: Radius.lg, style: .continuous).fill(palette.bg1Color)
        )
    }

    private var showsJump: Bool {
        jumps && !map.filled.isEmpty
    }

    // MARK: - Columns

    private func columns(width: CGFloat) -> some View {
        let frames = ColumnFrames(weights: map.columns.map { $0.weight }, width: width)
        let busiest = max(1, map.columns.map { $0.highlights.count }.max() ?? 1)
        let numbered = BookMapRules.numberedColumns(weights: map.columns.map { $0.weight })
        // A column too narrow for its dots is drawn as a bar, whatever the counts say.
        let dotted = map.marks == .dots && BookMapRules.dotsFit(
            counts: map.columns.map { $0.highlights.count },
            capacities: frames.widths.map {
                BookMapRules.dotCapacity(width: Double($0), height: Double(Self.plateHeight))
            }
        )
        let counts = CountLabels(map: map, frames: frames, width: width)
        let below = Self.labelRoom + Self.plateHeight + 4
        return ZStack(alignment: .topLeading) {
            ForEach(map.columns) { column in
                control(column, width: frames.widths[column.index], busiest: busiest, dotted: dotted)
                    .offset(x: frames.starts[column.index], y: Self.labelRoom)
                if numbered.contains(column.index) && !searching {
                    Text("\(column.index + 1)")
                        .font(.monoUI(10))
                        .foregroundStyle(palette.ink3Color)
                        .accessibilityHidden(true)
                        .offset(x: frames.starts[column.index], y: below)
                }
            }
            if searching {
                ForEach(counts.labels) { label in
                    Text(label.text)
                        .font(.monoUI(10, weight: .bold))
                        .foregroundStyle(palette.ink0Color)
                        .accessibilityHidden(true)
                        .offset(x: label.x, y: below + CGFloat(label.line) * 12)
                }
            }
            if let mark {
                marker(mark, frames: frames, width: width)
            }
        }
        .frame(width: width, alignment: .topLeading)
    }

    /// A column, which jumps to its chapter when it holds highlights and the columns are buttons.
    @ViewBuilder
    private func control(_ column: MapColumn, width: CGFloat, busiest: Int, dotted: Bool) -> some View {
        if columnsAreButtons, !column.highlights.isEmpty {
            Button {
                Haptics.select()
                onJump(column.index)
            } label: {
                plate(column, width: width, busiest: busiest, dotted: dotted)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(
                BookMapRules.chapterLabel(column.title, highlights: column.highlights.count)
            )
        } else {
            plate(column, width: width, busiest: busiest, dotted: dotted)
        }
    }

    private func plate(_ column: MapColumn, width: CGFloat, busiest: Int, dotted: Bool) -> some View {
        let ahead = mark.map { column.index > $0.column } ?? false
        let dimmed = ahead || (searching && column.highlights.isEmpty)
        return ZStack(alignment: .bottom) {
            RoundedRectangle(cornerRadius: 3, style: .continuous).fill(palette.bg2Color)
            if dotted {
                dots(column, width: width)
            } else {
                bar(column, busiest: busiest)
            }
        }
        .frame(width: width, height: Self.plateHeight)
        .clipped()
        .opacity(dimmed ? 0.45 : 1)
    }

    /// One dot per highlight, wrapped to the column's width and sitting on its floor.
    private func dots(_ column: MapColumn, width: CGFloat) -> some View {
        let size = CGFloat(BookMapRules.dotSize)
        let gap = CGFloat(BookMapRules.dotGap)
        let perRow = BookMapRules.dotsPerRow(width: Double(width))
        let colors = column.highlights.map { $0.color }
        let rows = stride(from: 0, to: colors.count, by: perRow).map {
            Array(colors[$0..<min($0 + perRow, colors.count)])
        }
        return VStack(spacing: gap) {
            ForEach(Array(rows.reversed().enumerated()), id: \.offset) { _, row in
                HStack(spacing: gap) {
                    ForEach(Array(row.enumerated()), id: \.offset) { _, color in
                        Circle().fill(color.tint).frame(width: size, height: size)
                    }
                }
            }
        }
        .padding(.bottom, CGFloat(BookMapRules.dotInset))
    }

    /// One bar `share` of the plate high, split by colour.
    private func bar(_ column: MapColumn, busiest: Int) -> some View {
        let count = column.highlights.count
        let height = count == 0 ? 0 : max(3, Self.plateHeight * CGFloat(count) / CGFloat(busiest))
        return VStack(spacing: 0) {
            ForEach(Array(BookMapRules.colorMix(column.highlights).enumerated()), id: \.offset) { _, share in
                Rectangle()
                    .fill(share.color.tint)
                    .frame(height: height * CGFloat(share.count) / CGFloat(max(count, 1)))
            }
        }
        .frame(maxWidth: .infinity)
    }

    // MARK: - The reader's marker

    private func marker(_ mark: ReaderMark, frames: ColumnFrames, width: CGFloat) -> some View {
        let x = frames.starts[mark.column] + frames.widths[mark.column] * CGFloat(mark.fill / 100)
        let share = width > 0 ? x / width : 0
        return ZStack(alignment: .topLeading) {
            Rectangle()
                .fill(palette.ink0Color)
                .frame(width: 2, height: Self.plateHeight + 10)
                .offset(x: x - 1, y: Self.labelRoom - 10)
            // The label hangs off the line, rather than centring on it, near either end of the map.
            Text("You · \(mark.percent)%")
                .font(.ui(11, weight: .semibold))
                .foregroundStyle(palette.bg0Color)
                .padding(.horizontal, 8)
                .frame(height: 20)
                .background(Capsule().fill(palette.ink0Color))
                .fixedSize()
                .alignmentGuide(.leading) { dimensions in
                    share < 0.14 ? 0 : (share > 0.86 ? dimensions.width : dimensions.width / 2)
                }
                .offset(x: x)
        }
    }

    // MARK: - Jump to chapter

    private var jumpMenu: some View {
        Menu {
            ForEach(map.filled) { column in
                Button {
                    Haptics.select()
                    onJump(column.index)
                } label: {
                    Text("\(column.title) · \(column.highlights.count)")
                }
            }
        } label: {
            MenuPillLabel(title: "Jump to chapter")
        }
        .accessibilityLabel("Jump to chapter")
    }
}

/// The label of a pull-down on the Highlights tab: what it is, or what it is set to, and the chevron.
struct MenuPillLabel: View {
    let title: String

    @Environment(\.palette) private var palette

    var body: some View {
        HStack(spacing: 4) {
            Text(title)
            Image(systemName: "chevron.up.chevron.down")
                .font(.system(size: 11, weight: .semibold))
        }
        .font(.ui(15, weight: .medium))
        .foregroundStyle(palette.bookText)
        .frame(minHeight: 44)
        .contentShape(Rectangle())
    }
}

/// Where each matching column's match count sits under it: centred, and on a second line where the
/// first is taken by the count before it.
private struct CountLabels {
    struct Tally: Identifiable {
        let index: Int
        let text: String
        let x: CGFloat
        let line: Int

        var id: Int { index }
    }

    let labels: [Tally]

    init(map: BookMap, frames: ColumnFrames, width: CGFloat) {
        var taken: [CGFloat] = [-.infinity, -.infinity]
        var labels: [Tally] = []
        for column in map.columns where !column.highlights.isEmpty {
            let text = "\(column.highlights.count)"
            let labelWidth = CGFloat(text.count) * 6 + 2
            let centre = frames.starts[column.index] + frames.widths[column.index] / 2
            let left = min(max(centre - labelWidth / 2, 0), max(width - labelWidth, 0))
            let line = left >= taken[0] ? 0 : 1
            taken[line] = left + labelWidth + 1
            labels.append(Tally(index: column.index, text: text, x: left, line: line))
        }
        self.labels = labels
    }
}

/// Where each column sits across `width`: as wide as its share of the book, though never narrower than
/// a sliver that can still be seen.
private struct ColumnFrames {
    let starts: [CGFloat]
    let widths: [CGFloat]

    init(weights: [Double], width: CGFloat) {
        // Past this many columns the sliver and the gap shrink, or they could no longer all fit.
        let dense = weights.count > 40
        let gap: CGFloat = dense ? 1 : 2
        let free = max(0, width - gap * CGFloat(max(weights.count - 1, 0)))
        let widths = Self.widths(weights: weights, free: free, minimum: dense ? 1.5 : 5)
        var starts: [CGFloat] = []
        var next: CGFloat = 0
        for columnWidth in widths {
            starts.append(next)
            next += columnWidth + gap
        }
        self.starts = starts
        self.widths = widths
    }

    /// Shares `free` out by weight, holding any column that would come out under `minimum` at it and
    /// shrinking the rest to pay for it.
    private static func widths(weights: [Double], free: CGFloat, minimum: CGFloat) -> [CGFloat] {
        let count = weights.count
        var pinned: Set<Int> = []
        for _ in 0...count {
            let loose = (0..<count).filter { !pinned.contains($0) }
            let room = free - CGFloat(pinned.count) * minimum
            let total = loose.reduce(0.0) { $0 + max(weights[$1], 0) }
            // Nothing left to share by weight: equal columns.
            guard room > 0, total > 0 else {
                return [CGFloat](repeating: count > 0 ? free / CGFloat(count) : 0, count: count)
            }
            let narrow = loose.filter { CGFloat(max(weights[$0], 0) / total) * room < minimum }
            if narrow.isEmpty {
                return (0..<count).map { index in
                    pinned.contains(index) ? minimum : CGFloat(max(weights[index], 0) / total) * room
                }
            }
            pinned.formUnion(narrow)
        }
        return [CGFloat](repeating: count > 0 ? free / CGFloat(count) : 0, count: count)
    }
}
