//  SearchFieldTests.swift
//  How the search field takes a one-shot request for focus: answered once and
//  cleared at once, so a field torn down before it focuses leaves no ask behind.

import SwiftUI
import Testing

@testable import omnibus

/// A flag a `Binding` can read and write from its `@Sendable` closures.
private final class Flag: @unchecked Sendable {
    var isSet: Bool
    init(_ isSet: Bool) { self.isSet = isSet }
    var binding: Binding<Bool> { Binding(get: { self.isSet }, set: { self.isSet = $0 }) }
}

struct SearchFieldTests {
    @Test("a focus request is taken once and cleared")
    func aFocusRequestIsTakenOnceAndCleared() {
        let asked = Flag(true)

        #expect(asked.binding.take())
        #expect(!asked.isSet)
        #expect(!asked.binding.take())
    }

    @Test("taking with no request leaves the flag as it was")
    func takingWithNoRequestLeavesTheFlagClear() {
        let asked = Flag(false)

        #expect(!asked.binding.take())
        #expect(!asked.isSet)
    }
}
