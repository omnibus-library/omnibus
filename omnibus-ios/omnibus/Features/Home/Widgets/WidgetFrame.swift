//  WidgetFrame.swift
//  The card every Home widget is drawn in: a quiet bg2 plate, the icon and
//  name that open the screen it summarises, and the one state it is in. A
//  widget in the middle of loading shows only a skeleton; one that failed
//  shows its name and a Retry; one with something to show hands the value to
//  its own content. The widget's content never decides these.

import SwiftUI

extension HomeWidgetKind {
    var title: String {
        switch self {
        case .currentRead: "Current Read"
        case .clubs: "Clubs"
        case .requests: "Requests"
        case .wishlist: "Wishlist"
        case .stats: "Stats"
        case .library: "Library"
        case .shelves: "Shelves"
        case .series: "Series"
        case .search: "Search"
        case .scanner: "Scanner"
        }
    }

    /// The glyph drawn in the widget's header.
    var glyph: HomeGlyphShape {
        switch self {
        case .currentRead, .library: .book
        case .clubs: .people
        case .requests: .download
        case .wishlist: .heart
        case .stats: .barChart
        case .shelves: .shelf
        case .series: .stack
        case .search: .search
        case .scanner: .scan
        }
    }
}

extension WidgetState {
    /// The loaded value turned into another, or failed when it can't be.
    func compactMap<R>(_ transform: (T) -> R?) -> WidgetState<R> {
        switch self {
        case .loading: .loading
        case .failed: .failed
        case let .loaded(value): transform(value).map { WidgetState<R>.loaded($0) } ?? .failed
        }
    }
}

extension WidgetData {
    var asCurrentRead: [ResumePoint]? { if case let .currentRead(value) = self { value } else { nil } }
    var asClubs: [ClubSummary]? { if case let .clubs(value) = self { value } else { nil } }
    var asRequests: RequestsData? { if case let .requests(value) = self { value } else { nil } }
    var asWishlist: [WishlistBook]? { if case let .wishlist(value) = self { value } else { nil } }
    var asStats: StatsData? { if case let .stats(value) = self { value } else { nil } }
    var asLibrary: LibraryData? { if case let .library(value) = self { value } else { nil } }
    var asShelves: [ShelfPreview]? { if case let .shelves(value) = self { value } else { nil } }
    var asSeries: [SeriesInProgress]? { if case let .series(value) = self { value } else { nil } }
}

/// What sits at a widget header's trailing edge.
enum WidgetHeaderTrailing {
    /// A mono, uppercase label: a scope or a sort.
    case label(String)
    /// A quiet count, such as "14 books".
    case count(String)
    /// An accent glyph, such as the figure a 1x1 Stats shows.
    case glyph(HomeGlyphShape)
}

struct WidgetFrame<Value, Content: View>: View {
    let item: HomeItem
    let state: WidgetState<Value>
    /// What the header says at its trailing edge, from what loaded.
    var trailing: (Value) -> WidgetHeaderTrailing? = { _ in nil }
    /// Whether the header shows once loaded; Current Read's cards state their own.
    var showsHeader = true
    /// Opens the screen the widget summarises; the header is its button.
    let open: () -> Void
    let retry: () -> Void
    @ViewBuilder let content: (Value) -> Content

    @Environment(\.palette) private var palette

    var body: some View {
        // The comps' spacing: 6pt under the header and 10pt at the foot, so a 402pt phone's cards hold every line.
        VStack(alignment: .leading, spacing: 6) {
            switch state {
            case .loading:
                WidgetSkeleton(size: item.size)
            case .failed:
                header(trailing: nil)
                failure
            case let .loaded(value):
                if showsHeader { header(trailing: trailing(value)) }
                content(value)
            }
        }
        .padding(.horizontal, 14)
        .padding(.top, 14)
        .padding(.bottom, 10)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(palette.bg2Color, in: RoundedRectangle(cornerRadius: Radius.xl, style: .continuous))
        .clipShape(RoundedRectangle(cornerRadius: Radius.xl, style: .continuous))
    }

    private func header(trailing: WidgetHeaderTrailing?) -> some View {
        Button(action: open) {
            HStack(spacing: 6) {
                HomeGlyph(item.kind.glyph, size: 18)
                    .foregroundStyle(palette.accentColor)
                Text(item.kind.title)
                    .font(.ui(13, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                // Only with something to push right: the spacer and its gap cost a 1x1's name its last letters.
                if trailing != nil {
                    Spacer(minLength: 4)
                    trailingView(trailing)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            // The target is 44pt tall; the layout only keeps the 18pt of the row.
            .padding(.vertical, 13)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .padding(.vertical, -13)
        .accessibilityLabel("Open \(item.kind.title)")
    }

    @ViewBuilder
    private func trailingView(_ trailing: WidgetHeaderTrailing?) -> some View {
        switch trailing {
        case let .label(text):
            Text(text.uppercased())
                .font(.monoUI(9.5))
                .tracking(0.6)
                .foregroundStyle(palette.ink2Color)
                .lineLimit(1)
        case let .count(text):
            Text(text)
                .font(.ui(11))
                .foregroundStyle(palette.ink2Color)
                .lineLimit(1)
        case let .glyph(shape):
            HomeGlyph(shape, size: 16)
                .foregroundStyle(palette.accentColor)
        case nil:
            EmptyView()
        }
    }

    private var failure: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 6) { failureText; retryButton }
            VStack(alignment: .leading, spacing: 0) { failureText; retryButton }
        }
    }

    private var failureText: some View {
        Text("Couldn\u{2019}t load")
            .font(.ui(13))
            .foregroundStyle(palette.ink1Color)
    }

    private var retryButton: some View {
        Button(action: retry) {
            Text("Retry")
                .font(.ui(13, weight: .semibold))
                .foregroundStyle(palette.accentColor)
                .frame(minWidth: 44, minHeight: 44, alignment: .leading)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// What a widget shows while it has nothing yet: blocks the size of its text and cover, and no words.
struct WidgetSkeleton: View {
    let size: WidgetSize

    @Environment(\.palette) private var palette

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            block(width: 80, height: 14)
            block(width: 150, height: 18)
            block(width: 100, height: 12)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .overlay(alignment: .topTrailing) {
            if size.columns > 1 { block(width: 42, height: 62) }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Loading")
    }

    private func block(width: CGFloat, height: CGFloat) -> some View {
        RoundedRectangle(cornerRadius: 6, style: .continuous)
            .fill(palette.bg3Color)
            .frame(maxWidth: width)
            .frame(height: height)
    }
}

/// What a widget with nothing to show says, and where it leads.
struct WidgetNudge: View {
    let text: String
    let open: () -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        Button(action: open) {
            Text("\(text)  \u{203A}")
                .font(.ui(13))
                .foregroundStyle(palette.ink1Color)
                .multilineTextAlignment(.leading)
                .frame(maxWidth: .infinity, minHeight: 44, alignment: .topLeading)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}
