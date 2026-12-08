//  ShelfFavorite.swift
//  The favorite star: which shelves sit on the reader's Library row.
//
//  Three surfaces toggle it — the badge on an All shelves tile, the star in a
//  shelf page's bar, and the long-press menu the grid and the row share — and
//  all three read their words, glyph and enabled state from here, so they
//  can't disagree. The toggle needs the server: favorites are configuration,
//  which rule 08 keeps out of the outbox, so offline it is disabled rather
//  than queued. A server older than favorites sends no flag, and then no
//  surface offers the star at all.

import SwiftUI

extension ShelfActions {
    /// "Favorite" when off, "Favorited" when on — the web's words.
    nonisolated static func favoriteLabel(_ isOn: Bool) -> String {
        isOn ? "Favorited" : "Favorite"
    }

    nonisolated static func favoriteGlyph(_ isOn: Bool) -> String {
        isOn ? ShelfMenuGlyph.favorited : ShelfMenuGlyph.favorite
    }

    /// Offered only when the server sent the flag: an older server has no
    /// route to toggle it.
    nonisolated static func offersFavorite(_ shelf: ShelfSummary) -> Bool {
        shelf.favorite != nil
    }

    /// Live only online, and not while a toggle is still on its way.
    nonisolated static func canToggleFavorite(isOnline: Bool, isBusy: Bool) -> Bool {
        isOnline && !isBusy
    }

    /// What a star shows: the tap the reader just made until the stored flag
    /// catches up, then the stored flag.
    nonisolated static func shownFavorite(pending: Bool?, stored: Bool?) -> Bool {
        pending ?? (stored == true)
    }
}

/// Patching a cached shelf list in place after a toggle lands, so every
/// surface reading the replica shows the new flag before the refetch does.
enum ShelfFavorite {
    nonisolated static func mark(_ shelves: inout [ShelfSummary], id: Int64, _ favorite: Bool) {
        for index in shelves.indices where shelves[index].id == id {
            shelves[index].favorite = favorite
        }
    }

    nonisolated static func mark(_ previews: inout [ShelfPreview], id: Int64, _ favorite: Bool) {
        for index in previews.indices where previews[index].shelf.id == id {
            previews[index].shelf.favorite = favorite
        }
    }

    /// What a failed toggle says.
    static let failureTitle = "Couldn\u{2019}t change favorite"

    /// What failed, in words: the shelf gone, the connection, or the server's own text.
    static func failureMessage(_ error: Error) -> String {
        switch error as? APIError {
        case .http(status: 404, _)?: "This shelf was deleted, or is no longer shared with you."
        case let api? where api.isRecoverableOffline: "Check your connection and try again."
        case let api?: api.errorDescription ?? "Something went wrong."
        case nil: error.localizedDescription
        }
    }
}

/// The round star on an All shelves tile's ledge, top right, as on the web's
/// shelf cards. Sits beside the tile's link rather than inside it, so a tap
/// on the star never opens the shelf.
struct FavoriteStarBadge: View {
    let shelf: ShelfSummary

    @Environment(\.palette) private var palette
    @State private var pending: Bool?
    @State private var busy = false
    @State private var failed = false
    @State private var failure = ""

    private var isOn: Bool { ShelfActions.shownFavorite(pending: pending, stored: shelf.favorite) }
    private var isOnline: Bool { Connectivity.shared.isOnline }

    var body: some View {
        Button {
            Task { await toggle() }
        } label: {
            Image(systemName: ShelfActions.favoriteGlyph(isOn))
                .font(.system(size: 12.5, weight: .semibold))
                .foregroundStyle(isOn ? palette.accentColor : palette.ink1Color)
                .contentTransition(.symbolEffect(.replace))
                .frame(width: 28, height: 28)
                .background(Circle().fill(palette.bg0Color.opacity(0.78)))
                .overlay(Circle().strokeBorder(palette.line2Color, lineWidth: 0.5))
                // The glyph is 28pt; the target is the 44pt minimum around it.
                .frame(width: 44, height: 44)
                .contentShape(Circle())
        }
        .buttonStyle(.plain)
        .disabled(!ShelfActions.canToggleFavorite(isOnline: isOnline, isBusy: busy))
        .opacity(isOnline ? 1 : 0.45)
        .accessibilityLabel(ShelfActions.favoriteLabel(isOn))
        .accessibilityHint(shelf.name)
        .accessibilityAddTraits(isOn ? .isSelected : [])
        .accessibilityIdentifier("shelf-favorite-\(shelf.id)")
        // The stored flag caught up with the tap, so the tap no longer leads.
        .onChange(of: shelf.favorite) { _, _ in pending = nil }
        .alert(ShelfFavorite.failureTitle, isPresented: $failed) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(failure)
        }
    }

    private func toggle() async {
        let next = !isOn
        Haptics.select()
        withAnimation(Motion.snap) { pending = next }
        busy = true
        defer { busy = false }
        do {
            try await UserDataService.setFavorite(id: shelf.id, next)
        } catch {
            withAnimation(Motion.snap) { pending = nil }
            failure = ShelfFavorite.failureMessage(error)
            failed = true
        }
    }
}
