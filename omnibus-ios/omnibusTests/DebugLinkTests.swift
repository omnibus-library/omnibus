//  DebugLinkTests.swift
//  The path parser the DEBUG-only `omnibus://debug/<word>/…` links share: which
//  URLs it claims, and how it splits the words after the link's own word.

import Foundation
import Testing

@testable import omnibus

#if DEBUG

private func segments(_ link: String, after word: String) -> [String]? {
    URL(string: link).flatMap { DebugLink.segments($0, after: word) }
}

struct DebugLinkTests {
    @Test func segmentsMatchesSchemeHostAndWordInAnyCaseButKeepsTheWordsCase() {
        #expect(segments("OMNIBUS://Debug/Screen/You", after: "screen") == ["You"])
    }
}

#endif
