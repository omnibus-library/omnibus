//  HighlightsControls.swift
//  The small controls a Book Map tab is driven by: the tab's heading, the colour chips, the pill that
//  switches By chapter / All and where a search looks, and the sort menu. Shared by the book page's
//  Highlights and a club's Notes.

import SwiftUI

/// All and the five colours, one tap each. The colours are named only here: the map has no legend.
struct ColorChips: View {
    // The chips stand 31 and 32 tall; each reaches above and below to 44 for a finger.
    /// `nil` is All.
    let selection: HighlightColor?
    /// Leads each chip's accessibility identifier: `<prefix>-colour-rose`.
    var idPrefix = "highlights"
    var onSelect: (HighlightColor?) -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        HStack(spacing: 0) {
            Button {
                Haptics.select()
                onSelect(nil)
            } label: {
                Text("All")
                    .font(.ui(14, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
                    .padding(.horizontal, 16)
                    .frame(height: 31)
                    .background(
                        Capsule().fill(selection == nil ? palette.bg3Color : Color.clear)
                    )
                    .tapReach()
            }
            .buttonStyle(.plain)
            .accessibilityLabel("All colours")
            .accessibilityAddTraits(selection == nil ? .isSelected : [])
            .accessibilityIdentifier("\(idPrefix)-colour-all")

            ForEach(HighlightColor.allCases, id: \.self) { color in
                Spacer(minLength: 0)
                Button {
                    Haptics.select()
                    onSelect(color)
                } label: {
                    HighlightSwatch(color: color, ring: selection == color ? palette.ink0Color : nil, size: 20)
                        .frame(width: 44, height: 32)
                        .tapReach()
                }
                .buttonStyle(.plain)
                .accessibilityLabel(color.label)
                .accessibilityAddTraits(selection == color ? .isSelected : [])
                .accessibilityIdentifier("\(idPrefix)-colour-\(color.rawValue)")
            }
        }
    }
}

/// Grows a control's tap target evenly up and down to the 44-point minimum, without its row standing
/// that tall.
struct TapReach: Shape {
    static let minimum: CGFloat = 44

    func path(in rect: CGRect) -> Path {
        Path(rect.insetBy(dx: 0, dy: -max(0, (Self.minimum - rect.height) / 2)))
    }
}

extension View {
    func tapReach() -> some View {
        contentShape(TapReach())
    }
}

/// A pill of options with the chosen one raised: By chapter or All, and where a search looks.
struct PillSwitch<Option: Hashable>: View {
    let options: [Option]
    let selection: Option
    let label: (Option) -> String
    /// Whether the pill fills the width, its options sharing the room left over equally.
    var stretches = false
    /// Each option's accessibility identifier, when it needs one.
    var identifier: (Option) -> String? = { _ in nil }
    var onSelect: (Option) -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        Group {
            if stretches {
                SharedSlackRow(spacing: 0) { buttons }
            } else {
                HStack(spacing: 0) { buttons }
            }
        }
        .padding(2)
        .background(Capsule().fill(palette.bg2Color))
    }

    private var buttons: some View {
        ForEach(options, id: \.self) { option in
            Button {
                Haptics.select()
                onSelect(option)
            } label: {
                Text(label(option))
                    .font(.ui(13, weight: selection == option ? .semibold : .medium))
                    .foregroundStyle(selection == option ? palette.ink0Color : palette.ink2Color)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                    .padding(.horizontal, stretches ? 14 : 4)
                    .frame(width: stretches ? nil : 100)
                    .frame(maxWidth: stretches ? .infinity : nil)
                    .frame(height: 30)
                    .background(
                        Capsule().fill(selection == option ? palette.bg3Color : Color.clear)
                    )
                    .tapReach()
            }
            .buttonStyle(.plain)
            .accessibilityAddTraits(selection == option ? .isSelected : [])
            .accessibilityIdentifier(identifier(option) ?? "")
        }
    }
}

/// Its children at their natural widths, with the spare width shared among them equally: a long label
/// keeps its padding instead of being squeezed into an equal third. Short of room, each gives up width
/// in proportion, so the row never outgrows its proposal — the scope pill fits a 320-point phone.
struct SharedSlackRow: Layout {
    var spacing: CGFloat = 0

    /// Each child's width: its natural width plus an equal share of the slack, or scaled down to fit.
    static func widths(_ natural: [CGFloat], available: CGFloat?, spacing: CGFloat) -> [CGFloat] {
        let gaps = spacing * CGFloat(max(natural.count - 1, 0))
        let content = natural.reduce(0, +)
        guard let available, available.isFinite else { return natural }
        let room = max(available - gaps, 0)
        guard room >= content else { return natural.map { content > 0 ? $0 * room / content : 0 } }
        let slack = (room - content) / CGFloat(max(natural.count, 1))
        return natural.map { $0 + slack }
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let sizes = subviews.map { $0.sizeThatFits(.unspecified) }
        let natural = sizes.reduce(0) { $0 + $1.width } + spacing * CGFloat(max(subviews.count - 1, 0))
        let width = proposal.width.flatMap { $0.isFinite ? $0 : nil } ?? natural
        return CGSize(width: width, height: sizes.map(\.height).max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let sizes = subviews.map { $0.sizeThatFits(.unspecified) }
        let widths = Self.widths(sizes.map(\.width), available: bounds.width, spacing: spacing)
        var x = bounds.minX
        for (subview, width) in zip(subviews, widths) {
            subview.place(
                at: CGPoint(x: x, y: bounds.midY), anchor: .leading,
                proposal: ProposedViewSize(width: width, height: bounds.height)
            )
            x += width + spacing
        }
    }
}

/// The sort, named for the one in force with no heading restating it, over a menu of the five.
struct SortMenu: View {
    let selection: HighlightSort
    var onSelect: (HighlightSort) -> Void

    var body: some View {
        Menu {
            Picker("Sort", selection: Binding(
                get: { selection },
                set: { sort in
                    Haptics.select()
                    onSelect(sort)
                }
            )) {
                ForEach(HighlightSort.allCases, id: \.self) { Text($0.label).tag($0) }
            }
        } label: {
            MenuPillLabel(title: selection.label)
        }
    }
}

/// A tab's heading, with how many it holds beside it once there are any.
struct SectionHeading: View {
    let title: String
    let count: Int

    @Environment(\.palette) private var palette

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Text(title)
                .font(.display(30, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
                .accessibilityAddTraits(.isHeader)
            if count > 0 {
                Text("\(count)")
                    .font(.ui(17, weight: .medium))
                    .foregroundStyle(palette.ink2Color)
            }
        }
    }
}
