//  BookJournalSection.swift
//  The book's journal, at the foot of the Reviews tab: the entries everyone
//  reading it writes, the way to add one, and the drawer an entry opens into.

import SwiftUI

struct BookJournalSection: View {
    let book: Book
    let model: BookDetailModel
    /// The signed-in reader, whose own entries read without a name.
    var viewerId: Int64?
    var onWrite: () -> Void
    var onOpenEntry: (JournalEntry) -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 16) {
                SectionHeading(title: "Journal", count: model.journals.count)
                Spacer(minLength: 0)
                Button {
                    Haptics.tap()
                    onWrite()
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "plus")
                            .font(.system(size: 12, weight: .bold))
                        Text("New entry")
                            .font(.ui(15, weight: .semibold))
                    }
                    .foregroundStyle(palette.ink0Color)
                    .padding(.horizontal, 2)
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("journal-new-entry")
            }

            if model.journals.isEmpty {
                switch model.journalsAnswer {
                case .waiting:
                    EmptyView()
                case .failed:
                    Text("Entries couldn\u{2019}t be loaded.")
                        .font(.ui(16))
                        .foregroundStyle(palette.ink1Color)
                        .padding(.top, 4)
                    Button("Try again") { Task { await model.load(uuid: book.uuid) } }
                        .font(.ui(15, weight: .semibold))
                        .foregroundStyle(palette.bookText)
                        .frame(minHeight: 44)
                        .accessibilityIdentifier("journal-retry")
                case .known:
                    Text("No entries yet. Be the first to write one. Anyone reading this book can add to the journal.")
                        .font(.ui(16))
                        .foregroundStyle(palette.ink1Color)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.top, 4)
                }
            } else {
                LazyVStack(alignment: .leading, spacing: 10) {
                    ForEach(model.journals) { entry in
                        JournalCard(entry: entry, viewerId: viewerId) { onOpenEntry(entry) }
                    }
                }
                .padding(.top, 10)
            }
        }
    }
}

/// One journal entry on the tab: who and when, and how it opens.
private struct JournalCard: View {
    let entry: JournalEntry
    var viewerId: Int64?
    var onOpen: () -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        Button {
            Haptics.tap()
            onOpen()
        } label: {
            VStack(alignment: .leading, spacing: 4) {
                Text(DetailJournal.byline(entry, viewerId: viewerId))
                    .font(.ui(14))
                    .foregroundStyle(palette.ink1Color)
                MaskedText(runs: DetailJournal.preview(entry.bodyMd))
                    .font(.ui(16))
                    .foregroundStyle(palette.ink0Color.opacity(0.9))
                    .lineLimit(4)
                    .multilineTextAlignment(.leading)
            }
            .padding(.horizontal, 18)
            .padding(.vertical, 16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: 12, style: .continuous).fill(palette.bg1Color)
            )
            .contentShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        }
        .buttonStyle(PressableStyle())
    }
}

/// One entry, in the drawer the tab opens: takes the height it needs, caps at
/// the medium detent, leaves the page visible behind it.
struct JournalDrawer: View {
    let entry: JournalEntry
    let isMine: Bool
    var onEdit: () -> Void
    var onDelete: () -> Void

    @Environment(\.palette) private var palette
    @State private var confirmDelete = false

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            JournalByline(entry: entry, avatarSize: 34, isMine: isMine)
                .padding(.horizontal, 18)
                .padding(.top, 20)
                .padding(.bottom, 12)

            ScrollView {
                JournalBody(md: entry.bodyMd)
                    .padding(.horizontal, 18)
                    .padding(.bottom, 20)
            }

            if isMine {
                HStack(spacing: 10) {
                    Button {
                        Haptics.tap()
                        onEdit()
                    } label: {
                        Text("Edit")
                    }
                    .buttonStyle(BarCTAStyle())

                    Button {
                        confirmDelete = true
                    } label: {
                        Text("Delete")
                            .font(.ui(17, weight: .semibold))
                            .foregroundStyle(palette.badColor)
                            .frame(maxWidth: .infinity)
                            .frame(height: 52)
                            .background(Capsule().fill(palette.quietFill))
                    }
                    .buttonStyle(PressableStyle())
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 12)
                .slabBackground(bleeding: .bottom) {
                    palette.bg2Color.opacity(0.4)
                        .overlay(alignment: .top) { Hairline() }
                }
            }
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .presentationBackground(palette.bg1Color)
        .confirmationDialog(
            "Delete this entry?", isPresented: $confirmDelete, titleVisibility: .visible
        ) {
            Button("Delete", role: .destructive) { onDelete() }
            Button("Cancel", role: .cancel) {}
        }
    }
}

/// Who wrote an entry, and where they were in the book.
struct JournalByline: View {
    let entry: JournalEntry
    var avatarSize: CGFloat
    var isMine = false

    @Environment(\.palette) private var palette

    var body: some View {
        HStack(spacing: 10) {
            UserAvatar(
                id: entry.authorId,
                name: entry.authorName,
                hasAvatar: entry.authorHasAvatar,
                size: avatarSize
            )
            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 6) {
                    Text(entry.authorName)
                        .foregroundStyle(palette.ink0Color)
                    if isMine {
                        Text("· you")
                            .foregroundStyle(palette.bookText)
                    }
                }
                .font(.ui(14, weight: .semibold))
                Text(bylineDetail)
                    .font(.ui(13))
                    .foregroundStyle(palette.ink1Color)
            }
        }
    }

    private var bylineDetail: String {
        var parts: [String] = []
        if let progress = entry.progress { parts.append("At \(progress)%") }
        parts.append(DetailFormat.day(unix: entry.createdAt))
        if entry.status == .draft { parts.append("Draft") }
        return parts.joined(separator: " · ")
    }
}
