//  SharedHighlightsList.swift
//  The passage menu's list of who highlighted a tapped line, and the reader's own note under it.
//  Each scrolls inside the height the menu gives it, and reports the height it would take.

import SwiftUI

/// How far the menu's text stands in from its sides.
private let menuInset: CGFloat = 14

/// The heights of the menu's scrolling parts: the list of others' notes, and the reader's own note.
struct ScrolledHeights: Equatable {
    var list: CGFloat = 0
    var note: CGFloat = 0

    /// The most the reader's own note takes before it scrolls, so the colours and actions stay in view.
    static let maxNote: CGFloat = 120

    /// These, cut to what fits beside `rects` with the menu's fixed parts, `rest`.
    func fitted(
        rest: CGFloat, width: CGFloat, beside rects: [PageRect], in bounds: CGSize
    ) -> ScrolledHeights {
        let note = min(note, Self.maxNote)
        return ScrolledHeights(
            list: PanelPlacement.listHeight(
                natural: list, rest: rest + note, width: width, rects: rects, in: bounds
            ),
            note: note
        )
    }
}

/// Others' highlights on one dotted line: their notes by passage, then one line naming the readers
/// who wrote none.
struct SharedHighlightsList: View {
    let list: SharedLineList
    /// The reading theme's ink, which the rules are drawn in.
    let ink: Color
    var onHeight: (CGFloat) -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        FadingScroll(onHeight: onHeight) {
            VStack(alignment: .leading, spacing: 0) {
                ForEach(list.passages) { passage in
                    if passage.id != list.passages.first?.id { MenuRule(ink: ink) }
                    if list.quotesPassages { quote(passage.text) }
                    ForEach(passage.notes) { note in
                        if note.id != passage.id { MenuRule(ink: ink) }
                        SharedNoteRow(note: note)
                    }
                }
                if !list.others.isEmpty {
                    if !list.passages.isEmpty { MenuRule(ink: ink) }
                    others
                }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Others\u{2019} highlights")
        .accessibilityIdentifier("reader-others-list")
    }

    private func quote(_ text: String) -> some View {
        Text(text)
            .font(.displayItalic(16.5))
            .foregroundStyle(palette.ink1Color)
            .lineLimit(1)
            .padding(.horizontal, menuInset)
            .padding(.top, 12)
            // Closer to its first note than a note's own margin.
            .padding(.bottom, -4)
    }

    private var others: some View {
        HStack(spacing: 10) {
            AvatarStack(people: Array(list.others.prefix(SharedLineList.named)), size: 24)
                .accessibilityHidden(true)
            Text(list.othersSentence)
                .font(.ui(13.5))
                .foregroundStyle(palette.ink1Color)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(.horizontal, menuInset)
        .padding(.vertical, 12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityIdentifier("reader-others-names")
    }
}

/// One reader's note: who, the clubs it is shared with, and what they wrote.
private struct SharedNoteRow: View {
    let note: SharedNote

    @Environment(\.palette) private var palette

    var body: some View {
        NoteBlock(color: note.color) {
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 8) {
                    UserAvatar(
                        id: note.author.userId, name: note.author.name, hasAvatar: note.author.hasAvatar, size: 24
                    )
                    VStack(alignment: .leading, spacing: 1) {
                        HStack(spacing: 8) {
                            Text(ClubsFlow.firstName(note.author.name))
                                .font(.ui(14, weight: .semibold))
                                .foregroundStyle(palette.ink0Color)
                                .lineLimit(1)
                            if note.byAssistant { AssistantMark() }
                        }
                        if let audience = NoteAudienceChoice.audienceWord(note) {
                            Text(audience)
                                .font(.ui(12.5))
                                // `ink2` falls short of 4.5:1 on the menu's material.
                                .foregroundStyle(palette.ink1Color.opacity(0.8))
                                .lineLimit(1)
                        }
                    }
                }
                .accessibilityElement(children: .combine)
                if let text = note.note?.nilIfBlank { JournalBody(md: text, face: .note) }
            }
        }
        .accessibilityIdentifier("reader-others-note-\(note.id)")
    }
}

/// The reader's own note on the tapped words, last and always in view.
struct OwnNoteRow: View {
    let color: HighlightColor
    let note: String
    var onHeight: (CGFloat) -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        FadingScroll(onHeight: onHeight) {
            NoteBlock(color: color) {
                VStack(alignment: .leading, spacing: 4) {
                    Text("You")
                        .font(.ui(14, weight: .semibold))
                        .foregroundStyle(palette.ink0Color)
                    JournalBody(md: note, face: .note)
                }
            }
        }
        .accessibilityIdentifier("reader-own-note")
    }
}

/// A note beside a stripe in its highlight's colour.
private struct NoteBlock<Content: View>: View {
    let color: HighlightColor
    @ViewBuilder var content: Content

    var body: some View {
        content
            .padding(.leading, 12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(alignment: .leading) {
                Capsule().fill(color.tint).frame(width: 3)
            }
            .padding(.horizontal, menuInset)
            .padding(.vertical, 12)
    }
}

/// The hairline between two parts of the menu.
struct MenuRule: View {
    let ink: Color
    var opacity = 0.12

    var body: some View {
        Rectangle().fill(ink.opacity(opacity)).frame(height: 0.5)
    }
}

/// A scroll view that fades the edges it hides content behind, and reports its content's height.
private struct FadingScroll<Content: View>: View {
    var onHeight: (CGFloat) -> Void
    @ViewBuilder var content: Content

    @State private var hides: Edge.Set = []

    var body: some View {
        ScrollView {
            content
                .fixedSize(horizontal: false, vertical: true)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { onHeight($0) }
        }
        .scrollIndicators(.hidden)
        .scrollBounceBehavior(.basedOnSize)
        .onScrollGeometryChange(for: Edge.Set.self) { scroll in
            var edges: Edge.Set = []
            if scroll.contentOffset.y > 1 { edges.insert(.top) }
            if scroll.contentOffset.y + scroll.containerSize.height < scroll.contentSize.height - 1 {
                edges.insert(.bottom)
            }
            return edges
        } action: { _, edges in
            hides = edges
        }
        .mask {
            VStack(spacing: 0) {
                fade(hides.contains(.top), from: .top)
                Color.black
                fade(hides.contains(.bottom), from: .bottom)
            }
        }
    }

    private func fade(_ hidden: Bool, from edge: UnitPoint) -> some View {
        LinearGradient(
            colors: [.black.opacity(hidden ? 0 : 1), .black], startPoint: edge, endPoint: edge == .top ? .bottom : .top
        )
        .frame(height: 22)
    }
}
