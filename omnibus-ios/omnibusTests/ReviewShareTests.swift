//  ReviewShareTests.swift
//  Sharing a review by link: the wire shape the server answers with, when the
//  card offers the link button, where the sheet stands, and what it says when
//  no link can be made.

import Foundation
import Testing

@testable import omnibus

private func review(stars: Double? = nil, body: String? = nil, notes: String? = nil) -> Review {
    Review(
        bookUUID: "11111111-2222-3333-4444-555555555555", stars: stars, bodyMd: body,
        bodyHtml: nil, notesMd: notes, notesHtml: nil, spoiler: false,
        ratedAt: nil, createdAt: 100, updatedAt: 100
    )
}

private func decode(_ json: String) throws -> ReviewShare {
    try JSONDecoder().decode(ReviewShare.self, from: Data(json.utf8))
}

private let available = ReviewShare(available: true, blockedBy: nil, url: nil)
private let disabled = ReviewShare(available: false, blockedBy: .disabled, url: nil)

@Suite("Review share wire")
struct ReviewShareWireTests {
    @Test("a shared review decodes with its link and no block")
    func sharedReviewDecodesWithLink() throws {
        let share = try decode(
            #"{"available": true, "blocked_by": null, "url": "https://books.example/share/reviews/abc"}"#
        )
        #expect(share == ReviewShare(
            available: true, blockedBy: nil, url: "https://books.example/share/reviews/abc"
        ))
    }

    @Test("a server with no public URL says so")
    func missingPublicURLDecodesAsItsBlock() throws {
        let share = try decode(#"{"available": false, "blocked_by": "no_public_url", "url": null}"#)
        #expect(share.blockedBy == .noPublicURL)
        #expect(share.url == nil)
    }

    @Test("a reason this build doesn't know reads as links being off")
    func unknownBlockDecodesAsDisabled() throws {
        let share = try decode(#"{"available": false, "blocked_by": "maintenance"}"#)
        #expect(share.blockedBy == .disabled)
    }
}

@Suite("Review share button")
struct ReviewShareButtonTests {
    @Test("stars or text make a review shareable; notes alone, a blank or none don't",
          arguments: [
              (review(stars: 4), true),
              (review(body: "Loved it"), true),
              (review(notes: "Only for me"), false),
              (review(body: "   "), false),
          ])
    func shareableNeedsStarsOrText(_ mine: Review, _ expected: Bool) {
        #expect(ReviewSharing.isShareable(mine) == expected)
    }

    @Test("an unknown or missing review has nothing to share")
    func missingReviewIsNotShareable() {
        #expect(!ReviewSharing.isShareable(nil))
    }

    @Test("a reader gets the button only where a link can be made")
    func readerSeesButtonOnlyWhenAvailable() {
        let mine = review(stars: 5)
        #expect(ReviewSharing.offersShare(review: mine, isAdmin: false, share: available))
        #expect(!ReviewSharing.offersShare(review: mine, isAdmin: false, share: disabled))
        #expect(!ReviewSharing.offersShare(review: mine, isAdmin: false, share: nil))
    }

    @Test("an admin keeps the button while links are unavailable, to learn why")
    func adminSeesButtonWhileUnavailable() {
        #expect(ReviewSharing.offersShare(review: review(stars: 3), isAdmin: true, share: disabled))
        #expect(ReviewSharing.offersShare(review: review(stars: 3), isAdmin: true, share: nil))
    }

    @Test("nobody gets the button for a review with nothing to share")
    func noButtonWithoutStarsOrText() {
        #expect(!ReviewSharing.offersShare(review: review(notes: "x"), isAdmin: true, share: available))
    }
}

@Suite("Review share sheet")
struct ReviewShareSheetTests {
    @Test("the sheet loads until an answer or a failure arrives")
    func phaseLoadsThenFails() {
        #expect(ReviewSharePhase.resolve(nil, failure: nil) == .loading)
        #expect(ReviewSharePhase.resolve(nil, failure: "No") == .failed("No"))
    }

    @Test("an answer outranks an earlier failure")
    func answerOutranksFailure() {
        #expect(ReviewSharePhase.resolve(available, failure: "No") == .unshared)
    }

    @Test("unavailable links carry their reason; available ones show the link or the way to make it")
    func phaseFollowsTheAnswer() {
        #expect(ReviewSharePhase.resolve(disabled, failure: nil) == .unavailable(.disabled))
        let shared = ReviewShare(available: true, blockedBy: nil, url: "https://x.example/s/1")
        #expect(ReviewSharePhase.resolve(shared, failure: nil) == .shared("https://x.example/s/1"))
    }

    @Test("each block names its setting, and only an admin is told where it lives")
    func blockedNoteNamesTheSetting() {
        let off = ReviewSharing.blockedNote(.disabled, isAdmin: true)
        #expect(off.contains("turned off"))
        #expect(off.contains("Administration \u{203A} Sharing"))
        #expect(ReviewSharing.blockedNote(nil, isAdmin: true) == off)

        let noURL = ReviewSharing.blockedNote(.noPublicURL, isAdmin: true)
        #expect(noURL.contains("Server settings \u{203A} Connections and public URL"))
        #expect(!ReviewSharing.blockedNote(.noPublicURL, isAdmin: false).contains("Server settings"))
        #expect(ReviewSharing.blockedNote(.disabled, isAdmin: false).hasSuffix("An admin can turn them on in Administration \u{203A} Sharing."))
    }

    @Test("a read that couldn't reach the server asks for a connection")
    func readFailureTellsOfflineFromFailed() {
        #expect(ReviewSharing.readFailure(APIError.offline).contains("needs a connection"))
        #expect(
            ReviewSharing.readFailure(APIError.http(status: 500, message: "boom"))
                == "Couldn\u{2019}t check whether your review can be shared."
        )
    }

    @Test("the share sheet titles the link after the book")
    func subjectNamesTheBook() {
        #expect(ReviewSharing.subject(title: "Piranesi") == "My review of Piranesi")
    }
}
