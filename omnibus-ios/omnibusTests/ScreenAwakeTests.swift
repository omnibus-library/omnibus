//  ScreenAwakeTests.swift
//  Who is holding the screen on, and when the system is told to let it dim.
//
//  The system's idle-timer flag is process-wide, so Car Mode and the reader
//  hold through `ScreenAwake` by name: one letting go must not undo the other.
//  The owner takes the write as a closure, so these read what it was told.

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
    @Test("the flag is on once a holder holds")
    func holdTurnsTheFlagOn() {
        let flag = IdleTimerFlag()
        let awake = makeScreenAwake(writing: flag)

        awake.hold(.carMode)

        #expect(flag.isDisabled)
    }

    @Test("the flag is off once the last holder releases")
    func releaseTurnsTheFlagOffWhenNobodyHolds() {
        let flag = IdleTimerFlag()
        let awake = makeScreenAwake(writing: flag)
        awake.hold(.carMode)

        awake.release(.carMode)

        #expect(!flag.isDisabled)
    }

    @Test("one holder releasing leaves the other's hold in place")
    func releaseKeepsTheFlagOnWhileAnotherHolds() {
        let flag = IdleTimerFlag()
        let awake = makeScreenAwake(writing: flag)
        awake.hold(.carMode)
        awake.hold(.reader)

        awake.release(.reader)
        #expect(flag.isDisabled)

        awake.release(.carMode)
        #expect(!flag.isDisabled)
    }

    @Test("releasing without a hold changes nothing")
    func releaseWithoutAHoldIsHarmless() {
        let flag = IdleTimerFlag()
        let awake = makeScreenAwake(writing: flag)

        awake.release(.reader)
        #expect(!flag.isDisabled)

        awake.hold(.carMode)
        awake.release(.reader)
        #expect(flag.isDisabled)
    }

    @Test("holding again is still one hold, so one release lets go")
    func holdingTwiceNeedsOneRelease() {
        let flag = IdleTimerFlag()
        let awake = makeScreenAwake(writing: flag)
        awake.hold(.reader)
        awake.hold(.reader)

        awake.release(.reader)

        #expect(!flag.isDisabled)
    }
}
