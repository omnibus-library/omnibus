//  ReaderView.swift
//  Native chrome around the epub.js stage: tap zones for page turns, an
//  auto-hiding top/bottom bar, the sheets, and the passage menu that turns a
//  selection into a highlight, a note, or a quote card.

import SwiftUI
import Translation

/// A position worth being able to get back to after a scrub.
struct ReturnPoint: Equatable {
    let cfi: String
    let page: Int
}

struct ReaderView: View {
    let book: Book

    init(book: Book) {
        self.book = book
        _shared = State(initialValue: SharedHighlightsModel(bookUUID: book.uuid))
    }

    @Environment(\.palette) private var palette
    @Environment(\.dismiss) private var dismiss
    @Environment(AppState.self) private var appState
    @Environment(AudioPlayer.self) private var audio
    @Environment(\.sideBarEdge) private var sideBarEdge
    @Environment(\.layoutDirection) private var layoutDirection

    /// Opened at a place the book page asked for, which automatic resume must not move.
    @State private var openedAtAskedPlace = false
    @State private var controller = ReaderController()
    /// Others' highlights in this book.
    @State private var shared: SharedHighlightsModel
    /// The reading view opens bare, the way a book does — the buttons are one
    /// centre tap away, and opening onto them puts chrome over the first page
    /// of every book for someone who only wanted to read.
    @State private var chromeVisible = false
    @State private var showSettings = false
    @State private var showContents = false
    @State private var contentsTab: ReaderContentsSheet.Tab = .contents
    @State private var showMenu = false
    @State private var highlights: [Highlight] = []
    /// Only the count is needed here — the list itself is the sheet's business.
    @State private var bookmarkCount = 0
    /// Where a scrub started, so there's a way back from a mis-drag.
    @State private var returnPoint: ReturnPoint?
    /// Live position while the Contents row is being scrubbed, driving the
    /// chapter/page readout above it.
    @State private var scrubFraction: Double?
    @State private var syncHereLabel = "Synced here"
    /// Flips the ribbon solid for a beat after saving a bookmark — the only
    /// confirmation that an instant, invisible action actually happened.
    @State private var justBookmarked = false
    /// The highlight whose note is being written, driving the composer sheet.
    @State private var noteTarget: Highlight?
    /// The passage being turned into a card, driving the quote sheet.
    @State private var quoteTarget: QuoteRequest?
    /// Translation is a system presentation over the reader, not a sheet of
    /// ours, so it needs its own live text rather than an optional target.
    @State private var translateText = ""
    @State private var showTranslate = false
    /// True while a selection handle is under a finger. The menu comes down
    /// for the duration — one that chases a drag can't be read, and Books
    /// likewise brings it back only on release.
    @State private var adjustingSelection = false
    @State private var startCFI: String?
    /// The record the reader actually opened on, so a later answer from the
    /// server can be judged newer or older than what this device knew.
    @State private var openedProgress: ProgressRecord?
    /// The CFI the server and outbox already hold: the one the reader opened
    /// on, then each one saved since. Re-saving it is not a move (#1972).
    @State private var savedCFI: String?
    /// Whether either side held a position for this book; a close saves an
    /// unmoved landing only once the server has said `nowhere`.
    @State private var stored: PositionSync.Stored = .unsettled
    /// A further position another device reached, waiting on the reader to
    /// accept it. Never applied on its own.
    @State private var syncOffer: String?
    /// The cross-format candidate ("you listened further"), offered the
    /// same way — never applied on its own.
    @State private var crossOffer: CrossFormatCandidate?
    @State private var didConfigure = false
    /// When the current stretch of reading began, or `nil` while the app is in
    /// the background. Cleared and restarted across a backgrounding rather than
    /// run from open to close, because what goes to the server is *reading*
    /// time: a wall-clock span counted a book left open overnight as eight
    /// hours read.
    @State private var sessionStart: Date?
    /// Governs whether a relocate is also pushed over the network, on top of
    /// the unconditional local write every one of them gets (#1666).
    @State private var pushThrottle = PositionPushThrottle(interval: 4)
    /// Auto read-status for the open book — unread marks reading on open, the
    /// book's end marks finished. Created in `prepare`, driven by relocates.
    @State private var autoStatus: ReadStatusAuto?
    /// The full player, raised over the page from the audio dock — a sheet
    /// rather than the app-global cover, so the book stays open underneath.
    @State private var showPlayer = false
    /// Who the selection's highlight will be shown to, once the reader picks;
    /// nil keeps the default. Forgotten with the selection.
    @State private var audiencePick: SetAudience?
    /// Why changing a highlight's audience failed, for an alert.
    @State private var audienceError: String?
    /// Audience changes in flight, and what the server last stored for each.
    @State private var audienceWrites = StoredAudiences<Highlight>()

    /// How long a single stretch of reading may run before it is reported as
    /// its own session rather than held until the book closes.
    private static let sessionCheckpointInterval: TimeInterval = 300

    private var bridge = ReaderBridge.shared
    private var myClubs = MyClubs.shared

    var body: some View {
        ZStack {
            readerPage.ignoresSafeArea()

            if didConfigure {
                ReaderWebView(controller: controller, bookUUID: book.uuid)
                    // Full-bleed alone; with the audio dock up, respecting the
                    // bottom inset ends the stage above the bar, and the
                    // glue's ResizeObserver re-paginates to the shorter page.
                    .ignoresSafeArea(edges: audio.isActive ? [.top, .horizontal] : .all)
                    .opacity(controller.isReady ? 1 : 0)
                    // Fade the first paint in rather than letting a
                    // half-laid-out page flash — the reader is the one surface
                    // where a transient wrong state is most visible.
                    .animation(Motion.page, value: controller.isReady)
            }

            if !controller.isReady && !controller.failed {
                LoadingView(label: "Opening \(book.displayTitle)")
            }

            if controller.failed {
                ErrorStateView(
                    message: controller.failureMessage ?? "This book couldn't be opened."
                ) { dismiss() }
            }

            persistentIndicators

            if let syncOffer {
                SyncOfferBanner(
                    onGo: {
                        controller.display(syncOffer)
                        startCFI = syncOffer
                        dismissSyncOffer()
                    },
                    onDismiss: dismissSyncOffer
                )
                .transition(.move(edge: .bottom).combined(with: .opacity))
            } else if let cross = crossOffer, let pct = cross.percent {
                SyncOfferBanner(
                    title: cross.sourceAhead == false
                        ? "Audiobook is earlier in the book"
                        : "Listened further in the audiobook",
                    detail: cross.sourceAhead == false
                        ? "Your listening maps to about \(pct)% — before this page."
                        : "Your listening maps to about \(pct)% through.",
                    onGo: {
                        // Full-precision jump; the integer pct is display copy.
                        controller.seek(toFraction: cross.fraction ?? Double(pct) / 100.0)
                        dismissCrossOffer(cross)
                    },
                    onDismiss: { dismissCrossOffer(cross) }
                )
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }

            // Sits under the chrome so the menu's own rows stay tappable, and
            // over the page so a tap outside closes the menu instead of
            // turning a page behind it.
            if showMenu {
                Color.clear
                    .contentShape(Rectangle())
                    .ignoresSafeArea()
                    .onTapGesture { closeMenu() }
            }

            chrome

            // Scoped to the passage surfaces: the chrome and the banners have
            // motion of their own, and a menu arriving must not spring them.
            ZStack {
                selectionLayer
                passageMenu
            }
            .animation(Motion.snap, value: passage?.id)
        }
        // The audio dock: the tab shell's mini bar, kept on screen while
        // reading so a running audiobook stays controllable — the immersive
        // read the web reader ships as its docked bar (#1133).
        .safeAreaInset(edge: .bottom, spacing: 0) {
            VStack(spacing: 0) {
                if audio.isActive {
                    MiniPlayerBar(onExpand: { showPlayer = true })
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
            .animation(Motion.glide, value: audio.isActive)
        }
        // The page ignores the safe area outright, so a keyboard inset lifts
        // the chrome alone and parks it mid-prose. Nothing types here, but
        // `NoteComposer` autofocuses and SwiftUI hands the presenter that inset
        // too (#2220). On the modified view, never the inset's content, which
        // the keyboard has already shrunk (#2102).
        .ignoresSafeArea(.keyboard, edges: .bottom)
        .statusBarHidden(controller.hidesStatusBar(chromeVisible: chromeVisible))
        .persistentSystemOverlays(chromeVisible ? .automatic : .hidden)
        // The status bar sits on the page, so it has to read against the
        // reading theme — white-on-white otherwise. Sheets opt back out below.
        .preferredColorScheme(pageScheme)
        .task { await prepare() }
        .modifier(SharedHighlightsSync(model: shared, controller: controller))
        .onChange(of: tapOpensNothing) { _, nothing in
            // A highlight gone from under its menu: end the tap, or the page keeps it open.
            if nothing { controller.tappedAnnotation = nil }
        }
        // For the passage menu's Seen by: which of your clubs are reading this book.
        .task { await myClubs.refresh() }
        .onChange(of: passage?.id) { _, _ in audiencePick = nil }
        .task(id: passage?.id) { await adoptLandedHighlight() }
        .alert(
            "Couldn\u{2019}t change who can see it",
            isPresented: Binding(get: { audienceError != nil }, set: { if !$0 { audienceError = nil } })
        ) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(audienceError ?? "")
        }
        // An iPhone Duo's bar column, which the page takes back; the status bar stays hidden there.
        .onChange(of: sideBarEdge, initial: true) { _, edge in
            controller.sideColumnEdge = edge?.rectEdge(in: layoutDirection)
        }
        // The glue owns tap zones and swipe-to-turn inside the page; a centre
        // tap arrives here as a token rather than us layering a gesture view
        // over the web view and starving it of touches.
        .onChange(of: controller.chromeToggleToken) { _, _ in
            withAnimation(Motion.settle) {
                chromeVisible.toggle()
                // Hiding the chrome takes the menu with it — it hangs off the
                // button that just left.
                if !chromeVisible { showMenu = false }
            }
        }
        .onChange(of: controller.location?.cfi) { old, _ in
            // The boot restore's nil→CFI transition, and a rotation or
            // resize's corrected re-pagination, are echoes of a position the
            // reader already reported — persisting one stamps a fresh clock
            // on an unmoved row and shadows a newer audiobook spot at the
            // cross-format clock gate (the same #1972 class the web reader
            // suppresses via echo-tagged relocates; issue #2081, AC2). `old
            // != nil` alone only catches the boot case — a rotation is a
            // genuine CFI→CFI transition — so `isMovement` (decoded from the
            // glue's `echo` flag) is the one that actually matters; `old !=
            // nil` stays as a defensive belt for a relocate that somehow
            // arrives untagged.
            guard old != nil, controller.location?.isMovement == true else { return }
            Task { await persist(force: false) }
        }
        // Every relocate, not only an end-of-book transition. The tracker's
        // opening status fetch is the one a book opened offline always loses,
        // and it retries from here — so a reader who reconnects mid-book still
        // has the book marked before they close it (#2289).
        .onChange(of: controller.location?.cfi) { _, _ in
            let atEnd = controller.location?.atEnd ?? false
            Task { await autoStatus?.positionChanged(atEnd: atEnd) }
        }
        // A handle drag ends when the finger lifts — unless the selection goes
        // out from under it first, which a re-pagination does (the glue drops
        // the selection on `relocated`, and a rotation or the audio dock
        // appearing re-paginates). The handles leave the hierarchy mid-gesture,
        // SwiftUI never delivers `onEnded`, and the flag would pin the passage
        // menu shut for the rest of the session.
        .onChange(of: controller.selection == nil) { _, gone in
            if gone { adjustingSelection = false }
        }
        .onChange(of: bridge.pendingCFI) { _, cfi in
            guard let cfi else { return }
            controller.display(cfi)
            bridge.pendingCFI = nil
        }
        // If playback closes while the player sheet is up, the sheet's
        // content would be empty — take it down with the book.
        .onChange(of: audio.isActive) { _, active in
            if !active { showPlayer = false }
        }
        .onDisappear {
            Task { await finish() }
        }
        // The sheets are app surfaces, not page surfaces, so they stay on the
        // app's appearance even when the page is set to Light or Sepia.
        .sheet(isPresented: $showSettings) {
            ReaderSettingsSheet(controller: controller)
                .preferredColorScheme(appScheme)
        }
        .sheet(isPresented: $showContents) {
            ReaderContentsSheet(
                book: book,
                controller: controller,
                highlights: highlights,
                initialTab: contentsTab,
                onRemoveHighlight: { highlight in
                    Task { await removeHighlight(highlight) }
                },
                onBookmarkCountChanged: { bookmarkCount = $0 }
            )
            .preferredColorScheme(appScheme)
        }
        .sheet(item: $noteTarget) { highlight in
            NoteComposer(quote: highlight.text, existing: highlight.note) { note in
                Task { await saveNote(note, on: highlight) }
            }
            .preferredColorScheme(appScheme)
        }
        .sheet(item: $quoteTarget) { request in
            QuoteCardSheet(quote: request.text, book: book)
                .preferredColorScheme(appScheme)
        }
        // A cover, not a sheet: the player is full-bleed wherever it opens,
        // and its own swipe-down is the dismissal — a sheet's pan would race
        // that gesture for the same finger.
        .fullScreenCover(isPresented: $showPlayer) {
            if let audioBook = audio.book {
                PlayerView(book: audioBook, fileID: audio.fileID)
                    .preferredColorScheme(appScheme)
            }
        }
        .translationPresentation(isPresented: $showTranslate, text: translateText)
    }

    // MARK: - Passage menu

    /// A passage worth a menu: either a live selection, or a highlight already
    /// on the page that was tapped — the reader's own, others' on one dotted
    /// line, or both. One menu serves them all — the verbs are the same, and
    /// only whether there is already a colour differs.
    private enum Passage: Equatable {
        case selection(SelectionData)
        case highlight(Highlight, SharedLineList?, [PageRect])
        case others(SharedLineList, line: Int64, [PageRect])

        var rects: [PageRect] {
            switch self {
            case .selection(let selection): selection.rects
            case .highlight(_, _, let rects), .others(_, _, let rects): rects
            }
        }

        /// Others' highlights on the tapped line.
        var list: SharedLineList? {
            switch self {
            case .selection: nil
            case .highlight(_, let list, _): list
            case .others(let list, _, _): list
            }
        }

        /// Identity for the menu, so moving to another passage fades in at the
        /// new one rather than sliding the menu across the page.
        var id: String {
            switch self {
            case .selection(let selection): "sel:\(selection.cfiRange ?? selection.text)"
            // Handle or row id, not the anchor: a Kobo-origin highlight has no
            // CFI, and two of them would otherwise share one identity. The
            // handle outlives the swap from a stand-in id to the server's, so
            // an open menu isn't torn down and brought back for it.
            case .highlight(let highlight, _, _): "hl:\(highlight.pathID)"
            case .others(_, let line, _): "line:\(line)"
            }
        }
    }

    private var passage: Passage? {
        if let tapped = controller.tappedAnnotation.flatMap(tappedPassage) { return tapped }
        guard let selection = controller.selection,
              !selection.dragging,
              !adjustingSelection,
              !selection.rects.isEmpty
        else { return nil }
        return .selection(selection)
    }

    private func tappedPassage(_ tap: AnnotationTapData) -> Passage? {
        let list = tap.line.flatMap { SharedLineList($0, from: shared.shown) }
        // Both, so the menu covers neither the tinted line nor the reader's own words.
        let rects = (tap.rects + (tap.line?.rects ?? [])).sorted { $0.y < $1.y }
        if let own = tappedHighlight(tap) { return .highlight(own, list, rects) }
        guard let list, let line = tap.line?.ids.first else { return nil }
        return .others(list, line: line, rects)
    }

    private var tapOpensNothing: Bool {
        controller.tappedAnnotation.map { tappedPassage($0) == nil } ?? false
    }

    /// The stored highlight a passage already carries, if any.
    private func storedHighlight(_ passage: Passage) -> Highlight? {
        switch passage {
        case .others:
            return nil
        case .highlight(let highlight, _, _):
            return highlight
        case .selection(let selection):
            guard let existing = selection.existing else { return nil }
            return highlights.first { $0.epubCFIRange == existing }
        }
    }

    private func passageText(_ passage: Passage) -> String {
        switch passage {
        case .selection(let selection): selection.text
        case .highlight(let highlight, _, _): highlight.text ?? ""
        case .others: ""
        }
    }

    /// The tint and the grabbers. Drawn by the app rather than by WebKit —
    /// see `ReaderSelectionLayer` for why.
    ///
    /// Kept up through a handle drag even with nothing to draw: a page turning
    /// under the drag can leave the range off the page for a frame, and the
    /// handle under the finger has to stay in the tree to keep its gesture.
    @ViewBuilder
    private var selectionLayer: some View {
        if let selection = controller.selection, !selection.rects.isEmpty || adjustingSelection {
            ReaderSelectionLayer(
                selection: selection,
                theme: controller.settings.theme,
                onEdgeDragBegan: { edge in
                    adjustingSelection = true
                    controller.beginEdgeDrag(edge)
                },
                onEdgeDragChanged: { point, finger in
                    controller.dragEdge(to: point, finger: finger)
                },
                onEdgeDragEnded: {
                    adjustingSelection = false
                    controller.endEdgeDrag()
                }
            )
            .transition(.opacity)
        }
    }

    @ViewBuilder
    private var passageMenu: some View {
        if let passage {
            let stored = storedHighlight(passage)
            let ownNote = passage.list == nil ? nil : stored?.note?.nilIfBlank
            let offersActions = if case .others = passage { false } else { true }

            // A tapped highlight has no glue-side state to dismiss it, so the
            // scrim is what closes it — including over the gutters, which
            // would otherwise turn the page out from under a menu about a
            // passage on it. A live selection needs no scrim: the glue clears
            // it on the next tap, and a scrim would swallow handle drags.
            if controller.tappedAnnotation != nil {
                Color.clear
                    .contentShape(Rectangle())
                    .ignoresSafeArea()
                    .onTapGesture { dismissPassage() }
            }

            PassageAnchor(
                rects: passage.rects,
                width: AnnotationMenu.width,
                height: passage.list == nil
                    ? AnnotationMenu.height(showingAudience: true)
                    : AnnotationMenu.listedHeight(ownNote: ownNote != nil, actions: offersActions)
            ) { tail, scrolled, natural in
                AnnotationMenu(
                    current: stored?.color,
                    hasNote: stored?.note?.nilIfBlank != nil,
                    theme: controller.settings.theme,
                    onColor: { color in Task { await apply(color, to: passage) } },
                    onAction: { action in Task { await run(action, on: passage) } },
                    canRemove: stored != nil,
                    tail: tail,
                    audience: audienceRow(stored),
                    others: passage.list,
                    ownNote: ownNote,
                    offersActions: offersActions,
                    scrolled: scrolled,
                    natural: natural
                )
                // Grows out of its own tail — the point on the passage it
                // speaks for. On the anchor, which fills the screen, the same
                // scale ran about the screen's centre, so the menu arrived
                // sliding in from the middle of the page and settling with a
                // lurch that read as a glitch rather than as an entrance.
                .transition(
                    .opacity.combined(with: .scale(scale: 0.9, anchor: tail.anchorPoint))
                )
            }
            .id(passage.id)
        }
    }

    /// The Seen by row: a new highlight's choice, or the audience a stored one has.
    private func audienceRow(_ stored: Highlight?) -> AudienceRow {
        let clubs = myClubs.clubs
        if let stored {
            return AudienceRow(
                options: NoteAudienceChoice.options(reading: book.uuid, in: clubs, keeping: stored.audienceClubs),
                selected: stored.audienceTarget,
                known: stored.audienceClubs,
                clubs: clubs,
                // Changing it is direct, so it waits for a connection and for the create to land.
                isEnabled: Connectivity.shared.isOnline && !AnnotationID.isPending(stored.id),
                onPick: { target in changeAudience(stored, to: target) }
            )
        }
        return AudienceRow(
            options: NoteAudienceChoice.options(reading: book.uuid, in: clubs),
            selected: audiencePick ?? defaultAudience,
            clubs: clubs,
            onPick: { audiencePick = $0 }
        )
    }

    /// A highlight made offline keeps its stand-in id after the outbox lands it, and Seen by
    /// stays off for a stand-in; take the server's copy as the menu opens on it.
    private func adoptLandedHighlight() async {
        guard let passage, let stored = storedHighlight(passage), AnnotationID.isPending(stored.id),
              Connectivity.shared.isOnline
        else { return }
        for await items in UserDataService.highlights(uuid: book.uuid).values() {
            highlights = highlights.adoptingLanded(from: items)
        }
    }

    private var defaultAudience: SetAudience {
        NoteAudienceChoice.defaultTarget(reading: book.uuid, in: myClubs.clubs)
    }

    /// Shown at once so the open menu ticks as you go; the writes run one after another so
    /// quick ticks land in order, and once the last answers the row shows what the server stored.
    private func changeAudience(_ highlight: Highlight, to target: SetAudience) {
        guard let before = highlights.first(where: { $0.id == highlight.id }), target != before.audienceTarget else {
            return
        }
        update(highlight) { $0.setAudience(target, clubs: myClubs.clubs) }
        guard let after = highlights.first(where: { $0.id == highlight.id }) else { return }
        Task {
            let stored = await audienceWrites.change(
                highlight.id, from: before, to: after,
                send: {
                    try await UserDataService.setHighlightAudience(highlight, to: target)
                    Haptics.success()
                },
                failed: { audienceError = ClubFailure($0).message }
            )
            guard let stored else { return }
            update(highlight) {
                $0.audience = stored.audience
                $0.audienceClubs = stored.audienceClubs
            }
        }
    }

    /// The stored highlight a tapped mark belongs to.
    private func tappedHighlight(_ tap: AnnotationTapData) -> Highlight? {
        guard let cfiRange = tap.cfiRange else { return nil }
        return highlights.first { $0.epubCFIRange == cfiRange }
    }

    /// Put the menu away, whichever kind of passage raised it.
    private func dismissPassage() {
        withAnimation(Motion.snap) {
            controller.tappedAnnotation = nil
        }
        if controller.selection != nil { controller.clearSelection() }
    }

    private func apply(_ color: HighlightColor, to passage: Passage) async {
        if let stored = storedHighlight(passage) {
            await recolor(stored, to: color)
            if controller.selection != nil { controller.clearSelection() }
            return
        }
        guard case .selection(let selection) = passage else { return }
        await createHighlight(selection, color: color)
    }

    private func run(_ action: PassageAction, on passage: Passage) async {
        let text = passageText(passage)

        switch action {
        case .note:
            if let stored = storedHighlight(passage) {
                dismissPassage()
                noteTarget = stored
            } else if case .selection(let selection) = passage {
                await createHighlightThenNote(selection)
            }

        case .quote:
            dismissPassage()
            quoteTarget = QuoteRequest(text: text)

        case .copy:
            UIPasteboard.general.string = text
            Haptics.success()
            dismissPassage()

        case .lookUp:
            dismissPassage()
            DictionaryLookup.present(text)

        case .translate:
            dismissPassage()
            translateText = text
            showTranslate = true

        case .share:
            dismissPassage()
            ShareSheet.present(items: [text])

        case .remove:
            guard let stored = storedHighlight(passage) else { return }
            if controller.selection != nil { controller.clearSelection() }
            await removeHighlight(stored)
        }
    }

    /// Declining is as final as accepting — re-offering the same position on
    /// the next relocate would nag through the whole chapter.
    private func dismissSyncOffer() {
        withAnimation(Motion.settle) { syncOffer = nil }
    }

    private var readerPage: Color {
        ReaderTheme.pageColor(controller.settings.theme)
    }

    /// The two labels above and below the page. See `ReaderIndicators` for what
    /// each one says, which depends on whether the chrome is up.
    private var persistentIndicators: some View {
        ReaderIndicatorLabels(
            indicators: ReaderIndicators(
                location: controller.location,
                title: book.displayTitle,
                chromeVisible: chromeVisible
            ),
            ink: barInk
        )
        // Centred over the page, which may have taken back a side column.
        .offset(x: controller.screen?.stageCentreShift ?? 0)
    }

    @ViewBuilder
    private var chrome: some View {
        if chromeVisible {
            VStack {
                topBar.clearsOcclusions(sensorsOnly: true)
                Spacer()
                bottomBar.clearsOcclusions(sensorsOnly: true)
            }
            // Out to the page's own edges where it took back a side column,
            // clear of the camera alone with the status bar hidden.
            .reclaimsSideColumn(controller.screen?.stageInsets != nil)
            .transition(.opacity)
            // Glass resolves against the environment's scheme, not the pixels
            // behind it, so app-dark chrome lands as a grey slab on a white
            // page. Same reason `barInk` follows the reading theme.
            .environment(\.colorScheme, pageScheme)
        }
    }

    /// The scheme the *page* is in, which is what the chrome sits on.
    private var pageScheme: ColorScheme {
        ReaderTheme.isLightPage(controller.settings.theme) ? .light : .dark
    }

    /// The scheme the rest of the app is in.
    private var appScheme: ColorScheme { appState.theme.colorScheme }

    private var topBar: some View {
        HStack {
            if let returnPoint {
                ReaderReturnButton(page: returnPoint.page, ink: barInk) {
                    controller.display(returnPoint.cfi)
                    withAnimation(Motion.snap) { self.returnPoint = nil }
                }
                .transition(.opacity.combined(with: .scale(scale: 0.9)))
            }
            Spacer()
            ReaderGlassButton(
                icon: "xmark",
                label: "Close book",
                ink: barInk,
                diameter: ReaderMenu.buttonSize
            ) {
                dismiss()
            }
        }
        .padding(.horizontal, ReaderMenu.inset)
        .padding(.top, Spacing.xs)
        .animation(Motion.snap, value: returnPoint)
    }

    /// The menu, and the one button that opens it.
    ///
    /// Everything the reader can do that isn't turning a page lives here, so
    /// the page itself carries a single control instead of a row of them.
    private var bottomBar: some View {
        VStack(alignment: .trailing, spacing: ReaderMenu.spacing) {
            if scrubFraction != nil {
                ReaderScrubReadout(
                    chapter: scrubChapter?.label,
                    page: scrubPage,
                    ink: barInk
                )
                .transition(.opacity.combined(with: .scale(scale: 0.96)))
            }

            if showMenu {
                menuRows
            }

            HStack {
                Spacer()
                if showMenu {
                    quickActions
                } else {
                    ReaderGlassButton(
                        icon: "line.3.horizontal",
                        label: "Menu",
                        ink: barInk,
                        diameter: ReaderMenu.buttonSize
                    ) {
                        withAnimation(Motion.lift) { showMenu = true }
                    }
                    .transition(.opacity.combined(with: .scale(scale: 0.9)))
                }
            }
        }
        .padding(.horizontal, ReaderMenu.inset)
        // Closed, the button shares the line with the page count. Open, the
        // whole stack lifts so the quick actions clear it rather than crowding
        // the one label that should always be readable.
        .padding(.bottom, showMenu ? 34 : Spacing.xs)
        .animation(Motion.snap, value: scrubFraction == nil)
    }

    /// The contents entry a scrub is currently pointing at.
    private var scrubChapter: TocItem? {
        guard let fraction = scrubFraction else { return nil }
        return controller.tocEntry(atFraction: fraction)
    }

    /// The page a scrub would land on. Whole-book page numbers only exist once
    /// epub.js's locations pass has run, so this is absent until then.
    private var scrubPage: Int? {
        guard let fraction = scrubFraction,
              let total = controller.location?.totalPages, total > 0
        else { return nil }
        return max(1, min(total, Int((fraction * Double(total)).rounded())))
    }

    @ViewBuilder
    private var menuRows: some View {
        ReaderScrubRow(
            fraction: controller.location?.fraction ?? 0,
            ink: barInk,
            onOpen: {
                closeMenu()
                contentsTab = .contents
                showContents = true
            },
            onScrubStart: markReturnPoint,
            onScrubChange: { scrubFraction = $0 },
            onSeek: { controller.seek(toFraction: $0) }
        )
        .transition(.opacity.combined(with: .move(edge: .bottom)))

        ReaderMenuRow(
            title: "Bookmarks & Highlights",
            count: bookmarkCount + highlights.count,
            ink: barInk
        ) {
            closeMenu()
            contentsTab = .bookmarks
            showContents = true
        }
        .transition(.opacity.combined(with: .move(edge: .bottom)))

        ReaderMenuRow(title: "Themes & Settings", icon: "textformat.size", ink: barInk) {
            closeMenu()
            showSettings = true
        }
        .transition(.opacity.combined(with: .move(edge: .bottom)))

        // "Synced here": declare the current spot as a cross-format sync
        // point (rule 08 — direct call, disabled offline). Dual-format
        // books only; others have nothing to pair with.
        if book.hasAudiobook, book.hasEbook {
            ReaderMenuRow(
                title: syncHereLabel,
                icon: "arrow.triangle.2.circlepath",
                ink: barInk
            ) {
                guard Connectivity.shared.isOnline else { return }
                let frac = controller.location?.fraction ?? 0
                Task {
                    syncHereLabel = "Syncing…"
                    let decl = DeclareSyncPoint(
                        bookUUID: book.uuid,
                        format: .epub,
                        ebookFraction: min(max(frac, 0.0), 1.0),
                        audioBookFileID: nil,
                        audioSeconds: nil
                    )
                    do {
                        try await UserDataService.declareSyncPoint(decl)
                        syncHereLabel = "Synced ✓"
                    } catch {
                        syncHereLabel = "Sync failed"
                    }
                }
            }
            .opacity(Connectivity.shared.isOnline ? 1 : 0.4)
            .transition(.opacity.combined(with: .move(edge: .bottom)))
        }
    }

    private var quickActions: some View {
        HStack(spacing: ReaderMenu.spacing) {
            ReaderGlassButton(
                icon: "square.and.arrow.up", label: "Share", ink: barInk, diameter: 50
            ) {
                closeMenu()
                ShareSheet.present(items: [book.displayTitle])
            }
            ReaderGlassButton(
                icon: justBookmarked ? "bookmark.fill" : "bookmark",
                label: "Add bookmark",
                ink: barInk,
                diameter: 50
            ) {
                Task { await addBookmark() }
            }
        }
        .transition(.opacity.combined(with: .scale(scale: 0.9)))
    }

    private func closeMenu() {
        withAnimation(Motion.snap) { showMenu = false }
    }

    /// Remember where a scrub began so the return pill has somewhere to go.
    private func markReturnPoint() {
        guard let location = controller.location, let cfi = location.cfi else { return }
        returnPoint = ReturnPoint(cfi: cfi, page: location.page)
    }

    /// The bars sit on the page ground, not the app ground, so their ink has
    /// to follow the reading theme rather than the app theme.
    private var barInk: Color {
        ReaderTheme.ink(controller.settings.theme)
    }

    // MARK: - Lifecycle

    private func prepare() async {
        guard !didConfigure else { return }

        // Open from what this device already knows, with no network in the
        // path. Waiting on the server here is what made opening a book cost a
        // request timeout — three of them — every time it was unreachable, and
        // for a downloaded book there was nothing to wait for in the first
        // place.
        let local = await UserDataService.localProgress(uuid: book.uuid, format: .epub)
        openedProgress = local
        startCFI = ReaderController.openingCFI(for: local)
        // The newest row either side holds — what a close must not overwrite
        // with a landing the reader never moved from.
        var opening = local
        highlights = await UserDataService.localHighlights(uuid: book.uuid)
        bookmarkCount = await UserDataService.localBookmarks(uuid: book.uuid).count

        // Nobody is reading yet, so a position from another device is not a
        // correction to offer — it is simply where this book is up to, and it
        // belongs in the first paint. Bounded, so an unreachable server still
        // costs nothing: past the deadline we open on what we have and the
        // banner handles anything that lands later.
        //
        // One read, waited on briefly and then handed to `reconcileWithServer`
        // to become the offer. Reading the same row twice cost a second request
        // per book open, and the deadline on the first was not a deadline at
        // all: cancelling that read unwinds through the outbox drain it
        // triggers, and joining a drain is not cancellable.
        let remote = Task { @MainActor in await newerRemotePosition() }
        if let settled = await firstResult(of: remote, within: PositionSync.openDeadline) {
            opening = settled
            if let cfi = ReaderController.openingCFI(for: settled) { startCFI = cfi }
        }
        // A jump asked for before this view existed, from the book page: no
        // view was here to see `pendingCFI` change.
        if let asked = bridge.pendingCFI {
            if ReaderController.isEpubCFI(asked) {
                startCFI = asked
                openedAtAskedPlace = true
            }
            bridge.pendingCFI = nil
        }
        savedCFI = startCFI

        controller.configure(
            book: book,
            startCFI: startCFI,
            holdStoredPosition: ReaderController.storesPositionWithoutCFI(opening),
            highlights: highlights
        )
        didConfigure = true
        sessionStart = Date()

        // Auto read-status, the same lifecycle the web reader drives: opening
        // an unread book marks it reading, the first relocate that reaches the
        // book's end marks it finished, and a failed status fetch keeps it
        // inert. Spawned so opening never waits on the fetch.
        let tracker = ReadStatusAuto(uuid: book.uuid)
        autoStatus = tracker
        Task { await tracker.bookOpened() }

        LifecycleSync.shared.register(controller) {
            await persist(force: true)
            await checkpointSession()
        } resume: {
            // Only when the flush actually stopped the clock. A `.inactive`
            // blip — Control Centre, a notification banner, the app switcher
            // glimpsed — comes back through here without ever having
            // backgrounded, and restarting the clock there would throw away the
            // reading time before the interruption.
            if sessionStart == nil { sessionStart = Date() }
            // A page whose process was reclaimed while the app was away is
            // reloaded here, where it can be held on to (#1656).
            controller.reloadIfNeeded()
        }
        LifecycleSync.shared.didOpenBook()
        await reconcileWithServer(remote: remote)
    }

    /// The server's position for this book, when it is newer than the one this
    /// device opened on. Runs to completion whether or not anyone is still
    /// waiting on it. The whole row, not a CFI: a percent-only one still has to
    /// hold the close's write back even when there is nowhere to open it.
    private func newerRemotePosition() async -> ProgressRecord? {
        await PositionSync.newerRemote(uuid: book.uuid, format: .epub, than: openedProgress)
    }

    /// Fold in whatever the server has that this device doesn't.
    ///
    /// Annotations merge silently — a highlight arriving late is additive and
    /// can't be wrong. A reading position can be, so it is never applied under
    /// the reader: if another device left off somewhere else *after* our last
    /// local write, we offer the jump and let the reader decide. Moving the
    /// page out from under someone mid-sentence is worse than being behind.
    private func reconcileWithServer(remote: Task<ProgressRecord?, Never>) async {
        await withTaskGroup(of: Void.self) { group in
            group.addTask { @MainActor in
                for await items in UserDataService.highlights(uuid: book.uuid).values() {
                    highlights = items
                    controller.applyHighlights(items)
                }
            }
            group.addTask { @MainActor in
                for await items in UserDataService.bookmarks(uuid: book.uuid).values() {
                    bookmarkCount = items.count
                }
            }
            group.addTask { @MainActor in
                // Beat the deadline and it is already the opening position, so
                // this is a no-op; landed after it and it becomes an offer.
                let settled = await remote.value
                stored = PositionSync.Stored(local: openedProgress, remote: settled)
                guard let cfi = ReaderController.openingCFI(for: settled), cfi != startCFI
                else { return }
                withAnimation(Motion.settle) { syncOffer = cfi }
            }
            group.addTask { @MainActor in
                // Cross-format: reading resumes where listening got to.
                // Best-effort network read (rule 08 — never queued); the
                // same-format offer wins the banner slot when both fire.
                guard let resume = try? await UserDataService.crossFormatResume(
                    uuid: book.uuid,
                    target: .epub
                ),
                    resume.state == .candidate,
                    let candidate = resume.candidate,
                    candidate.percent != nil
                else { return }
                if resume.follow == true {
                    // Someone who asked for a passage came for that passage.
                    guard !openedAtAskedPlace else { return }
                    // Follow mode: resolve-at-open — move the text to the
                    // mapped spot silently, full precision, no banner. This
                    // answer beats the book's load; `seek` holds it until then.
                    let frac = candidate.fraction
                        ?? Double(candidate.percent ?? 0) / 100.0
                    controller.seek(toFraction: min(max(frac, 0.0), 1.0))
                    return
                }
                let seen = await SyncPromptStore.dismissedClock(uuid: book.uuid, target: .epub)
                guard SyncPromptStore.shouldOffer(
                    sourceClock: candidate.sourceClientUpdatedAt,
                    dismissed: seen
                ) else { return }
                withAnimation(Motion.settle) { crossOffer = candidate }
            }
        }
    }

    /// Declining (or taking) the cross-format offer stores the source clock
    /// so it re-arms only after the listening position advances.
    private func dismissCrossOffer(_ candidate: CrossFormatCandidate) {
        Task {
            await SyncPromptStore.storeDismissedClock(
                candidate.sourceClientUpdatedAt,
                uuid: book.uuid,
                target: .epub
            )
        }
        withAnimation(Motion.settle) { crossOffer = nil }
    }

    /// Record where the reader is. The write into the replica and the outbox
    /// happens on every move, unconditionally — that is what makes the
    /// position survive a force-quit (#1666). `force` decides only whether
    /// this relocate is also worth a round trip of its own — a close, a
    /// backgrounding — as opposed to the steady trickle of page turns, which
    /// still queue immediately but push at most once every four seconds.
    private func persist(force: Bool) async {
        // A close or backgrounding that finds nothing new writes nothing: the
        // drain that follows it still pushes a page turn the throttle queued.
        guard !controller.holdsStoredPosition, let location = controller.location,
              let cfi = ReaderController.unsavedCFI(
                  location: location, saved: savedCFI, stored: stored,
                  seekPending: controller.pendingSeek != nil
              )
        else { return }
        savedCFI = cfi
        // The percent rides the op, so a position saved offline shows one in
        // the replica before the server has derived its own.
        await UserDataService.saveProgress(
            ProgressUpdate(
                bookUUID: book.uuid, format: .epub, epubCFI: cfi, audioPositionSeconds: nil,
                progressPercent: location.savedPercent
            ),
            push: pushThrottle.shouldPush(force: force)
        )
        await checkpointSessionIfStale()
    }

    /// Cut the open reading session into a report every so often.
    ///
    /// Reporting only on background and close meant an afternoon's reading in
    /// one sitting was a single unreported span until the app changed phase —
    /// and an OOM kill or a crash took all of it. The player has always
    /// checkpointed on every pause; this gives the reader, which has no
    /// equivalent moment, a bound on what a lost process costs.
    private func checkpointSessionIfStale() async {
        guard let start = sessionStart,
              Date().timeIntervalSince(start) >= Self.sessionCheckpointInterval
        else { return }
        await checkpointSession(restarting: true)
    }

    /// Report the stretch of reading that just ended.
    ///
    /// Runs on the way to the background as well as on close, so the seconds
    /// either side of a backgrounding are two disjoint reports rather than one
    /// span that swallows however long the app was away. Each carries its own
    /// client id, so a report the outbox replays can't be counted twice.
    ///
    /// `restarting` opens the next window immediately, for the periodic
    /// checkpoint — closing without reopening there would stop counting a
    /// session that is still very much running.
    private func checkpointSession(restarting: Bool = false) async {
        guard let start = sessionStart else { return }
        let end = Date()
        sessionStart = restarting ? end : nil
        let elapsed = Int64(end.timeIntervalSince(start))
        guard elapsed >= 5 else {
            // Too short to be worth a row, but the clock has already moved —
            // give the seconds back rather than dropping them on a checkpoint.
            if restarting { sessionStart = start }
            return
        }
        await UserDataService.reportSessions([
            SessionReport(
                bookUUID: book.uuid,
                format: .epub,
                startedAt: Int64(start.timeIntervalSince1970),
                endedAt: Int64(end.timeIntervalSince1970),
                progressUnits: elapsed,
                deviceId: nil
            )
        ])
    }

    private func finish() async {
        LifecycleSync.shared.unregister(controller)
        await persist(force: true)
        await checkpointSession()
        controller.teardown()
        Presentation.shared.noteProgressPersisted()
        // Last, so the position and the session report are both queued before
        // the drain goes looking for them.
        LifecycleSync.shared.didCloseBook()
    }

    private func addBookmark() async {
        guard let cfi = controller.location?.cfi else { return }
        Haptics.success()
        withAnimation(Motion.snap) { justBookmarked = true }
        bookmarkCount += 1
        await UserDataService.createBookmark(
            CreateBookmark(
                bookUUID: book.uuid, position: cfi, title: controller.location?.chapterName
            )
        )
        // Long enough to read as a confirmation, short enough that the ribbon
        // isn't left claiming this page is permanently marked.
        try? await Task.sleep(for: .seconds(1.2))
        withAnimation(Motion.snap) { justBookmarked = false }
    }

    @discardableResult
    private func createHighlight(
        _ selection: SelectionData, color: HighlightColor
    ) async -> Highlight? {
        // Absent only while a drag is in flight, which is exactly when no menu
        // is up to have asked for this.
        guard let cfiRange = selection.cfiRange else { return nil }
        // Read before the selection clears, which forgets the pick.
        let audience = audiencePick ?? defaultAudience
        controller.addAnnotation(cfiRange: cfiRange, color: color)
        controller.clearSelection()
        Haptics.success()
        let created = await UserDataService.createHighlight(
            CreateHighlight(
                bookUUID: book.uuid,
                epubCFIRange: cfiRange,
                color: color,
                text: selection.text,
                audience: audience
            )
        )
        // Keep the local list authoritative so the passage is tappable
        // immediately, without waiting for a refetch.
        if let created {
            highlights.append(created)
        }
        return created
    }

    /// Noting a fresh selection highlights it first — a note has to hang on
    /// something, and Apple Books likewise turns "Note" into a highlight.
    private func createHighlightThenNote(_ selection: SelectionData) async {
        guard let created = await createHighlight(selection, color: .amber) else { return }
        noteTarget = created
    }

    private func recolor(_ highlight: Highlight, to color: HighlightColor) async {
        controller.tappedAnnotation = nil
        // Anchorless (Kobo-origin) rows are never painted; the row state and
        // the persisted value still change.
        if let cfiRange = highlight.epubCFIRange {
            controller.removeAnnotation(cfiRange: cfiRange)
            controller.addAnnotation(
                cfiRange: cfiRange,
                color: color,
                hasNote: highlight.note?.nilIfBlank != nil
            )
        }
        update(highlight) { $0.color = color }
        await UserDataService.setHighlightColor(highlight, color: color)
    }

    private func saveNote(_ note: String?, on highlight: Highlight) async {
        // Re-add the mark so the note underline appears or clears to match.
        if let cfiRange = highlight.epubCFIRange {
            controller.removeAnnotation(cfiRange: cfiRange)
            controller.addAnnotation(
                cfiRange: cfiRange,
                color: highlight.color,
                hasNote: note != nil
            )
        }
        update(highlight) { $0.note = note }
        Haptics.success()
        await UserDataService.setHighlightNote(highlight, note: note)
    }

    private func removeHighlight(_ highlight: Highlight) async {
        controller.tappedAnnotation = nil
        if let cfiRange = highlight.epubCFIRange {
            controller.removeAnnotation(cfiRange: cfiRange)
        }
        highlights.removeAll { $0.id == highlight.id }
        Haptics.warning()
        await UserDataService.deleteHighlight(highlight)
    }

    private func update(_ highlight: Highlight, _ change: (inout Highlight) -> Void) {
        guard let index = highlights.firstIndex(where: { $0.id == highlight.id }) else { return }
        change(&highlights[index])
    }
}

