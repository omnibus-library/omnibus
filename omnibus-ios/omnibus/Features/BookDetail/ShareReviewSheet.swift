//  ShareReviewSheet.swift
//  Sharing your review by link: the card's link button, and the sheet it
//  opens to make the link, send it through the share sheet or copy it, and
//  stop it. Where the server isn't handing links out, the sheet says which
//  setting is missing and, for an admin, where it lives.
//
//  The page a link opens is the server's: your stars and text under your
//  name, never your private notes. Every action here is a command, so none
//  of it queues offline.

import SwiftUI

// MARK: - Pure derivations

/// Where the sheet stands, from what it has read.
enum ReviewSharePhase: Equatable {
    case loading
    case failed(String)
    case unavailable(ReviewShareBlock?)
    case unshared
    case shared(String)

    static func resolve(_ share: ReviewShare?, failure: String?) -> ReviewSharePhase {
        guard let share else { return failure.map(ReviewSharePhase.failed) ?? .loading }
        guard share.available else { return .unavailable(share.blockedBy) }
        guard let url = share.url?.nilIfBlank else { return .unshared }
        return .shared(url)
    }
}

/// Copy and decisions behind sharing a review, kept off the views so the
/// unit suite can pin them.
enum ReviewSharing {
    /// Whether your review holds what a link shows: stars or text. Notes
    /// alone have nothing to share.
    static func isShareable(_ review: Review?) -> Bool {
        guard let review else { return false }
        return review.stars != nil || review.bodyMd?.nilIfBlank != nil
    }

    /// Whether the card offers Share. A reader gets it only where a link can
    /// be made; an admin keeps it either way, since the sheet names the
    /// setting that is missing.
    static func offersShare(review: Review?, isAdmin: Bool, share: ReviewShare?) -> Bool {
        isShareable(review) && (isAdmin || share?.available == true)
    }

    static let explainer =
        "Make a link anyone can open, without an account, to read your stars and review, with your name and the book\u{2019}s title and cover. Your private notes stay private."

    static let spoilerNote =
        "Your review is marked as giving away the story, so the page keeps it hidden until the reader chooses to see it."

    static let sharedNote =
        "Anyone with this link can read your stars and review, with your name and the book. Your private notes stay private."

    static let stoppedNote = "Sharing stopped. The old link no longer opens your review."

    /// Why there is no link to make, and for an admin, where to fix that.
    static func blockedNote(_ block: ReviewShareBlock?, isAdmin: Bool) -> String {
        switch block ?? .disabled {
        case .disabled:
            "Review links are turned off on this server. "
                + (isAdmin
                    ? "Turn them on in Administration \u{203A} Sharing, in Omnibus on the web."
                    : "An admin can turn them on in Administration \u{203A} Sharing.")
        case .noPublicURL:
            "Review links are built on this server\u{2019}s public address, and it doesn\u{2019}t have one yet. "
                + (isAdmin
                    ? "Set it in Server settings \u{203A} Connections and public URL."
                    : "An admin sets it in the server\u{2019}s settings.")
        }
    }

    /// The sheet's note when it couldn't learn whether the review can be shared.
    static func readFailure(_ error: Error) -> String {
        (error as? APIError)?.isRecoverableOffline == true
            ? "Sharing needs a connection. Try again once you\u{2019}re back online."
            : "Couldn\u{2019}t check whether your review can be shared."
    }

    /// What the share sheet titles the link, where the app it goes to uses one.
    static func subject(title: String) -> String { "My review of \(title)" }
}

// MARK: - The sheet

/// Makes your review's link, sends or copies it, and stops it.
struct ShareReviewSheet: View {
    let book: Book
    /// Whether your review is marked as giving away the story.
    let spoiler: Bool
    /// Hands every answer back, so the card's button follows the server.
    var onChange: (ReviewShare) -> Void

    private enum Busy { case creating, stopping }

    @Environment(\.palette) private var palette
    @Environment(\.dismiss) private var dismiss
    @Environment(AppState.self) private var app

    @State private var share: ReviewShare?
    @State private var readFailure: String?
    @State private var busy: Busy?
    @State private var error: String?
    @State private var stopped = false
    @State private var copied = false
    @State private var copyReset: Task<Void, Never>?

    private var phase: ReviewSharePhase { .resolve(share, failure: readFailure) }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            BookSheetHeader(title: "Share your review", closes: busy == nil) { dismiss() }

            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    content
                    if let error {
                        Text(error)
                            .font(.ui(14))
                            .foregroundStyle(palette.dangerText)
                            .fixedSize(horizontal: false, vertical: true)
                            .accessibilityIdentifier("review-share-error")
                    }
                }
                .padding(.horizontal, 16)
                .padding(.top, 6)
                .padding(.bottom, 28)
            }
            .scrollIndicators(.hidden)
        }
        .bookSheet([.medium, .large])
        .interactiveDismissDisabled(busy != nil)
        .task { await read() }
        .onDisappear { copyReset?.cancel() }
    }

    @ViewBuilder
    private var content: some View {
        switch phase {
        case .loading:
            HStack {
                Spacer()
                ProgressView().tint(palette.ink2Color)
                Spacer()
            }
            .padding(.vertical, 24)
            .accessibilityLabel("Checking your review\u{2019}s link")
            .accessibilityIdentifier("review-share-loading")
        case .failed(let note):
            copy(note)
            Button("Try again") {
                Haptics.tap()
                readFailure = nil
                Task { await read() }
            }
            .buttonStyle(QuietPillStyle())
            .accessibilityIdentifier("review-share-retry")
        case .unavailable(let block):
            copy(ReviewSharing.blockedNote(block, isAdmin: app.user?.isAdmin == true))
                .accessibilityIdentifier("review-share-unavailable")
        case .unshared:
            unshared
        case .shared(let url):
            shared(url)
        }
    }

    private func copy(_ text: String) -> some View {
        Text(text)
            .font(.ui(16))
            .foregroundStyle(palette.ink1Color)
            .fixedSize(horizontal: false, vertical: true)
    }

    // MARK: - Not shared yet

    @ViewBuilder
    private var unshared: some View {
        if stopped {
            copy(ReviewSharing.stoppedNote)
                .accessibilityIdentifier("review-share-stopped")
        }
        copy(ReviewSharing.explainer)
        if spoiler { copy(ReviewSharing.spoilerNote) }
        Button {
            Haptics.tap()
            create()
        } label: {
            Text(busy == .creating ? "Creating\u{2026}" : "Create link")
        }
        .buttonStyle(BarCTAStyle())
        .disabled(busy != nil)
        .padding(.top, 4)
        .accessibilityIdentifier("review-share-create")
    }

    // MARK: - Shared

    @ViewBuilder
    private func shared(_ url: String) -> some View {
        copy(ReviewSharing.sharedNote)

        Text(url)
            .font(.monoUI(14))
            .foregroundStyle(palette.ink0Color)
            .lineLimit(2)
            .truncationMode(.middle)
            .textSelection(.enabled)
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: Radius.md, style: .continuous)
                    .fill(palette.bg0Color)
            )
            .overlay(
                RoundedRectangle(cornerRadius: Radius.md, style: .continuous)
                    .strokeBorder(palette.ink0Color.opacity(0.14), lineWidth: 1)
            )
            .accessibilityLabel("Link")
            .accessibilityValue(url)
            .accessibilityIdentifier("review-share-url")

        HStack(spacing: 10) {
            shareLink(url)
                .buttonStyle(BarCTAStyle())
                .accessibilityIdentifier("review-share-sheet")
            Button {
                copyLink(url)
            } label: {
                Text(copied ? "Copied" : "Copy link")
            }
            .buttonStyle(QuietPillStyle(fills: true))
            .accessibilityIdentifier("review-share-copy")
        }
        .padding(.top, 4)

        Button(role: .destructive) {
            Haptics.tap()
            stop()
        } label: {
            Text(busy == .stopping ? "Stopping\u{2026}" : "Stop sharing")
                .font(.ui(16, weight: .semibold))
                .foregroundStyle(palette.dangerText)
                .frame(maxWidth: .infinity, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(busy != nil)
        .accessibilityIdentifier("review-share-stop")
    }

    /// The system share sheet, carrying a URL where the link parses as one so
    /// the receiving app can preview it.
    @ViewBuilder
    private func shareLink(_ url: String) -> some View {
        let subject = Text(ReviewSharing.subject(title: book.displayTitle))
        if let link = URL(string: url) {
            ShareLink(item: link, subject: subject) { Text("Share\u{2026}") }
        } else {
            ShareLink(item: url, subject: subject) { Text("Share\u{2026}") }
        }
    }

    // MARK: - Actions

    private func read() async {
        do {
            let fresh = try await ReviewShareService.read(uuid: book.uuid)
            readFailure = nil
            share = fresh
            onChange(fresh)
        } catch {
            guard !isCancellation(error) else { return }
            readFailure = ReviewSharing.readFailure(error)
        }
    }

    private func create() {
        guard busy == nil else { return }
        busy = .creating
        error = nil
        Task {
            do {
                let link = try await ReviewShareService.share(uuid: book.uuid)
                busy = nil
                stopped = false
                share = link
                onChange(link)
                Haptics.success()
            } catch {
                busy = nil
                guard !isCancellation(error) else { return }
                self.error = Self.message(error)
                Haptics.warning()
            }
        }
    }

    private func stop() {
        guard busy == nil, let current = share else { return }
        busy = .stopping
        error = nil
        Task {
            do {
                try await ReviewShareService.stop(uuid: book.uuid)
                busy = nil
                var cleared = current
                cleared.url = nil
                stopped = true
                share = cleared
                onChange(cleared)
                Haptics.success()
            } catch {
                busy = nil
                guard !isCancellation(error) else { return }
                self.error = Self.message(error)
                Haptics.warning()
            }
        }
    }

    private func copyLink(_ url: String) {
        if let link = URL(string: url) {
            UIPasteboard.general.url = link
        } else {
            UIPasteboard.general.string = url
        }
        Haptics.success()
        copied = true
        copyReset?.cancel()
        copyReset = Task {
            try? await Task.sleep(for: .seconds(1.5))
            guard !Task.isCancelled else { return }
            copied = false
        }
    }

    private static func message(_ error: Error) -> String {
        (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
    }
}
