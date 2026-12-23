//  ClubsWidget.swift
//  The reader's clubs, one at a time in their order: the club's name and its
//  current book, who is in it and how far each member is. A club's own page
//  names its members; Home only has their ids, so they show as pictures with
//  the reader as "You".

import SwiftUI

struct ClubBar: Equatable {
    var userID: Int64
    var isViewer: Bool
    var percent: Int64?
}

/// What a club's card says at one size.
struct ClubWidgetCard: Equatable {
    var name: String
    /// From 2x1.
    var memberCount: Int64?
    var book: Book?
    var viewerPercent: Int64?
    /// From 2x1: whose pictures to draw, the reader first.
    var members: [Int64]
    /// From 2x2: a bar per member, the reader first.
    var bars: [ClubBar]
}

func clubCard(_ club: ClubSummary, viewerID: Int64, size: WidgetSize) -> ClubWidgetCard {
    let others = club.progress.filter { $0.userId != viewerID }
    let viewer = club.progress.first { $0.userId == viewerID }
    var card = ClubWidgetCard(
        name: club.name, memberCount: nil, book: club.currentBook?.book, viewerPercent: viewer?.percent,
        members: [], bars: [])
    if size != .oneByOne {
        card.memberCount = club.memberCount
        card.members = [viewerID] + others.map(\.userId)
    }
    if size.rows > 1, club.currentBook != nil {
        card.bars =
            [ClubBar(userID: viewerID, isViewer: true, percent: viewer?.percent)]
            + others.map { ClubBar(userID: $0.userId, isViewer: false, percent: $0.percent) }
    }
    return card
}

struct ClubsWidget: View {
    let item: HomeItem
    let state: WidgetState<[ClubSummary]>
    let retry: () -> Void
    let pageShown: (Int) -> Void

    @Environment(AppState.self) private var app
    @Environment(\.openDestination) private var openDestination
    @Environment(\.palette) private var palette
    @State private var selected: Int64?

    var body: some View {
        WidgetFrame(item: item, state: state, open: { openDestination(.clubs) }, retry: retry) { clubs in
            if clubs.isEmpty {
                WidgetNudge(text: "Join or start a club") { openDestination(.clubs) }
            } else {
                pager(clubs)
            }
        }
    }

    private var viewerID: Int64 { app.user?.id ?? 0 }

    private func pager(_ clubs: [ClubSummary]) -> some View {
        ScrollView(.horizontal) {
            HStack(spacing: 0) {
                ForEach(clubs) { club in
                    card(club)
                        .containerRelativeFrame(.horizontal)
                }
            }
            .scrollTargetLayout()
        }
        .scrollTargetBehavior(.paging)
        .scrollPosition(id: $selected)
        .scrollIndicators(.hidden)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .overlay(alignment: .bottomTrailing) { dots(clubs) }
        .onChange(of: selected) { _, id in pageShown(clubs.firstIndex { $0.id == id } ?? 0) }
    }

    @ViewBuilder
    private func dots(_ clubs: [ClubSummary]) -> some View {
        if clubs.count > 1, item.size != .oneByOne {
            HStack(spacing: 4) {
                ForEach(clubs) { club in
                    Circle()
                        .fill(club.id == (selected ?? clubs.first?.id) ? palette.ink1Color : palette.ink3Color.opacity(0.5))
                        .frame(width: 5, height: 5)
                }
            }
            .accessibilityHidden(true)
        }
    }

    private func card(_ club: ClubSummary) -> some View {
        let data = clubCard(club, viewerID: viewerID, size: item.size)
        return Button { openDestination(.club(id: club.id)) } label: {
            ClubCardView(card: data, size: item.size, viewerAvatar: app.user)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(data.name)
    }
}

private struct ClubCardView: View {
    let card: ClubWidgetCard
    let size: WidgetSize
    let viewerAvatar: UserSummary?

    @Environment(\.palette) private var palette

    private var tone: Color {
        card.book.map { OKLCH(0.80, CoverIdentity($0).tone.c * 0.95, CoverIdentity($0).tone.h).color } ?? palette.accentColor
    }

    private var memberLine: String {
        let members = card.memberCount.map { StatsFormat.counted($0, "member") }
        return [card.book?.displayTitle, members].compactMap { $0 }.joined(separator: " \u{b7} ")
    }

    var body: some View {
        switch size {
        case .oneByOne: oneByOne
        case .twoByOne: strip(coverWidth: 34, nameSize: 18, line: card.memberCount.map { StatsFormat.counted($0, "member") })
        case .threeByOne: strip(coverWidth: 44, nameSize: 20, line: memberLine)
        case .twoByTwo, .threeByTwo: tall
        }
    }

    /// The bar goes first when the card runs short: the line above it says the same.
    private var oneByOne: some View {
        ViewThatFits(in: .vertical) {
            oneByOneLines(withBar: true)
            oneByOneLines(withBar: false)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
    }

    private func oneByOneLines(withBar: Bool) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(card.name)
                .font(.display(19, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
                .lineLimit(1)
            Text(card.viewerPercent.map { "You \u{b7} \($0)%" } ?? "You")
                .font(.ui(12))
                .foregroundStyle(palette.ink2Color)
                .lineLimit(1)
            if withBar {
                ProgressBar(fraction: Double(card.viewerPercent ?? 0) / 100, tint: tone, height: 4)
                    .frame(height: 4)
                    .padding(.top, 3)
            }
        }
    }

    /// The avatars go first when the card runs short, then the line under the name; the cover shrinks to the card.
    private func strip(coverWidth: CGFloat, nameSize: CGFloat, line: String?) -> some View {
        HStack(alignment: .top, spacing: 8) {
            ViewThatFits(in: .vertical) {
                stripLines(nameSize: nameSize, line: line, avatars: true)
                stripLines(nameSize: nameSize, line: line, avatars: false)
                stripLines(nameSize: nameSize, line: nil, avatars: false)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
            if let book = card.book {
                BookCover(identity: CoverIdentity(book), size: .sm, cornerRadius: 3)
                    .frame(maxWidth: coverWidth)
                    .accessibilityHidden(true)
            }
        }
    }

    private func stripLines(nameSize: CGFloat, line: String?, avatars showsAvatars: Bool) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(card.name)
                .font(.display(nameSize, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
                .lineLimit(1)
            if let line {
                Text(line)
                    .font(.ui(12))
                    .foregroundStyle(palette.ink2Color)
                    .lineLimit(1)
            }
            if showsAvatars {
                avatars
                    .padding(.top, 3)
            }
        }
    }

    /// Members as pictures, overlapping, the reader first.
    private var avatars: some View {
        HStack(spacing: -7) {
            ForEach(Array(card.members.prefix(4).enumerated()), id: \.offset) { index, id in
                UserAvatar(
                    id: id, name: index == 0 ? (viewerAvatar?.display ?? "") : "",
                    hasAvatar: index == 0 ? (viewerAvatar?.hasAvatar ?? false) : true, size: 20
                )
                .overlay(Circle().strokeBorder(palette.bg2Color, lineWidth: 2))
            }
        }
        .accessibilityHidden(true)
    }

    private var tall: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top, spacing: 10) {
                if let book = card.book {
                    BookCover(identity: CoverIdentity(book), size: .sm, cornerRadius: 3)
                        .frame(width: 56)
                        .accessibilityHidden(true)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(card.name)
                        .font(.display(22, weight: .semibold))
                        .foregroundStyle(palette.ink0Color)
                        .lineLimit(2)
                    Text(memberLine)
                        .font(.ui(12))
                        .foregroundStyle(palette.ink2Color)
                        .lineLimit(2)
                }
                Spacer(minLength: 0)
            }
            VStack(alignment: .leading, spacing: 6) {
                ForEach(Array(card.bars.prefix(4).enumerated()), id: \.offset) { _, bar in
                    barRow(bar)
                }
            }
            Spacer(minLength: 0)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    private func barRow(_ bar: ClubBar) -> some View {
        HStack(spacing: 6) {
            UserAvatar(
                id: bar.userID, name: bar.isViewer ? (viewerAvatar?.display ?? "") : "",
                hasAvatar: bar.isViewer ? (viewerAvatar?.hasAvatar ?? false) : true, size: 18)
            if bar.isViewer {
                Text("You")
                    .font(.ui(12, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
            }
            ProgressBar(fraction: Double(bar.percent ?? 0) / 100, tint: tone.opacity(bar.isViewer ? 1 : 0.45), height: 4)
                .frame(height: 4)
            Text(bar.percent.map { "\($0)%" } ?? "\u{2013}")
                .font(.monoUI(10))
                .foregroundStyle(palette.ink2Color)
                .frame(minWidth: 28, alignment: .trailing)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(bar.isViewer ? "You" : "A member"), \(bar.percent.map { "\($0) percent" } ?? "not started")")
    }
}
