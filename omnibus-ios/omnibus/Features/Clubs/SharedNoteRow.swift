//  SharedNoteRow.swift
//  One shared note, as the club's Notes tab and the book page's Shared notes
//  draw it: the passage in the reading face, the note under it, then who wrote
//  it and where, with its colour hung off the edge as a ribbon — the kept-line
//  row's shape, with an author. Also the heading those lists share, and the
//  locked count beneath it.

import SwiftUI

/// The words a shared note's byline is built from. Pure, so each is pinned by a test.
enum SharedNoteLine {
    /// `Maya · via assistant · Part One · 14 Nov`: who, then the place or audience, then the day.
    static func byline(
        name: String, byAssistant: Bool, middle: String?, createdAt: Int64, now: Date = Date()
    ) -> String {
        var parts = [name]
        if byAssistant { parts.append("via assistant") }
        if let middle = middle?.nilIfBlank { parts.append(middle) }
        parts.append(DetailFormat.shortDay(unix: createdAt, now: now))
        return parts.joined(separator: " \u{b7} ")
    }

    /// Where a note is shared, for the book page: its clubs' names, or `Everyone`.
    static func audienceWord(_ note: SharedNote) -> String? {
        switch note.audience {
        case .club: note.clubs.isEmpty ? nil : NoteAudienceChoice.listed(note.clubs.map(\.name).sorted())
        case .everyone: NoteAudienceChoice.everyoneLabel
        case .private: nil
        }
    }
}

struct SharedNoteRow<MenuItems: View>: View {
    let text: String?
    let note: String?
    let color: HighlightColor
    let authorId: Int64
    let authorName: String
    let authorHasAvatar: Bool
    let byline: String
    var identifier: String?
    @ViewBuilder var menuItems: () -> MenuItems

    @Environment(\.palette) private var palette

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let text = text?.nilIfBlank {
                Text(text)
                    .font(.display(22, weight: .medium))
                    .foregroundStyle(palette.ink0Color)
                    .lineSpacing(1)
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                Text("A passage kept on another device, with no text to show here.")
                    .font(.ui(15))
                    .foregroundStyle(palette.ink1Color)
                    .fixedSize(horizontal: false, vertical: true)
            }

            if let note = note?.nilIfBlank {
                JournalBody(md: note, face: .interface)
                    .padding(.top, 8)
            }

            HStack(spacing: 8) {
                UserAvatar(id: authorId, name: authorName, hasAvatar: authorHasAvatar, size: 22)
                Text(byline)
                    .font(.ui(14))
                    .foregroundStyle(palette.ink1Color)
                    .lineLimit(2)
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
                .padding(.trailing, -42)
                .accessibilityLabel("Note actions")
            }
            .padding(.top, 6)
        }
        .padding(.top, 18)
        .padding(.bottom, 4)
        .padding(.trailing, 30)
        .frame(maxWidth: .infinity, alignment: .leading)
        .overlay(alignment: .topTrailing) {
            RibbonShape()
                .fill(color.tint)
                .frame(width: 13, height: 32)
                .shadow(color: .black.opacity(0.45), radius: 1, x: 1, y: 2)
                .offset(x: -2, y: -1)
                .accessibilityLabel("\(color.label) highlight")
        }
        .overlay(alignment: .bottom) {
            Rectangle().fill(palette.line.color).frame(height: 0.5)
        }
        .accessibilityIdentifier(identifier ?? "")
    }
}

/// `Notes 3`, with an action at the far end: the notes lists' heading.
struct NotesHeading<Trailing: View>: View {
    let title: String
    let count: Int
    @ViewBuilder var trailing: () -> Trailing

    @Environment(\.palette) private var palette

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Text(title)
                .font(.display(30, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
                .accessibilityAddTraits(.isHeader)
            if count > 0 {
                Text("\(count)")
                    .font(.ui(17, weight: .medium))
                    .foregroundStyle(palette.ink2Color)
            }
            Spacer(minLength: 0)
            trailing()
        }
    }
}

extension NotesHeading where Trailing == EmptyView {
    init(title: String, count: Int) {
        self.init(title: title, count: count, trailing: { EmptyView() })
    }
}

/// `🔒 4 notes ahead of you`, under a notes heading; nothing when none are.
struct LockedNotesLine: View {
    let count: Int64

    @Environment(\.palette) private var palette

    var body: some View {
        if let line = NoteAudienceChoice.lockedLine(count) {
            HStack(spacing: 6) {
                Image(systemName: "lock.fill")
                    .font(.system(size: 12, weight: .medium))
                Text(line).font(.ui(16))
            }
            .foregroundStyle(palette.ink1Color)
            .padding(.top, 2)
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("notes-locked")
        }
    }
}

/// "Who can see it": a submenu of every audience, those in force ticked.
struct AudienceMenu: View {
    let options: [AudienceOption]
    let current: SetAudience
    var title = "Who can see it"
    let onPick: (SetAudience) -> Void

    var body: some View {
        Menu {
            AudienceMenuItems(options: options, current: current, onPick: onPick)
        } label: {
            Label(title, systemImage: "person.2.slash")
        }
    }
}

/// The rows of an audience menu, those in force ticked. Clubs combine, so
/// ticking one leaves the menu open for the next; `toggling` keeps the rule.
struct AudienceMenuItems: View {
    let options: [AudienceOption]
    let current: SetAudience
    let onPick: (SetAudience) -> Void

    var body: some View {
        ForEach(options) { option in
            Button {
                Haptics.select()
                onPick(current.toggling(option.pick))
            } label: {
                Label(option.label, systemImage: current.includes(option.pick) ? "checkmark" : option.icon)
            }
            .menuActionDismissBehavior(option.keepsMenuOpen ? .disabled : .automatic)
            .accessibilityAddTraits(current.includes(option.pick) ? .isSelected : [])
        }
    }
}

/// One of your highlights to pick: a round mark, the passage in two lines, its chapter and day.
struct HighlightPickRow: View {
    let highlight: Highlight
    let isOn: Bool
    let onToggle: () -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        Button {
            Haptics.select()
            onToggle()
        } label: {
            HStack(alignment: .top, spacing: 12) {
                RadioMark(isOn: isOn).padding(.top, 2)
                VStack(alignment: .leading, spacing: 4) {
                    Text(highlight.text?.nilIfBlank ?? "A passage kept on another device")
                        .font(.display(19, weight: .medium))
                        .foregroundStyle(palette.ink0Color)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                    Text(KeptLineRow.footer(chapter: highlight.chapterTitle, createdAt: highlight.createdAt))
                        .font(.ui(13))
                        .foregroundStyle(palette.ink1Color)
                }
                Spacer(minLength: 0)
            }
            .padding(.vertical, 12)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isOn ? [.isSelected, .isButton] : .isButton)
    }
}
