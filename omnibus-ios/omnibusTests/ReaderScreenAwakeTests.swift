//  ReaderScreenAwakeTests.swift
//  The reader's hold on the screen: 4 minutes after the last touch, started by
//  the probe entering a window, ended by it leaving, and renewed by a touch or
//  by the app coming back.
//
//  The countdown's wait is injected and finished by hand, so nothing here
//  sleeps for 4 minutes. A countdown that was cancelled can still be finished,
//  which is how a wait that ended just as `renew()` replaced it is modelled.

import Testing
import UIKit

@testable import omnibus

/// A wait the test finishes by hand: each countdown parks here and records what it was asked for.
@MainActor
private final class ManualWait {
    private(set) var asked: [Duration] = []
    private var parked: [CheckedContinuation<Void, Never>] = []

    func wait(_ duration: Duration) async {
        asked.append(duration)
        await withCheckedContinuation { parked.append($0) }
    }

    func finish(_ index: Int) {
        parked[index].resume()
    }
}

/// A hold over its own `ScreenAwake`, with the flag and the wait the test reads and finishes.
@MainActor
private final class Rig {
    let flag: IdleTimerFlag
    let clock: ManualWait
    let hold: ReaderScreenHold

    init() {
        let flag = IdleTimerFlag()
        let clock = ManualWait()
        self.flag = flag
        self.clock = clock
        hold = ReaderScreenHold(
            awake: makeScreenAwake(writing: flag),
            wait: { await clock.wait($0) }
        )
    }

    /// Until the countdown's wait has been asked for `count` times.
    func settle(askedFor count: Int) async {
        for _ in 0..<1000 where clock.asked.count < count { await Task.yield() }
    }
}

@Suite("Reader screen hold")
@MainActor
struct ReaderScreenHoldTests {
    @Test("renew holds the screen and releases it once a wait of 240 seconds finishes")
    func renewHoldsThenReleasesAfterTheWait() async {
        let rig = Rig()

        rig.hold.renew()
        #expect(rig.flag.isDisabled)

        await rig.settle(askedFor: 1)
        #expect(rig.clock.asked == [.seconds(240)])

        rig.clock.finish(0)
        await rig.hold.countdown?.value
        #expect(!rig.flag.isDisabled)
    }

    @Test("a second renew cancels the first countdown, so its finishing does not release")
    func renewAgainSupersedesTheFirstCountdown() async {
        let rig = Rig()
        rig.hold.renew()
        await rig.settle(askedFor: 1)
        let first = rig.hold.countdown
        rig.hold.renew()
        await rig.settle(askedFor: 2)

        rig.clock.finish(0)
        await first?.value
        #expect(rig.flag.isDisabled)

        rig.clock.finish(1)
        await rig.hold.countdown?.value
        #expect(!rig.flag.isDisabled)
    }

    @Test("end releases the screen at once")
    func endReleasesWithoutWaiting() async {
        let rig = Rig()
        rig.hold.renew()
        await rig.settle(askedFor: 1)

        rig.hold.end()

        #expect(!rig.flag.isDisabled)
    }

    @Test("end cancels the countdown, so its finishing does not release a later renew")
    func endSupersedesTheCountdown() async {
        let rig = Rig()
        rig.hold.renew()
        await rig.settle(askedFor: 1)
        let first = rig.hold.countdown
        rig.hold.end()
        rig.hold.renew()
        await rig.settle(askedFor: 2)

        rig.clock.finish(0)
        await first?.value

        #expect(rig.flag.isDisabled)
    }
}

// MARK: - The probe

/// The probe in a `UIWindow`, as `PDFStageGestureTests` stands a stage up.
@Suite("Reader screen awake probe", .serialized)
@MainActor
struct ScreenAwakeProbeTests {
    private let rig = Rig()
    // Held by the suite so the window outlives the statement that adds the probe to it.
    private let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 402, height: 874))

    private var recognizer: WindowTouchRecognizer? {
        window.gestureRecognizers?.compactMap { $0 as? WindowTouchRecognizer }.first
    }

    /// Lets the first countdown run out, so the screen is back with Auto-Lock.
    private func lapse() async {
        await rig.settle(askedFor: 1)
        rig.clock.finish(0)
        await rig.hold.countdown?.value
    }

    private func becomeActive() {
        NotificationCenter.default.post(name: UIApplication.didBecomeActiveNotification, object: nil)
    }

    @Test("entering a window starts the hold")
    func enteringAWindowRenews() {
        window.addSubview(ScreenAwakeProbe(hold: rig.hold))

        #expect(rig.flag.isDisabled)
    }

    @Test("leaving the window ends the hold")
    func leavingTheWindowEnds() {
        let probe = ScreenAwakeProbe(hold: rig.hold)
        window.addSubview(probe)

        probe.removeFromSuperview()

        #expect(!rig.flag.isDisabled)
    }

    @Test("leaving the window takes the recognizer off that window")
    func leavingTheWindowRemovesTheRecognizer() {
        let probe = ScreenAwakeProbe(hold: rig.hold)
        window.addSubview(probe)
        #expect(recognizer != nil)

        probe.removeFromSuperview()

        #expect(recognizer == nil)
    }

    @Test("the window's recognizer only watches: it cancels, delays and keeps no touch")
    func recognizerLeavesTouchesAlone() throws {
        window.addSubview(ScreenAwakeProbe(hold: rig.hold))

        let watcher = try #require(recognizer)

        #expect(!watcher.cancelsTouchesInView)
        #expect(!watcher.delaysTouchesBegan)
        #expect(!watcher.delaysTouchesEnded)
    }

    @Test("a touch the window sees renews the hold")
    func aTouchRenews() async throws {
        window.addSubview(ScreenAwakeProbe(hold: rig.hold))
        await lapse()
        #expect(!rig.flag.isDisabled)

        try #require(recognizer).onTouch()

        #expect(rig.flag.isDisabled)
    }

    @Test("the app becoming active renews the hold while the probe is in a window")
    func becomingActiveRenews() async {
        window.addSubview(ScreenAwakeProbe(hold: rig.hold))
        await lapse()
        #expect(!rig.flag.isDisabled)

        becomeActive()

        #expect(rig.flag.isDisabled)
    }

    @Test("the app becoming active does nothing once the probe is out of its window")
    func becomingActiveAfterLeavingDoesNothing() {
        let probe = ScreenAwakeProbe(hold: rig.hold)
        window.addSubview(probe)
        probe.removeFromSuperview()

        becomeActive()

        #expect(!rig.flag.isDisabled)
    }

    @Test("the probe takes no touches and is hidden from accessibility")
    func probeIsInertToUsers() {
        let probe = ScreenAwakeProbe(hold: rig.hold)

        #expect(!probe.isUserInteractionEnabled)
        #expect(probe.accessibilityElementsHidden)
    }
}
