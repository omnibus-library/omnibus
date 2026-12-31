//  UserSettingsSection.swift
//  The You tab's per-account settings: Stack series, sharing stats with the
//  household and whose highlights the EPUB reader marks, then the way in to the
//  stats exclusion filter. Saved by `AccountSetting`'s rules; the switches are
//  disabled offline.

import SwiftUI

/// The native twin of the web client's preferences settings
/// (`frontend-js/src/pages/Settings/PreferencesSection.tsx`).
struct UserSettingsSection: View {
    @Environment(AppState.self) private var app
    @Environment(\.palette) private var palette

    @State private var stack = AccountSettingToggle(value: false, saved: false)
    @State private var share = AccountSettingToggle()
    @State private var othersHighlights = AccountSetting(value: OthersHighlights.everyone, saved: .everyone)
    private var connectivity = Connectivity.shared

    // Explicit: the private stored properties would make the memberwise init private.
    init() {}

    enum Row { case stackSeries, shareStats }

    /// A row's error, else what the setting does in its current state (web's wording).
    nonisolated static func caption(_ row: Row, isOn: Bool, error: String?) -> String {
        if let error { return error }
        switch row {
        case .stackSeries:
            return isOn
                ? "Each series folds into one stack wherever books are listed."
                : "Every book in a series keeps its own cover."
        case .shareStats:
            return isOn
                ? "Other readers on this server can see your stats page."
                : "Only you can see your stats page."
        }
    }

    /// What the reader marks for each choice, or why the last change didn't save.
    nonisolated static func caption(_ whose: OthersHighlights, error: String?) -> String {
        if let error { return error }
        return switch whose {
        case .nobody: "The reader marks no one else\u{2019}s highlights."
        case .clubs: "The reader marks highlights shared with your book clubs."
        case .everyone: "The reader marks highlights shared with your book clubs or with everyone."
        }
    }

    /// A server that never sent the field can't save it either.
    private var showsShareStats: Bool { app.user?.shareStatsSetting != nil }
    private var showsOthersHighlights: Bool { app.user?.othersHighlightsSetting != nil }
    private var statsExclusions: StatsExclusions? { app.user?.statsExclusionsSetting }

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.sm) {
            SectionLabel("User settings")

            Plate {
                PlateRow(
                    label: "Stack series", isFirst: true,
                    detail: captionText(
                        Self.caption(.stackSeries, isOn: stack.value, error: stack.error), error: stack.error
                    )
                ) {
                    Toggle("Stack series", isOn: $stack.value)
                        .labelsHidden()
                        .tint(palette.accentColor)
                        .disabled(stack.isDisabled(online: connectivity.isOnline))
                }

                if showsShareStats {
                    PlateRow(
                        label: "Share stats with household",
                        detail: captionText(
                            Self.caption(.shareStats, isOn: share.value, error: share.error), error: share.error
                        )
                    ) {
                        Toggle("Share stats with household", isOn: $share.value)
                            .labelsHidden()
                            .tint(palette.accentColor)
                            .disabled(share.isDisabled(online: connectivity.isOnline))
                    }
                }

                if showsOthersHighlights {
                    PlateRow(
                        label: "Others\u{2019} highlights in the reader",
                        detail: captionText(
                            Self.caption(othersHighlights.value, error: othersHighlights.error),
                            error: othersHighlights.error
                        )
                    ) {
                        OthersHighlightsMenu(setting: $othersHighlights)
                    }
                }

                if let statsExclusions {
                    NavigationLink(value: Destination.statsExclusions) {
                        PlateRow(
                            label: "Leave out of my stats",
                            detail: Text(statsExclusions.summary)
                                .font(.ui(12))
                                .foregroundStyle(palette.ink3Color)
                        ) {
                            Image(systemName: "chevron.right")
                                .font(.system(size: 11, weight: .semibold))
                                .foregroundStyle(palette.ink3Color)
                                .accessibilityHidden(true)
                        }
                    }
                    .buttonStyle(PressableStyle())
                    .accessibilityIdentifier("user-setting-stats-exclusions")
                }
            }
        }
        .screenPadding()
        .task {
            stack.seed(app.user?.stackSeries ?? false)
            share.seed(app.user?.shareStats ?? true)
        }
        .onChange(of: app.user?.stackSeries) { _, next in stack.serverChanged(to: next) }
        .onChange(of: app.user?.shareStats) { _, next in share.serverChanged(to: next) }
        .onChange(of: stack.value) { previous, next in
            app.save($stack, from: previous, to: next, write: AuthService.setStackSeries) {
                $0.stackSeries = next
            }
        }
        .onChange(of: share.value) { previous, next in
            app.save($share, from: previous, to: next, write: AuthService.setShareStats) {
                $0.shareStatsSetting = next
            }
        }
        .savesOthersHighlights($othersHighlights)
    }

    private func captionText(_ caption: String, error: String?) -> Text {
        Text(caption)
            .font(.ui(12))
            .foregroundStyle(error == nil ? palette.ink3Color : palette.badColor)
    }
}
