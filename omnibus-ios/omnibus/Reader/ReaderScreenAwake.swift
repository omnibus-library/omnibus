//  ReaderScreenAwake.swift
//  Keeps the screen on while a book is open, for 4 minutes after the last touch.
//
//  iOS gives an app no way to read or change Auto-Lock, only the idle timer's
//  on/off flag, so the hold is a fixed time: long enough for a slow page, short
//  enough that a book left on a table hands the screen back to the reader's own
//  Auto-Lock. `keepsScreenAwakeWhileReading()` is attached once, around all
//  three readers; it watches touches on the window rather than in each reader,
//  since the web view, PDFKit, the comic pager and the sheets over them each
//  take touches their own way.

import SwiftUI
import UIKit
import UIKit.UIGestureRecognizerSubclass

/// The reader's hold on the screen, renewed by a touch and handed back after 4 minutes.
@MainActor
final class ReaderScreenHold {
    static let duration: Duration = .seconds(240)

    private let awake: ScreenAwake
    private let wait: @MainActor (Duration) async throws -> Void
    /// The running countdown, readable so a test can wait for one to finish.
    private(set) var countdown: Task<Void, Never>?

    init(awake: ScreenAwake, wait: @escaping @MainActor (Duration) async throws -> Void) {
        self.awake = awake
        self.wait = wait
    }

    /// The production wiring: the app's one `ScreenAwake`, and a real wait.
    convenience init() {
        self.init(awake: .shared, wait: { try await Task.sleep(for: $0) })
    }

    /// Hold the screen and start the 4 minutes again.
    func renew() {
        countdown?.cancel()
        awake.hold(.reader)
        countdown = Task { [weak self] in
            try? await self?.wait(Self.duration)
            // A wait that finished as `renew()` replaced it must not release the new hold.
            guard let self, !Task.isCancelled else { return }
            awake.release(.reader)
        }
    }

    /// Hand the screen back now.
    func end() {
        countdown?.cancel()
        countdown = nil
        awake.release(.reader)
    }
}

// MARK: - The probe

/// Reports each touch that begins in its window and never recognizes one, so no gesture under it changes.
final class WindowTouchRecognizer: UIGestureRecognizer {
    let onTouch: @MainActor () -> Void

    init(onTouch: @escaping @MainActor () -> Void) {
        self.onTouch = onTouch
        super.init(target: nil, action: nil)
        cancelsTouchesInView = false
        delaysTouchesBegan = false
        delaysTouchesEnded = false
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        onTouch()
        state = .failed
    }
}

/// Holds the screen while it is in a window: starts on entering, ends on leaving, and renews on
/// any touch in that window and whenever the app becomes active.
final class ScreenAwakeProbe: UIView {
    private let hold: ReaderScreenHold
    private var watcher: WindowTouchRecognizer?
    private var activation: NSObjectProtocol?

    init(hold: ReaderScreenHold) {
        self.hold = hold
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        accessibilityElementsHidden = true
    }

    required init?(coder: NSCoder) { fatalError("not used") }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        unwatch()
        if let window { watch(window) } else { hold.end() }
    }

    private func watch(_ window: UIWindow) {
        let watcher = WindowTouchRecognizer { [weak self] in self?.hold.renew() }
        window.addGestureRecognizer(watcher)
        self.watcher = watcher
        // Posted on the main thread, so it is delivered here without a hop.
        activation = NotificationCenter.default.addObserver(
            forName: UIApplication.didBecomeActiveNotification, object: nil, queue: nil
        ) { [weak self] _ in
            MainActor.assumeIsolated { self?.hold.renew() }
        }
        hold.renew()
    }

    private func unwatch() {
        if let watcher { watcher.view?.removeGestureRecognizer(watcher) }
        if let activation { NotificationCenter.default.removeObserver(activation) }
        watcher = nil
        activation = nil
    }
}

private struct ScreenAwakeProbeView: UIViewRepresentable {
    func makeUIView(context: Context) -> ScreenAwakeProbe { ScreenAwakeProbe(hold: ReaderScreenHold()) }
    func updateUIView(_ probe: ScreenAwakeProbe, context: Context) {}
}

extension View {
    /// Holds the screen on for 4 minutes after each touch while this view is on screen.
    func keepsScreenAwakeWhileReading() -> some View {
        background(ScreenAwakeProbeView())
    }
}
