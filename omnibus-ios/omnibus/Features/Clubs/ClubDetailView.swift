//  ClubDetailView.swift
//  The club page. It follows the book page: the club's book on a stage at two
//  thirds the size, then tabs Overview / Notes / Books that pin under the bar,
//  on a page tinted by that book. A reader who is invited, or passing an open
//  club, sees a preview instead of the tabs, with the answer in the bottom bar.
//
//  This file is the shell — states, bar, menu, and what the page opens; the
//  stage, the panels and the sheets live beside it.

import SwiftUI

/// The club page's tabs.
enum ClubTab: Int, StripTab {
    case overview, notes, books

    var id: Int { rawValue }

    var label: String {
        switch self {
        case .overview: "Overview"
        case .notes: "Notes"
        case .books: "Books"
        }
    }

    /// The book page's tab whose backdrop pan and warmth this one borrows.
    var backdrop: BookTab { BookTab(rawValue: rawValue) ?? .overview }
}

/// A destructive step the page asks about first.
enum ClubConfirm: Identifiable, Equatable {
    case leave
    case delete
    case remove(ClubMember)
    case start(Book)

    var id: String {
        switch self {
        case .leave: "leave"
        case .delete: "delete"
        case let .remove(member): "remove-\(member.id)"
        case let .start(book): "start-\(book.uuid)"
        }
    }
}

struct ClubDetailView: View {
    let id: Int64

    @Environment(\.palette) private var palette
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openDestination) private var openDestination
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(AppState.self) private var app
    @State private var model: ClubDetailModel
    @State private var notes: ClubNotesModel
    @State private var tab: ClubTab = .overview
    @State private var turnFrom: CGFloat = 1
    @State private var scrolledPast = false
    /// A Notes chapter row to scroll to, set by Jump to chapter.
    @State private var jumpTarget: String?
    @State private var tabsPinned = false
    @State private var showInvite = false
    @State private var showEdit = false
    @State private var showHandOver = false
    /// The book the Finish sheet is finishing, held so the sheet outlives the club's re-read.
    @State private var finishing: Book?
    @State private var finished: FinishOutcome?
    @State private var startError: String?
    @State private var showShare = false
    @State private var picker: ClubBookPurpose?
    @State private var confirm: ClubConfirm?
    @State private var list: ClubList?
    private var connectivity = Connectivity.shared
    private var myClubs = MyClubs.shared

    init(id: Int64) {
        self.id = id
        _model = State(initialValue: ClubDetailModel(id: id))
        _notes = State(initialValue: ClubNotesModel(clubId: id))
    }

    private var viewerId: Int64? { app.user?.id }

    var body: some View {
        Group {
            switch model.phase {
            case .loading:
                LoadingView()
            case .offline:
                EmptyStateView(
                    icon: "wifi.slash",
                    title: "You\u{2019}re offline",
                    message: "Clubs need a connection.",
                    actionTitle: "Try again",
                    action: { Task { await model.load() } }
                )
            case .notFound:
                EmptyStateView(icon: "quote.bubble", title: "This club is gone")
            case let .failed(message):
                ErrorStateView(message: message) { Task { await model.load() } }
            case .loaded:
                if let club = model.club { page(club) }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(ScreenBackground())
        .overlay(alignment: .top) { topBar }
        .toolbar(.hidden, for: .navigationBar)
        .toolbar(.hidden, for: .tabBar)
        .navigationBarBackButtonHidden(true)
        .keepsEdgeSwipeBack()
        .task {
            #if DEBUG
            if let asked = DebugScreenLink.shared.takeClubTab() { tab = asked }
            #endif
            await model.load()
        }
        .task { await myClubs.refresh() }
        .onChange(of: connectivity.isOnline) { _, online in
            guard online else { return }
            if model.phase == .offline { Task { await model.load() } }
            // The Notes tab's offline state has no Try again of its own.
            if notes.phase == .offline { Task { await notes.reload() } }
        }
        .sheet(isPresented: $showInvite, onDismiss: { Task { await model.load() } }) {
            InviteReaderSheet(model: model)
        }
        .sheet(isPresented: $showEdit) {
            if let club = model.club {
                ClubFormSheet(mode: .edit(ClubForm(club.summary))) { try await model.update($0) }
            }
        }
        .sheet(isPresented: $showHandOver) { HandOverSheet(model: model) }
        .sheet(item: $finishing, onDismiss: afterFinish) { book in
            FinishBookSheet(model: model, book: book) { outcome in
                finished = outcome
                if case .finished(opensPicker: true, _) = outcome { picker = .start }
            }
        }
        .sheet(item: $picker) { purpose in ClubBookPickerSheet(model: model, purpose: purpose) }
        .sheet(isPresented: $showShare) { ShareHighlightsSheet(notes: notes) }
        .navigationDestination(item: $list) { which in
            Group {
                switch which {
                case .members: ClubMembersList(model: model)
                case .upNext: ClubUpNextList(model: model, viewerId: viewerId) { picker = .suggest }
                case .pastBooks: ClubPastBooksList(model: model) { open($0) }
                }
            }
            .environment(\.palette, clubPalette)
            .tint(clubPalette.accentColor)
        }
        .alert(confirmTitle, isPresented: confirmShown, presenting: confirm) { step in
            Button(confirmAction(step), role: step.isDestructive ? .destructive : nil) {
                Task { await run(step) }
            }
            Button("Cancel", role: .cancel) {}
        } message: { step in
            Text(confirmMessage(step))
        }
        .alert(
            "Couldn\u{2019}t do that",
            isPresented: Binding(
                get: { model.writeError != nil && !anySheetUp },
                set: { if !$0 { model.writeError = nil } }
            )
        ) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(model.writeError ?? "")
        }
        .alert(
            "Couldn\u{2019}t start the next book",
            isPresented: Binding(
                get: { startError != nil && !anySheetUp },
                set: { if !$0 { startError = nil } }
            )
        ) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(startError ?? "")
        }
        .alert(
            "Couldn\u{2019}t do that",
            isPresented: Binding(
                get: { notes.writeError != nil && !anySheetUp },
                set: { if !$0 { notes.writeError = nil } }
            )
        ) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(notes.writeError ?? "")
        }
        .environment(\.palette, clubPalette)
        .tint(clubPalette.accentColor)
    }

    /// The page runs on its book's tone; between books, on the theme's own.
    private var clubPalette: Palette {
        guard let book = model.currentBook?.book ?? model.club?.upNext.first?.book else { return palette }
        return palette.accented(byCoverOf: book)
    }

    private var anySheetUp: Bool {
        showInvite || showEdit || showHandOver || finishing != nil || showShare || picker != nil
    }

    /// Said once the Finish sheet has gone: the book is finished, but the next didn't start.
    private func afterFinish() {
        if case let .finished(_, failed?) = finished { startError = failed }
        finished = nil
    }

    // MARK: - Page

    private func page(_ club: Club) -> some View {
        ScrollViewReader { proxy in
        ScrollView(.vertical) {
            VStack(alignment: .leading, spacing: 0) {
                ClubStage(
                    model: model, club: club, viewerId: viewerId,
                    onOpenBook: { open($0) },
                    onMembers: { list = .members }
                )
                .padding(.top, 12)
                .frame(maxWidth: .infinity)
                .slabBackground { backdrop(club) }
                .padding(.top, -BookDetailView.barRow)

                if model.isPreview {
                    ClubPreview(club: club) { list = .members }
                        .padding(.horizontal, 16)
                        .padding(.top, 8)
                        .padding(.bottom, 32)
                } else {
                    BookTabStrip(selected: tab, pinned: tabsPinned, idPrefix: "club-tab") { pick($0) }
                        .visualEffect { content, strip in
                            let top = strip.frame(in: .scrollView(axis: .vertical)).minY
                            return content.offset(y: max(0, -top))
                        }
                        .onGeometryChange(for: Bool.self) { strip in
                            BookTab.tabsPinned(stripTop: strip.frame(in: .scrollView(axis: .vertical)).minY)
                        } action: { pinned in
                            withAnimation(reduceMotion ? nil : Motion.snap) { tabsPinned = pinned }
                        }
                        .zIndex(1)
                    panel(club)
                        .frame(maxWidth: .infinity, minHeight: 520, alignment: .top)
                }
            }
        }
        .scrollIndicators(.hidden)
        .safeAreaInset(edge: .top, spacing: 0) { Color.clear.frame(height: BookDetailView.barRow) }
        .safeAreaInset(edge: .bottom, spacing: 0) { bottomBar(club) }
        .onScrollGeometryChange(for: Bool.self) { geometry in
            geometry.contentOffset.y + geometry.contentInsets.top > StageCover.height * ClubStage.coverScale + 40
        } action: { _, past in
            withAnimation(Motion.snap) { scrolledPast = past }
        }
        .refreshTask {
            await model.load()
            if tab == .notes { await notes.reload() }
        }
        .overlay(alignment: .bottom) { toastLayer }
        .onChange(of: jumpTarget) { _, target in
            guard let target else { return }
            withAnimation(reduceMotion ? nil : Motion.settle) { proxy.scrollTo(target, anchor: UnitPoint(x: 0.5, y: 0.2)) }
            jumpTarget = nil
        }
        }
    }

    @ViewBuilder
    private func backdrop(_ club: Club) -> some View {
        if let book = club.summary.currentBook?.book ?? club.upNext.first?.book {
            StageBackdrop(book: book, tab: tab.backdrop)
        }
    }

    private func panel(_ club: Club) -> some View {
        Group {
            switch tab {
            case .overview:
                ClubOverviewTab(
                    model: model, club: club, viewerId: viewerId,
                    onInvite: { showInvite = true },
                    onRemove: { confirm = .remove($0) }
                )
            case .notes:
                ClubNotesTab(
                    notes: notes, club: club, viewer: app.user, chapters: model.chapters,
                    myClubs: myClubs.clubs,
                    onShare: { showShare = true },
                    onOpenInBook: { openInBook($0) },
                    onJump: { jumpTarget = $0 }
                )
            case .books:
                ClubBooksTab(
                    model: model, club: club,
                    onSuggest: { picker = .suggest },
                    onStart: { confirm = .start($0) },
                    onAllUpNext: { list = .upNext },
                    onAllPast: { list = .pastBooks },
                    onOpenBook: { open($0) }
                )
            }
        }
        .padding(.horizontal, 16)
        .padding(.top, 40)
        .padding(.bottom, 32)
        .id(tab)
        .transition(.panelTurn(from: turnFrom, reduceMotion: reduceMotion))
    }

    private func pick(_ next: ClubTab) {
        guard next != tab else { return }
        turnFrom = next.rawValue > tab.rawValue ? 1 : -1
        withAnimation(reduceMotion ? nil : Motion.settle) { tab = next }
    }

    private func open(_ book: Book) {
        openDestination(.book(uuid: book.uuid))
    }

    /// Open the reader at one of your notes.
    private func openInBook(_ highlight: Highlight) {
        guard let book = model.currentBook?.book, let cfi = highlight.epubCFIRange else { return }
        ReaderBridge.shared.pendingCFI = cfi
        Presentation.shared.openReader(book)
    }

    // MARK: - Top bar

    private var topBar: some View {
        HStack(spacing: 10) {
            Button {
                Haptics.tap()
                dismiss()
            } label: {
                Image(systemName: "chevron.left").font(.system(size: 17, weight: .semibold))
            }
            .buttonStyle(DiscButtonStyle())
            .accessibilityLabel("Back")

            Text(model.club?.summary.name ?? "")
                .font(.display(21, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
                .lineLimit(1)
                .frame(maxWidth: .infinity)
                .opacity(scrolledPast ? 1 : 0)
                .accessibilityHidden(true)

            if model.phase == .loaded, model.isMember || model.canRun {
                moreMenu
            } else {
                Color.clear.frame(width: 44, height: 44)
            }
        }
        .padding(.horizontal, BookDetailView.barSide)
        .padding(.top, BookDetailView.barTop)
        .frame(height: BookDetailView.barRow, alignment: .top)
        .slabBackground(bleeding: .top) {
            ZStack {
                Rectangle().fill(.ultraThinMaterial)
                palette.bg0Color.opacity(0.78)
            }
            .opacity(scrolledPast ? 1 : 0)
            .allowsHitTesting(false)
        }
    }

    /// Owner: invite, finish, edit, hand over, delete. Member: invite, leave.
    private var moreMenu: some View {
        Menu {
            Section {
                Button { showInvite = true } label: { Label("Invite a reader", systemImage: "person") }
                if model.canRun, let book = model.currentBook?.book {
                    Button { finishing = book } label: {
                        Label("Finish \(book.displayTitle)\u{2026}", systemImage: "checkmark.circle")
                    }
                    .accessibilityIdentifier("club-menu-finish")
                }
            }
            if model.canRun {
                Section {
                    Button { showEdit = true } label: { Label("Edit club", systemImage: "pencil") }
                    if !model.handOverCandidates.isEmpty {
                        Button { showHandOver = true } label: {
                            Label("Hand over ownership", systemImage: "arrow.left.arrow.right")
                        }
                    }
                }
                Section {
                    Button(role: .destructive) { confirm = .delete } label: {
                        Label("Delete club", systemImage: "trash")
                    }
                }
            } else if model.isMember {
                Section {
                    Button(role: .destructive) { confirm = .leave } label: {
                        Label("Leave club", systemImage: "rectangle.portrait.and.arrow.right")
                    }
                }
            }
        } label: {
            Image(systemName: "ellipsis").font(.system(size: 17, weight: .semibold))
        }
        .buttonStyle(DiscButtonStyle())
        .accessibilityLabel("More")
        .accessibilityIdentifier("club-menu")
    }

    // MARK: - Bottom bar

    @ViewBuilder
    private func bottomBar(_ club: Club) -> some View {
        let role = club.summary.yourRole
        let between = club.summary.currentBook == nil
        Group {
            if role == .invitee {
                HStack(spacing: 10) {
                    Button("Accept") { Task { await model.accept() } }
                        .buttonStyle(BarCTAStyle())
                        .accessibilityIdentifier("club-accept")
                    Button("Decline") {
                        Task { if await model.decline() { dismiss() } }
                    }
                    .buttonStyle(QuietPillStyle())
                    .accessibilityIdentifier("club-decline")
                }
            } else if role == .outsider {
                Button("Join") { Task { await model.join() } }
                    .buttonStyle(BarCTAStyle())
                    .accessibilityIdentifier("club-join")
            } else if between, model.canRun {
                let started = club.summary.booksRead > 0 || !club.pastBooks.isEmpty
                Button(started ? "Pick the next book" : "Pick a book") { picker = .start }
                    .buttonStyle(BarCTAStyle())
                    .accessibilityIdentifier("club-pick-book")
            } else if between, model.isMember {
                Button("Suggest a book") { picker = .suggest }
                    .buttonStyle(BarCTAStyle())
                    .accessibilityIdentifier("club-suggest-bar")
            }
        }
        .disabled(model.isBusy)
        .padding(.horizontal, 16)
        .padding(.top, 10)
        .padding(.bottom, 4)
    }

    @ViewBuilder
    private var toastLayer: some View {
        if let undo = notes.undo {
            StageToast(
                text: undo.text, actionLabel: "Undo",
                action: { Task { await notes.undoShare() } },
                actionDisabled: notes.isBusy,
                onDismiss: { withAnimation(Motion.settle) { notes.undo = nil } }
            )
            .task(id: undo) {
                try? await Task.sleep(for: .seconds(6))
                guard !Task.isCancelled else { return }
                withAnimation(Motion.settle) { notes.undo = nil }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 90)
            .transition(.move(edge: .bottom).combined(with: .opacity))
            .accessibilityIdentifier("club-notes-toast")
        } else if let toast = model.toast {
            StageToast(text: toast, onDismiss: {
                withAnimation(Motion.settle) { model.toast = nil }
            })
            .task(id: toast) {
                try? await Task.sleep(for: .seconds(3))
                guard !Task.isCancelled else { return }
                withAnimation(Motion.settle) { model.toast = nil }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 90)
            .transition(.move(edge: .bottom).combined(with: .opacity))
        }
    }

    // MARK: - Confirmations

    private var confirmShown: Binding<Bool> {
        Binding(get: { confirm != nil }, set: { if !$0 { confirm = nil } })
    }

    private var confirmTitle: String {
        guard let confirm, let club = model.club else { return "" }
        switch confirm {
        case .leave: return "Leave \(club.summary.name)?"
        case .delete: return "Delete \(club.summary.name)?"
        case let .remove(member): return "Remove \(ClubsFlow.firstName(member.person.name))?"
        case let .start(book): return "Start \(book.displayTitle)?"
        }
    }

    private func confirmMessage(_ step: ClubConfirm) -> String {
        switch step {
        case .leave: "Your notes stay with the club."
        case .delete: "Shared notes become private again."
        case let .remove(member): "Notes \(ClubsFlow.firstName(member.person.name)) shared stay with the club."
        case .start: "It becomes the club\u{2019}s book."
        }
    }

    private func confirmAction(_ step: ClubConfirm) -> String {
        switch step {
        case .leave: "Leave"
        case .delete: "Delete"
        case .remove: "Remove"
        case .start: "Start"
        }
    }

    private func run(_ step: ClubConfirm) async {
        switch step {
        case .leave:
            if await model.leave() { dismiss() }
        case .delete:
            if await model.delete() { dismiss() }
        case let .remove(member):
            await model.remove(member.id)
        case let .start(book):
            await model.start(book.uuid)
        }
    }
}

extension ClubConfirm {
    var isDestructive: Bool {
        if case .start = self { return false }
        return true
    }
}
