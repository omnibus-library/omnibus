//  ShelfActionsTests.swift
//  Who may change a shelf from a long-press, what the delete asks, and when
//  the favorite toggle is live.
//
//  Mirrors `db::shelves::can_edit` — owner or admin. Offering an item the
//  server would refuse turns a long-press into a 403, and the delete used to
//  run with no question at all.

import Testing

@testable import omnibus

@Suite("Shelf long-press actions")
struct ShelfActionsTests {
    @Test("the owner may edit their own shelf")
    func ownerMayEdit() {
        #expect(ShelfActions.canEdit(viewerId: 7, isAdmin: false, ownerUserId: 7))
    }

    @Test("an admin may edit anyone's shelf")
    func adminMayEditAnyones() {
        #expect(ShelfActions.canEdit(viewerId: 7, isAdmin: true, ownerUserId: 9))
    }

    @Test("another reader's shelf is read-only")
    func anotherReadersShelfIsReadOnly() {
        #expect(!ShelfActions.canEdit(viewerId: 7, isAdmin: false, ownerUserId: 9))
    }

    @Test("withholds the menu while the viewer is unknown")
    func withholdsWhileTheViewerIsUnresolved() {
        // Guessing "yours" before `confirmIdentity` returns would offer a
        // delete on a shelf that turns out to be someone else's.
        #expect(!ShelfActions.canEdit(viewerId: nil, isAdmin: true, ownerUserId: 7))
    }

    @Test("the delete prompt names the shelf")
    func deletePromptNamesTheShelf() {
        #expect(ShelfActions.deleteTitle(name: "Lunch Break Picks") == "Delete “Lunch Break Picks”?")
    }

    @Test("the delete prompt says what goes with it, and what stays")
    func deletePromptSaysWhatStays() {
        #expect(ShelfActions.deleteMessage(bookCount: 0).hasPrefix("The shelf is empty."))
        #expect(ShelfActions.deleteMessage(bookCount: 1).hasPrefix("The book on it stays"))
        #expect(ShelfActions.deleteMessage(bookCount: 2).hasPrefix("Its 2 books stay"))
    }

    @Test("the favorite toggle is named for its state")
    func favoriteLabelNamesTheState() {
        #expect(ShelfActions.favoriteLabel(false) == "Favorite")
        #expect(ShelfActions.favoriteLabel(true) == "Favorited")
        #expect(ShelfActions.favoriteGlyph(false) == ShelfMenuGlyph.favorite)
        #expect(ShelfActions.favoriteGlyph(true) == ShelfMenuGlyph.favorited)
    }

    @Test("the favorite toggle is disabled offline")
    func favoriteToggleIsDisabledOffline() {
        // Configuration never queues (rule 08), so offline it can't run at all.
        #expect(ShelfActions.canToggleFavorite(isOnline: true, isBusy: false))
        #expect(!ShelfActions.canToggleFavorite(isOnline: false, isBusy: false))
        #expect(!ShelfActions.canToggleFavorite(isOnline: true, isBusy: true))
    }

    @Test("an older server's shelf offers no favorite toggle")
    func olderServerOffersNoFavorite() {
        let flagged = ShelfSummary(
            id: 1, ownerUserId: 7, ownerUsername: "ana", kind: .manual, name: "Faves",
            visibility: .private, accent: nil, bookCount: 0, favorite: false
        )
        var unflagged = flagged
        unflagged.favorite = nil
        #expect(ShelfActions.offersFavorite(flagged))
        #expect(!ShelfActions.offersFavorite(unflagged))
    }
}
