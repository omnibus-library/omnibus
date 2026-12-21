//  CurrentReadWidget.swift
//  The books in progress, swiping between the same ones the Library's Continue
//  hero does. At 3x2 it is that hero, unchanged; smaller sizes are quiet cards
//  on the widget plate with the book's tone only on the progress fill and the
//  2x2's button.

import SwiftUI

/// "Read" or "Play", by the format the book resumes in.
func resumeLabel(for point: ResumePoint) -> String {
    point.book.resumeFormat(for: point.record.format) == .audio ? "Play" : "Read"
}

/// Only the 3x1 has the room to name the chapter beside the author.
func showsChapter(size: WidgetSize) -> Bool { size == .threeByOne }

/// Where Current Read's page dots sit, or nil with one book: the top corner, or the foot of the 1x1, whose percent fills that corner.
func currentReadDots(count: Int, size: WidgetSize) -> Alignment? {
    guard count > 1 else { return nil }
    return size == .oneByOne ? .bottom : .topTrailing
}

/// Where the reader is in the book: the chapter when the server is sure, else the audiobook's part.
func placeLabel(of point: ResumePoint) -> String? {
    switch point.structuralPosition {
    case let .chapter(ordinal, total): total.map { "Ch. \(ordinal) of \($0)" } ?? "Ch. \(ordinal)"
    case let .part(ordinal, total): total.map { "Part \(ordinal) of \($0)" } ?? "Part \(ordinal)"
    case nil: nil
    }
}

struct CurrentReadWidget: View {
    let item: HomeItem
    let state: WidgetState<[ResumePoint]>
    let retry: () -> Void
    let pageShown: (Int) -> Void

    @Environment(\.openDestination) private var openDestination
    @Environment(\.palette) private var palette

    var body: some View {
        if item.size == .threeByTwo, case let .loaded(points) = state, !points.isEmpty {
            ContinueHero(
                points: currentReadCards(points),
                onOpenDetail: { openDestination(.book(uuid: $0.uuid)) },
                horizontalInset: 0, onPageChange: pageShown
            )
            .frame(maxHeight: .infinity, alignment: .top)
        } else {
            WidgetFrame(item: item, state: state, showsHeader: false, open: open, retry: retry) { points in
                if points.isEmpty {
                    VStack(alignment: .leading, spacing: 0) {
                        eyebrow("Continue reading")
                        WidgetNudge(text: "Nothing in progress \u{b7} Open Library", open: open)
                    }
                } else {
                    CompactCards(points: currentReadCards(points), size: item.size, pageShown: pageShown)
                }
            }
        }
    }

    /// With nothing in progress the widget leads to the Library; with something it resumes the first book.
    private func open() {
        guard case let .loaded(points) = state, let first = currentReadCards(points).first else {
            Presentation.shared.requestedTab = .library
            return
        }
        resumeFromHome(first)
    }

    private func eyebrow(_ text: String) -> some View {
        Text(text.uppercased())
            .font(.monoUI(10))
            .tracking(0.6)
            .foregroundStyle(palette.ink2Color)
    }
}

/// The cards from 1x1 to 2x2, paged with dots.
private struct CompactCards: View {
    let points: [ResumePoint]
    let size: WidgetSize
    let pageShown: (Int) -> Void

    @Environment(\.palette) private var palette
    @State private var selected: ResumePoint.ID?

    var body: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 0) {
                ForEach(points) { point in
                    CompactCard(point: point, size: size)
                        .containerRelativeFrame(.horizontal)
                }
            }
            .scrollTargetLayout()
        }
        .scrollTargetBehavior(.paging)
        .scrollPosition(id: $selected)
        .scrollIndicators(.hidden)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .overlay(alignment: dotsAlignment ?? .topTrailing) { dots }
        .onChange(of: selected) { _, id in pageShown(points.firstIndex { $0.id == id } ?? 0) }
    }

    private var dotsAlignment: Alignment? { currentReadDots(count: points.count, size: size) }

    @ViewBuilder
    private var dots: some View {
        if let alignment = dotsAlignment {
            HStack(spacing: 4) {
                ForEach(points) { point in
                    Circle()
                        .fill(point.id == (selected ?? points.first?.id) ? palette.ink1Color : palette.ink3Color.opacity(0.5))
                        .frame(width: 5, height: 5)
                }
            }
            .padding(.top, 2)
            // Centred in the card's 10pt foot padding, under the bar.
            .offset(y: alignment == .bottom ? 7.5 : 0)
            .accessibilityHidden(true)
        }
    }
}

private struct CompactCard: View {
    let point: ResumePoint
    let size: WidgetSize

    @Environment(\.palette) private var palette
    @Environment(\.openDestination) private var openDestination

    private var book: Book { point.book }
    private var tone: OKLCH { CoverIdentity(book).tone }
    private var fill: Color { OKLCH(0.80, tone.c * 0.95, tone.h).color }

    /// The record's own honest fraction, not a listening one on a card that now reads.
    private var fraction: Double? {
        (book.resumeFormat(for: point.record.format) == .audio) == point.isAudio ? point.fraction : nil
    }

    private var percent: String? { fraction.map { "\(Int(($0 * 100).rounded()))%" } }

    private var cover: some View {
        BookCover(identity: CoverIdentity(book), size: .md, cornerRadius: 4)
            .accessibilityHidden(true)
    }

    private var bar: some View {
        ProgressBar(fraction: fraction ?? 0, tint: fill, height: 4).frame(height: 4)
    }

    private var byline: String {
        let place = showsChapter(size: size) ? placeLabel(of: point) : nil
        return [book.creators.first?.name, place].compactMap { $0 }.joined(separator: " \u{b7} ")
    }

    private var opensDetail: Bool { size.rows > 1 }

    @ViewBuilder
    var body: some View {
        if opensDetail {
            tall
                .contentShape(Rectangle())
                .onTapGesture { openDestination(.book(uuid: book.uuid)) }
                .accessibilityElement(children: .contain)
        } else {
            Group { size == .oneByOne ? AnyView(oneByOne) : AnyView(strip) }
                .contentShape(Rectangle())
                .onTapGesture { resumeFromHome(point) }
                .accessibilityElement(children: .combine)
                .accessibilityAddTraits(.isButton)
                .accessibilityLabel("\(book.displayTitle)\(percent.map { ", \($0)" } ?? "")")
                .accessibilityHint("Resumes the book")
        }
    }

    private var oneByOne: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .top, spacing: 8) {
                cover.frame(width: 34)
                if let percent {
                    Text(percent)
                        .font(.display(24, weight: .semibold))
                        .foregroundStyle(palette.ink0Color)
                        .lineLimit(1)
                        .minimumScaleFactor(0.7)
                }
            }
            Text(book.displayTitle)
                .font(.ui(12, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
                .lineLimit(1)
            Spacer(minLength: 0)
            if fraction != nil { bar }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    /// The cover shrinks to the card, and the label above the title goes when the card runs short.
    private var strip: some View {
        HStack(alignment: .center, spacing: 12) {
            cover.frame(maxWidth: 54)
            ViewThatFits(in: .vertical) {
                stripLines(labelled: true)
                stripLines(labelled: false)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
    }

    private func stripLines(labelled: Bool) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            if labelled {
                Text("CONTINUE READING")
                    .font(.monoUI(10))
                    .tracking(0.6)
                    .foregroundStyle(palette.ink2Color)
                    .lineLimit(1)
            }
            Text(book.displayTitle)
                .font(.display(22, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
                .lineLimit(1)
            Text(byline)
                .font(.ui(12))
                .foregroundStyle(palette.ink2Color)
                .lineLimit(1)
            if fraction != nil {
                HStack(spacing: 8) {
                    bar
                    if let percent {
                        Text(percent)
                            .font(.monoUI(10))
                            .foregroundStyle(palette.ink2Color)
                    }
                }
            }
        }
    }

    private var tall: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .top, spacing: 12) {
                cover.frame(width: 56)
                VStack(alignment: .leading, spacing: 2) {
                    Text("READING")
                        .font(.monoUI(10))
                        .tracking(0.6)
                        .foregroundStyle(palette.ink2Color)
                    if let percent {
                        Text(percent)
                            .font(.display(30, weight: .semibold))
                            .foregroundStyle(palette.ink0Color)
                    }
                }
                Spacer(minLength: 0)
            }
            Text(book.displayTitle)
                .font(.display(20, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
                .lineLimit(1)
            Text(byline)
                .font(.ui(12))
                .foregroundStyle(palette.ink2Color)
                .lineLimit(1)
            Spacer(minLength: 0)
            if fraction != nil { bar }
            Button { resumeFromHome(point) } label: {
                HStack(spacing: 6) {
                    Image(systemName: book.resumeFormat(for: point.record.format) == .audio ? "play.fill" : "book.fill")
                        .font(.system(size: 12, weight: .bold))
                    Text(resumeLabel(for: point))
                        .font(.ui(13, weight: .semibold))
                }
                .foregroundStyle(OKLCH(0.18, 0.02, tone.h).color)
                .frame(maxWidth: .infinity, minHeight: 36)
                .background(RoundedRectangle(cornerRadius: 18, style: .continuous).fill(fill))
                .padding(.vertical, 4)
                .contentShape(Rectangle())
            }
            .buttonStyle(PressableStyle())
            .padding(.vertical, -4)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }
}
