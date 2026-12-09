//  BookHighlightsTab.swift
//  The Highlights tab: every kept line, with its color hung off it as a ribbon.

import SwiftUI

struct BookHighlightsTab: View {
    let book: Book
    let model: BookDetailModel
    var onQuote: (Highlight) -> Void
    var onOpenInBook: (Highlight) -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            SectionHeading(title: "Highlights", count: model.highlights.count)

            if model.highlights.isEmpty {
                Text("Highlight while you read to keep passages here.")
                    .font(.ui(16))
                    .foregroundStyle(palette.ink1Color)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, 8)
            } else {
                // Lazy: a heavily-annotated book's list has no upper bound.
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(model.highlights) { highlight in
                        KeptLineRow(
                            highlight: highlight,
                            chapter: ChapterLocator.label(
                                chapters: model.chapters, cfi: highlight.epubCFIRange
                            ),
                            opensInBook: DetailRead.opensInBook(
                                hasEpub: book.hasEpub, anchor: highlight.epubCFIRange
                            ),
                            onQuote: { onQuote(highlight) },
                            onOpenInBook: { onOpenInBook(highlight) },
                            onChange: { Task { await model.load(uuid: book.uuid) } }
                        )
                    }
                }
            }
        }
    }
}

/// A tab's heading, with how many it holds beside it once there are any.
struct SectionHeading: View {
    let title: String
    let count: Int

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
        }
    }
}

/// One kept line: the passage in the reading face, its color hung off the edge
/// as a ribbon, where it was and when, and what can be done with it.
struct KeptLineRow: View {
    let highlight: Highlight
    var chapter: String?
    /// Whether the line can be opened at: a CFI in a book that has an EPUB. A
    /// PDF's kept line anchors differently, and a Kobo's has no anchor at all.
    var opensInBook = false
    var onQuote: () -> Void
    var onOpenInBook: () -> Void
    /// Run after a write, for the page to read the list again.
    var onChange: () -> Void

    @Environment(\.palette) private var palette
    @State private var editingNote = false
    @State private var noteDraft = ""

    /// The passage a card can be made from, or `nil` when the row carries
    /// none — Kobo-origin rows can arrive without text, and a card of nothing
    /// is not worth a sheet.
    static func quotable(_ highlight: Highlight) -> String? {
        highlight.text?.nilIfBlank
    }

    /// Where the footer places it: its chapter when known, then the day.
    static func footer(
        chapter: String?, createdAt: Int64, now: Date = Date()
    ) -> String {
        [chapter, DetailFormat.shortDay(unix: createdAt, now: now)]
            .compactMap { $0 }
            .joined(separator: " · ")
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let text = highlight.text?.nilIfBlank {
                Text(text)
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
                JournalBody(md: note, face: .interface)
                    .padding(.top, 8)
            }

            HStack(spacing: Spacing.md) {
                Text(Self.footer(chapter: chapter, createdAt: highlight.createdAt))
                    .font(.ui(14))
                    .foregroundStyle(palette.ink1Color)
                Spacer(minLength: 0)
                actions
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

    private var actions: some View {
        Menu {
            if Self.quotable(highlight) != nil {
                Button {
                    onQuote()
                } label: {
                    Label("Make a quote card", systemImage: "quote.bubble")
                }
            }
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
            Divider()
            Button(role: .destructive) {
                Task {
                    await UserDataService.deleteHighlight(highlight)
                    onChange()
                }
            } label: {
                Label("Delete", systemImage: "trash")
            }
        } label: {
            Image(systemName: "ellipsis")
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(palette.ink1Color)
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .padding(.trailing, -42)
        .accessibilityLabel("Highlight actions")
    }
}
