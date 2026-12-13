//  ClubStage.swift
//  The top of the club page: the book page's stage at two thirds the size —
//  the club's book standing on a wash of its cover, the club's name, who's in
//  it, and the book's chapter bar with each member standing on it. No title or
//  author line: the cover opens the book, and the book page says the rest.

import SwiftUI

struct ClubStage: View {
    let model: ClubDetailModel
    let club: Club
    let viewerId: Int64?
    var onOpenBook: (Book) -> Void
    var onMembers: () -> Void

    @Environment(\.palette) private var palette

    /// The cover's size against the book page's.
    static let coverScale: CGFloat = 2.0 / 3.0

    private var book: Book? { club.summary.currentBook?.book }

    var body: some View {
        VStack(spacing: 0) {
            cover
            Text(club.summary.name)
                .font(.display(36, weight: .semibold))
                .kerning(-0.5)
                .foregroundStyle(palette.ink0Color)
                .multilineTextAlignment(.center)
                .lineLimit(3)
                .minimumScaleFactor(0.7)
                .padding(.top, 22)
                .accessibilityAddTraits(.isHeader)

            if let subtitle {
                subtitle
                    .padding(.top, 4)
            }

            if !model.isPreview {
                Button(action: onMembers) {
                    HStack(spacing: 6) {
                        MemberStack(people: club.members.map(\.person), viewerId: viewerId)
                        Image(systemName: "chevron.right")
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(palette.ink1Color)
                    }
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .padding(.top, 6)
                .accessibilityLabel("Members, \(club.members.count)")
                .accessibilityIdentifier("club-members-open")

                place
            }
        }
        .padding(.horizontal, 16)
        .padding(.bottom, 18)
    }

    // MARK: - Cover

    @ViewBuilder
    private var cover: some View {
        if let book {
            StageCover(book: book) { onOpenBook(book) }
                .scaleEffect(Self.coverScale, anchor: .top)
                .padding(.bottom, -(1 - Self.coverScale) * StageCover.height)
                .accessibilityHint("Opens the book")
        } else if !club.upNext.isEmpty {
            FannedCovers(books: club.upNext.prefix(3).map(\.book))
        } else {
            ClubCoverView(book: nil, size: .lg)
                .frame(width: StageCover.width * Self.coverScale)
                .shadow(color: .black.opacity(0.4), radius: 18, y: 14)
        }
    }

    // MARK: - Lines

    private var subtitle: Text? {
        let summary = club.summary
        switch summary.yourRole {
        case .invitee:
            let who = model.inviter.map { ClubsFlow.firstName($0.name) } ?? "Someone"
            return Text("\(who) invited you")
                .font(.ui(15, weight: .medium))
                .foregroundStyle(palette.ink1Color)
        case .outsider:
            return Text("\(ClubsFlow.visibilityWord(summary.visibility)) \u{b7} \(ClubsFlow.readers(summary.memberCount))")
                .font(.ui(15, weight: .medium))
                .foregroundStyle(palette.ink1Color)
        case .owner, .member, .admin:
            guard book == nil else { return nil }
            let started = summary.booksRead > 0 || !club.pastBooks.isEmpty
            return Text(started ? "Between books" : "No book yet")
                .font(.ui(17, weight: .medium))
                .foregroundStyle(palette.ink1Color)
        }
    }

    /// Where the members are in the book, or why that can't be shown.
    @ViewBuilder
    private var place: some View {
        if let book {
            if model.currentBookHasNoFile {
                Text("Not in the library")
                    .font(.ui(15, weight: .medium))
                    .foregroundStyle(palette.ink1Color)
                    .padding(.top, 20)
            } else {
                ClubStageBar(
                    lanes: model.lanes(viewerId: viewerId),
                    chapterStarts: model.chapterStarts,
                    yours: model.yourProgress(viewerId: viewerId),
                    title: book.displayTitle
                )
                .padding(.top, 34)
            }
        }
    }
}

/// The book's chapter bar on the stage: filled to your place, a flag naming
/// your chapter, and a small disc for each other member where they are.
struct ClubStageBar: View {
    let lanes: [ClubLane]
    let chapterStarts: [Double]
    let yours: ClubMemberProgress?
    let title: String

    @Environment(\.palette) private var palette

    private var fraction: Double {
        guard let yours else { return 0 }
        switch yours.state {
        case .finished: return 1
        case .reading: return Double(yours.percent ?? 0) / 100
        case .notTracked: return 0
        }
    }

    private var flag: String? {
        guard let yours, yours.state == .reading else { return nil }
        if let chapter = ClubsFlow.chapter(at: Double(yours.percent ?? 0), starts: chapterStarts) {
            return "Ch. \(chapter)"
        }
        return "\(yours.percent ?? 0)%"
    }

    /// Other members with a place in the book.
    private var others: [ClubLane] {
        lanes.filter { !$0.isYou && ($0.progress?.state == .reading || $0.progress?.state == .finished) }
    }

    var body: some View {
        VStack(spacing: 8) {
            ZStack(alignment: .topLeading) {
                if let flag {
                    StageProgressBar(
                        segments: StageProgress.segments(
                            weights: StageProgress.weights(starts: chapterStarts), fraction: fraction
                        ),
                        fraction: fraction,
                        flag: flag,
                        label: "Your place in \(title)"
                    )
                } else {
                    ChapterBar(starts: chapterStarts, fraction: fraction, fill: palette.bookRibbon, height: 6)
                }
                markers
            }
            .frame(height: 6)

            if let line = yourLine {
                Text(line)
                    .font(.ui(15, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
            }
        }
    }

    private var yourLine: String? {
        guard let yours else { return nil }
        switch yours.state {
        case .reading: return "\(yours.percent ?? 0)%"
        case .finished: return "Finished"
        case .notTracked: return "Not tracked"
        }
    }

    private var markers: some View {
        GeometryReader { geometry in
            ForEach(others) { lane in
                UserAvatar(
                    id: lane.member.id, name: lane.member.person.name,
                    hasAvatar: lane.member.person.hasAvatar, size: 16
                )
                .position(x: min(geometry.size.width - 8, max(8, geometry.size.width * lane.fraction)), y: 3)
                .accessibilityHidden(true)
            }
        }
        .allowsHitTesting(false)
    }
}

/// Up to three covers fanned out, for a club between books: what's next in line.
struct FannedCovers: View {
    let books: [Book]

    private static let width: CGFloat = StageCover.width * ClubStage.coverScale

    var body: some View {
        ZStack {
            ForEach(Array(books.enumerated().reversed()), id: \.offset) { index, book in
                let side: CGFloat = index == 0 ? 0 : (index == 1 ? -1 : 1)
                BookCover(identity: CoverIdentity(book), size: index == 0 ? .lg : .md, cornerRadius: 4)
                    .frame(width: index == 0 ? Self.width : Self.width * 0.78)
                    .shadow(color: .black.opacity(0.45), radius: 14, y: 10)
                    .rotationEffect(.degrees(Double(side) * 7), anchor: .bottom)
                    .offset(x: side * Self.width * 0.62, y: index == 0 ? 0 : 10)
                    .zIndex(index == 0 ? 1 : 0)
            }
        }
        .frame(height: Self.width * 1.5)
        .padding(.top, 4)
        .accessibilityElement()
        .accessibilityLabel("Up next: \(books.map(\.displayTitle).joined(separator: ", "))")
    }
}

/// Members' avatars overlapping in a row, you first.
struct MemberStack: View {
    let people: [ClubPerson]
    let viewerId: Int64?
    var limit = 5
    var size: CGFloat = 28

    @Environment(\.palette) private var palette

    private var shown: [ClubPerson] {
        let mine = people.filter { $0.userId == viewerId }
        let rest = people.filter { $0.userId != viewerId }
        return Array((mine + rest).prefix(limit))
    }

    var body: some View {
        HStack(spacing: -size * 0.28) {
            ForEach(shown) { person in
                UserAvatar(id: person.userId, name: person.name, hasAvatar: person.hasAvatar, size: size)
                    .overlay(Circle().strokeBorder(palette.bg0Color, lineWidth: 1.5))
            }
        }
        .accessibilityHidden(true)
    }
}
