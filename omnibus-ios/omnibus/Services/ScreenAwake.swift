//  ScreenAwake.swift
//  The one owner of the system's idle-timer flag: who is holding the screen on.
//
//  `isIdleTimerDisabled` is process-wide, so two surfaces each saving and
//  restoring it would stamp on one another. Each holds by name instead, and the
//  flag is on while anyone does. This file is the only place it is written.

import UIKit

@MainActor
final class ScreenAwake {
    enum Holder {
        case carMode
        case reader
    }

    static let shared = ScreenAwake { UIApplication.shared.isIdleTimerDisabled = $0 }

    private let apply: @MainActor (Bool) -> Void
    private var holders: Set<Holder> = []

    /// `apply` is told whether the screen should stay on after every change.
    init(apply: @escaping @MainActor (Bool) -> Void) {
        self.apply = apply
    }

    func hold(_ holder: Holder) {
        holders.insert(holder)
        apply(true)
    }

    func release(_ holder: Holder) {
        holders.remove(holder)
        apply(!holders.isEmpty)
    }
}
