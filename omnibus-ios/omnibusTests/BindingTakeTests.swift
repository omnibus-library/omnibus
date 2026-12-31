//  BindingTakeTests.swift
//  How Search and Requests take a one-shot ask from Home: answered once and
//  cleared at once, so a screen gone before it acts leaves no ask behind.

import SwiftUI
import Testing

@testable import omnibus

/// A flag a `Binding` can read and write from its `@Sendable` closures.
private final class Flag: @unchecked Sendable {
    var isSet: Bool
    init(_ isSet: Bool) { self.isSet = isSet }
    var binding: Binding<Bool> { Binding(get: { self.isSet }, set: { self.isSet = $0 }) }
}

@Suite("Binding<Bool>.take()")
struct BindingTakeTests {
    @Test("returns true when the flag is set")
    func returnsTrueWhenTheFlagIsSet() {
        #expect(Flag(true).binding.take())
    }

    @Test("clears the flag it takes")
    func clearsTheFlagItTakes() {
        let asked = Flag(true)

        _ = asked.binding.take()

        #expect(!asked.isSet)
    }

    @Test("returns false when the flag is clear")
    func returnsFalseWhenTheFlagIsClear() {
        #expect(!Flag(false).binding.take())
    }
}
