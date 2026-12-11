//  BookMapView.swift
//  The map card on the Highlights tab: the whole book as columns, each as wide as its share and
//  marked with its highlights, the reader's place on it, and the "Jump to chapter" menu that does
//  the jumping on a phone — the columns themselves are too small a target for a finger. Bars stand on a
//  dashed baseline, a column not yet reached keeping its ghost track; while searching a matching column
//  is one bar in the match tint and the rest fall back to ghosts. Where the
//  page is wide, each column is a button of its own. Other readers with notes in a chapter show as
//  their faces over its column, never as marks.

import SwiftUI

struct BookMapView: View {
    let map: BookMap
    let mark: ReaderMark?
    /// The line a search leaves in the card.
    var summary: String?
    /// Whether a search is narrowing the map: the columns holding no match fall back to ghosts, and the
    /// rest are one bar each in the match tint.
    var searching = false
    /// The map before any filter, whose marks a search keeps as ghosts in the columns it empties.
    var ghost: BookMap?
    /// Whether choosing a chapter jumps to it. Off while the search field is up, which lists rows only.
    var jumps = true
    /// Who wrote the notes that are not the reader's own, for the faces over their columns.
    var authors: SharedNoteIndex = .none
    /// What the tab lists, singular, for each column's name.
    var noun = "highlight"
    /// Leads the jump menu's accessibility identifier.
    var idPrefix = "highlights"
    var onJump: (Int) -> Void

    @Environment(\.palette) private var palette
    @Environment(\.horizontalSizeClass) private var sizeClass

    private static let plateHeight: CGFloat = 64
    /// The bars' plot: the bars rise 54 from a dashed baseline 4 below them, in a frame 76 tall.
    private static let barPlot: CGFloat = 54
    private static let barFrame: CGFloat = 76
    /// Room above the plates for the marker's label, and the faces over a column.
    private static let labelRoom: CGFloat = 26
    private static let faceSize: CGFloat = 16

    /// Taken from the unfiltered map when there is one, so no filter turns bars into dots.
    private var isBars: Bool { (ghost ?? map).marks == .bars }
    private var frameHeight: CGFloat { isBars ? Self.barFrame : Self.plateHeight }
    /// Room below the dot plates for the column numbers; the bars have only the footer line.
    private var numberRoom: CGFloat { isBars ? 0 : 18 }

    /// Where the page is wide a column is a button, named for its chapter; on a phone it is decoration
    /// and the "Jump to chapter" menu does the jumping.
    private var columnsAreButtons: Bool { jumps && sizeClass == .regular }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            GeometryReader { proxy in
                columns(width: proxy.size.width)
            }
            .frame(height: Self.labelRoom + frameHeight + numberRoom)
            .accessibilityHidden(!columnsAreButtons)

            if summary != nil || showsJump || firstLabel != nil {
                HStack(spacing: 8) {
                    if let summary {
                        Text(summary)
                            .font(.ui(13))
                            .foregroundStyle(palette.ink1Color)
                    } else if let firstLabel {
                        Text(firstLabel)
                            .font(.monoUI(11))
                            .foregroundStyle(palette.ink3Color)
                            .padding(.leading, 0)
                            .accessibilityHidden(true)
                    }
                    Spacer(minLength: 0)
                    if showsJump { jumpMenu }
                }
                .frame(minHeight: 25)
                .padding(.top, isBars ? 8 : 0)
                .padding(.bottom, 4)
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

    /// The bars' first label, at the left of the footer: the first column's number, once the line has
    /// no search summary in its place.
    private var firstLabel: String? {
        isBars && !searching && !map.columns.isEmpty ? BookMapRules.firstColumnLabel(map) : nil
    }

    // MARK: - Columns

    private func columns(width: CGFloat) -> some View {
        let frames = ColumnFrames(weights: map.columns.map { $0.weight }, width: width)
        let busiest = BookMapRules.busiest(map)
        // A search's ghosts are shares of the unfiltered book, not of the matches left in it.
        let ghostBusiest = ghost.map(BookMapRules.busiest) ?? busiest
        let numbered = BookMapRules.numberedColumns(weights: map.columns.map { $0.weight })
        let below = Self.labelRoom + Self.plateHeight + 4
        return ZStack(alignment: .topLeading) {
            ForEach(map.columns) { column in
                control(column, width: frames.widths[column.index], busiest: busiest, ghostBusiest: ghostBusiest)
                .offset(x: frames.starts[column.index], y: Self.labelRoom)
                faces(column, start: frames.starts[column.index], width: width)
                if !isBars && numbered.contains(column.index) {
                    // The last label ends at the plot's edge however many digits it has.
                    let last = column.index == map.columns.count - 1 && column.index > 0
                    Text("\(column.index + 1)")
                        .font(.monoUI(10))
                        .foregroundStyle(palette.ink3Color)
                        .accessibilityHidden(true)
                        .frame(width: 60, alignment: last ? .trailing : .leading)
                        .offset(x: last ? width - 60 : frames.starts[column.index], y: below)
                }
            }
            if let mark {
                marker(mark, frames: frames, width: width)
            }
        }
        .frame(width: width, alignment: .topLeading)
    }

    /// A column, which jumps to its chapter when it holds anything and the columns are buttons.
    @ViewBuilder
    private func control(
        _ column: MapColumn, width: CGFloat, busiest: Int, ghostBusiest: Int
    ) -> some View {
        if columnsAreButtons, !column.isEmpty {
            Button {
                Haptics.select()
                onJump(column.index)
            } label: {
                drawn(column, width: width, busiest: busiest, ghostBusiest: ghostBusiest)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(columnLabel(column))
        } else {
            drawn(column, width: width, busiest: busiest, ghostBusiest: ghostBusiest)
        }
    }

    @ViewBuilder
    private func drawn(_ column: MapColumn, width: CGFloat, busiest: Int, ghostBusiest: Int) -> some View {
        if isBars {
            barColumn(column, width: width, busiest: busiest, ghostBusiest: ghostBusiest)
        } else {
            plate(column, width: width)
        }
    }

    /// "Chapter 4, 3 highlights, Notes from 5 club members".
    private func columnLabel(_ column: MapColumn) -> String {
        let label = BookMapRules.chapterLabel(column.title, highlights: column.highlights.count, noun: noun)
        let people = authors.people(in: column.highlights + column.others).count
        return people == 0 ? label : "\(label), \(BookMapRules.avatarsLabel(people))"
    }

    /// The faces of the other readers with notes in `column`, over it and kept inside the map.
    @ViewBuilder
    private func faces(_ column: MapColumn, start: CGFloat, width: CGFloat) -> some View {
        let people = authors.people(in: column.highlights + column.others)
        if !people.isEmpty {
            let stack = AvatarStack(people: people, size: Self.faceSize)
            stack
                .offset(
                    x: min(start, max(width - stack.width, 0)),
                    y: Self.labelRoom - Self.faceSize - 4
                )
        }
    }

    private func plate(_ column: MapColumn, width: CGFloat) -> some View {
        let ahead = mark.map { column.index > $0.column } ?? false
        let dimmed = ahead || (searching && column.isEmpty)
        return ZStack(alignment: .bottom) {
            RoundedRectangle(cornerRadius: 3, style: .continuous).fill(palette.bg2Color)
            dots(column, width: width)
        }
        .frame(width: width, height: Self.plateHeight)
        .clipped()
        .opacity(dimmed ? 0.45 : 1)
    }

    /// One dot per highlight, sized and wrapped to fit the column and sitting on its floor.
    private func dots(_ column: MapColumn, width: CGFloat) -> some View {
        let colors = column.highlights.map { $0.color }
        let layout = BookMapRules.dotLayout(
            count: colors.count, width: Double(width), height: Double(Self.plateHeight)
        )
        let size = CGFloat(layout.size)
        let gap = CGFloat(layout.gap)
        let rows = stride(from: 0, to: colors.count, by: layout.perRow).map {
            Array(colors[$0..<min($0 + layout.perRow, colors.count)])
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
        .padding(.bottom, CGFloat(BookMapRules.dotInset / 2))
    }

    /// A bars column: its bar on the dashed baseline, over a ghost track while the reader has yet to
    /// reach it. A search draws one bar in the match tint, or the column's ghosted marks if it holds none.
    private func barColumn(
        _ column: MapColumn, width: CGFloat, busiest: Int, ghostBusiest: Int
    ) -> some View {
        let ahead = mark.map { column.index > $0.column } ?? false
        let matches = column.highlights.count + column.others.count
        let ghosts = searching && column.isEmpty ? ghost?.columns[safe: column.index] : nil
        return VStack(spacing: 0) {
            ZStack(alignment: .bottom) {
                if ahead {
                    Rectangle().fill(palette.ink0Color.opacity(0.035))
                }
                if searching {
                    if matches > 0 {
                        Rectangle()
                            .fill(palette.bookText)
                            .frame(height: CGFloat(BookMapRules.matchBarHeight(matches: matches, plot: Double(Self.barPlot))))
                    } else if let ghosts {
                        stack(ghosts.highlights, busiest: ghostBusiest)
                            .opacity(0.1)
                    }
                } else {
                    stack(column.highlights, busiest: busiest)
                }
            }
            .frame(width: width, height: Self.barPlot, alignment: .bottom)
            Spacer(minLength: 4)
            Rectangle()
                .fill(palette.ink0Color.opacity(0.16))
                .frame(width: width, height: 2)
            Spacer(minLength: 0)
        }
        .frame(width: width, height: Self.barFrame)
    }

    /// One bar of `highlights`, as tall as its share of the busiest column, split by colour.
    private func stack(_ highlights: [Highlight], busiest: Int) -> some View {
        let count = highlights.count
        let height = count == 0 ? 0 : max(3, Self.barPlot * CGFloat(count) / CGFloat(max(busiest, 1)))
        return VStack(spacing: 0) {
            ForEach(Array(BookMapRules.colorMix(highlights).enumerated()), id: \.offset) { _, share in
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
        let reached = frames.widths[mark.column]
        // The bars' line reaches 6 above the plot and 8 below its baseline; the dots' plates, 10 above.
        let lineTop: CGFloat = isBars ? 6 : 10
        let lineHeight: CGFloat = isBars ? 68 : Self.plateHeight + 10
        return ZStack(alignment: .topLeading) {
            if isBars {
                // The outline round the column the reader is in, a little wider than the column.
                RoundedRectangle(cornerRadius: 3, style: .continuous)
                    .strokeBorder(palette.ink0Color.opacity(0.8), lineWidth: 1)
                    .frame(width: max(reached + 6, 11), height: 62)
                    .offset(
                        x: frames.starts[mark.column] + reached / 2 - max(reached + 6, 11) / 2,
                        y: Self.labelRoom - 4
                    )
            }
            Rectangle()
                .fill(palette.ink0Color)
                .frame(width: 2, height: lineHeight)
                .offset(x: x - 1, y: Self.labelRoom - lineTop)
            // The label hangs off the line, rather than centring on it, near either end of the map. It
            // overflows a zero-width frame at the line: a leading alignment guide would widen this stack
            // leftward and shift the line right by the label's width.
            Text("You \u{00B7} \(mark.percent)%")
                .font(.ui(11, weight: .semibold))
                .foregroundStyle(palette.bg0Color)
                .padding(.horizontal, 7)
                .frame(height: 17)
                .background(Capsule().fill(palette.ink0Color))
                .fixedSize()
                .frame(
                    width: 0, height: 17,
                    alignment: share < 0.14 ? .leading : (share > 0.86 ? .trailing : .center)
                )
                .offset(x: x, y: Self.labelRoom - 25)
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
                    // A chapter holding only other readers' notes counts none of the reader's.
                    Text(column.highlights.isEmpty ? column.title : "\(column.title) · \(column.highlights.count)")
                }
            }
        } label: {
            MenuPillLabel(title: "Jump to chapter")
        }
        .accessibilityLabel("Jump to chapter")
        .accessibilityIdentifier("\(idPrefix)-jump")
    }
}

/// Up to three overlapping faces, then "+N" for the rest, named for how many there are.
struct AvatarStack: View {
    let people: [ClubPerson]
    var size: CGFloat = 18

    @Environment(\.palette) private var palette

    private var overlap: CGFloat { size * 0.3 }
    private var shown: [ClubPerson] { Array(people.prefix(BookMapRules.avatarLimit)) }
    private var rest: Int { people.count - shown.count }

    /// How wide the stack stands, so a caller can keep it inside its bounds.
    var width: CGFloat {
        let faces = size + CGFloat(max(shown.count - 1, 0)) * (size - overlap)
        return faces + (rest > 0 ? 4 + CGFloat(String(rest).count + 1) * size * 0.4 : 0)
    }

    var body: some View {
        HStack(spacing: 4) {
            HStack(spacing: -overlap) {
                ForEach(shown) { person in
                    UserAvatar(id: person.userId, name: person.name, hasAvatar: person.hasAvatar, size: size)
                        .overlay(Circle().strokeBorder(palette.bg1Color, lineWidth: 1))
                }
            }
            if rest > 0 {
                Text("+\(rest)")
                    .font(.ui(size * 0.62, weight: .semibold))
                    .foregroundStyle(palette.ink1Color)
                    .fixedSize()
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(BookMapRules.avatarsLabel(people.count))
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
        .font(.ui(14, weight: .medium))
        .foregroundStyle(palette.bookText)
        .frame(height: 34)
        .tapReach()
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

private extension Array {
    subscript(safe index: Int) -> Element? { indices.contains(index) ? self[index] : nil }
}
