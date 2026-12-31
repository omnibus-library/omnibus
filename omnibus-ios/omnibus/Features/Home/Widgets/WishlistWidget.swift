//  WishlistWidget.swift
//  The reader's own wishlist: how many books they want and which of them the
//  library now holds. Tapping opens Wishlists.

import SwiftUI

struct WishlistSummary: Equatable {
    var wanted: Int
    var arrived: Int
}

/// How many books are wanted, and how many of them the library now holds.
func wishlistSummary(_ books: [WishlistBook]) -> WishlistSummary {
    WishlistSummary(wanted: books.count, arrived: books.filter { !$0.holdings.isEmpty }.count)
}

struct WishlistWidget: View {
    let item: HomeItem
    let state: WidgetState<[WishlistBook]>
    let retry: () -> Void

    @Environment(\.openDestination) private var openDestination
    @Environment(\.palette) private var palette

    var body: some View {
        WidgetFrame(
            item: item, state: state,
            trailing: { books in
                item.size == .oneByOne || books.isEmpty
                    ? nil : .count(StatsFormat.counted(Int64(books.count), "book"))
            },
            open: open, retry: retry
        ) { books in
            if books.isEmpty {
                WidgetNudge(text: "Nothing wanted yet", open: open)
            } else {
                Button(action: open) { content(books) }
                    .buttonStyle(.plain)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(label(books))
            }
        }
    }

    /// The 1x1 fan's front cover width.
    private static let fanWidth: CGFloat = 24

    private func open() { openDestination(.wishlists) }

    private func label(_ books: [WishlistBook]) -> String {
        let summary = wishlistSummary(books)
        return "\(StatsFormat.counted(Int64(summary.wanted), "book")) wanted, \(summary.arrived) now in your library"
    }

    @ViewBuilder
    private func content(_ books: [WishlistBook]) -> some View {
        switch item.size {
        case .oneByOne:
            // 4pt from the fan's drawn edge to the count, as the comp has it, not from its frame; the number
            // level with the fan's top and "books" with its bottom.
            HStack(alignment: .top, spacing: 4 + CoverFan.trailingReach(covers: books.count, coverWidth: Self.fanWidth)) {
                CoverFan(books: books.map(\.book), coverWidth: Self.fanWidth)
                VStack(alignment: .leading, spacing: 0) {
                    Text("\(books.count)")
                        .font(.display(26, weight: .semibold))
                        .foregroundStyle(palette.ink0Color)
                    Spacer(minLength: 0)
                    Text(books.count == 1 ? "book" : "books")
                        .font(.ui(10))
                        .foregroundStyle(palette.ink2Color)
                }
                .frame(height: CoverFan.height(coverWidth: Self.fanWidth))
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        case .twoByOne, .threeByOne:
            covers(books, count: item.size == .twoByOne ? 4 : 6, width: 38)
        case .twoByTwo, .threeByTwo:
            VStack(alignment: .leading, spacing: 13) {
                Text(StatsFormat.counted(Int64(books.count), "book"))
                    .font(.ui(12))
                    .foregroundStyle(palette.ink1Color)
                covers(books, count: item.size == .twoByTwo ? 3 : 5, width: 52)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
    }

    /// A row of covers, each one the library now holds marked with a green dot.
    private func covers(_ books: [WishlistBook], count: Int, width: CGFloat) -> some View {
        HStack(alignment: .top, spacing: 10) {
            ForEach(books.prefix(count)) { wanted in
                BookCover(identity: CoverIdentity(wanted.book), size: .sm, cornerRadius: 4)
                    .frame(width: width)
                    .overlay(alignment: .topTrailing) {
                        if !wanted.holdings.isEmpty {
                            Circle()
                                .fill(palette.okColor)
                                .frame(width: 14, height: 14)
                                .overlay(Circle().strokeBorder(palette.bg2Color, lineWidth: 2))
                                .offset(x: 4, y: -4)
                        }
                    }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
