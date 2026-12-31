//  ScreenAwakeTests.swift
//  Who is holding the screen on, and when the system is told to let it dim.
//
//  The system's idle-timer flag is process-wide, so every surface that wants
//  the screen on holds it under its own identity through `ScreenAwake`: one
//  letting go must not undo another. The owner takes the write as a closure,
//  so these read what it was told.

import Foundation
import Testing

@testable import omnibus

/// Stands in for `UIApplication.isIdleTimerDisabled`.
@MainActor
final class IdleTimerFlag {
    var isDisabled = false
}

@MainActor
func makeScreenAwake(writing flag: IdleTimerFlag) -> ScreenAwake {
    ScreenAwake { flag.isDisabled = $0 }
}

@Suite("Screen awake")
@MainActor
struct ScreenAwakeTests {
    private let flag: IdleTimerFlag
    private let awake: ScreenAwake
    private let first = UUID()
    private let second = UUID()

    init() {
        let flag = IdleTimerFlag()
        self.flag = flag
        awake = makeScreenAwake(writing: flag)
    }

    @Test("the flag is on once a holder holds")
    func holdTurnsTheFlagOn() {
        awake.hold(first)

        #expect(flag.isDisabled)
    }

    @Test("the flag is off once the last holder releases")
    func releaseTurnsTheFlagOffWhenNobodyHolds() {
        awake.hold(first)

        awake.release(first)

        #expect(!flag.isDisabled)
    }

    @Test("one holder releasing leaves the other's hold in place")
    func releaseKeepsTheFlagOnWhileAnotherHolds() {
        awake.hold(first)
        awake.hold(second)

        awake.release(second)
        #expect(flag.isDisabled)

        awake.release(first)
        #expect(!flag.isDisabled)
    }

    @Test("releasing without a hold changes nothing")
    func releaseWithoutAHoldIsHarmless() {
        awake.release(second)
        #expect(!flag.isDisabled)

        awake.hold(first)
        awake.release(second)
        #expect(flag.isDisabled)
    }

    @Test("holding again is still one hold, so one release lets go")
    func holdingTwiceNeedsOneRelease() {
        awake.hold(first)
        awake.hold(first)

        awake.release(first)

        #expect(!flag.isDisabled)
    }
}
