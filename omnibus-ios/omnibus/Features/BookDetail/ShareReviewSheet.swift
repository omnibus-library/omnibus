//  ShareReviewSheet.swift
//  The Share sheet of your review, opened by the link tool beside the pencil:
//  it makes a link anyone can open to read your stars and text, shows the link
//  with Copy and the share sheet, and stops it. Where the server isn't handing
//  links out it says which setting is missing, and takes an admin to it.
//
//  Sized to what it holds, so a short state isn't a half-empty sheet.

import SwiftUI

struct ShareReviewSheet: View {
    let model: ReviewShareModel
    /// The book's title, for the share sheet's subject.
    let title: String
    /// Whether your review is marked as giving away the story.
    let spoiler: Bool

    @Environment(AppState.self) private var app
    @Environment(\.palette) private var palette
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openDestination) private var openDestination
    @State private var height: CGFloat = 300
    @State private var copied = false
    /// Counts Copy taps, so each tap restarts the one timer that clears "Copied".
    @State private var copies = 0
    private var connectivity = Connectivity.shared

    init(model: ReviewShareModel, title: String, spoiler: Bool) {
        self.model = model
        self.title = title
        self.spoiler = spoiler
    }

    private var isAdmin: Bool { app.user?.isAdmin == true }
    private var isOnline: Bool { connectivity.isOnline }

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            heading
            content
            if let error = model.error {
                Text(error)
                    .font(.monoUI(12))
                    .foregroundStyle(palette.badColor)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("review-share-error")
            }
            if !isOnline {
                Text(ReviewShareCopy.offline)
                    .font(.ui(13))
                    .foregroundStyle(palette.ink3Color)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(.horizontal, 22)
        .padding(.top, 24)
        .padding(.bottom, 20)
        .frame(maxWidth: .infinity, alignment: .topLeading)
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        .frame(maxHeight: .infinity, alignment: .top)
        .presentationDetents([.height(height)])
        .presentationDragIndicator(.visible)
        .presentationBackground(palette.bg1Color)
        .animation(Motion.snap, value: model.share)
        .animation(Motion.snap, value: model.stopped)
        // Read on every opening: the link may have been stopped, links turned
        // off, or the public URL changed since. What's known stays up meanwhile.
        .task { await model.load() }
        // "Copied" spoke of the old link, not the one now shown.
        .onChange(of: model.share?.url) { copied = false }
        .task(id: copies) {
            guard copies > 0 else { return }
            do {
                try await Task.sleep(for: .seconds(1.5))
                copied = false
            } catch {}
        }
    }

    private var heading: some View {
        HStack(alignment: .firstTextBaseline) {
            Text("Share your review")
                .font(.display(28, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
                .accessibilityAddTraits(.isHeader)
            Spacer()
            Button { dismiss() } label: {
                Image(systemName: "xmark")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(palette.ink2Color)
                    .frame(width: 32, height: 32)
                    .background(Circle().fill(palette.bg2Color))
            }
            .accessibilityLabel("Close")
        }
    }

    @ViewBuilder
    private var content: some View {
        if let share = model.share {
            if !share.available {
                unavailable(share.blockedBy)
            } else if let url = share.url.flatMap(URL.init(string:)) {
                shared(url)
            } else {
                create
            }
        } else if model.loadFailed {
            copy(ReviewShareCopy.loadFailed)
            Button("Try again") { Task { await model.load() } }
                .buttonStyle(EmptyStateActionStyle())
                .disabled(model.isLoading)
                .accessibilityIdentifier("review-share-retry")
        } else {
            HStack(spacing: 10) {
                ProgressView()
                Text("Checking your review\u{2019}s link")
                    .font(.ui(14))
                    .foregroundStyle(palette.ink3Color)
            }
            .frame(maxWidth: .infinity, minHeight: 80)
            .accessibilityIdentifier("review-share-loading")
        }
    }

    private func copy(_ text: String) -> some View {
        Text(text)
            .font(.ui(15))
            .foregroundStyle(palette.ink2Color)
            .fixedSize(horizontal: false, vertical: true)
    }

    /// Links are off or have nowhere to point; an admin is taken to the fix.
    @ViewBuilder
    private func unavailable(_ block: ReviewShareBlock?) -> some View {
        copy(ReviewShareCopy.unavailable(block, isAdmin: isAdmin))
            .accessibilityIdentifier("review-share-unavailable")
        if isAdmin {
            let fix = ReviewShareCopy.fix(block)
            Button(fix.label) {
                dismiss()
                openDestination(fix.destination)
            }
            .buttonStyle(BookFilledStyle())
            .accessibilityIdentifier("review-share-settings")
        }
    }

    @ViewBuilder
    private var create: some View {
        if model.stopped {
            Text(ReviewShareCopy.stopped)
                .font(.ui(14))
                .foregroundStyle(palette.ink1Color)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("review-share-stopped")
        }
        copy(ReviewShareCopy.create)
        if spoiler { copy(ReviewShareCopy.spoiler) }
        Button {
            Task { await model.create() ? Haptics.success() : Haptics.warning() }
        } label: {
            if model.isCreating {
                ProgressView().tint(palette.accentInk.color)
            } else {
                Label("Create link", systemImage: "link")
            }
        }
        .buttonStyle(BookFilledStyle())
        .disabled(model.isBusy || !isOnline)
        .accessibilityIdentifier("review-share-create")
    }

    @ViewBuilder
    private func shared(_ url: URL) -> some View {
        copy(ReviewShareCopy.made)
        VStack(alignment: .leading, spacing: 6) {
            Text("LINK")
                .font(.monoUI(10.5))
                .tracking(1.4)
                .foregroundStyle(palette.ink3Color)
            Text(url.absoluteString)
                .font(.ui(13.5))
                .foregroundStyle(palette.ink0Color)
                .lineLimit(1)
                .truncationMode(.middle)
                .padding(.horizontal, 12)
                .padding(.vertical, 11)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: 8, style: .continuous).fill(palette.bg2Color))
                .textSelection(.enabled)
                .accessibilityIdentifier("review-share-url")
        }
        HStack(spacing: 10) {
            Button {
                UIPasteboard.general.url = url
                Haptics.success()
                copied = true
                copies += 1
            } label: {
                Label(copied ? "Copied" : "Copy link", systemImage: copied ? "checkmark" : "doc.on.doc")
                    .contentTransition(.symbolEffect(.replace))
            }
            .buttonStyle(BookFilledStyle())
            .accessibilityIdentifier("review-share-copy")
            ShareLink(item: url, subject: Text("My review of \(title)")) {
                Label("Share\u{2026}", systemImage: "square.and.arrow.up")
            }
            .buttonStyle(BookFilledStyle(prominent: false))
            .accessibilityIdentifier("review-share-sheet")
        }
        Button {
            Task { await model.stop() ? Haptics.tap() : Haptics.warning() }
        } label: {
            if model.isStopping {
                ProgressView()
            } else {
                Text("Stop sharing")
            }
        }
        .font(.ui(15, weight: .medium))
        .foregroundStyle(palette.badColor)
        .frame(maxWidth: .infinity, minHeight: 36)
        .disabled(model.isBusy || !isOnline)
        .accessibilityIdentifier("review-share-stop")
    }
}

/// The filled button in the book's own colour, as the book page's primary action wears it.
private struct BookFilledStyle: ButtonStyle {
    @Environment(\.palette) private var palette
    @Environment(\.isEnabled) private var isEnabled
    var prominent = true

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.ui(15.5, weight: .semibold))
            .foregroundStyle(prominent ? palette.accentInk.color : palette.ink0Color)
            .frame(maxWidth: .infinity)
            .padding(.vertical, 13)
            .background(
                RoundedRectangle(cornerRadius: Radius.md, style: .continuous)
                    .fill(prominent ? palette.bookText : palette.bg2Color)
            )
            .opacity(isEnabled ? 1 : 0.45)
            .scaleEffect(configuration.isPressed ? 0.97 : 1)
    }
}
