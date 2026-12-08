//  PublicServerURLView.swift
//  Admin Public server URL, pushed from Server settings' Links group: the
//  address every link that leaves the app is built on — a notification's link
//  and a shared review's — with the field that saves or clears it.
//
//  Live configuration, never queued (rule 08): every write is disabled while offline.

import SwiftUI

struct PublicServerURLView: View {
    @Environment(AppState.self) private var app
    @Environment(\.palette) private var palette

    @State private var model = PublicURLModel()
    private var connectivity = Connectivity.shared

    // Explicit: the private stored properties would make the memberwise init private.
    init() {}

    private var isOnline: Bool { connectivity.isOnline }

    var body: some View {
        Group {
            if app.user?.isAdmin == false {
                EmptyStateView(
                    icon: "globe", title: "Admins only",
                    message: "Only an admin can change the server\u{2019}s public URL."
                )
            } else if let status = model.status {
                content(status)
            } else if let failure = model.failure {
                ErrorStateView(message: failure) { Task { await model.load(fallback: app.publicURL) } }
            } else {
                LoadingView()
            }
        }
        .background(ScreenBackground())
        .navigationTitle("Public server URL")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            model.onAnswer = { app.publicURL = $0 }
            await model.load(fallback: app.publicURL)
        }
    }

    private func content(_ status: PublicURLStatus) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Spacing.md) {
                Text(NotificationsFlow.publicURLExplainer)
                    .font(.ui(13))
                    .foregroundStyle(palette.ink2Color)
                    .fixedSize(horizontal: false, vertical: true)

                Plate {
                    PlateField(
                        label: "Public URL",
                        text: Bindable(model).text,
                        isFirst: true,
                        keyboard: .URL,
                        identifier: "publicURL.field",
                        // A URL in effect that isn't saved here is shown, not offered for editing.
                        placeholder: status.source == .settings
                            ? "https://books.example.com" : status.url ?? "https://books.example.com",
                        capitalization: .never
                    )
                }

                actions(status)

                if !isOnline {
                    Text("You\u{2019}re offline. The public URL needs a connection to the server.")
                        .font(.ui(13))
                        .foregroundStyle(palette.ink3Color)
                }
            }
            .screenPadding()
            .padding(.top, Spacing.md)
            .padding(.bottom, 40)
        }
        .scrollIndicators(.hidden)
        .scrollDismissesKeyboard(.interactively)
        .refreshTask { await model.load() }
    }

    private func actions(_ status: PublicURLStatus) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: Spacing.md) {
            Text(model.error ?? NotificationsFlow.sourceLine(status))
                .font(.ui(12))
                .foregroundStyle(model.error == nil ? (status.url == nil ? palette.warnColor : palette.ink3Color) : palette.badColor)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier(model.error == nil ? "publicURL.source" : "publicURL.error")

            Spacer(minLength: 0)

            if status.source == .settings {
                let clearOff = !isOnline || model.isSaving
                Button("Clear") { Task { await model.clear() } }
                    .font(.ui(13.5, weight: .medium))
                    .foregroundStyle(palette.ink2Color)
                    .opacity(clearOff ? 0.45 : 1)
                    .disabled(clearOff)
                    .accessibilityIdentifier("publicURL.clear")
            }

            let saveOff = !model.isEdited || !isOnline || model.isSaving
            Button(model.saved ? "Saved" : "Save") {
                Task {
                    await model.save()
                    model.error == nil ? Haptics.success() : Haptics.warning()
                }
            }
            .font(.ui(13.5, weight: .semibold))
            .foregroundStyle(model.saved ? palette.okColor : palette.accentColor)
            // A text button keeps its colour when disabled; "Saved" is a state, not an idle button.
            .opacity(saveOff && !model.saved ? 0.45 : 1)
            .disabled(model.saved || saveOff)
            .contentTransition(.numericText())
            .animation(Motion.snap, value: model.saved)
            .accessibilityIdentifier("publicURL.save")
        }
    }
}
