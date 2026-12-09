//  ClubNoteCards.swift
//  The club Notes tab's list, in the Book Map's shape: a row per chapter that
//  folds, and under it a card per note — its colour down the leading edge,
//  who wrote it, the passage in the italic reading face, the note, then where
//  and when. Notes still ahead of you are a count at the list's foot.

import SwiftUI

/// The chapters of notes in one bordered block, with the locked count at its foot.
struct ClubNotesList<Card: View>: View {
    let groups: [ClubNoteGroup]
    /// `4 notes ahead of you`; nil when none are, or when your place isn't tracked.
    let lockedLine: String?
    @Binding var folded: Set<String>
    /// The people whose notes a chapter holds, for the discs on its row.
    let authors: (ClubNoteGroup) -> [ClubNoteAuthor]
    @ViewBuilder var card: (ClubNoteItem, ClubNoteGroup) -> Card

    @Environment(\.palette) private var palette
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(Array(groups.enumerated()), id: \.element.id) { index, group in
                if index > 0 { Hairline() }
                let open = !folded.contains(group.id)
                ClubChapterRow(group: group, authors: authors(group), isOpen: open) {
                    Haptics.select()
                    withAnimation(reduceMotion ? nil : .easeOut(duration: 0.18)) {
                        if open { folded.insert(group.id) } else { folded.remove(group.id) }
                    }
                }
                if open {
                    VStack(spacing: 8) {
                        ForEach(group.items) { card($0, group) }
                    }
                    .padding(.horizontal, 12)
                    .padding(.bottom, 12)
                }
            }
            if let lockedLine {
                if !groups.isEmpty { Hairline() }
                HStack(spacing: 8) {
                    Image(systemName: "lock.fill").font(.system(size: 12, weight: .medium))
                    Text(lockedLine).font(.ui(14.5))
                }
                .foregroundStyle(palette.ink1Color)
                .padding(.horizontal, 14)
                .padding(.vertical, 12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("notes-locked")
            }
        }
        .background(palette.bg1Color)
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(palette.line.color, lineWidth: 0.5))
    }
}

/// Someone with a note in a chapter.
struct ClubNoteAuthor: Identifiable, Equatable {
    let id: Int64
    let name: String
    let hasAvatar: Bool
}

/// `⌄ Ch. 2 / The Other … (T) 1`: a chapter's row; tapping it folds its notes away.
struct ClubChapterRow: View {
    let group: ClubNoteGroup
    let authors: [ClubNoteAuthor]
    let isOpen: Bool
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

    var body: some View {
        Button(action: onToggle) {
            HStack(spacing: 10) {
                Image(systemName: isOpen ? "chevron.down" : "chevron.right")
                    .font(.system(size: 12, weight: .medium))
                    .foregroundStyle(palette.ink2Color)
                    .frame(width: 13)
                VStack(alignment: .leading, spacing: 0) {
                    if let eyebrow = Self.eyebrow(group) {
                        Text(eyebrow)
                            .font(.ui(12))
                            .foregroundStyle(palette.ink2Color)
                    }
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
                    .foregroundStyle(palette.ink2Color)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 11)
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(
            [Self.eyebrow(group), Self.title(group), group.items.count == 1 ? "1 note" : "\(group.items.count) notes"]
                .compactMap { $0 }.joined(separator: ", ")
        )
        .accessibilityValue(isOpen ? "Expanded" : "Collapsed")
        .accessibilityAddTraits(.isHeader)
        .accessibilityIdentifier("club-notes-chapter-\(group.id)")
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
    var identifier: String?
    @ViewBuilder var menuItems: () -> MenuItems

    @Environment(\.palette) private var palette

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
                    Text(text)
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
                        JournalBody(md: note, face: .interface)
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
