//  ContinueHero.swift
//  Resuming a book is the most frequent thing anyone does in a reading app, so
//  it gets the top of the screen and a real target rather than a card in a rail.
//
//  Multiple books in progress page horizontally in one card's worth of space —
//  a second rail would cost another band of the landing screen for something
//  most people only have two or three of.

import SwiftUI

struct ContinueHero: View {
    let points: [ResumePoint]
    /// Runs after the long-press editor saves, so the card can pick up a title
    /// or cover that it is still drawing from the old metadata.
    var onEdited: () -> Void = {}
    /// Pushes the book's detail screen — reached by tapping the cover or the
    /// title (matching the web hero) or via the long-press menu; the card's
    /// main tap resumes the book.
    var onOpenDetail: (Book) -> Void = { _ in }
    /// Each card's inset in its page, where the host already insets the carousel (Home's grid does).
    var horizontalInset: CGFloat?
    /// Reports the index of the card the carousel settled on, for what follows the book shown.
    var onPageChange: (Int) -> Void = { _ in }

    @Environment(\.palette) private var palette
    @State private var selected: ResumePoint.ID?

    @State private var width: CGFloat = 0
    /// Where a partly folded iPhone Duo's hinge crosses the carousel, two up.
    @State private var foldSpan: FoldSpan?

    private var height: CGFloat { ContinueHeroLayout.cardHeight }

    /// Cards in view at once: two where the screen holds two phone-width
    /// cards (the open iPhone Duo, an iPad), so a lone card never stretches.
    private var perPage: Int {
        ContinueHeroLayout.cardsPerPage(width: width, count: points.count, folded: foldSpan != nil)
    }

    /// The fold the two cards sit either side of, when there is one.
    private var pageFold: FoldSpan? { perPage > 1 ? foldSpan : nil }

    /// Each card's inset within its page: wide enough, across a fold, that
    /// the gutter between two cards clears the hinge.
    private var cardInset: CGFloat {
        horizontalInset ?? max(Spacing.screen, (pageFold?.gap ?? 0) / 2 + Spacing.sm)
    }

    var body: some View {
        VStack(spacing: ContinueHeroLayout.stackSpacing) {
            // A paging `ScrollView` rather than a `TabView(.page)`: that style is
            // a `UIPageViewController`, which brings its own scroll view and
            // fights the landing scroll view it's nested in — a swipe that isn't
            // quite horizontal moves both, and the page it settles on is decided
            // by the gesture the outer view didn't take.
            ScrollView(.horizontal) {
                HStack(spacing: 0) {
                    ForEach(points) { point in
                        HeroCard(point: point, onEdited: onEdited, onOpenDetail: onOpenDetail)
                            // Padding inside the page, so every page is exactly
                            // the carousel's width and the paging stops land on
                            // a card rather than drifting by the inset.
                            .padding(.horizontal, cardInset)
                            .containerRelativeFrame(.horizontal, count: perPage, span: 1, spacing: 0)
                    }
                }
                .scrollTargetLayout()
            }
            .frame(height: height)
            // A paged card resting under the iPhone Duo's side bar reads as a misaligned page.
            .clipsSideways()
            // Two up across a fold, the carousel centres on the hinge so the
            // gutter between its cards is the fold, one card on each page.
            .padding(.leading, pageFold?.leading ?? 0)
            .padding(.trailing, pageFold?.trailing ?? 0)
            .scrollTargetBehavior(.paging)
            .scrollPosition(id: settledCard)
            .scrollIndicators(.hidden)

            if points.count > perPage {
                dots
            }
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        .onFoldSpanChange { foldSpan = $0 }
        .onAppear { selected = pageStart(of: selected ?? points.first?.id) }
        .onChange(of: points.map(\.id)) { _, ids in
            // The rail is rewritten on every position save. Holding the card
            // that's showing — rather than resetting to the front — is what
            // stops it sliding back to the first book while you're looking at
            // it. Only a card that has actually left the rail gives up its spot.
            if selected.map(ids.contains) != true {
                selected = ids.first
            }
            selected = pageStart(of: selected)
        }
        // Two up, a card that led no page would scroll to a stop paging never makes.
        .onChange(of: perPage) { _, _ in selected = pageStart(of: selected) }
        .onChange(of: selected) { _, id in onPageChange(points.firstIndex { $0.id == id } ?? 0) }
    }

    /// The card leading the page `id` is on, which is where the carousel can rest.
    private func pageStart(of id: ResumePoint.ID?) -> ResumePoint.ID? {
        guard let index = points.firstIndex(where: { $0.id == id }) else { return id }
        return points[ContinueHeroLayout.pageStart(of: index, count: points.count, perPage: perPage)].id
    }

    /// Drops the nils `scrollPosition` writes mid-gesture. Left as-is they read
    /// as "no card selected", which lit the first dot for a frame on every swipe.
    private var settledCard: Binding<ResumePoint.ID?> {
        Binding(get: { selected }, set: { if let id = $0 { selected = id } })
    }

    /// Position indicator, driven by where the carousel actually settled rather
    /// than by a count of its own, so it can't disagree with the card below it.
    private var dots: some View {
        let index = ContinueHeroLayout.page(
            settledAt: points.firstIndex { $0.id == selected } ?? 0,
            count: points.count,
            perPage: perPage
        )
        let pages = ContinueHeroLayout.pageCount(count: points.count, perPage: perPage)
        return HStack(spacing: 6) {
            ForEach(0..<pages, id: \.self) { position in
                Capsule()
                    .fill(position == index ? palette.ink1Color : palette.ink3Color.opacity(0.4))
                    .frame(width: position == index ? 16 : 5, height: ContinueHeroLayout.dotsHeight)
            }
        }
        .animation(Motion.snap, value: index)
        .accessibilityHidden(true)
    }
}

extension OKLCH {
    /// The tone the Continue card, and Home's page behind its first book, are washed with.
    func continueWash(onLightGround: Bool) -> OKLCH {
        OKLCH(onLightGround ? 0.93 : 0.24, c * 0.6, h)
    }
}

/// How the continue carousel pages across the width it has.
enum ContinueHeroLayout {
    static let cardHeight: CGFloat = 176
    static let stackSpacing: CGFloat = 10
    static let dotsHeight: CGFloat = 5
    /// What the card, the gap under it and its dots take: the slot Home's 3x2 hero gets.
    static let slotHeight = cardHeight + stackSpacing + dotsHeight

    /// Width the carousel needs before it shows two cards at once.
    static let twoUpWidth: CGFloat = 700

    /// Two up across a fold even for a lone card, so it keeps to one side of the hinge.
    static func cardsPerPage(width: CGFloat, count: Int, folded: Bool = false) -> Int {
        width >= twoUpWidth && (count > 1 || folded) ? 2 : 1
    }

    static func pageCount(count: Int, perPage: Int) -> Int {
        (count + perPage - 1) / max(perPage, 1)
    }

    /// The page a settled card leads. Two up, the scroll stops short of a
    /// half-empty last page, so the cards it ends on are the last page's.
    static func page(settledAt index: Int, count: Int, perPage: Int) -> Int {
        let pages = pageCount(count: count, perPage: perPage)
        return index >= count - perPage ? max(pages - 1, 0) : index / max(perPage, 1)
    }

    /// The index of the card leading the page `index` is on: where paging can stop.
    static func pageStart(of index: Int, count: Int, perPage: Int) -> Int {
        let page = page(settledAt: index, count: count, perPage: perPage)
        return min(page * max(perPage, 1), max(count - perPage, 0))
    }
}

private struct HeroCard: View {
    let point: ResumePoint
    let onEdited: () -> Void
    let onOpenDetail: (Book) -> Void

    @Environment(\.palette) private var palette

    private var book: Book { point.book }
    private var tone: OKLCH { CoverIdentity(book).tone }

    /// The one place the card decides which medium it's about; shared with the
    /// widget, and `Book.resumeFormat(for:)` says why the record can't settle it.
    private var format: ProgressFormat {
        book.resumeFormat(for: point.record.format)
    }

    private var isAudio: Bool { format == .audio }

    /// The record's own honest fraction — audio's position over its duration,
    /// or a reading record's cross-surface percent (a comic position always
    /// carries one; a CFI-only EPUB save never does) — but not a listening
    /// fraction on a card no longer presenting itself as one.
    private var fraction: Double? {
        if isAudio != point.isAudio { return nil }
        return point.fraction
    }

    private var washTone: OKLCH {
        tone.continueWash(onLightGround: palette.bg0.l > 0.5)
    }

    private var rule: Color {
        OKLCH(0.80, tone.c * 0.95, tone.h).color
    }

    var body: some View {
        // The cover and the title each open the detail screen — matching the
        // web hero, where both are links and only the Play/Read pill resumes.
        // The targets are siblings, not buttons nested in a card-wide button:
        // SwiftUI doesn't guarantee tap routing for nested controls, so the
        // card's own resume tap rides the container's gesture instead, which
        // every real button reliably wins.
        HStack(alignment: .top, spacing: 16) {
            Button {
                Haptics.tap()
                onOpenDetail(book)
            } label: {
                BookCover(identity: CoverIdentity(book), size: .md, cornerRadius: 6)
                    .frame(width: 96)
                    .coverShadow(1.2)
            }
            .buttonStyle(BookPressStyle())
            .accessibilityLabel(book.displayTitle)
            .accessibilityHint("Opens book details")

            VStack(alignment: .leading, spacing: 5) {
                Button {
                    Haptics.tap()
                    onOpenDetail(book)
                } label: {
                    Text(book.displayTitle)
                        .font(.display(24))
                        .foregroundStyle(palette.ink0Color)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                }
                .buttonStyle(.plain)
                .accessibilityHint("Opens book details")
                // The card's height is fixed, so a stack with nothing left to
                // give takes it from the title — a two-line one silently became
                // one truncated line the moment anything below asked for space.
                .layoutPriority(1)

                // One line: the author gives way before where you are does.
                HStack(spacing: 0) {
                    Text(book.authorDisplay).lineLimit(1)
                    Text(" · \(positionLabel)").fixedSize()
                }
                .font(.ui(12.5))
                .foregroundStyle(palette.ink2Color)

                // The stack's own 5pt already separates the byline from the
                // bar; this only pushes the bottom block down when there's
                // room, so it must be free to yield all of it when there isn't.
                Spacer(minLength: 0)

                // A CFI-only EPUB resume point has no honest percentage,
                // so there is no bar to draw for one. The band the bar
                // would occupy goes to when you left off instead of sitting
                // empty — which is what made the card read as underfilled.
                if let fraction {
                    // A bare rule carries no leading of its own, so the stack's
                    // spacing alone left it sitting on the Read pill's cap. The
                    // text branch below needs none — its line box is the gap.
                    ProgressBar(fraction: fraction, tint: rule)
                        .padding(.bottom, 5)
                } else {
                    Text(lastOpenedLabel)
                        .font(.ui(11.5))
                        .foregroundStyle(palette.ink3Color)
                }

                Button {
                    resume()
                } label: {
                    HStack(spacing: 5) {
                        Image(systemName: isAudio ? "play.fill" : "book.fill")
                            .font(.system(size: 10, weight: .bold))
                        Text(isAudio ? "Play" : "Read")
                            .font(.ui(12, weight: .semibold))
                    }
                    .foregroundStyle(palette.accentInk.color)
                    .padding(.horizontal, 13)
                    .padding(.vertical, 7)
                    .background(Capsule().fill(palette.accentColor))
                }
                .buttonStyle(PressableStyle())
                .frame(maxWidth: .infinity, alignment: .trailing)
            }
        }
        .padding(16)
        // Fills the carousel's fixed height, so a one-line title and a
        // two-line one produce the same card rather than two page sizes.
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
        .background(cardGround)
        .overlay(
            RoundedRectangle(cornerRadius: Radius.lg, style: .continuous)
                .strokeBorder(
                    LinearGradient(
                        colors: [.white.opacity(0.16), .white.opacity(0.04)],
                        startPoint: .top,
                        endPoint: .bottom
                    ),
                    lineWidth: 0.5
                )
        )
        // Grounds the card against the page instead of letting it float as
        // a flat panel of colour.
        .shadow(color: .black.opacity(0.35), radius: 18, y: 8)
        // The rest of the card keeps the old whole-card behavior: a tap
        // anywhere that isn't the cover, the title, or the pill resumes.
        .contentShape(RoundedRectangle(cornerRadius: Radius.lg, style: .continuous))
        .onTapGesture { resume() }
        // The same held-down menu as a grid cell, plus the way through to the
        // detail screen the card's main tap spends on resuming the book —
        // kept even though the cover and title now go there, so the menu
        // behaves the same on every card.
        .bookContextMenu(book, onEdited: onEdited, onOpenDetail: { onOpenDetail(book) })
    }

    /// The card's main tap: back into the book where you left off.
    private func resume() {
        Haptics.tap()
        if isAudio {
            // Reopen the file the position was taken in, not the book's
            // first one — two narrations don't share a timeline.
            Presentation.shared.openPlayer(book, fileID: point.record.bookFileID)
        } else {
            Presentation.shared.openReader(book)
        }
    }

    /// A lit alcove rather than a filled rectangle: the wash graded top-to-
    /// bottom, with a bloom of the book's own colour behind its cover.
    private var cardGround: some View {
        RoundedRectangle(cornerRadius: Radius.lg, style: .continuous)
            .fill(
                LinearGradient(
                    colors: [
                        washTone.color,
                        OKLCH(washTone.l * 0.78, washTone.c * 0.9, tone.h).color,
                    ],
                    startPoint: .topLeading,
                    endPoint: .bottomTrailing
                )
            )
            .overlay(alignment: .leading) {
                // `endRadius` must land inside the frame's half-width, or the
                // frame clips the gradient while it still has colour and the
                // bloom shows a hard vertical seam down the card.
                RadialGradient(
                    colors: [OKLCH(0.62, tone.c * 0.9, tone.h).color.opacity(0.40), .clear],
                    center: .center,
                    startRadius: 0,
                    endRadius: 160
                )
                .frame(width: 320, height: 320)
                .offset(x: -60)
                .blendMode(.plusLighter)
            }
            .clipShape(RoundedRectangle(cornerRadius: Radius.lg, style: .continuous))
    }

    private var positionLabel: String {
        if isAudio {
            switch point.structuralPosition {
            case let .chapter(ordinal, total?):
                return "Chapter \(ordinal) of \(total)"
            case let .part(ordinal, total?):
                // Deliberately not "Chapter": these are the container's marks,
                // which for a novel stored as four M4B files are four parts.
                return "Part \(ordinal) of \(total)"
            case .chapter, .part, nil:
                break
            }
            if let total = point.record.totalDurationSeconds,
               let position = point.record.audioPositionSeconds {
                // Rate-adjusted: the wall-clock wait at the saved speed,
                // matching the player's own "left" readout. Clamped first —
                // a saved position past the reported total (stale metadata)
                // must read as 0 left, not a negative span.
                let left = Format.atRate(max(0, total - position), rate: point.playbackRate ?? 1.0)
                return Format.humanDuration(Int64(left)) + " left"
            }
            return "In progress"
        }
        // Not a read status: this answers "where am I". A bare "Reading" here
        // beside a progress bar made the card look like it was contradicting
        // the detail screen's Status row (#2289).
        if let fraction {
            return "\(Int((fraction * 100).rounded()))% read"
        }
        return "In progress"
    }

    private var lastOpenedLabel: String {
        "Last opened \(Format.relative(unix: point.record.updatedAt))"
    }
}
