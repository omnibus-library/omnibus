//  RequestsWidget.swift
//  Where book requests stand, as a ring of counts folded into the groups the
//  Requests page uses, with the newest requests listed from 3x1. Tapping
//  opens Requests.

import SwiftUI

struct PieSlice: Equatable {
    var group: RequestGroupKey
    var count: Int64
}

/// The server's counts folded into the Requests page's groups, in its order. Chosen counts as
/// On its way, a request waiting on a version as Needs you for a reader who can pick it and as
/// Looking for one who can't, and Cancelled is in no slice.
func requestsPie(_ summary: RequestSummary, viewer: RequestViewer) -> [PieSlice] {
    let counts: [(RequestState, Int64)] = [
        (.looking, summary.looking), (.choose, summary.choose), (.chosen, summary.chosen),
        (.onItsWay, summary.onItsWay), (.ready, summary.ready), (.stuck, summary.stuck),
    ]
    var totals: [RequestGroupKey: Int64] = [:]
    for (state, count) in counts {
        totals[RequestsFlow.groupKey(of: state, viewer: viewer), default: 0] += count
    }
    return RequestGroupKey.allCases.compactMap { group in
        guard group != .cancelled, let count = totals[group], count > 0 else { return nil }
        return PieSlice(group: group, count: count)
    }
}

/// The newest requests the widget lists: the viewer's own, or every reader's, as many as `limit`.
func requestsListing(
    _ listings: [RequestListing], scope: RequestScope, viewer: RequestViewer, limit: Int
) -> [RequestListing] {
    let scoped = scope == .mine ? listings.filter { $0.request.userID == viewer.id } : listings
    return Array(scoped.prefix(limit))
}

/// The scope a Requests widget reads: its stored one, else Mine.
func requestsScope(of item: HomeItem) -> RequestScope {
    item.optionValue.flatMap(RequestScope.init(rawValue:)) ?? .mine
}

/// What an empty widget says: an offer to request a book for a reader who can start one, else that there are none.
func requestsNudge(canStart: Bool) -> String {
    canStart ? "Request a book" : "No requests yet"
}

/// Where a listed request stands in a few words.
func requestStatus(_ listing: RequestListing, viewer: RequestViewer) -> String {
    let group = RequestsFlow.groupKey(of: listing.request, viewer: viewer)
    switch group {
    case .needsYou: return "Choose a version"
    case .onItsWay:
        return BookRequestFlow.downloadPercent(listing.request).map { "On its way \u{b7} \($0)%" } ?? "On its way"
    default: return group.label
    }
}

struct RequestsWidget: View {
    let item: HomeItem
    let state: WidgetState<RequestsData>
    let retry: () -> Void

    @Environment(AppState.self) private var app
    @Environment(\.openDestination) private var openDestination
    @Environment(\.palette) private var palette

    private var viewer: RequestViewer { app.user.map(RequestViewer.init) ?? .nobody }
    private var scope: RequestScope { requestsScope(of: item) }

    var body: some View {
        WidgetFrame(
            item: item, state: state,
            trailing: { _ in item.size == .oneByOne ? nil : .label(scope == .mine ? "Mine" : "Everyone") },
            open: open, retry: retry
        ) { data in
            let slices = requestsPie(data.summary, viewer: viewer)
            if slices.isEmpty {
                WidgetNudge(text: requestsNudge(canStart: viewer.canStart), open: openRequestSheet)
            } else {
                content(data, slices: slices)
            }
        }
    }

    private func open() { openDestination(.requests) }

    /// Requests with the Request a book sheet up, for a reader who can start one; Requests clears the ask for anyone else.
    private func openRequestSheet() {
        Presentation.shared.requestSheetRequested = true
        open()
    }

    @ViewBuilder
    private func content(_ data: RequestsData, slices: [PieSlice]) -> some View {
        let total = slices.reduce(0) { $0 + $1.count }
        switch item.size {
        case .oneByOne:
            HStack(spacing: 6) {
                RequestPie(slices: slices, total: total, diameter: 62)
                // As many groups as the card has room for, in the Requests page's order.
                ViewThatFits(in: .vertical) {
                    ForEach((1...slices.count).reversed(), id: \.self) { shown in
                        Legend(slices: Array(slices.prefix(shown)), compact: true)
                    }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        case .twoByOne:
            HStack(spacing: 10) {
                RequestPie(slices: slices, total: total, diameter: 62)
                wideLegend(slices)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        case .threeByOne:
            HStack(spacing: 10) {
                RequestPie(slices: slices, total: total, diameter: 62)
                wideLegend(slices)
                newest(data, count: 1)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        case .twoByTwo, .threeByTwo:
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 10) {
                    RequestPie(slices: slices, total: total, diameter: 80)
                    Legend(slices: slices, columns: item.size == .threeByTwo ? 2 : 1)
                }
                Rectangle().fill(palette.line2Color).frame(height: 0.5)
                newest(data, count: 2)
                Spacer(minLength: 0)
                if viewer.canStart { requestButton }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
    }

    /// The key in two columns, named where the card is wide enough and counts alone where it isn't.
    private func wideLegend(_ slices: [PieSlice]) -> some View {
        ViewThatFits(in: .horizontal) {
            Legend(slices: slices, columns: 2)
            Legend(slices: slices, columns: 2, compact: true)
        }
    }

    /// The newest `count` requests, one line each: the title and where it stands.
    private func newest(_ data: RequestsData, count: Int) -> some View {
        let rows = requestsListing(data.listings, scope: scope, viewer: viewer, limit: count)
        return VStack(alignment: .leading, spacing: 4) {
            ForEach(rows, id: \.request.id) { row in
                Button { openDestination(.bookRequest(uuid: row.book.uuid)) } label: {
                    HStack(spacing: 8) {
                        Text(row.book.displayTitle)
                            .font(.ui(12, weight: .semibold))
                            .foregroundStyle(palette.ink0Color)
                            .lineLimit(1)
                        Spacer(minLength: 4)
                        Text(requestStatus(row, viewer: viewer))
                            .font(.ui(11))
                            .foregroundStyle(
                                RequestsFlow.groupKey(of: row.request, viewer: viewer) == .needsYou
                                    ? palette.accentColor : palette.ink2Color
                            )
                            .lineLimit(1)
                    }
                    .frame(minHeight: 26)
                    // A 44pt target around a 26pt row.
                    .padding(.vertical, 9)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .padding(.vertical, -9)
            }
        }
    }

    private var requestButton: some View {
        Button(action: openRequestSheet) {
            HStack(spacing: 6) {
                HomeGlyph(.plus, size: 16)
                Text("Request a book")
                    .font(.ui(12, weight: .semibold))
            }
            .foregroundStyle(palette.ink1Color)
            .frame(maxWidth: .infinity, minHeight: 32)
            .overlay(Capsule().strokeBorder(palette.lineColor, lineWidth: 1))
            .padding(.vertical, 6)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .padding(.vertical, -6)
    }
}

/// A ring of the request counts, the total in the middle, up to `diameter` across and smaller where the card is.
private struct RequestPie: View {
    let slices: [PieSlice]
    let total: Int64
    let diameter: CGFloat

    @Environment(\.palette) private var palette

    private var thickness: CGFloat { diameter > 70 ? 11 : 8 }

    private struct Arc: Identifiable {
        let group: RequestGroupKey
        let from: CGFloat
        let to: CGFloat
        var id: RequestGroupKey { group }
    }

    private var arcs: [Arc] {
        var start: CGFloat = 0
        var arcs: [Arc] = []
        for slice in slices {
            let end = start + CGFloat(slice.count) / CGFloat(max(total, 1))
            arcs.append(Arc(group: slice.group, from: start, to: end))
            start = end
        }
        return arcs
    }

    var body: some View {
        ZStack {
            Circle().stroke(palette.bg3Color, lineWidth: thickness)
            ForEach(arcs) { arc in
                Circle()
                    .trim(from: arc.from, to: arc.to)
                    .stroke(arc.group.tone.color(in: palette), style: StrokeStyle(lineWidth: thickness))
                    .rotationEffect(.degrees(-90))
            }
            Text("\(total)")
                .font(.display(diameter > 70 ? 26 : 20, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
        }
        .padding(thickness / 2)
        .aspectRatio(1, contentMode: .fit)
        .frame(maxWidth: diameter, maxHeight: diameter)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(total) requests")
    }
}

/// The groups as a key: a dot, the count and the group's name.
private struct Legend: View {
    let slices: [PieSlice]
    var columns = 1
    var compact = false

    @Environment(\.palette) private var palette

    var body: some View {
        let split = columns > 1 ? (slices.count + 1) / 2 : slices.count
        HStack(alignment: .top, spacing: 10) {
            column(Array(slices.prefix(split)))
            if columns > 1 { column(Array(slices.dropFirst(split))) }
        }
    }

    private func column(_ slices: [PieSlice]) -> some View {
        VStack(alignment: .leading, spacing: compact ? 0 : 4) {
            ForEach(slices, id: \.group) { slice in
                HStack(spacing: 5) {
                    Circle().fill(slice.group.tone.color(in: palette)).frame(width: compact ? 6 : 7, height: compact ? 6 : 7)
                    Text(compact ? "\(slice.count)" : "\(slice.count) \(slice.group.label.lowercased())")
                        .font(compact ? .monoUI(9.5) : .ui(10.5))
                        .foregroundStyle(palette.ink1Color)
                        .lineLimit(1)
                        .fixedSize()
                }
                // The comps' 12.5pt rows, which fit all five groups beside the ring on a 402pt phone.
                .frame(height: compact ? 12.5 : nil)
            }
        }
    }
}
