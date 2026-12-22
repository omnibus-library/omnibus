//  HomeGrid.swift
//  Draws Home's widgets where the arrangement puts them, and in edit mode what
//  goes with them: an outline, a remove badge, a jiggle, the size picker over a
//  tapped widget, and a long press that lifts one and drags it onto empty cells.
//  Nothing reflows while a widget is held; the cells it would take show as a
//  dashed slot. Every widget carries `home-widget-<kind>` and its size as its
//  accessibility value, so a UI test can read where each one sits and how big it is.

import SwiftUI
import UIKit

struct HomeGrid: View {
    let model: HomeModel
    let arrangement: HomeArrangement
    /// The width the grid is laid across: the scroll's, or both pages and the hinge.
    let width: CGFloat
    /// The kind whose cell is drawn as the empty + outline, in edit mode.
    let ghost: HomeWidgetKind?
    /// The widget whose size picker is open.
    @Binding var sizing: HomeWidgetKind?
    /// The widget lifted by a long press, which the scroll holds still for.
    @Binding var lifted: HomeWidgetKind?
    let addWidget: () -> Void
    let openScanner: () -> Void

    @Environment(\.palette) private var palette
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var finger: CGPoint = .zero
    /// Where the lifted widget lands if it is let go, or nil when it lands nowhere.
    @State private var target: Placement?

    private static let space = "home-grid"

    var body: some View {
        let cells = arrangement.cells()
        let gaps = model.isEditing ? arrangement.gapFrames(lifted: lifted, target: target).map(GapSlot.init) : []
        ZStack(alignment: .topLeading) {
            ForEach(gaps) { gap in
                slot(radius: Radius.xl, lineWidth: 1.5, opacity: 0.35)
                    .frame(width: gap.frame.width, height: gap.frame.height)
                    .offset(x: gap.frame.minX, y: gap.frame.minY)
            }
            if let target, let box = arrangement.frame(of: target) {
                dropSlot(for: target.item, frame: box)
            }
            ForEach(cells, id: \.item.kind) { cell in
                if cell.item.kind == ghost {
                    outline(cell)
                } else {
                    widget(cell, order: cells.firstIndex { $0.item.kind == cell.item.kind } ?? 0)
                }
            }
        }
        .frame(width: width, height: arrangement.contentHeight(), alignment: .topLeading)
        .coordinateSpace(name: Self.space)
        .animation(reduceMotion ? nil : Motion.snap, value: cells)
    }

    // MARK: A widget

    private func widget(_ cell: GridCell, order: Int) -> some View {
        let kind = cell.item.kind
        let editing = model.isEditing
        let isLifted = lifted == kind
        let place = isLifted
            ? CGPoint(x: finger.x - cell.frame.width / 2, y: finger.y - cell.frame.height / 2)
            : cell.frame.origin
        return ZStack(alignment: .topLeading) {
            HomeWidgetView(model: model, item: cell.item, openScanner: openScanner)
                .frame(width: cell.frame.width, height: cell.frame.height)
                .allowsHitTesting(!editing)
                .overlay(alignment: .top) { outlineShape(for: cell.item).opacity(editing ? 1 : 0) }
                .modifier(Jiggle(active: editing && !reduceMotion && sizing != kind && !isLifted, order: order))
                .scaleEffect(isLifted ? 1.04 : 1)
                .shadow(color: .black.opacity(isLifted ? 0.4 : 0), radius: 14, y: 8)
                .contentShape(Rectangle())
                .gesture(
                    LiftGesture(
                        isEnabled: editing, space: Self.space, lift: { lift(cell) },
                        carry: { carry(kind, to: $0, size: cell.frame.size) }, drop: { drop(commit: $0) }))
                .gesture(TapGesture().onEnded { sizing = kind }, including: editing ? .all : .subviews)
                .accessibilityElement(children: editing ? .ignore : .contain)
                .accessibilityIdentifier("home-widget-\(kind.rawValue)")
                .accessibilityValue(cell.item.size.rawValue)
                .accessibilityLabel(editing ? "\(kind.title) widget" : "")
                .accessibilityAddTraits(editing ? .isButton : [])
                .accessibilityActions { if editing { actions(for: kind) } }
                .popover(isPresented: picking(kind)) {
                    SizePicker(model: model, kind: kind) { sizing = nil }
                }
            if editing && !isLifted { badge(for: cell.item) }
        }
        .offset(x: place.x, y: place.y)
        .zIndex(isLifted ? 10 : 0)
    }

    /// The outline edit mode draws: ink at 45%, or the accent while the widget's size picker is open.
    private func outlineShape(for item: HomeItem) -> some View {
        let open = sizing == item.kind
        return RoundedRectangle(cornerRadius: item.isHero ? Radius.lg : Radius.xl, style: .continuous)
            .strokeBorder(open ? palette.accentColor : palette.ink0Color.opacity(0.45), lineWidth: open ? 2 : 1.5)
            .frame(height: item.isHero ? ContinueHeroLayout.cardHeight : nil)
            .allowsHitTesting(false)
    }

    private func picking(_ kind: HomeWidgetKind) -> Binding<Bool> {
        Binding(get: { sizing == kind }, set: { if !$0, sizing == kind { sizing = nil } })
    }

    /// The minus at a widget's top left: a 22pt disc inside a 44pt target.
    private func badge(for item: HomeItem) -> some View {
        Button {
            Haptics.tap()
            model.remove(item.kind)
        } label: {
            ZStack {
                Circle()
                    .fill(palette.bg3Color)
                    .frame(width: 22, height: 22)
                    .overlay(Circle().strokeBorder(palette.bg0Color, lineWidth: 2))
                Capsule().fill(palette.ink0Color).frame(width: 10, height: 2)
            }
            .frame(width: 44, height: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .offset(x: -18, y: -18)
        .accessibilityLabel("Remove \(item.kind.title)")
        .accessibilityIdentifier("home-remove-\(item.kind.rawValue)")
    }

    /// What VoiceOver can do to a widget in edit mode, in place of the long press and drag. Move earlier
    /// and Move later are offered only where an empty cell before or after the widget fits it.
    @ViewBuilder
    private func actions(for kind: HomeWidgetKind) -> some View {
        let shown = model.shownPlacements
        let earlier = nearestFit(shown, kind: kind, later: false)
        let later = nearestFit(shown, kind: kind, later: true)
        Button("Change size") { sizing = kind }
        Button("Remove") { model.remove(kind) }
        if let earlier { Button("Move earlier") { model.move(kind, toColumn: earlier.column, row: earlier.row) } }
        if let later { Button("Move later") { model.move(kind, toColumn: later.column, row: later.row) } }
    }

    // MARK: Lifting and dropping

    /// A long press lifts the widget where it sits; dragging then carries it. Nothing else moves while it
    /// is held, and the cells it would take show as a slot.
    private func lift(_ cell: GridCell) {
        lifted = cell.item.kind
        finger = CGPoint(x: cell.frame.midX, y: cell.frame.midY)
        target = dropTarget(of: cell.item.kind, topLeft: cell.frame.origin, arrangement: arrangement, ignoring: ghost)
        Haptics.tap()
    }

    /// The widget is drawn centred on the finger, so its top left is the finger less half its size.
    private func carry(_ kind: HomeWidgetKind, to point: CGPoint, size: CGSize) {
        finger = point
        let topLeft = CGPoint(x: point.x - size.width / 2, y: point.y - size.height / 2)
        let next = dropTarget(of: kind, topLeft: topLeft, arrangement: arrangement, ignoring: ghost)
        if let next, next != target { Haptics.select() }
        target = next
    }

    /// Letting go over a target moves that widget there, and over none puts it back. A gesture the system
    /// cancelled or failed puts it back too, so it never moves.
    private func drop(commit: Bool) {
        if commit, let lifted, let target { model.move(lifted, toColumn: target.column, row: target.row) }
        lifted = nil
        target = nil
    }

    // MARK: The empty slots

    /// A dashed slot, the Drop Slot look: a faint fill under a dashed outline. Decoration, so no touch and
    /// nothing for VoiceOver.
    private func slot(radius: CGFloat, lineWidth: CGFloat, opacity: Double) -> some View {
        RoundedRectangle(cornerRadius: radius, style: .continuous)
            .fill(palette.ink0Color.opacity(0.04))
            .overlay(
                RoundedRectangle(cornerRadius: radius, style: .continuous)
                    .strokeBorder(
                        palette.ink0Color.opacity(opacity), style: StrokeStyle(lineWidth: lineWidth, dash: [6, 5]))
            )
            .allowsHitTesting(false)
            .accessibilityHidden(true)
    }

    /// Where the lifted widget lands: the stronger dashed slot, behind the widgets.
    private func dropSlot(for item: HomeItem, frame: CGRect) -> some View {
        slot(radius: item.isHero ? Radius.lg : Radius.xl, lineWidth: 2, opacity: 0.8)
            .frame(width: frame.width, height: item.isHero ? ContinueHeroLayout.cardHeight : frame.height)
            .offset(x: frame.minX, y: frame.minY)
    }

    private func outline(_ cell: GridCell) -> some View {
        Button(action: addWidget) {
            RoundedRectangle(cornerRadius: Radius.xl, style: .continuous)
                .fill(palette.ink0Color.opacity(0.03))
                .overlay(
                    RoundedRectangle(cornerRadius: Radius.xl, style: .continuous)
                        .strokeBorder(palette.ink0Color.opacity(0.32), style: StrokeStyle(lineWidth: 1.5, dash: [6, 5]))
                )
                .overlay(
                    Image(systemName: "plus")
                        .font(.system(size: 28, weight: .light))
                        .foregroundStyle(palette.ink0Color)
                )
        }
        .buttonStyle(.plain)
        .frame(width: cell.frame.width, height: cell.frame.height)
        .offset(x: cell.frame.minX, y: cell.frame.minY)
        .accessibilityLabel("Add a widget")
        .accessibilityIdentifier("home-add-outline")
    }
}

/// A gap in the grid, named by where it starts so a slot that stays put keeps its identity when the others change.
private struct GapSlot: Identifiable {
    let frame: CGRect
    var id: String { "\(Int(frame.minX)),\(Int(frame.minY))" }
}

/// A slight, alternating wobble while Home is being arranged, still for a reader who asked for less motion.
private struct Jiggle: ViewModifier {
    let active: Bool
    let order: Int

    func body(content: Content) -> some View {
        TimelineView(.animation(minimumInterval: 1.0 / 30, paused: !active)) { context in
            let phase = context.date.timeIntervalSinceReferenceDate * 14 + Double(order) * 1.3
            content.rotationEffect(.degrees(active ? sin(phase) * 0.8 * (order.isMultiple(of: 2) ? 1 : -1) : 0))
        }
    }
}

/// One widget, in the card for its kind.
struct HomeWidgetView: View {
    let model: HomeModel
    let item: HomeItem
    let openScanner: () -> Void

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
        case .library:
            LibraryWidget(item: item, state: state.compactMap(\.asLibrary), retry: retry)
        case .shelves:
            ShelvesWidget(item: item, state: state.compactMap(\.asShelves), retry: retry)
        case .series:
            SeriesWidget(item: item, state: state.compactMap(\.asSeries), retry: retry)
        case .search:
            SearchWidget(item: item)
        case .scanner:
            ScannerWidget(item: item, scan: openScanner)
        }
    }

}

/// Opens a book where its position was left, in the reader or the player by its format.
@MainActor
func resumeFromHome(_ point: ResumePoint) {
    let book = point.book
    if book.resumeFormat(for: point.record.format) == .audio {
        Presentation.shared.openPlayer(book, fileID: playerFileID(for: point))
    } else {
        Presentation.shared.openReader(book)
    }
}

/// The file the player opens `point`'s book on: the recorded one only for a place in the audiobook, since an
/// ebook place names the ebook's file.
func playerFileID(for point: ResumePoint) -> Int64? {
    point.record.format == .audio ? point.record.bookFileID : nil
}

/// The long press that lifts a widget and then carries it. UIKit's recognizer claims the touch only once the
/// finger is held still, so a swipe that starts on a widget scrolls and a quick tap goes to the size picker;
/// SwiftUI's long press sequenced before a drag held every touch it began on.
private struct LiftGesture: UIGestureRecognizerRepresentable {
    let isEnabled: Bool
    /// The coordinate space the carried position is reported in.
    let space: String
    let lift: () -> Void
    let carry: (CGPoint) -> Void
    /// Called with whether the touch ended, which commits the drop, rather than being cancelled or failing.
    let drop: (Bool) -> Void

    func makeUIGestureRecognizer(context: Context) -> UILongPressGestureRecognizer {
        let recognizer = UILongPressGestureRecognizer()
        recognizer.minimumPressDuration = 0.4
        return recognizer
    }

    func updateUIGestureRecognizer(_ recognizer: UILongPressGestureRecognizer, context: Context) {
        recognizer.isEnabled = isEnabled
    }

    func handleUIGestureRecognizerAction(_ recognizer: UILongPressGestureRecognizer, context: Context) {
        switch recognizer.state {
        case .began: lift()
        case .changed: carry(context.converter.location(in: .named(space)))
        case .ended: drop(true)
        case .cancelled, .failed: drop(false)
        default: break
        }
    }
}
