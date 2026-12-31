//  OthersHighlightsMenu.swift
//  Whose highlights the EPUB reader marks: the pull-down the reader's settings sheet and the account's
//  User settings both show, and the one save behind them.

import SwiftUI

/// `None`, `Book clubs` or `Everyone`, behind the current one's name.
struct OthersHighlightsMenu: View {
    @Binding var setting: AccountSetting<OthersHighlights>

    @Environment(\.palette) private var palette

    var body: some View {
        Menu {
            Picker("Others\u{2019} highlights", selection: $setting.value) {
                ForEach(OthersHighlights.allCases, id: \.self) { Text($0.label).tag($0) }
            }
        } label: {
            HStack(spacing: 4) {
                Text(setting.value.label)
                    .font(.ui(14))
                    .lineLimit(1)
                Image(systemName: "chevron.up.chevron.down")
                    .font(.system(size: 11, weight: .semibold))
            }
            .foregroundStyle(palette.ink2Color)
            .frame(minHeight: 28)
            .tapReach()
        }
        // Tappable offline, where the save says why it can't rather than the row going dead.
        .disabled(setting.isSaving)
        .accessibilityLabel("Others\u{2019} highlights")
        .accessibilityValue(setting.value.label)
        .accessibilityIdentifier("others-highlights")
    }
}

extension View {
    /// Keeps `setting` and the account's "Others' highlights" in step, saving a change made here.
    func savesOthersHighlights(_ setting: Binding<AccountSetting<OthersHighlights>>) -> some View {
        modifier(OthersHighlightsSaving(setting: setting))
    }
}

private struct OthersHighlightsSaving: ViewModifier {
    @Binding var setting: AccountSetting<OthersHighlights>

    @Environment(AppState.self) private var app

    func body(content: Content) -> some View {
        content
            .onAppear { setting.seed(app.user?.othersHighlights ?? .everyone) }
            .onChange(of: app.user?.othersHighlights) { _, next in setting.serverChanged(to: next) }
            .onChange(of: setting.value) { previous, next in
                app.save($setting, from: previous, to: next, write: AuthService.setOthersHighlights) {
                    $0.othersHighlightsSetting = next
                }
            }
    }
}
