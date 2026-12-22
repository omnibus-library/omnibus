//  HomeView.swift
//  The Home tab: a page of widgets the reader arranges. One scroll on a phone,
//  two pages side by side where there is room (an open iPhone Duo, an iPad), a
//  wash behind the page from the book that leads it, and a toast the once its
//  layout had to be reset. The layout, loading and edits live in `HomeModel`.

import SwiftUI
import VisionKit

struct HomeView: View {
    @Binding var path: [Destination]
    /// Whether Home is the tab on screen, so leaving it ends an edit and returning refreshes it.
    var isSelected: Bool

    @Environment(AppState.self) private var app
    @State private var model: HomeModel?

    var body: some View {
        NavigationStack(path: $path) {
            Group {
                if let model {
                    HomeContent(model: model, isSelected: isSelected)
                } else {
                    ScreenBackground()
                }
            }
            .toolbar(.hidden, for: .navigationBar)
            .withDestinations()
        }
        .onAppear {
            guard model == nil else { return }
            model = HomeModel(store: HomeLayoutStore(), feeds: Self.feeds, context: HomeContext.make(user: app.user))
        }
    }

    private static var feeds: HomeFeeds {
        #if DEBUG
        return UITestHome.feeds
        #else
        return .live
        #endif
    }
}

/// The facts that decide which widgets this device and this reader can have.
enum HomeContext {
    @MainActor
    static func make(user: UserSummary?) -> AvailabilityContext {
        AvailabilityContext(
            clubsDisabled: !ClubsAvailability.shared.isAvailable,
            bookRequests: user?.bookRequests == true,
            hasCamera: hasCamera
        )
    }

    @MainActor
    private static var hasCamera: Bool {
        #if DEBUG
        return UITestHome.hasCamera(DataScannerViewController.isSupported)
        #else
        return DataScannerViewController.isSupported
        #endif
    }
}

private struct HomeContent: View {
    let model: HomeModel
    let isSelected: Bool

    @Environment(AppState.self) private var app
    @Environment(\.palette) private var palette
    @State private var scannerPresented = false
    @State private var addPresented = false
    /// The widget whose size picker is open, and the one lifted to be moved.
    @State private var sizing: HomeWidgetKind?
    @State private var lifted: HomeWidgetKind?

    /// How long the reset toast stays up.
    private static let toastSeconds = 5

    var body: some View {
        PaneGeometryReader { pane, proxy in
            let arrangement = HomeArrangement.resolve(
                size: pane.size, hinge: hinge(in: proxy, size: pane.size), placements: arranged, rows: rows)
            let edges = arrangement.contentEdges(width: pane.size.width)
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    topBar
                        .padding(.leading, edges.leading)
                        .padding(.trailing, pane.size.width - edges.trailing)
                    HomeGrid(
                        model: model, arrangement: arrangement, width: pane.size.width, ghost: ghost,
                        sizing: $sizing, lifted: $lifted, addWidget: { addPresented = true },
                        openScanner: { scannerPresented = true })
                }
                .padding(.bottom, 24)
            }
            .scrollIndicators(.hidden)
            .scrollDisabled(lifted != nil)
        }
        .background { wash }
        .overlay(alignment: .bottom) { toast }
        .sheet(isPresented: $scannerPresented) { CheckInView() }
        .sheet(isPresented: $addPresented) {
            AddWidgetSheet(model: model) { addPresented = false }
        }
        .task(id: model.feedKeys) { await model.refresh() }
        .task(id: model.resetNotice) {
            guard model.resetNotice else { return }
            try? await Task.sleep(for: .seconds(Self.toastSeconds))
            model.noticeShown()
        }
        .onChange(of: context) { _, now in model.update(context: now) }
        .onChange(of: isSelected) { _, selected in
            if selected { Task { await model.refresh() } } else { model.leave() }
        }
        .onChange(of: model.isEditing) { _, editing in
            if !editing { sizing = nil }
        }
        #if DEBUG
        .onAppear { applyDebugMode() }
        #endif
        .onChange(of: Presentation.shared.progressToken) { _, _ in
            Task { await model.refresh() }
        }
    }

    private var context: AvailabilityContext { HomeContext.make(user: app.user) }

    /// The shown widgets and, in edit mode, the empty slot after them: the first kind not on Home stands in for it.
    private var ghost: HomeWidgetKind? {
        guard model.isEditing, !model.addableWidgets.isEmpty else { return nil }
        let shown = Set(model.shownItems.map(\.kind))
        return HomeWidgetKind.allCases.first { !shown.contains($0) }
    }

    /// The shown widgets, each at its cell, and in edit mode the empty + outline after the last of them.
    private var arranged: [Placement] {
        let shown = model.shownPlacements
        guard let ghost else { return shown }
        return shown + [placeAfter(HomeItem(kind: ghost, size: .oneByOne), in: shown)]
    }

    /// The rows to draw: those the widgets use, and in edit mode the empty rows under them to drop a widget into.
    private var rows: Int {
        usedRows(model.shownPlacements) + (model.isEditing ? homeEditRows : 0)
    }

    #if DEBUG
    /// A screen link may open Home already editing, or with Add a Widget up.
    private func applyDebugMode() {
        guard let mode = DebugScreenLink.shared.takeHomeMode() else { return }
        model.startEditing()
        if mode == .add { addPresented = true }
    }
    #endif

    /// Where a vertical hinge divides Home, opened flat or partly, which the two pages keep either side of.
    private func hinge(in proxy: GeometryProxy, size: CGSize) -> ClosedRange<CGFloat>? {
        guard let fold = proxy.hinge, fold.isVertical, fold.divides(CGRect(origin: .zero, size: size)) else { return nil }
        return fold.frame.minX...fold.frame.maxX
    }

    // MARK: Chrome

    private var topBar: some View {
        HStack(spacing: 4) {
            Text("Home")
                .font(.display(34, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
                .accessibilityAddTraits(.isHeader)
            Spacer(minLength: Spacing.sm)
            controls
        }
        .padding(.top, 10)
        .padding(.bottom, 15)
    }

    @ViewBuilder
    private var controls: some View {
        if model.isEditing {
            roundButton("plus", label: "Add a widget", id: "home-add") { addPresented = true }
            Button {
                Haptics.tap()
                model.done()
            } label: {
                Text("Done")
                    .font(.ui(14, weight: .semibold))
                    .foregroundStyle(palette.accentInkColor)
                    .frame(width: 72, height: 36)
                    .background(Capsule().fill(palette.accentColor))
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("home-done")
        } else {
            roundButton("pencil", label: "Edit Home", id: "home-edit") {
                model.startEditing()
            }
            .overlay(alignment: .topTrailing) {
                if model.hasNewKinds {
                    Circle()
                        .fill(palette.accentColor)
                        .frame(width: 10, height: 10)
                        .overlay(Circle().strokeBorder(palette.bg0Color, lineWidth: 2))
                        .padding(.top, 4)
                        .padding(.trailing, 4)
                        .accessibilityElement()
                        .accessibilityLabel("New widgets available")
                        .accessibilityIdentifier("home-edit-dot")
                }
            }
        }
    }

    private func roundButton(
        _ symbol: String, label: String, id: String, action: @escaping () -> Void
    ) -> some View {
        Button {
            Haptics.tap()
            action()
        } label: {
            Image(systemName: symbol)
                .font(.system(size: 18, weight: .regular))
                .foregroundStyle(palette.ink1Color)
                .frame(width: 36, height: 36)
                .background(Circle().fill(palette.bg2Color))
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
        .accessibilityIdentifier(id)
    }

    // MARK: Behind and above the page

    /// The leading book's tone grading into the page, as the Continue card is washed; plain without one.
    private var wash: some View {
        ZStack(alignment: .top) {
            palette.bg0Color
            if let book = model.washBook {
                LinearGradient(
                    colors: [
                        CoverIdentity(book).tone.continueWash(onLightGround: palette.bg0.l > 0.5).color,
                        palette.bg0Color,
                    ],
                    startPoint: .top, endPoint: .bottom
                )
                .frame(height: 440)
                .transition(.opacity)
            }
        }
        .ignoresSafeArea()
        .animation(Motion.glide, value: model.washBook?.uuid)
    }

    @ViewBuilder
    private var toast: some View {
        if model.resetNotice {
            StageToast(text: "Home was reset to its starting layout")
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("home-toast")
                .padding(.horizontal, Spacing.screen)
                .padding(.bottom, Spacing.md)
                .transition(.move(edge: .bottom).combined(with: .opacity))
        }
    }
}
