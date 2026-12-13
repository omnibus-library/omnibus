//  ShareHighlightsSheet.swift
//  Share highlights, from a club's Notes tab: your highlights in the club's
//  book not yet with the club, to pick and share in one go, and the row each
//  one is picked by.

import SwiftUI

/// Your highlights in the club's book, to pick and share with the club in one go.
struct ShareHighlightsSheet: View {
    let notes: ClubNotesModel

    @Environment(\.palette) private var palette
    @Environment(\.dismiss) private var dismiss
    @State private var chosen: Set<Int64> = []

    private var candidates: [Highlight] { notes.shareable }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .center) {
                Text("Share highlights")
                    .font(.display(30, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
                    .accessibilityAddTraits(.isHeader)
                Spacer(minLength: 0)
                Button { dismiss() } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(palette.ink1Color)
                        .frame(width: 30, height: 30)
                        .background(Circle().fill(palette.quietFill))
                        .frame(width: 44, height: 44)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Close")
            }
            .padding(.bottom, 4)

            if candidates.isEmpty {
                Text("No highlights in this book to share yet.")
                    .font(.ui(15))
                    .foregroundStyle(palette.ink1Color)
                    .padding(.vertical, 20)
                    .accessibilityIdentifier("club-share-empty")
                Spacer(minLength: 0)
            } else {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 0) {
                        ForEach(candidates) { highlight in
                            Hairline()
                            row(highlight)
                        }
                        Hairline()
                    }
                }
                .scrollIndicators(.hidden)
            }

            if let error = notes.writeError {
                Text(error)
                    .font(.ui(13.5))
                    .foregroundStyle(palette.badColor)
                    .padding(.top, Spacing.sm)
                    .accessibilityIdentifier("club-sheet-error")
            }

            Text("Members see each one once they\u{2019}ve read that far.")
                .font(.ui(14))
                .foregroundStyle(palette.ink1Color)
                .padding(.top, 14)

            Button(chosen.isEmpty ? "Share" : "Share \(chosen.count)") {
                let picked = candidates.filter { chosen.contains($0.id) }
                Task { if await notes.share(picked) { dismiss() } }
            }
            .buttonStyle(FilledButtonStyle())
            .disabled(chosen.isEmpty || notes.isBusy)
            .opacity(chosen.isEmpty ? 0.5 : 1)
            .padding(.top, 14)
            .accessibilityIdentifier("club-share-confirm")
        }
        .padding(.horizontal, Spacing.screen)
        .padding(.top, 24)
        .padding(.bottom, 12)
        .background(ScreenBackground())
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .onDisappear { notes.writeError = nil }
    }

    private func row(_ highlight: Highlight) -> some View {
        HighlightPickRow(highlight: highlight, isOn: chosen.contains(highlight.id)) {
            if chosen.contains(highlight.id) { chosen.remove(highlight.id) } else { chosen.insert(highlight.id) }
        }
        .accessibilityIdentifier("club-share-row-\(highlight.id)")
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
