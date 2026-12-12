//  DeleteAccountSheet.swift
//  The You tab's Delete account confirmation: what goes, what stays, and the
//  password that confirms it.
//
//  Deleting is a command, so it calls the API directly and never queues (rule
//  08). A refusal shows under the password field and the sheet stays open; a
//  success never returns here, because the root swaps to sign-in.

import Foundation
import SwiftUI

/// What a refused delete shows under the password field.
struct DeleteAccountRefusal: Equatable {
    let message: String
    /// A 403: the field is outlined too.
    let isPasswordError: Bool

    /// `nil` for `.unauthorized`: the signed-out flow already took over.
    static func from(_ error: Error) -> DeleteAccountRefusal? {
        switch error as? APIError {
        case .unauthorized?:
            return nil
        case let .tooManyRequests(seconds, _)?:
            let minutes = max(1, Int((Double(seconds) / 60).rounded(.up)))
            return DeleteAccountRefusal(
                message: "Your account is locked after too many failed password attempts. "
                    + "Try again in \(minutes) \(minutes == 1 ? "minute" : "minutes").",
                isPasswordError: false
            )
        case .http(429, _)?:
            return DeleteAccountRefusal(
                message: "Too many attempts. Wait a minute and try again.", isPasswordError: false
            )
        case .http(403, _)?:
            return DeleteAccountRefusal(message: error.localizedDescription, isPasswordError: true)
        default:
            return DeleteAccountRefusal(message: error.localizedDescription, isPasswordError: false)
        }
    }
}

struct DeleteAccountSheet: View {
    @Environment(AppState.self) private var app
    @Environment(\.palette) private var palette
    @Environment(\.dismiss) private var dismiss

    @State private var password = Self.launchPassword
    @State private var refusal: DeleteAccountRefusal?
    @State private var isDeleting = false

    #if DEBUG
    /// Launch argument that opens the sheet with a password in, so omnibusUITests
    /// can confirm without the on-screen keyboard, which they must not drive.
    static let uiTestPasswordArgument = "--uitest-delete-account-password"
    private static var launchPassword: String {
        ProcessInfo.processInfo.arguments.contains(uiTestPasswordArgument) ? "uitest" : ""
    }
    #else
    private static let launchPassword = ""
    #endif

    /// Delete waits for a password, and for a delete already sent to answer.
    nonisolated static func canConfirm(password: String, isDeleting: Bool) -> Bool {
        !password.isEmpty && !isDeleting
    }

    private var canDelete: Bool { Self.canConfirm(password: password, isDeleting: isDeleting) }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: Spacing.lg) {
                    Text(
                        "Your account on this library is deleted right away, and you\u{2019}re signed out everywhere. This cannot be undone."
                    )
                    .font(.ui(15))
                    .foregroundStyle(palette.ink1Color)
                    .fixedSize(horizontal: false, vertical: true)

                    effects
                    passwordSection
                }
                .screenPadding()
                .padding(.top, Spacing.md)
                .padding(.bottom, Spacing.xl)
            }
            .scrollIndicators(.hidden)
            .scrollDismissesKeyboard(.interactively)
            .background(ScreenBackground())
            .safeAreaInset(edge: .bottom, spacing: 0) { confirmBar }
            .navigationTitle("Delete Account")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                        .disabled(isDeleting)
                }
            }
        }
        // Closing mid-delete would hide the outcome while the request runs on.
        .interactiveDismissDisabled(isDeleting)
        .presentationDetents([.fraction(0.65), .large])
    }

    /// What deleting takes with it and what it leaves, as the server does them.
    private var effects: some View {
        Plate {
            PlateRow(
                label: "Removed", isFirst: true,
                detail: Text(
                    "Reading progress, stats and goals \u{00B7} highlights and notes, including ones shared with clubs \u{00B7} journal and reviews, and their share links \u{00B7} shelves and wishlist \u{00B7} book requests \u{00B7} club memberships (clubs you own pass to the next member)"
                )
                .font(.ui(13.5)).foregroundStyle(palette.ink2Color)
            ) {}
            PlateRow(
                label: "Stays",
                detail: Text(
                    "Books in the library \u{00B7} metadata edits and merges you made \u{00B7} books you suggested to clubs"
                )
                .font(.ui(13.5)).foregroundStyle(palette.ink2Color)
            ) {}
        }
    }

    private var passwordSection: some View {
        VStack(alignment: .leading, spacing: Spacing.sm) {
            Plate {
                PlateField(
                    label: "Password", text: $password, isFirst: true,
                    identifier: "delete-account-password", placeholder: "Required",
                    capitalization: .never, isSecure: true
                )
            }
            .overlay {
                if refusal?.isPasswordError == true {
                    RoundedRectangle(cornerRadius: Radius.lg, style: .continuous)
                        .strokeBorder(palette.badColor, lineWidth: 1)
                        .allowsHitTesting(false)
                }
            }

            if let refusal {
                Text(refusal.message)
                    .font(.ui(13))
                    .foregroundStyle(palette.badColor)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    /// Pinned above the keyboard, so Delete stays in reach while the password is typed.
    private var confirmBar: some View {
        Button {
            Task { await confirm() }
        } label: {
            if isDeleting {
                ProgressView().tint(palette.accentInk.color)
            } else {
                Text("Delete account")
            }
        }
        .buttonStyle(FilledButtonStyle(fill: palette.badColor))
        .disabled(!canDelete)
        .opacity(canDelete ? 1 : 0.5)
        .accessibilityIdentifier("delete-account-confirm")
        .screenPadding()
        .padding(.vertical, Spacing.md)
        .background(palette.bg0Color)
    }

    private func confirm() async {
        // Before any suspension, so a second tap queued behind this one stops here.
        guard canDelete else { return }
        isDeleting = true
        refusal = nil
        defer { isDeleting = false }
        do {
            try await app.deleteAccount(password: password)
        } catch {
            Haptics.warning()
            refusal = DeleteAccountRefusal.from(error)
        }
    }
}
