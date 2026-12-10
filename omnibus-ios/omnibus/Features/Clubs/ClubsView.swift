//  ClubsView.swift
//  The Clubs tab: the masthead, then invitations on a plate with the consent
//  line, your clubs on grounds tinted by the book each is reading, and the open
//  clubs you could join. + starts a new club.
//
//  Online-only: offline it is the app's empty state at once, never a spinner
//  waiting out a timeout, and never a stale list.

import SwiftUI

struct ClubsView: View {
    @Binding var path: [Destination]

    @Environment(\.palette) private var palette
    @Environment(AppState.self) private var app
    @Environment(TabReselect.self) private var reselect
    @State private var model = ClubsIndexModel()
    @State private var showCreate = false
    private var connectivity = Connectivity.shared

    init(path: Binding<[Destination]>) {
        _path = path
    }

    var body: some View {
        NavigationStack(path: $path) {
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    Masthead(title: "Clubs") { addButton }
                    content
                }
                .padding(.bottom, 40)
            }
            .scrollIndicators(.hidden)
            .background(ScreenBackground())
            .toolbar(.hidden, for: .navigationBar)
            .topEdgeScrim()
            .refreshTask { await model.load() }
            .withDestinations()
        }
        .task { await model.load() }
        // Back at the root after a club page: joining, leaving or deleting there changes this list.
        .onChange(of: path.isEmpty) { _, atRoot in
            if atRoot { Task { await model.load() } }
        }
        .onChange(of: connectivity.isOnline) { _, online in
            if online, model.phase == .offline { Task { await model.load() } }
        }
        .onChange(of: reselect.token) { _, _ in
            guard reselect.tab == .clubs, !path.isEmpty else { return }
            path.removeAll()
        }
        .sheet(isPresented: $showCreate) {
            ClubFormSheet(mode: .create) { form in
                let club = try await model.create(form.createRequest)
                path.append(.club(id: club.id))
            }
        }
        .alert(
            "Couldn\u{2019}t do that",
            isPresented: Binding(get: { model.writeError != nil }, set: { if !$0 { model.writeError = nil } })
        ) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(model.writeError ?? "")
        }
    }

    @ViewBuilder
    private var content: some View {
        switch model.phase {
        case .loading:
            LoadingView().frame(minHeight: 420)
        case .offline:
            EmptyStateView(
                icon: "wifi.slash",
                title: "You\u{2019}re offline",
                message: "Clubs need a connection. Your highlights still save.",
                actionTitle: "Try again",
                action: { Task { await model.load() } }
            )
            .frame(minHeight: 520)
        case let .failed(message):
            ErrorStateView(message: message) { Task { await model.load() } }
                .frame(minHeight: 520)
        case .loaded:
            if model.isEmpty {
                EmptyStateView(
                    icon: "quote.bubble",
                    title: "No clubs yet",
                    message: "Start one, or wait for an invitation.",
                    actionTitle: "Start a club",
                    action: { showCreate = true }
                )
                .frame(minHeight: 520)
            } else {
                lists
            }
        }
    }

    private var lists: some View {
        VStack(alignment: .leading, spacing: 14) {
            ForEach(model.invitations) { invitation in
                InvitationPlate(
                    invitation: invitation,
                    isAnswering: model.answering == invitation.id,
                    onAnswer: { accept in
                        Task {
                            if let id = await model.answer(invitation, accept: accept) {
                                path.append(.club(id: id))
                            }
                        }
                    }
                )
            }

            ForEach(model.clubs) { club in
                NavigationLink(value: Destination.club(id: club.id)) {
                    ClubCard(club: club, viewerId: app.user?.id)
                }
                .buttonStyle(BookPressStyle())
                .accessibilityIdentifier("club-card-\(club.id)")
            }

            if !model.openClubs.isEmpty {
                Text("Open clubs")
                    .font(.display(24))
                    .foregroundStyle(palette.ink0Color)
                    .padding(.top, 14)
                    .accessibilityAddTraits(.isHeader)
                ForEach(model.openClubs) { club in
                    NavigationLink(value: Destination.club(id: club.id)) {
                        ClubCard(club: club, viewerId: app.user?.id)
                    }
                    .buttonStyle(BookPressStyle())
                    .accessibilityIdentifier("open-club-card-\(club.id)")
                }
            }
        }
        .screenPadding()
        .padding(.top, Spacing.sm)
    }

    private var addButton: some View {
        Button {
            Haptics.tap()
            showCreate = true
        } label: {
            Image(systemName: "plus")
                .font(.system(size: 17, weight: .regular))
                .foregroundStyle(palette.accentColor)
                .frame(width: 32, height: 32)
                .background(Circle().fill(palette.bg2Color))
                .overlay(Circle().strokeBorder(palette.line2.color, lineWidth: 0.5))
        }
        .buttonStyle(PressableStyle())
        .accessibilityLabel("New club")
        .accessibilityIdentifier("clubs-new")
    }
}

// MARK: - Cards

/// A club on the index: its book's cover on a ground tinted by that book.
struct ClubCard: View {
    let club: ClubSummary
    let viewerId: Int64?

    @Environment(\.palette) private var palette

    private var book: Book? { club.currentBook?.book }

    var body: some View {
        HStack(alignment: .top, spacing: 16) {
            ClubCoverView(book: book)
                .frame(width: 82)
                .coverShadow()

            VStack(alignment: .leading, spacing: 4) {
                Text(club.name)
                    .font(.display(27))
                    .foregroundStyle(palette.ink0Color)
                    .lineLimit(2)
                    .minimumScaleFactor(0.8)
                Text(ClubsFlow.cardSubtitle(club))
                    .font(.ui(14))
                    .foregroundStyle(palette.ink2Color)
                    .lineLimit(1)
                if let status = ClubsFlow.cardStatus(club, viewerId: viewerId) {
                    Text(status)
                        .font(.ui(15, weight: .semibold))
                        .foregroundStyle(palette.ink0Color)
                        .padding(.top, 10)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(16)
        .background { ClubGround(book: book, cornerRadius: 18) }
        .environment(\.palette, book.map { palette.accented(byCoverOf: $0) } ?? palette)
        .accessibilityElement(children: .combine)
    }
}

/// The tinted ground a club stands on: its current book's tone, dark or light to
/// suit the theme, or the plain plate between books.
struct ClubGround: View {
    let book: Book?
    var cornerRadius: CGFloat = 18

    @Environment(\.palette) private var palette

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        if let book {
            let tone = CoverIdentity(book).tone
            let light = palette.bg0.l > 0.5
            shape
                .fill(
                    LinearGradient(
                        colors: [
                            OKLCH(light ? 0.93 : 0.31, tone.c * 0.7, tone.h).color,
                            OKLCH(light ? 0.88 : 0.19, tone.c * 0.45, tone.h).color,
                        ],
                        startPoint: .topLeading,
                        endPoint: .bottomTrailing
                    )
                )
                .overlay(shape.strokeBorder(OKLCH(0.7, tone.c, tone.h, 0.3).color, lineWidth: 0.5))
        } else {
            shape
                .fill(palette.bg1Color)
                .overlay(shape.strokeBorder(palette.line2.color, lineWidth: 0.5))
        }
    }
}

/// A club's picture: its current book's cover, or a neutral plate between books.
struct ClubCoverView: View {
    let book: Book?
    var size: ThumbSize = .md

    @Environment(\.palette) private var palette

    var body: some View {
        if let book {
            BookCover(identity: CoverIdentity(book), size: size, cornerRadius: 4)
        } else {
            RoundedRectangle(cornerRadius: 4, style: .continuous)
                .fill(palette.bg2Color)
                .overlay {
                    Image(systemName: "book")
                        .font(.system(size: 24, weight: .light))
                        .foregroundStyle(palette.ink3Color)
                }
                .overlay {
                    RoundedRectangle(cornerRadius: 4, style: .continuous)
                        .strokeBorder(palette.line2.color, lineWidth: 0.5)
                }
                .aspectRatio(2.0 / 3.0, contentMode: .fit)
                .accessibilityHidden(true)
        }
    }
}

/// An invitation on the index: who asked, the club, the consent line, and the answer.
struct InvitationPlate: View {
    let invitation: ClubInvitation
    let isAnswering: Bool
    let onAnswer: (Bool) -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            NavigationLink(value: Destination.club(id: invitation.id)) {
                HStack(alignment: .top, spacing: 14) {
                    ClubCoverView(book: invitation.club.currentBook?.book, size: .sm)
                        .frame(width: 50)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(ClubsFlow.invitationKicker(invitation).uppercased())
                            .font(.monoUI(10.5))
                            .tracking(1.4)
                            .foregroundStyle(palette.accentColor)
                        Text(invitation.club.name)
                            .font(.display(24))
                            .foregroundStyle(palette.ink0Color)
                            .lineLimit(2)
                        Text(ClubsFlow.invitationDetail(invitation.club))
                            .font(.ui(13.5))
                            .foregroundStyle(palette.ink2Color)
                            .lineLimit(1)
                    }
                    Spacer(minLength: 0)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            Text(ClubsFlow.consentLine)
                .font(.ui(13.5))
                .foregroundStyle(palette.ink2Color)

            HStack(spacing: 10) {
                Button("Decline") { onAnswer(false) }
                    .buttonStyle(FilledButtonStyle(prominent: false))
                    .accessibilityIdentifier("invitation-decline-\(invitation.id)")
                Button("Accept") {
                    Haptics.success()
                    onAnswer(true)
                }
                .buttonStyle(FilledButtonStyle())
                .accessibilityIdentifier("invitation-accept-\(invitation.id)")
            }
            .disabled(isAnswering)
        }
        .padding(14)
        .background(
            RoundedRectangle(cornerRadius: Radius.lg, style: .continuous).fill(palette.bg1Color)
        )
        .overlay(
            RoundedRectangle(cornerRadius: Radius.lg, style: .continuous)
                .strokeBorder(palette.line2.color, lineWidth: 0.5)
        )
    }
}
