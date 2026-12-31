//  AccountSetting.swift
//  One per-account choice as a control shows it, and the one way it is saved. Account configuration
//  under rule 08: saved directly, never queued, and a failed save puts the control back and says why
//  rather than claiming a change that exists nowhere.

import SwiftUI

/// An account setting's save rules, separated from the views so they're testable
/// without a UI or a server.
struct AccountSetting<Value: Equatable>: Equatable {
    /// What the control shows.
    var value: Value
    /// The last value this device confirmed the server holds. Compared
    /// against on every change rather than `app.user` — a `refreshUser()` that
    /// silently fails to land would otherwise leave the next change believing
    /// nothing had changed and skip its own write.
    var saved: Value
    /// True for the life of a save, so a change made mid-save can't be
    /// dropped by another landing on top of it.
    var isSaving = false
    /// Set by the first seed, so a later appearance doesn't re-seed from a
    /// value the server may since have changed.
    var hasSeeded = false
    var error: String?

    init(value: Value, saved: Value) {
        self.value = value
        self.saved = saved
    }

    mutating func seed(_ current: Value) {
        guard !hasSeeded else { return }
        hasSeeded = true
        value = current
        saved = current
    }

    /// Follows the server's value, except mid-save, when the save's own answer wins.
    mutating func serverChanged(to next: Value?) {
        guard hasSeeded, !isSaving, let next else { return }
        value = next
        saved = next
    }

    /// Whether the control's value needs a write; marks one in flight if so.
    mutating func beginSave() -> Bool {
        guard value != saved else { return false }
        isSaving = true
        return true
    }

    mutating func saveSucceeded(wrote next: Value) {
        saved = next
        error = nil
    }

    /// A failed write never happened, so the control goes back to what the server holds.
    mutating func saveFailed(revertTo previous: Value, message: String) {
        value = previous
        error = message
    }

    mutating func finishSave() {
        isSaving = false
    }

    func isDisabled(online: Bool) -> Bool { !online || isSaving }
}

typealias AccountSettingToggle = AccountSetting<Bool>

extension AccountSetting where Value == Bool {
    init() { self.init(value: true, saved: true) }
}

extension AppState {
    /// Writes a changed setting to the account; a refusal puts it back with the reason.
    /// `confirm` sets the written value on `user`, which every reader of it follows.
    func save<Value>(
        _ setting: Binding<AccountSetting<Value>>, from previous: Value, to next: Value,
        write: @escaping (Value) async throws -> Void,
        confirm: @escaping (inout UserSummary) -> Void
    ) {
        guard setting.wrappedValue.beginSave() else { return }
        Task {
            do {
                try await write(next)
                setting.wrappedValue.saveSucceeded(wrote: next)
                // Before the refresh, which keeps the old identity if it fails.
                applyConfirmed(confirm)
                await refreshUser()
                Haptics.success()
            } catch let failure {
                setting.wrappedValue.saveFailed(
                    revertTo: previous,
                    message: (failure as? APIError)?.errorDescription ?? failure.localizedDescription
                )
                Haptics.warning()
            }
            setting.wrappedValue.finishSave()
        }
    }
}
