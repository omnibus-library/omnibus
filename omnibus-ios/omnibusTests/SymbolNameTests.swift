//  SymbolNameTests.swift
//  That the SF Symbols the chrome names actually exist.
//
//  `Image(systemName:)` is not checked at compile time and does not warn: a
//  misspelt or unavailable symbol draws nothing at all, so the failure ships as
//  a blank control that still takes taps.

import UIKit
import Testing

@testable import omnibus

@Suite("Named SF Symbols")
struct SymbolNameTests {
    @Test("the library's add-books glyph resolves")
    func addGlyphResolves() {
        // Carries the sheet's two actions in one mark — viewfinder brackets for
        // the barcode scanner, a plus for the upload.
        #expect(UIImage(systemName: LibraryView.addGlyph) != nil)
    }

    @Test("the book long-press menu's glyphs resolve")
    func bookMenuGlyphsResolve() {
        #expect(UIImage(systemName: BookMenuGlyph.detail) != nil)
        #expect(UIImage(systemName: BookMenuGlyph.edit) != nil)
    }

    @Test("the shelf long-press menu's glyphs resolve")
    func shelfMenuGlyphsResolve() {
        #expect(UIImage(systemName: ShelfMenuGlyph.edit) != nil)
        #expect(UIImage(systemName: ShelfMenuGlyph.delete) != nil)
        #expect(UIImage(systemName: ShelfMenuGlyph.favorite) != nil)
        #expect(UIImage(systemName: ShelfMenuGlyph.favorited) != nil)
    }

    @Test("the shelf's off-the-network glyph resolves")
    func shelfUnreachableGlyphResolves() {
        // A long `arrow.trianglehead.…` name, and the only mark that state
        // carries — a typo would leave a bare dashed plate with nothing in it.
        #expect(UIImage(systemName: ShelfDetailView.unreachableGlyph) != nil)
    }

    @Test("the shelf tile's kind and visibility glyphs resolve")
    func shelfTileGlyphsResolve() {
        for kind in [ShelfKind.smart, .manual] {
            #expect(UIImage(systemName: kind.glyph) != nil)
        }
        for visibility in [ShelfVisibility.private, .public] {
            #expect(UIImage(systemName: visibility.glyph) != nil)
        }
    }

    @Test("the library's stack-series glyph resolves")
    func stackGlyphResolves() {
        #expect(UIImage(systemName: SeriesStackCell.glyph) != nil)
    }
}
