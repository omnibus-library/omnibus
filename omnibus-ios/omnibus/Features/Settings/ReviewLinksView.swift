//  ReviewLinksView.swift
//  Admin Review links, pushed from Server settings' Links group: the switch
//  that lets readers share their reviews by link, the public URL links are
//  built on (or the warning that there is none), and every review shared so
//  far, each with a confirmed Stop.
//
//  Live configuration, never queued (rule 08): every write is disabled while offline.

import SwiftUI

struct ReviewLinksView: View {
    @Environment(AppState.self) private var app
    @Environment(\.palette) private var palette

    @State private var model = ReviewLinksModel()
    @State private var confirmStop: SharedReviewListing?
    private var connectivity = Connectivity.shared

    // Explicit: the private stored properties would make the memberwise init private.
    init() {}

    private var isOnline: Bool { connectivity.isOnline }

    var body: some View {
        Group {
            if app.user?.isAdmin == false {
                EmptyStateView(
                    icon: "link", title: "Admins only",
                    message: "Only an admin can change whether reviews are shared by link."
                )
            } else if model.isLoaded {
                content
            } else if let failure = model.failure {
                ErrorStateView(message: failure) { Task { await model.load() } }
            } else {
                LoadingView()
            }
        }
        .background(ScreenBackground())
        .navigationTitle("Review links")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            // The URL's own screen may have saved since; a failed read keeps that answer.
            if let known = app.publicURL { model.adopt(known) }
            await model.load()
        }
    }

    private var content: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Spacing.md) {
                Text(ReviewLinksCopy.explainer)
                    .font(.ui(13))
                    .foregroundStyle(palette.ink2Color)
                    .fixedSize(horizontal: false, vertical: true)

                toggle
                urlNote
                sharedList
                    .padding(.top, Spacing.sm)

                if !isOnline {
                    Text("You\u{2019}re offline. Review links need a connection to the server.")
                        .font(.ui(13))
                        .foregroundStyle(palette.ink3Color)
                }
            }
            .screenPadding()
            .padding(.top, Spacing.md)
            .padding(.bottom, 40)
        }
        .scrollIndicators(.hidden)
        .refreshTask { await model.load() }
    }

    private var toggle: some View {
        VStack(alignment: .leading, spacing: Spacing.sm) {
            Plate {
                Toggle(isOn: Binding(
                    get: { model.enabled == true },
                    set: { on in Task { await model.setEnabled(on) } }
                )) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Allow review links")
                            .font(.ui(15))
                            .foregroundStyle(palette.ink0Color)
                        Text(model.enabled == true ? ReviewLinksCopy.on : ReviewLinksCopy.off)
                            .font(.ui(11.5))
                            .foregroundStyle(palette.ink3Color)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                }
                .tint(palette.accentColor)
                .disabled(!isOnline || model.isToggling)
                .padding(.horizontal, 14)
                .padding(.vertical, 12)
                .accessibilityIdentifier("reviewLinks.toggle")
            }
            if let error = model.toggleError {
                Text(error)
                    .font(.ui(12.5))
                    .foregroundStyle(palette.badColor)
                    .accessibilityIdentifier("reviewLinks.toggleError")
            }
        }
    }

    /// The address links are built on, or the warning that there is none.
    @ViewBuilder
    private var urlNote: some View {
        if let url = model.publicURL?.url {
            NavigationLink(value: Destination.publicServerURL) {
                let address = Text(verbatim: url).font(.monoUI(12)).foregroundColor(palette.ink0Color)
                let change = Text(". Change it").foregroundColor(palette.accentColor)
                Text("Built on \(address)\(change)")
                    .font(.ui(12.5))
                    .foregroundStyle(palette.ink3Color)
                    .multilineTextAlignment(.leading)
            }
            .accessibilityIdentifier("reviewLinks.url")
        } else {
            NavigationLink(value: Destination.publicServerURL) {
                VStack(alignment: .leading, spacing: 6) {
                    Label {
                        Text(ReviewLinksCopy.noURL)
                            .fixedSize(horizontal: false, vertical: true)
                    } icon: {
                        Image(systemName: "exclamationmark.triangle.fill")
                            .foregroundStyle(palette.warnColor)
                    }
                    .foregroundStyle(palette.ink0Color)
                    Text("Set the public server URL")
                        .font(.ui(13, weight: .medium))
                        .foregroundStyle(palette.accentColor)
                        .padding(.leading, 28)
                }
                .font(.ui(13))
                .multilineTextAlignment(.leading)
                .padding(Spacing.md)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: Radius.md, style: .continuous).fill(palette.warnColor.opacity(0.12)))
                .overlay(
                    RoundedRectangle(cornerRadius: Radius.md, style: .continuous)
                        .strokeBorder(palette.warnColor.opacity(0.45), lineWidth: 0.5)
                )
            }
            .buttonStyle(PressableStyle())
            .accessibilityIdentifier("reviewLinks.noURL")
        }
    }

    private var sharedList: some View {
        let shares = model.shares ?? []
        return VStack(alignment: .leading, spacing: Spacing.sm) {
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text("Shared reviews")
                    .font(.ui(15, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
                    .accessibilityAddTraits(.isHeader)
                if !shares.isEmpty {
                    Text("\(shares.count)")
                        .font(.monoUI(12))
                        .foregroundStyle(palette.ink2Color)
                        .accessibilityIdentifier("reviewLinks.count")
                }
            }

            if shares.isEmpty {
                Text(ReviewLinksCopy.empty)
                    .font(.ui(13))
                    .foregroundStyle(palette.ink3Color)
                    .accessibilityIdentifier("reviewLinks.empty")
            } else {
                VStack(spacing: 0) {
                    ForEach(Array(shares.enumerated()), id: \.element.id) { index, shared in
                        row(shared, isFirst: index == 0)
                    }
                    RecordRule()
                }
            }

            if let line = model.stopError ?? model.notice {
                Text(line)
                    .font(.ui(12.5))
                    .foregroundStyle(model.stopError == nil ? palette.okColor : palette.badColor)
                    .accessibilityIdentifier("reviewLinks.status")
            }
        }
        .confirmationDialog(
            "Stop sharing \(confirmStop.map(ReviewLinksCopy.describe) ?? "this review")?",
            isPresented: Binding(get: { confirmStop != nil }, set: { if !$0 { confirmStop = nil } }),
            titleVisibility: .visible,
            presenting: confirmStop
        ) { shared in
            Button("Stop sharing", role: .destructive) {
                Task { await model.stop(shared) ? Haptics.success() : Haptics.warning() }
            }
            Button("Cancel", role: .cancel) {}
        } message: { shared in
            Text(ReviewLinksCopy.stopBody(shared))
        }
        // The dialog's answers read in ink; the accent is too faint on a light ground.
        .tint(palette.ink0Color)
    }

    private func row(_ shared: SharedReviewListing, isFirst: Bool) -> some View {
        VStack(spacing: 0) {
            if !isFirst { Hairline() }
            HStack(alignment: .center, spacing: Spacing.md) {
                VStack(alignment: .leading, spacing: 3) {
                    NavigationLink(value: Destination.book(uuid: shared.bookUUID)) {
                        let title = Text(verbatim: ReviewLinksCopy.title(shared))
                            .font(.ui(15, weight: .semibold)).foregroundColor(palette.ink0Color)
                        let by = Text(" reviewed by ").font(.ui(15)).foregroundColor(palette.ink2Color)
                        let name = Text(verbatim: shared.username)
                            .font(.ui(15, weight: .semibold)).foregroundColor(palette.ink0Color)
                        Text("\(title)\(by)\(name)")
                            .multilineTextAlignment(.leading)
                    }
                    .buttonStyle(.plain)
                    if let url = shared.url {
                        Text(url.replacingOccurrences(of: "https://", with: "").replacingOccurrences(of: "http://", with: ""))
                            .font(.monoUI(11))
                            .foregroundStyle(palette.ink1Color)
                            .lineLimit(1)
                            .truncationMode(.middle)
                            .textSelection(.enabled)
                    } else {
                        Text(ReviewLinksCopy.closed)
                            .font(.ui(12))
                            .foregroundStyle(palette.ink3Color)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    Text("Shared \(Format.relative(unix: shared.sharedAt))")
                        .font(.ui(12))
                        .foregroundStyle(palette.ink3Color)
                }
                Spacer(minLength: 0)
                Button {
                    confirmStop = shared
                } label: {
                    if model.stopping == shared.reviewId {
                        ProgressView()
                    } else {
                        Text("Stop")
                    }
                }
                .font(.ui(14, weight: .medium))
                .foregroundStyle(palette.badColor)
                .disabled(!isOnline || model.stopping != nil)
                .accessibilityLabel("Stop sharing \(ReviewLinksCopy.describe(shared))")
                .accessibilityIdentifier("reviewLinks.stop.\(shared.reviewId)")
            }
            .padding(.vertical, 12)
        }
    }
}
