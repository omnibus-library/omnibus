//  BookMapView.swift
//  The map card on the Highlights tab: the whole book as columns, each as wide as its share and
//  marked with its highlights, the reader's place on it, and the "Jump to chapter" menu that does
//  the jumping — the columns themselves are too small a target for a finger.

import SwiftUI

struct BookMapView: View {
    let map: BookMap
    let mark: ReaderMark?
    /// The line a search leaves in the card, in place of the way to jump.
    var summary: String?
    /// Whether the columns holding nothing are dimmed, as while a search leaves most of them empty.
    var dimsEmptyColumns = false
    var onJump: (Int) -> Void

    @Environment(\.palette) private var palette

    private static let plateHeight: CGFloat = 64
    /// Room above the plates for the marker's label, and below them for the column numbers.
    private static let labelRoom: CGFloat = 26
    private static let numberRoom: CGFloat = 18

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            GeometryReader { proxy in
                columns(width: proxy.size.width)
            }
            .frame(height: Self.labelRoom + Self.plateHeight + Self.numberRoom)
            .accessibilityHidden(true)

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
        !dimsEmptyColumns && !map.filled.isEmpty
    }

    // MARK: - Columns

    private func columns(width: CGFloat) -> some View {
        let frames = ColumnFrames(weights: map.columns.map { $0.weight }, width: width)
        let busiest = max(1, map.columns.map { $0.highlights.count }.max() ?? 1)
        let numbered = BookMapRules.numberedColumns(weights: map.columns.map { $0.weight })
        return ZStack(alignment: .topLeading) {
            ForEach(map.columns) { column in
                plate(column, width: frames.widths[column.index], busiest: busiest)
                    .offset(x: frames.starts[column.index], y: Self.labelRoom)
                if numbered.contains(column.index) {
                    Text("\(column.index + 1)")
                        .font(.monoUI(10))
                        .foregroundStyle(palette.ink3Color)
                        .offset(x: frames.starts[column.index], y: Self.labelRoom + Self.plateHeight + 4)
                }
            }
            if let mark {
                marker(mark, frames: frames, width: width)
            }
        }
        .frame(width: width, alignment: .topLeading)
    }

    private func plate(_ column: MapColumn, width: CGFloat, busiest: Int) -> some View {
        let ahead = mark.map { column.index > $0.column } ?? false
        let dimmed = ahead || (dimsEmptyColumns && column.highlights.isEmpty)
        return ZStack(alignment: .bottom) {
            RoundedRectangle(cornerRadius: 3, style: .continuous).fill(palette.bg2Color)
            switch map.marks {
            case .dots: dots(column, width: width)
            case .bars: bar(column, busiest: busiest)
            }
        }
        .frame(width: width, height: Self.plateHeight)
        .clipped()
        .opacity(dimmed ? 0.45 : 1)
    }

    /// One dot per highlight, wrapped to the column's width and sitting on its floor.
    private func dots(_ column: MapColumn, width: CGFloat) -> some View {
        let size: CGFloat = 6
        let gap: CGFloat = 3
        let perRow = max(1, Int((width - 4 + gap) / (size + gap)))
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
        .padding(.bottom, 4)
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
            HStack(spacing: 4) {
                Text("Jump to chapter")
                Image(systemName: "chevron.up.chevron.down")
                    .font(.system(size: 11, weight: .semibold))
            }
            .font(.ui(14, weight: .medium))
            .foregroundStyle(palette.bookText)
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .accessibilityLabel("Jump to chapter")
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
