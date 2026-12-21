//  ShelvesWidget.swift
//  The reader's shelves as small fans of covers over their names, favorites
//  first. One shelf at 2x1, three at 3x1, two at 2x2 and four at 3x2; at 1x1
//  only how many there are. A shelf opens its page, the header the shelves.

import SwiftUI

/// How many shelves a Shelves widget draws.
func shelvesCount(size: WidgetSize) -> Int {
    switch size {
    case .oneByOne: 0
    case .twoByOne: 1
    case .threeByOne: 3
    case .twoByTwo: 2
    case .threeByTwo: 4
    }
}

/// The shelves a widget of `size` shows: favorites first, then the rest, each in the server's order.
/// shortcut: "recently updated" needs an updated_at the server doesn't send yet, so its order stands in.
func shelvesPick(_ previews: [ShelfPreview], size: WidgetSize) -> [ShelfPreview] {
    let favorites = previews.filter { $0.shelf.favorite == true }
    let others = previews.filter { $0.shelf.favorite != true }
    return Array((favorites + others).prefix(shelvesCount(size: size)))
}

struct ShelvesWidget: View {
    let item: HomeItem
    let state: WidgetState<[ShelfPreview]>
    let retry: () -> Void

    @Environment(\.openDestination) private var openDestination
    @Environment(\.palette) private var palette

    var body: some View {
        WidgetFrame(
            item: item, state: state,
            trailing: { shelves in
                item.size == .oneByOne || shelves.isEmpty
                    ? nil : .count("\(shelves.count) \(shelves.count == 1 ? "shelf" : "shelves")")
            },
            open: open, retry: retry
        ) { shelves in
            if shelves.isEmpty {
                WidgetNudge(text: "Make your first shelf", open: open)
            } else {
                content(shelves)
            }
        }
    }

    private func open() { openDestination(.shelves) }

    @ViewBuilder
    private func content(_ shelves: [ShelfPreview]) -> some View {
        let picked = shelvesPick(shelves, size: item.size)
        switch item.size {
        case .oneByOne:
            Button(action: open) {
                VStack(alignment: .leading, spacing: 1) {
                    Spacer(minLength: 0)
                    Text("\(shelves.count)")
                        .font(.display(30, weight: .semibold))
                        .foregroundStyle(palette.ink0Color)
                        .lineLimit(1)
                        .minimumScaleFactor(0.6)
                    Text(shelves.count == 1 ? "shelf" : "shelves")
                        .font(.ui(12))
                        .foregroundStyle(palette.ink2Color)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
            }
            .buttonStyle(.plain)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\(shelves.count) shelves")
        case .twoByOne, .threeByOne:
            tiles(picked, maxCoverWidth: 34)
        case .twoByTwo:
            tiles(picked, maxCoverWidth: 40)
        case .threeByTwo:
            VStack(spacing: 8) {
                tiles(Array(picked.prefix(2)), maxCoverWidth: 32)
                tiles(Array(picked.dropFirst(2)), maxCoverWidth: 32)
            }
        }
    }

    private func tiles(_ previews: [ShelfPreview], maxCoverWidth: CGFloat) -> some View {
        HStack(alignment: .top, spacing: 8) {
            ForEach(previews) { tile($0, maxCoverWidth: maxCoverWidth) }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
    }

    /// A fan of the shelf's covers as large as its tile leaves room for, over its name and count:
    /// the count under the name in a tall card, beside it in a one-row one.
    private func tile(_ preview: ShelfPreview, maxCoverWidth: CGFloat) -> some View {
        Button { openDestination(.shelf(id: preview.shelf.id)) } label: {
            VStack(spacing: 3) {
                FittedCoverFan(books: preview.covers, maxCoverWidth: maxCoverWidth)
                if item.size.rows > 1 {
                    name(preview)
                    Text(StatsFormat.counted(preview.shelf.bookCount, "book"))
                        .font(.ui(10.5))
                        .foregroundStyle(palette.ink2Color)
                        .lineLimit(1)
                } else {
                    HStack(spacing: 0) {
                        name(preview)
                        Text(" \u{b7} \(preview.shelf.bookCount)")
                            .font(.ui(10.5))
                            .foregroundStyle(palette.ink2Color)
                            .lineLimit(1)
                            .fixedSize()
                    }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(preview.shelf.name), \(StatsFormat.counted(preview.shelf.bookCount, "book"))")
    }

    private func name(_ preview: ShelfPreview) -> some View {
        Text(preview.shelf.name)
            .font(.ui(10.5, weight: .semibold))
            .foregroundStyle(palette.ink0Color)
            .lineLimit(1)
    }
}
