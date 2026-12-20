//  HomeGrid.swift
//  Draws Home's widgets where the arrangement puts them. Every widget carries
//  `home-widget-<kind>` and its size as its accessibility value, so a UI test
//  can read where each one sits and how big it is.

import SwiftUI

struct HomeGrid: View {
    let model: HomeModel
    let arrangement: HomeArrangement
    /// The width the grid is laid across: the scroll's, or both pages and the hinge.
    let width: CGFloat
    let openScanner: () -> Void

    var body: some View {
        let cells = arrangement.cells()
        ZStack(alignment: .topLeading) {
            ForEach(cells, id: \.item.kind) { cell in
                HomeWidgetView(model: model, item: cell.item, openScanner: openScanner)
                    .frame(width: cell.frame.width, height: cell.frame.height)
                    .accessibilityElement(children: .contain)
                    .accessibilityIdentifier("home-widget-\(cell.item.kind.rawValue)")
                    .accessibilityValue(cell.item.size.rawValue)
                    .offset(x: cell.frame.minX, y: cell.frame.minY)
            }
        }
        .frame(width: width, height: cells.map(\.frame.maxY).max() ?? 0, alignment: .topLeading)
        .animation(Motion.snap, value: cells)
    }
}

/// One widget, in the card for its kind.
struct HomeWidgetView: View {
    let model: HomeModel
    let item: HomeItem
    let openScanner: () -> Void

    @Environment(\.openDestination) private var openDestination

    var body: some View {
        let state = model.state(for: item)
        let retry = { model.retry(item) }
        switch item.kind {
        case .currentRead:
            CurrentReadWidget(
                item: item, state: state.compactMap(\.asCurrentRead), retry: retry,
                pageShown: { model.pageShown(.currentRead, page: $0) })
        case .clubs:
            ClubsWidget(
                item: item, state: state.compactMap(\.asClubs), retry: retry,
                pageShown: { model.pageShown(.clubs, page: $0) })
        case .requests:
            RequestsWidget(item: item, state: state.compactMap(\.asRequests), retry: retry)
        case .wishlist:
            WishlistWidget(item: item, state: state.compactMap(\.asWishlist), retry: retry)
        case .stats:
            StatsWidget(item: item, state: state.compactMap(\.asStats), retry: retry)
        case .library, .shelves, .series:
            WidgetFrame(item: item, state: state, open: open, retry: retry) { _ in EmptyView() }
        case .search, .scanner:
            WidgetFrame(item: item, state: WidgetState<Void>.loaded(()), open: open, retry: {}) { _ in
                EmptyView()
            }
        }
    }

    /// Where the widget's header leads.
    private func open() {
        Haptics.tap()
        switch item.kind {
        case .currentRead: openCurrentRead()
        case .clubs: openDestination(.clubs)
        case .requests: openDestination(.requests)
        case .wishlist: openDestination(.wishlists)
        case .stats: openDestination(.stats)
        case .library: Presentation.shared.requestedTab = .library
        case .shelves: openDestination(.shelves)
        case .series: openDestination(.seriesIndex)
        case .search: Presentation.shared.requestedTab = .search
        case .scanner: openScanner()
        }
    }

    /// Resumes the book Current Read leads with; with nothing in progress, opens the Library.
    private func openCurrentRead() {
        guard case let .loaded(data) = model.state(for: item), let point = data.asCurrentRead.map(currentReadCards)?.first else {
            Presentation.shared.requestedTab = .library
            return
        }
        resumeFromHome(point)
    }
}

/// Opens a book where its position was left, in the reader or the player by its format.
func resumeFromHome(_ point: ResumePoint) {
    let book = point.book
    if book.resumeFormat(for: point.record.format) == .audio {
        Presentation.shared.openPlayer(book, fileID: point.record.bookFileID)
    } else {
        Presentation.shared.openReader(book)
    }
}
