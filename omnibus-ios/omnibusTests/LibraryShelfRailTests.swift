//  LibraryShelfRailTests.swift
//  Which shelves reach the landing rail.
//
//  The reader's favorites, and nothing else, once the server flags them. A
//  server older than favorites sends no flag, and there the old line holds:
//  `GET /api/shelves` answers with everything the caller may *see* — a public
//  shelf from another account, and for an admin every account's private ones
//  too — so the rail keeps *yours, or shared on purpose*.

import Testing

@testable import omnibus

private func preview(
    id: Int64 = 1, owner: Int64 = 7, kind: ShelfKind = .manual, name: String = "Reread",
    books: Int64 = 3, visibility: ShelfVisibility = .public, favorite: Bool? = nil
) -> ShelfPreview {
    ShelfPreview(
        shelf: ShelfSummary(
            id: id, ownerUserId: owner, ownerUsername: "owner-\(owner)", kind: kind,
            name: name, visibility: visibility, accent: nil, bookCount: books, favorite: favorite
        ),
        covers: []
    )
}

@Suite("Landing shelves rail")
struct LibraryShelfRailTests {
    @Test("keeps only the favorites once the server flags them")
    func keepsOnlyFavorites() {
        // Three of your own, one favorited: the rail is that one.
        let rail = LibraryModel.railShelves(
            [
                preview(id: 1, owner: 7, favorite: false),
                preview(id: 2, owner: 7, favorite: true),
                preview(id: 3, owner: 7, favorite: false),
            ],
            userId: 7
        )
        #expect(rail.map(\.id) == [2])
    }

    @Test("keeps a favorite with nothing on it")
    func keepsAnEmptyFavorite() {
        let empty = preview(id: 1, owner: 7, books: 0, favorite: true)
        #expect(LibraryModel.railShelves([empty], userId: 7).map(\.id) == [1])
    }

    @Test("a reader with no favorites gets an empty rail")
    func noFavoritesLeavesTheRailEmpty() {
        // Not the old rule's own-and-public set: the flag is there, it just
        // says no on every shelf.
        let rail = LibraryModel.railShelves(
            [preview(id: 1, owner: 7, favorite: false), preview(id: 2, owner: 9, favorite: false)],
            userId: 7
        )
        #expect(rail.isEmpty)
    }

    @Test("a favorite on someone else's shelf reaches the rail")
    func keepsAFavoriteOnAnotherReadersShelf() {
        // The server only lists what you may see, and checks it as it reads.
        let rail = LibraryModel.railShelves(
            [preview(id: 1, owner: 9, visibility: .private, favorite: true)], userId: 7
        )
        #expect(rail.map(\.id) == [1])
    }

    @Test("favorites keep the server's order")
    func favoritesKeepTheServersOrder() {
        let rail = LibraryModel.railShelves(
            [preview(id: 3, favorite: true), preview(id: 1, favorite: false), preview(id: 2, favorite: true)],
            userId: 7
        )
        #expect(rail.map(\.id) == [3, 2])
    }

    @Test("an older server's unflagged list keeps the old rule")
    func olderServerFallsBackToTheOldRule() {
        // Reading a missing flag as "no" would empty every reader's rail.
        let rail = LibraryModel.railShelves(
            [preview(id: 1, owner: 7), preview(id: 2, owner: 9, visibility: .private), preview(id: 3, owner: 9)],
            userId: 7
        )
        #expect(rail.map(\.id) == [1, 3])
    }

    // The old rule, which an older server's list still gets.

    @Test("keeps the signed-in user's own shelves")
    func keepsOwnShelves() {
        let mine = preview(id: 1, owner: 7)
        #expect(LibraryModel.railShelves([mine], userId: 7).map(\.id) == [1])
    }

    @Test("keeps another account's public shelf")
    func keepsOtherUsersPublicShelves() {
        // The report this rule exists for: on a shared instance one reader's
        // public shelf was the only real shelf on the box, and everyone else
        // saw an empty rail.
        let mine = preview(id: 1, owner: 7)
        let theirs = preview(id: 2, owner: 9, name: "Someone else's")
        let rail = LibraryModel.railShelves([mine, theirs], userId: 7)
        #expect(rail.map(\.id) == [1, 2])
    }

    @Test("drops another account's private shelf")
    func dropsOtherUsersPrivateShelves() {
        // An admin's read carries every account's private shelves. The rail is
        // a browse surface, not a moderation one.
        let rail = LibraryModel.railShelves(
            [
                preview(id: 1, owner: 1),
                preview(id: 2, owner: 2, visibility: .private),
                preview(id: 3, owner: 3, visibility: .private),
            ],
            userId: 1
        )
        #expect(rail.map(\.id) == [1])
    }

    @Test("keeps your own private shelf")
    func keepsYourOwnPrivateShelf() {
        // Private means private *from other people*, not from you.
        let mine = preview(id: 1, owner: 7, visibility: .private)
        #expect(LibraryModel.railShelves([mine], userId: 7).map(\.id) == [1])
    }

    @Test("keeps an empty shelf")
    func keepsAnEmptyManualShelf() {
        // You made it deliberately and are about to fill it; hiding it would
        // read as the create having failed.
        let empty = preview(id: 1, owner: 7, kind: .manual, books: 0)
        #expect(LibraryModel.railShelves([empty], userId: 7).map(\.id) == [1])
    }

    @Test("shows the public shelves while the identity is still unconfirmed")
    func keepsPublicShelvesWhenTheUserIsUnknown() {
        // `setServer` reaches `.ready` before `confirmIdentity` returns, so the
        // library can render with no id in hand. Nothing counts as yours for
        // that moment, which leaves the public shelves — enough that the rail
        // is never blank while it waits.
        let rail = LibraryModel.railShelves(
            [preview(id: 1, owner: 7), preview(id: 2, owner: 9)], userId: nil
        )
        #expect(rail.map(\.id) == [1, 2])
    }

    @Test("holds back private shelves while the identity is still unconfirmed")
    func withholdsPrivateShelvesWhenTheUserIsUnknown() {
        // Counting everything as yours until the id lands would flash another
        // account's private shelf to an admin for the length of the
        // confirmation. Yours reappears the moment the id resolves.
        let rail = LibraryModel.railShelves(
            [
                preview(id: 1, owner: 7, visibility: .private),
                preview(id: 3, owner: 9),
            ],
            userId: nil
        )
        #expect(rail.map(\.id) == [3])
    }

    @Test("preserves the server's ordering")
    func preservesOrdering() {
        // The rail must not reshuffle between loads — same reason the preview
        // fetch restores the server's order after its task group.
        let rail = LibraryModel.railShelves(
            [preview(id: 3, owner: 7), preview(id: 1, owner: 9), preview(id: 2, owner: 7)],
            userId: 7
        )
        #expect(rail.map(\.id) == [3, 1, 2])
    }
}
