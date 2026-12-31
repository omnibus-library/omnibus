//  WishlistSectionTests.swift
//  The wishlist's copy on the book page: what the removal confirmation warns
//  about.
//
//  The confirmation is worth pinning: a fileless book is only *visible* because of its
//  wishlist entry — the browse query hides a fileless book with no physical
//  copy — so the warning has to differ from the one a book with files gets.

import Foundation
import Testing

@testable import omnibus

@Suite("Wishlist copy")
struct WishlistSectionTests {
    @Test("a book with no files is warned the wishlist is all there is")
    func confirmMessageWarnsWhenTheEntryIsTheOnlyThingHoldingIt() {
        // Removing the entry takes the last way back to a book the browse
        // query already hides — the reader must be told before, not after.
        let message = WishlistCopy.confirmMessage(hasFiles: false)
        #expect(message != WishlistCopy.confirmMessage(hasFiles: true))
        #expect(message.contains("the only place it shows up"))
    }
}
