//  ScreenAwake.swift
//  The one owner of the system's idle-timer flag: who is holding the screen on.
//
//  `isIdleTimerDisabled` is process-wide, so two surfaces each saving and
//  restoring it would stamp on one another. Each holds under an identity of its
//  own instead, one per reader or Car Mode screen, since an iPad can have
//  several windows open at once, and the flag is on while anyone holds. This
//  file is the only place it is written.

import UIKit

@MainActor
final class ScreenAwake {
    static let shared = ScreenAwake { UIApplication.shared.isIdleTimerDisabled = $0 }

    private let apply: @MainActor (Bool) -> Void
    private var holders: Set<UUID> = []

    /// `apply` is told whether the screen should stay on after every change.
    init(apply: @escaping @MainActor (Bool) -> Void) {
        self.apply = apply
    }

    func hold(_ id: UUID) {
        holders.insert(id)
        apply(true)
    }

    func release(_ id: UUID) {
        holders.remove(id)
        apply(!holders.isEmpty)
    }
}
