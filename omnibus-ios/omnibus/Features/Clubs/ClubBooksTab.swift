//  ClubBooksTab.swift
//  The club page's Books: Up next — the first few, who suggested each, and
//  Start beside them for the owner between books — then Past books as a rail
//  of covers with when the club read each. "All" opens either list in full;
//  tapping any book opens its page.

import SwiftUI

struct ClubBooksTab: View {
    let model: ClubDetailModel
    let club: Club
    var onSuggest: () -> Void
    var onStart: (Book) -> Void
    var onAllUpNext: () -> Void
    var onAllPast: () -> Void
    var onOpenBook: (Book) -> Void

    @Environment(\.palette) private var palette

    static let shownUpNext = 3

    /// Start sits beside each suggestion only while the club is between books.
    private var offersStart: Bool { model.canRun && club.summary.currentBook == nil }

    var body: some View {
        VStack(alignment: .leading, spacing: 34) {
            VStack(alignment: .leading, spacing: 0) {
                CountedHeading(title: "Up next", count: nil) {
                    if club.upNext.count > Self.shownUpNext {
                        AllLink(count: club.upNext.count, action: onAllUpNext)
                    }
                }
                if club.upNext.isEmpty {
                    Text("Nothing suggested yet.")
                        .font(.ui(15))
                        .foregroundStyle(palette.ink2Color)
                        .padding(.vertical, 14)
                }
                ForEach(club.upNext.prefix(Self.shownUpNext)) { suggestion in
                    SuggestionRow(
                        suggestion: suggestion,
                        onOpen: { onOpenBook(suggestion.book) },
                        onStart: offersStart ? { onStart(suggestion.book) } : nil,
                        startDisabled: model.isBusy
                    )
                    Hairline()
                }
                if model.isMember || model.canRun {
                    DashedAddRow(title: "Suggest a book", identifier: "club-suggest-open", action: onSuggest)
                }
            }

            if !club.pastBooks.isEmpty {
                VStack(alignment: .leading, spacing: 14) {
                    CountedHeading(title: "Past books", count: nil) {
                        AllLink(count: club.pastBooks.count, action: onAllPast)
                    }
                    ScrollView(.horizontal) {
                        HStack(alignment: .top, spacing: 14) {
                            ForEach(Array(club.pastBooks.enumerated()), id: \.offset) { _, past in
                                PastBookTile(past: past) { onOpenBook(past.book) }
                                    .frame(width: 112)
                            }
                        }
                    }
                    .scrollIndicators(.hidden)
                    .scrollClipDisabled()
                }
            }
        }
    }
}

/// One up-next book: cover, title, author, and who suggested it — or Start in its place.
struct SuggestionRow: View {
    let suggestion: ClubSuggestion
    /// Opens the book's page; nil while the row is being edited.
    var onOpen: (() -> Void)?
    /// Set while the owner can start it; Start then replaces the suggester.
    var onStart: (() -> Void)?
    var startDisabled = false

    @Environment(\.palette) private var palette

    var body: some View {
        HStack(spacing: 14) {
            // The book and Start are siblings: a button nested in another loses its taps.
            if let onOpen {
                Button(action: onOpen) { book }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("club-suggestion-open-\(suggestion.id)")
            } else {
                book
            }
            if let onStart {
                Button("Start", action: onStart)
                    .buttonStyle(QuietPillStyle(height: 34))
                    .disabled(startDisabled)
                    .accessibilityIdentifier("club-start-\(suggestion.id)")
            } else if let by = suggestion.suggestedBy {
                UserAvatar(id: by.userId, name: by.name, hasAvatar: by.hasAvatar, size: 22)
                    .accessibilityLabel("Suggested by \(by.name)")
            }
        }
        .padding(.vertical, 10)
    }

    private var book: some View {
        HStack(spacing: 14) {
            BookCover(identity: CoverIdentity(suggestion.book), size: .sm, cornerRadius: 3)
                .frame(width: 38)
            VStack(alignment: .leading, spacing: 2) {
                Text(suggestion.book.displayTitle)
                    .font(.ui(15.5, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
                    .lineLimit(2)
                    .multilineTextAlignment(.leading)
                Text(suggestion.book.authorDisplay)
                    .font(.ui(14))
                    .foregroundStyle(palette.ink2Color)
                    .lineLimit(1)
            }
            Spacer(minLength: 0)
        }
        .contentShape(Rectangle())
    }
}

/// A finished book on the rail: its cover, title, and the months the club read it.
struct PastBookTile: View {
    let past: ClubBook
    let onOpen: () -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        Button(action: onOpen) {
            VStack(alignment: .leading, spacing: 6) {
                BookCover(identity: CoverIdentity(past.book), size: .md, cornerRadius: 4)
                    .coverShadow()
                Text(past.book.displayTitle)
                    .font(.ui(14, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
                    .lineLimit(2)
                    .multilineTextAlignment(.leading)
                Text(ClubsFlow.span(past))
                    .font(.ui(13))
                    .foregroundStyle(palette.ink2Color)
            }
        }
        .buttonStyle(BookPressStyle())
        .accessibilityElement(children: .combine)
    }
}
