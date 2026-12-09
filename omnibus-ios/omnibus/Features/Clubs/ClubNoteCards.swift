//  ClubNoteCards.swift
//  The club Notes tab's list, in the Book Map's shape: a row per chapter that
//  folds, "Reading now" on the reader's chapter, the chapters the open rule set
//  aside as one row that expands in place, a card per note — its colour down
//  the leading edge, who wrote it, the passage in the italic reading face, the
//  note, then where and when — and at the foot the chapters with no notes yet
//  and the notes still ahead of you.

import SwiftUI

/// The chapter rows and their cards in one bordered block, with the foot lines.
struct ClubNotesList<Card: View>: View {
    let rows: [NoteRow]
    let isOpen: (ClubNoteGroup) -> Bool
    let toggle: (ClubNoteGroup) -> Void
    var onOthers: () -> Void = {}
    /// The group holding the reader's place, marked "Reading now".
    var readingNow: String?
    /// While searching, each row counts its matches.
    var searching = false
    /// `4 more chapters, no notes yet`.
    var trailingLine: String?
    /// `4 notes ahead of you`; nil when none are, or when your place isn't tracked.
    let lockedLine: String?
    /// The people whose notes a chapter holds, for the discs on its row.
    let authors: (ClubNoteGroup) -> [ClubNoteAuthor]
    @ViewBuilder var card: (ClubNoteItem, ClubNoteGroup) -> Card

    @Environment(\.palette) private var palette

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(rows.enumerated()), id: \.element.id) { index, row in
                if index > 0 { Hairline() }
                switch row {
                case let .chapter(group):
                    chapter(group)
                case let .others(count):
                    FootRow(text: ClubNotesMap.othersLine(count), trailing: "Show", action: onOthers)
                        .accessibilityIdentifier("club-notes-others")
                }
            }
            if let trailingLine {
                if !rows.isEmpty { Hairline() }
                FootRow(text: trailingLine).accessibilityIdentifier("club-notes-trailing")
            }
            if let lockedLine {
                if !rows.isEmpty || trailingLine != nil { Hairline() }
                LockedFoot(text: lockedLine)
            }
        }
        .background(palette.bg1Color)
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(palette.line.color, lineWidth: 0.5))
    }

    @ViewBuilder
    private func chapter(_ group: ClubNoteGroup) -> some View {
        let open = isOpen(group)
        ClubChapterRow(
            group: group, authors: authors(group), isOpen: open,
            isReadingNow: group.id == readingNow, searching: searching
        ) { toggle(group) }
        .id(ClubNotesList.scrollID(group))
        if open {
            VStack(spacing: 8) {
                ForEach(group.items) { card($0, group) }
            }
            .padding(.horizontal, 12)
            .padding(.bottom, 12)
        }
    }

    /// Where Jump to chapter scrolls to.
    static func scrollID(_ group: ClubNoteGroup) -> String { "club-notes-row-\(group.id)" }
}

/// A quiet line at the list's foot, optionally with an action at its end.
private struct FootRow: View {
    let text: String
    var trailing: String?
    var action: (() -> Void)?

    @Environment(\.palette) private var palette

    var body: some View {
        let line = HStack(spacing: 8) {
            Text(text).font(.ui(14.5)).foregroundStyle(palette.ink2Color)
            Spacer(minLength: 8)
            if let trailing {
                Text(trailing).font(.ui(14.5, weight: .semibold)).foregroundStyle(palette.ink1Color)
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .frame(minHeight: 44)
        .contentShape(Rectangle())
        if let action {
            Button(action: action) { line }.buttonStyle(.plain)
        } else {
            line
        }
    }
}

/// `🔒 4 notes ahead of you`.
struct LockedFoot: View {
    let text: String

    @Environment(\.palette) private var palette

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "lock.fill").font(.system(size: 12, weight: .medium))
            Text(text).font(.ui(14.5))
        }
        .foregroundStyle(palette.ink1Color)
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("notes-locked")
    }
}

/// Someone with a note in a chapter.
struct ClubNoteAuthor: Identifiable, Equatable {
    let id: Int64
    let name: String
    let hasAvatar: Bool
}

/// `⌄ Ch. 2 · Reading now / The Other … (T) 1`: a chapter's row; tapping it folds its notes away.
struct ClubChapterRow: View {
    let group: ClubNoteGroup
    let authors: [ClubNoteAuthor]
    let isOpen: Bool
    var isReadingNow = false
    var searching = false
    let onToggle: () -> Void

    @Environment(\.palette) private var palette

    /// The row's name: the chapter's title, else its number, else that the notes have no chapter.
    static func title(_ group: ClubNoteGroup) -> String {
        group.title ?? group.number.map { "Chapter \($0)" } ?? "No chapter"
    }

    /// `Ch. 2`, over the title, when the chapter has both a number and a title.
    static func eyebrow(_ group: ClubNoteGroup) -> String? {
        guard group.title != nil, let number = group.number else { return nil }
        return "Ch. \(number)"
    }

    private var countLabel: String {
        let count = group.items.count
        return searching ? (count == 1 ? "1 match" : "\(count) matches") : (count == 1 ? "1 note" : "\(count) notes")
    }

    var body: some View {
        Button(action: onToggle) {
            HStack(spacing: 10) {
                Image(systemName: isOpen ? "chevron.down" : "chevron.right")
                    .font(.system(size: 12, weight: .medium))
                    .foregroundStyle(palette.ink2Color)
                    .frame(width: 13)
                VStack(alignment: .leading, spacing: 0) {
                    eyebrowLine
                    Text(Self.title(group))
                        .font(.display(21, weight: .semibold))
                        .foregroundStyle(palette.ink0Color)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                }
                Spacer(minLength: 8)
                HStack(spacing: -5) {
                    ForEach(authors.prefix(3)) { author in
                        UserAvatar(id: author.id, name: author.name, hasAvatar: author.hasAvatar, size: 18)
                    }
                }
                Text("\(group.items.count)")
                    .font(.ui(14, weight: .medium))
                    .foregroundStyle(searching ? palette.accentColor : palette.ink2Color)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 11)
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(
            [Self.eyebrow(group), isReadingNow ? "Reading now" : nil, Self.title(group), countLabel]
                .compactMap { $0 }.joined(separator: ", ")
        )
        .accessibilityValue(isOpen ? "Expanded" : "Collapsed")
        .accessibilityAddTraits(.isHeader)
        .accessibilityIdentifier("club-notes-chapter-\(group.id)")
    }

    @ViewBuilder
    private var eyebrowLine: some View {
        let eyebrow = Self.eyebrow(group)
        if eyebrow != nil || isReadingNow {
            HStack(spacing: 0) {
                if let eyebrow { Text(eyebrow).foregroundStyle(palette.ink2Color) }
                if isReadingNow {
                    Text(eyebrow == nil ? "Reading now" : " \u{b7} Reading now").foregroundStyle(palette.accentColor)
                }
            }
            .font(.ui(12))
        }
    }
}

/// One note on its card.
struct ClubNoteCard<MenuItems: View>: View {
    let text: String?
    let note: String?
    let color: HighlightColor
    let author: ClubNoteAuthor
    /// The name on the card: a first name, or `You`.
    let byline: String
    let byAssistant: Bool
    /// `Ch. 2 · 14 Nov`.
    let footer: String
    /// The search, whose matches are marked.
    var query = ""
    var identifier: String?
    @ViewBuilder var menuItems: () -> MenuItems

    @Environment(\.palette) private var palette

    private var mark: Color { HighlightColor.amber.tint }

    var body: some View {
        HStack(spacing: 0) {
            Rectangle()
                .fill(color.tint)
                .frame(width: 3)
                .accessibilityLabel("\(color.label) highlight")
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 8) {
                    UserAvatar(id: author.id, name: author.name, hasAvatar: author.hasAvatar, size: 22)
                    Text(byline)
                        .font(.ui(14, weight: .semibold))
                        .foregroundStyle(palette.ink0Color)
                        .lineLimit(1)
                    if byAssistant { AssistantMark() }
                }

                if let text = text?.nilIfBlank {
                    Text(ClubNotesMap.marked(text, query: query, colour: mark))
                        .font(.displayItalic(19))
                        .foregroundStyle(palette.ink0Color)
                        .lineSpacing(2)
                        .fixedSize(horizontal: false, vertical: true)
                } else {
                    Text("A passage kept on another device, with no text to show here.")
                        .font(.ui(14.5))
                        .foregroundStyle(palette.ink1Color)
                        .fixedSize(horizontal: false, vertical: true)
                }

                if let note = note?.nilIfBlank {
                    HStack(alignment: .top, spacing: 7) {
                        Image(systemName: "note.text")
                            .font(.system(size: 12))
                            .foregroundStyle(palette.ink2Color)
                            .padding(.top, 4)
                            .accessibilityHidden(true)
                        noteBody(note)
                    }
                }

                HStack(spacing: 8) {
                    Text(footer)
                        .font(.ui(13))
                        .foregroundStyle(palette.ink2Color)
                        .lineLimit(1)
                    Spacer(minLength: 0)
                    Menu {
                        menuItems()
                    } label: {
                        Image(systemName: "ellipsis")
                            .font(.system(size: 17, weight: .semibold))
                            .foregroundStyle(palette.ink1Color)
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    // A full-size target that doesn't push the footer taller or the dots off the edge.
                    .padding(.vertical, -13)
                    .padding(.trailing, -13)
                    .accessibilityLabel("Note actions")
                }
            }
            .padding(.leading, 13)
            .padding(.trailing, 12)
            .padding(.top, 12)
            .padding(.bottom, 10)
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .background(palette.bg2Color)
        .clipShape(RoundedRectangle(cornerRadius: 10))
        .accessibilityIdentifier(identifier ?? "")
    }

    /// The note as Markdown, or, while searching a plain note, its paragraphs with the matches marked.
    @ViewBuilder
    private func noteBody(_ note: String) -> some View {
        if !query.isEmpty, Self.isPlain(note) {
            VStack(alignment: .leading, spacing: Self.searchedParagraphSpacing) {
                ForEach(Array(ClubNotesMap.markedNote(note, query: query, colour: mark).enumerated()), id: \.offset) { _, line in
                    Text(line)
                        .font(Self.searchedFont)
                        .foregroundStyle(palette.ink1Color)
                        .lineSpacing(Self.searchedLineSpacing)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        } else {
            JournalBody(md: note, face: .interface)
        }
    }

    /// The searched note keeps the unsearched one's type, so a keystroke never resizes the cards.
    static var searchedFont: Font { JournalBody.Face.interface.font }
    static var searchedLineSpacing: CGFloat { JournalBody.Face.interface.lineSpacing }
    /// JournalBody's gap between paragraphs.
    static var searchedParagraphSpacing: CGFloat { 13 }

    /// Paragraphs with no spoiler: setting those as marked text keeps their inline formatting and links.
    static func isPlain(_ note: String) -> Bool {
        JournalMarkdown.blocks(note).allSatisfy { block in
            guard case let .paragraph(spans) = block else { return false }
            return spans.allSatisfy { if case .prose = $0 { true } else { false } }
        }
    }
}

/// `✦ via assistant`: the mark on a note the author's assistant wrote.
struct AssistantMark: View {
    @Environment(\.palette) private var palette

    var body: some View {
        HStack(spacing: 4) {
            Image(systemName: "sparkle").font(.system(size: 9, weight: .medium))
            Text("via assistant").font(.ui(11.5, weight: .medium))
        }
        .foregroundStyle(palette.ink2Color)
        .padding(.horizontal, 7)
        .padding(.vertical, 2)
        .overlay(Capsule().strokeBorder(palette.ink0Color.opacity(0.12), lineWidth: 1))
        .accessibilityElement(children: .combine)
    }
}

/// The words on a card's last line. Pure, so each is pinned by a test.
enum ClubNoteLine {
    /// `Ch. 2 · 14 Nov`: the chapter the card sits under, then the day; the day alone without a number.
    static func footer(chapter: Int?, createdAt: Int64, now: Date = Date()) -> String {
        let day = DetailFormat.shortDay(unix: createdAt, now: now)
        guard let chapter else { return day }
        return "Ch. \(chapter) \u{b7} \(day)"
    }
}
