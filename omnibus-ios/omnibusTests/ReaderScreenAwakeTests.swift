//  ReaderScreenAwakeTests.swift
//  The reader's hold on the screen: 4 minutes after the last touch, started by
//  the probe entering a window, ended by it leaving, and renewed by a touch or
//  by its scene becoming active.
//
//  The countdown's wait is injected and finished by hand, so nothing here
//  sleeps for 4 minutes. A countdown that was cancelled can still be finished,
//  which is how a wait that ended just as `renew()` replaced it is modelled.

import SwiftUI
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

@MainActor
private func makeHold(_ awake: ScreenAwake, waiting clock: ManualWait) -> ReaderScreenHold {
    ReaderScreenHold(awake: awake, wait: { await clock.wait($0) })
}

/// A hold over its own `ScreenAwake`, with the flag and the wait the test reads and finishes.
@MainActor
private final class Rig {
    let flag: IdleTimerFlag
    let awake: ScreenAwake
    let clock: ManualWait
    let hold: ReaderScreenHold

    init() {
        let flag = IdleTimerFlag()
        let clock = ManualWait()
        let awake = makeScreenAwake(writing: flag)
        self.flag = flag
        self.awake = awake
        self.clock = clock
        hold = makeHold(awake, waiting: clock)
    }

    /// Lets the hold's first countdown run out, so the screen is back with Auto-Lock.
    ///
    /// The countdown is taken before its wait is finished: a renewal that slips in
    /// then fails the caller's expectation instead of leaving this waiting on a
    /// countdown that never ends.
    func lapse() async throws {
        try #require(await eventually { clock.asked.count == 1 })
        let countdown = hold.countdown
        clock.finish(0)
        await countdown?.value
    }
}

@Suite("Reader screen hold")
@MainActor
struct ReaderScreenHoldTests {
    @Test("renew holds the screen and releases it once a wait of 240 seconds finishes")
    func renewHoldsThenReleasesAfterTheWait() async throws {
        let rig = Rig()

        rig.hold.renew()
        #expect(rig.flag.isDisabled)

        try #require(await eventually { rig.clock.asked.count == 1 })
        #expect(rig.clock.asked == [.seconds(240)])

        try await rig.lapse()
        #expect(!rig.flag.isDisabled)
    }

    @Test("a second renew cancels the first countdown, so its finishing does not release")
    func renewAgainSupersedesTheFirstCountdown() async throws {
        let rig = Rig()
        rig.hold.renew()
        try #require(await eventually { rig.clock.asked.count == 1 })
        let first = rig.hold.countdown
        rig.hold.renew()
        try #require(await eventually { rig.clock.asked.count == 2 })
        let second = rig.hold.countdown

        rig.clock.finish(0)
        await first?.value
        #expect(rig.flag.isDisabled)

        rig.clock.finish(1)
        await second?.value
        #expect(!rig.flag.isDisabled)
    }

    @Test("end releases the screen at once")
    func endReleasesWithoutWaiting() async throws {
        let rig = Rig()
        rig.hold.renew()
        try #require(await eventually { rig.clock.asked.count == 1 })

        rig.hold.end()

        #expect(!rig.flag.isDisabled)
    }

    @Test("end cancels the countdown, so its finishing does not release a later renew")
    func endSupersedesTheCountdown() async throws {
        let rig = Rig()
        rig.hold.renew()
        try #require(await eventually { rig.clock.asked.count == 1 })
        let first = rig.hold.countdown
        rig.hold.end()
        rig.hold.renew()
        try #require(await eventually { rig.clock.asked.count == 2 })

        rig.clock.finish(0)
        await first?.value

        #expect(rig.flag.isDisabled)
    }

    @Test("a hold freed mid-countdown still releases the screen when its wait finishes")
    func freedHoldStillReleases() async throws {
        let flag = IdleTimerFlag()
        let clock = ManualWait()
        var hold: ReaderScreenHold? = makeHold(makeScreenAwake(writing: flag), waiting: clock)
        hold?.renew()
        try #require(await eventually { clock.asked.count == 1 })
        let countdown = hold?.countdown
        hold = nil

        clock.finish(0)
        await countdown?.value

        #expect(!flag.isDisabled)
    }

    @Test("ending one reader's hold leaves another's on the same screen")
    func endingOneLeavesTheOther() {
        let rig = Rig()
        let other = makeHold(rig.awake, waiting: ManualWait())
        rig.hold.renew()
        other.renew()

        other.end()
        #expect(rig.flag.isDisabled)

        rig.hold.end()
        #expect(!rig.flag.isDisabled)
    }

    @Test("one reader's hold lapsing leaves another's on the same screen")
    func oneLapsingLeavesTheOther() async throws {
        let rig = Rig()
        let otherClock = ManualWait()
        let other = makeHold(rig.awake, waiting: otherClock)
        rig.hold.renew()
        other.renew()
        try #require(await eventually { otherClock.asked.count == 1 })

        try await rig.lapse()
        #expect(rig.flag.isDisabled)

        let remaining = other.countdown
        otherClock.finish(0)
        await remaining?.value
        #expect(!rig.flag.isDisabled)
    }
}

// MARK: - The probe

/// The probe in a window borrowed from the test host's scene, or in one with no scene of its own.
@Suite("Reader screen awake probe", .serialized)
@MainActor
struct ScreenAwakeProbeTests {
    private let rig = Rig()
    // Held by the suite so the window outlives the statement that adds the probe to it.
    private let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 402, height: 874))

    /// The probe's touch recognizer on `window`.
    private func recognizer(of probe: ScreenAwakeProbe) -> UIGestureRecognizer? {
        window.gestureRecognizers?.first { $0.delegate === probe }
    }

    // Only a real scene: UIKit's own observers of this notification send their object scene messages.
    private func activate(_ scene: UIWindowScene) {
        NotificationCenter.default.post(name: UIScene.didActivateNotification, object: scene)
    }

    /// The host's scene once it is active, so a real activation can't land mid-test and renew a hold.
    private func hostScene() async throws -> UIWindowScene {
        let scene = try #require(await firstWindowScene(), "the test host has no UIWindowScene")
        try #require(await eventually { scene.activationState == .foregroundActive })
        return scene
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
        #expect(recognizer(of: probe) != nil)

        probe.removeFromSuperview()

        #expect(recognizer(of: probe) == nil)
    }

    @Test("a new touch renews the hold")
    func aTouchRenews() async throws {
        let probe = ScreenAwakeProbe(hold: rig.hold)
        window.addSubview(probe)
        try await rig.lapse()
        #expect(!rig.flag.isDisabled)
        let watcher = try #require(recognizer(of: probe))

        _ = probe.gestureRecognizer(watcher, shouldReceive: UITouch())

        #expect(rig.flag.isDisabled)
    }

    @Test("the recognizer refuses every touch and press, so no reader gesture changes")
    func theRecognizerRefusesTouches() throws {
        let probe = ScreenAwakeProbe(hold: rig.hold)
        window.addSubview(probe)
        let watcher = try #require(recognizer(of: probe))

        #expect(!probe.gestureRecognizer(watcher, shouldReceive: UITouch()))
        #expect(watcher.allowedPressTypes.isEmpty)
    }

    @Test("the probe's own scene becoming active renews the hold")
    func ownSceneActivatingRenews() async throws {
        let scene = try await hostScene()
        let sceneWindow = UIWindow(windowScene: scene)
        defer { sceneWindow.windowScene = nil }
        sceneWindow.addSubview(ScreenAwakeProbe(hold: rig.hold))
        try await rig.lapse()
        #expect(!rig.flag.isDisabled)

        activate(scene)

        #expect(rig.flag.isDisabled)
    }

    @Test("another scene becoming active does nothing")
    func anotherSceneActivatingDoesNothing() async throws {
        let scene = try await hostScene()
        let sceneWindow = UIWindow(windowScene: scene)
        defer { sceneWindow.windowScene = nil }
        let probe = ScreenAwakeProbe(hold: rig.hold)
        sceneWindow.addSubview(probe)
        try await rig.lapse()

        // Called directly: posting it would hand a fake scene to every other observer.
        probe.sceneDidActivate(Notification(name: UIScene.didActivateNotification, object: NSObject()))

        #expect(!rig.flag.isDisabled)
    }

    @Test("a scene becoming active does nothing once the probe is out of its window")
    func activatingAfterLeavingDoesNothing() async throws {
        let scene = try await hostScene()
        let sceneWindow = UIWindow(windowScene: scene)
        defer { sceneWindow.windowScene = nil }
        let probe = ScreenAwakeProbe(hold: rig.hold)
        sceneWindow.addSubview(probe)
        probe.removeFromSuperview()

        activate(scene)

        #expect(!rig.flag.isDisabled)
    }

    @Test("the probe takes no touches and is hidden from accessibility")
    func probeIsInertToUsers() {
        let probe = ScreenAwakeProbe(hold: rig.hold)

        #expect(!probe.isUserInteractionEnabled)
        #expect(probe.accessibilityElementsHidden)
    }

    @Test("the modifier holds the system's idle timer while its view is on screen")
    func modifierHoldsTheIdleTimerWhileOnScreen() async throws {
        let scene = try await hostScene()
        let host = UIHostingController(rootView: Color.clear.keepsScreenAwakeWhileReading())
        let screen = UIWindow(windowScene: scene)
        screen.rootViewController = host
        // So a failed expectation can't leave the shared hold on for the next test.
        defer {
            screen.isHidden = true
            screen.rootViewController = nil
        }
        #expect(!UIApplication.shared.isIdleTimerDisabled)
        screen.makeKeyAndVisible()

        // SwiftUI mounts the probe when it lays the hosted view out.
        try #require(await eventually {
            host.view.layoutIfNeeded()
            return UIApplication.shared.isIdleTimerDisabled
        })

        screen.rootViewController = nil
        #expect(await eventually { !UIApplication.shared.isIdleTimerDisabled })
    }
}
