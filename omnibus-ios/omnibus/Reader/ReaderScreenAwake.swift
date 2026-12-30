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

/// The reader's hold on the screen, renewed by a touch and handed back after 4 minutes.
@MainActor
final class ReaderScreenHold {
    static let duration: Duration = .seconds(240)

    /// What this reader holds the screen as, so another window's reader can't release it.
    private let id = UUID()
    private let awake: ScreenAwake
    private let wait: @MainActor (Duration) async throws -> Void
    /// The running countdown, readable so a test can wait for one to finish.
    private(set) var countdown: Task<Void, Never>?

    init(
        awake: ScreenAwake,
        wait: @escaping @MainActor (Duration) async throws -> Void = { try await Task.sleep(for: $0) }
    ) {
        self.awake = awake
        self.wait = wait
    }

    /// Hold the screen and start the 4 minutes again.
    func renew() {
        countdown?.cancel()
        awake.hold(id)
        // Not `self`: a hold freed mid-countdown must still let the screen go.
        countdown = Task { [awake, wait, id] in
            try? await wait(Self.duration)
            // A wait that finished as `renew()` replaced it must not release the new hold.
            guard !Task.isCancelled else { return }
            awake.release(id)
        }
    }

    /// Hand the screen back now.
    func end() {
        countdown?.cancel()
        countdown = nil
        awake.release(id)
    }
}

// MARK: - The probe

/// Holds the screen while it is in a window: starts on entering, ends on leaving, and renews on
/// any new touch in that window and whenever that window's scene becomes active.
final class ScreenAwakeProbe: UIView, UIGestureRecognizerDelegate {
    private let hold: ReaderScreenHold
    private let watcher = UIGestureRecognizer()

    init(hold: ReaderScreenHold) {
        self.hold = hold
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        accessibilityElementsHidden = true
        watcher.delegate = self
        // It is here to be asked about touches; hardware presses must not reach it.
        watcher.allowedPressTypes = []
        NotificationCenter.default.addObserver(
            self, selector: #selector(sceneDidActivate(_:)),
            name: UIScene.didActivateNotification, object: nil
        )
    }

    required init?(coder: NSCoder) { fatalError("not used") }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        watcher.view?.removeGestureRecognizer(watcher)
        if let window {
            window.addGestureRecognizer(watcher)
            hold.renew()
        } else {
            hold.end()
        }
    }

    /// UIKit asks this for each new touch in the window; refusing it leaves every reader gesture alone.
    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        hold.renew()
        return false
    }

    @objc private func sceneDidActivate(_ note: Notification) {
        guard let scene = window?.windowScene, (note.object as? UIWindowScene) === scene else { return }
        hold.renew()
    }
}

private struct ScreenAwakeProbeView: UIViewRepresentable {
    func makeUIView(context: Context) -> ScreenAwakeProbe {
        ScreenAwakeProbe(hold: ReaderScreenHold(awake: .shared))
    }

    func updateUIView(_ probe: ScreenAwakeProbe, context: Context) {}
}

extension View {
    /// Holds the screen on for 4 minutes after each touch while this view is on screen.
    func keepsScreenAwakeWhileReading() -> some View {
        background(ScreenAwakeProbeView())
    }
}
