//  KeptLineRow.swift
//  One kept line on a Book Map tab: the passage in the reading face, its colour hung off the edge as a
//  ribbon, who wrote it when the tab lists more than the reader's own, where it sits and when, who can
//  see it, and what can be done with it. The book page's Highlights and a club's Notes both draw their
//  cards with it; another reader's note offers its passage only, never an edit.

import SwiftUI

/// The writer a card names: another reader, or you on a tab of everyone's notes.
struct NoteByline: Equatable {
    var userId: Int64
    /// What the card calls them: a first name, or "You".
    var name: String
    /// What the avatar draws initials from.
    var fullName: String
    var hasAvatar: Bool

    static func of(_ person: ClubPerson) -> NoteByline {
        NoteByline(
            userId: person.userId, name: ClubsFlow.firstName(person.name), fullName: person.name,
            hasAvatar: person.hasAvatar
        )
    }
}

struct KeptLineRow: View {
    let highlight: Highlight
    var chapter: String?
    /// Whether the line can be opened at: a CFI in a book that has an EPUB. A
    /// PDF's kept line anchors differently, and a Kobo's has no anchor at all.
    var opensInBook = false
    var onQuote: () -> Void
    var onOpenInBook: () -> Void = {}
    /// Run after a write, for the page to read the list again.
    var onChange: () -> Void = {}
    /// A search whose matches are marked in the passage and the note.
    var marking: String? = nil
    /// The writer the card names; `nil` names no one, as the reader's own highlights on their book page.
    var byline: NoteByline? = nil
    /// Whether it is the reader's own to edit, recolour and delete. Another reader's note offers its
    /// passage only.
    var isOwn = true
    /// Who can see it, at the end of the footer: `Only me`, its clubs' names, `Everyone`.
    var audienceTag: String? = nil
    /// The audiences "Who can see it" offers; `nil` leaves it out of the menu.
    var audienceOptions: [AudienceOption]? = nil
    var onAudience: (SetAudience) -> Void = { _ in }
    /// Ticked or not in select mode, which swaps the menu for the tick; `nil` outside it.
    var tick: Bool? = nil

    @Environment(\.palette) private var palette
    @State private var editingNote = false
    @State private var noteDraft = ""

    /// The passage a card can be made from, or `nil` when the row carries
    /// none — Kobo-origin rows can arrive without text, and a card of nothing
    /// is not worth a sheet.
    static func quotable(_ highlight: Highlight) -> String? {
        highlight.text?.nilIfBlank
    }

    /// Where the footer places it: its chapter when known, then the day, then who can see it.
    static func footer(
        chapter: String?, createdAt: Int64, audience: String? = nil, now: Date = Date()
    ) -> String {
        [chapter, DetailFormat.shortDay(unix: createdAt, now: now), audience]
            .compactMap { $0 }
            .joined(separator: " · ")
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if byline != nil || highlight.byAssistant {
                writer.padding(.bottom, 10)
            }

            if let text = highlight.text?.nilIfBlank {
                passage(text)
                    .font(.display(22, weight: .medium))
                    .foregroundStyle(palette.ink0Color)
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                Text("A passage kept on another device, with no text to show here.")
                    .font(.ui(15))
                    .foregroundStyle(palette.ink1Color)
                    .fixedSize(horizontal: false, vertical: true)
            }

            if let note = highlight.note?.nilIfBlank {
                JournalBody(md: note, face: .interface, marking: marking)
                    .padding(.top, 8)
            }

            HStack(spacing: Spacing.md) {
                Text(Self.footer(chapter: chapter, createdAt: highlight.createdAt, audience: audienceTag))
                    .font(.ui(14))
                    .foregroundStyle(palette.ink1Color)
                Spacer(minLength: 0)
                if let tick {
                    RadioMark(isOn: tick)
                        .frame(width: 44, height: 44)
                        .padding(.trailing, -42)
                } else {
                    actions
                }
            }
        }
        .padding(.top, 18)
        .padding(.bottom, 6)
        .padding(.trailing, 30)
        .frame(maxWidth: .infinity, alignment: .leading)
        .overlay(alignment: .topTrailing) {
            RibbonShape()
                .fill(highlight.color.tint)
                .frame(width: 13, height: 32)
                .shadow(color: .black.opacity(0.45), radius: 1, x: 1, y: 2)
                .offset(x: -2, y: -1)
                .accessibilityLabel("\(highlight.color.label) highlight")
        }
        .overlay(alignment: .bottom) {
            Rectangle().fill(palette.line.color).frame(height: 0.5)
        }
        .alert(
            highlight.note?.nilIfBlank == nil ? "Add a note" : "Edit note",
            isPresented: $editingNote
        ) {
            TextField("Note", text: $noteDraft, axis: .vertical)
            Button("Save") {
                Task {
                    await UserDataService.setHighlightNote(highlight, note: noteDraft.nilIfBlank)
                    onChange()
                }
            }
            Button("Cancel", role: .cancel) {}
        }
    }

    /// Who wrote it, and whether their assistant did.
    private var writer: some View {
        HStack(spacing: 8) {
            if let byline {
                UserAvatar(id: byline.userId, name: byline.fullName, hasAvatar: byline.hasAvatar, size: 22)
                Text(byline.name)
                    .font(.ui(14, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
                    .lineLimit(1)
            }
            if highlight.byAssistant { AssistantMark() }
        }
        .accessibilityElement(children: .combine)
    }

    private func passage(_ text: String) -> Text {
        guard let marking else { return Text(text) }
        return Text(JournalMarkdown.marking(AttributedString(text), query: marking))
    }

    private var actions: some View {
        Menu {
            if let text = Self.quotable(highlight) {
                Button {
                    onQuote()
                } label: {
                    Label("Make a quote card", systemImage: "quote.bubble")
                }
                Button {
                    Haptics.select()
                    UIPasteboard.general.string = text
                } label: {
                    Label("Copy", systemImage: "doc.on.doc")
                }
            }
            if isOwn { ownActions }
        } label: {
            Image(systemName: "ellipsis")
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(palette.ink1Color)
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .padding(.trailing, -42)
        .accessibilityLabel("Highlight actions")
        .accessibilityIdentifier("highlight-actions-\(highlight.id)")
    }

    @ViewBuilder
    private var ownActions: some View {
        if opensInBook {
            Button {
                onOpenInBook()
            } label: {
                Label("Open in book", systemImage: "book")
            }
        }
        Button {
            noteDraft = highlight.note ?? ""
            editingNote = true
        } label: {
            Label(
                highlight.note?.nilIfBlank == nil ? "Add a note" : "Edit note",
                systemImage: "square.and.pencil"
            )
        }
        Menu {
            ForEach(HighlightColor.allCases, id: \.self) { color in
                Button {
                    Haptics.select()
                    Task {
                        await UserDataService.setHighlightColor(highlight, color: color)
                        onChange()
                    }
                } label: {
                    if color == highlight.color {
                        Label(color.label, systemImage: "checkmark")
                    } else {
                        Text(color.label)
                    }
                }
            }
        } label: {
            Label("Color", systemImage: "paintpalette")
        }
        if let audienceOptions {
            AudienceMenu(options: audienceOptions, current: highlight.audienceTarget, onPick: onAudience)
        }
        Divider()
        Button(role: .destructive) {
            Task {
                await UserDataService.deleteHighlight(highlight)
                onChange()
            }
        } label: {
            Label("Delete", systemImage: "trash")
        }
    }
}

/// `✦ via assistant`: the mark on a note the writer's assistant wrote.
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
            Label(title, systemImage: "person.2")
        }
    }
}

/// The rows of an audience menu, those in force ticked; `nil` ticks none, for several
/// highlights that differ. Clubs combine, so ticking one leaves the menu open for the
/// next; `SetAudience.toggling` keeps the rule.
struct AudienceMenuItems: View {
    let options: [AudienceOption]
    let current: SetAudience?
    let onPick: (SetAudience) -> Void

    var body: some View {
        ForEach(options) { option in
            let ticked = current?.includes(option.pick) ?? false
            Button {
                Haptics.select()
                onPick((current ?? .onlyMe).toggling(option.pick))
            } label: {
                Label(option.label, systemImage: ticked ? "checkmark" : option.icon)
            }
            .menuActionDismissBehavior(option.keepsMenuOpen ? .disabled : .automatic)
            .accessibilityAddTraits(ticked ? .isSelected : [])
        }
    }
}
