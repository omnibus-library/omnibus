//  CoverFromURLTests.swift
//  Staging a cover from a pasted URL: what the box accepts.

import Foundation
import Testing

@testable import omnibus

@Suite("Paste a cover URL — what the box accepts")
struct StagedCoverPastedTests {
    @Test("trims surrounding whitespace and newlines")
    func trimsSurroundingWhitespace() {
        #expect(StagedCover.pasted("  https://x.example/c.jpg \n") == .url("https://x.example/c.jpg"))
    }

    @Test("nil for an empty or whitespace-only box")
    func nilForBlankInput() {
        #expect(StagedCover.pasted("") == nil)
        #expect(StagedCover.pasted("   ") == nil)
    }

    @Test("nil for anything the server couldn't fetch")
    func nilForANonWebAddress() {
        #expect(StagedCover.pasted("cover.jpg") == nil)
        #expect(StagedCover.pasted("file:///tmp/cover.jpg") == nil)
    }
}
