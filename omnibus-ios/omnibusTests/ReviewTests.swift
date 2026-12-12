//  ReviewTests.swift
//  Reviews on the book detail: the wire shapes, the merge-patch body the card
//  and composer send, the optimistic replica patch a queued write shows, and
//  the block's own decisions — the spoiler rule, the grouping of other
//  readers, and the household summary's bars.

import Foundation
import SwiftUI
import Testing

@testable import omnibus

// MARK: - Fixtures

private let uuid = "11111111-2222-3333-4444-555555555555"

private func review(
    stars: Double? = nil, body: String? = nil, notes: String? = nil, spoiler: Bool = false,
    at clock: Int64 = 100
) -> Review {
    Review(
        bookUUID: uuid, stars: stars, bodyMd: body, bodyHtml: body.map { "<p>\($0)</p>" },
        notesMd: notes, notesHtml: notes.map { "<p>\($0)</p>" }, spoiler: spoiler,
        ratedAt: stars == nil ? nil : clock, createdAt: clock, updatedAt: clock
    )
}

private func other(
    _ id: Int64, stars: Double? = nil, body: String? = nil, spoiler: Bool = false
) -> AttributedReview {
    AttributedReview(
        userId: id, username: "reader \(id)", stars: stars, bodyMd: body,
        bodyHtml: body.map { "<p>\($0)</p>" }, spoiler: spoiler, ratedAt: nil,
        createdAt: 100, updatedAt: 100
    )
}

/// The patch as the server will read it: a JSON object, key order aside.
private func wire(_ patch: ReviewPatch) throws -> [String: Any] {
    let data = try JSONEncoder().encode(patch)
    return try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
}

// MARK: - Wire shapes

@Suite("Review wire shapes")
struct ReviewCodecTests {
    @Test("a book's reviews decode, notes on yours and the summary's ten buckets")
    func bookReviewsDecode() throws {
        let buckets = (1...10).map { #"{"half_stars":\#($0),"readers":\#($0 == 9 ? 2 : 0)}"# }
            .joined(separator: ",")
        let json = """
            {"mine":{"book_uuid":"\(uuid)","stars":4.5,"body_md":"Loved it","body_html":"<p>Loved it</p>",
              "notes_md":"reread ch 3","notes_html":"<p>reread ch 3</p>","spoiler":true,
              "rated_at":1700000000,"created_at":1700000000,"updated_at":1700000001,
              "rated_at_iso":"2023-11-14T22:13:20Z"},
             "others":[{"user_id":2,"username":"Bea","has_avatar":true,"stars":4.5,
              "body_md":null,"body_html":null,"spoiler":false,"rated_at":1700000000,
              "created_at":1700000000,"updated_at":1700000000}],
             "summary":{"average_stars":4.5,"ratings":2,"buckets":[\(buckets)]}}
            """
        let decoded = try JSONDecoder().decode(BookReviews.self, from: Data(json.utf8))
        #expect(decoded.mine?.stars == 4.5)
        #expect(decoded.mine?.notesMd == "reread ch 3")
        #expect(decoded.mine?.spoiler == true)
        #expect(decoded.others.first?.hasAvatar == true)
        #expect(decoded.others.first?.hasText == false)
        #expect(decoded.summary?.buckets.count == 10)
        #expect(decoded.summary?.buckets[8].readers == 2)
    }

    @Test("a book nobody has reviewed decodes with no review and no summary")
    func emptyBookReviewsDecode() throws {
        let json = #"{"mine":null,"others":[],"summary":null}"#
        let decoded = try JSONDecoder().decode(BookReviews.self, from: Data(json.utf8))
        #expect(decoded == .empty)
    }
}

// MARK: - The patch body

@Suite("Review patch encoding")
struct ReviewPatchEncodingTests {
    @Test("an untouched field is left out of the body entirely")
    func unchangedFieldsAreOmitted() throws {
        let body = try wire(ReviewPatch(stars: .set(4)))
        #expect(Set(body.keys) == ["stars"])
        #expect((body["stars"] as? NSNumber)?.doubleValue == 4)
    }

    @Test("a cleared field is sent as an explicit null")
    func clearedFieldsAreNull() throws {
        let body = try wire(ReviewPatch(stars: .cleared, notesMd: .cleared))
        #expect(Set(body.keys) == ["stars", "notes_md"])
        #expect(body["stars"] is NSNull)
        #expect(body["notes_md"] is NSNull)
    }

    @Test("text and the spoiler flag go under the server's names")
    func textAndSpoilerKeys() throws {
        let body = try wire(ReviewPatch(bodyMd: .set("Loved it"), spoiler: true))
        #expect(body["body_md"] as? String == "Loved it")
        #expect((body["spoiler"] as? NSNumber).map { CFGetTypeID($0) == CFBooleanGetTypeID() } == true)
        #expect(body["spoiler"] as? Bool == true)
    }

    @Test("an empty patch is an empty object and says so")
    func emptyPatch() throws {
        #expect(try wire(ReviewPatch()).isEmpty)
        #expect(ReviewPatch().isEmpty)
        #expect(!ReviewPatch(spoiler: false).isEmpty)
    }
}

@Suite("Composer edits")
struct ReviewComposerEditTests {
    @Test("only the fields the composer changed are sent")
    func onlyChangedFields() {
        let original = review(stars: 4, body: "Good", notes: "mine")
        let patch = ReviewPatch.edits(from: original, body: "Great", notes: "mine", spoiler: false)
        #expect(patch == ReviewPatch(bodyMd: .set("Great")))
    }

    @Test("emptying a field clears it rather than storing blank text")
    func emptiedFieldClears() {
        let original = review(body: "Good", notes: "mine")
        let patch = ReviewPatch.edits(from: original, body: "  \n", notes: "", spoiler: false)
        #expect(patch == ReviewPatch(bodyMd: .cleared, notesMd: .cleared))
    }

    @Test("a first review sends its text, its notes and a raised spoiler flag")
    func firstReview() {
        let patch = ReviewPatch.edits(from: nil, body: "Twist!", notes: "n", spoiler: true)
        #expect(patch == ReviewPatch(bodyMd: .set("Twist!"), notesMd: .set("n"), spoiler: true))
    }

    @Test("the spoiler flag is sent only when it moved, and moving it alone is a change")
    func spoilerOnlyWhenChanged() {
        let original = review(body: "x", spoiler: true)
        #expect(ReviewPatch.edits(from: original, body: "x", notes: "", spoiler: true).isEmpty)
        #expect(
            ReviewPatch.edits(from: original, body: "x", notes: "", spoiler: false)
                == ReviewPatch(spoiler: false)
        )
    }
}

// MARK: - Optimistic replica patch

@Suite("Optimistic review patch")
struct ReviewOptimisticTests {
    @Test("new stars land and move both the rating clock and the public clock")
    func starsMoveTheClocks() throws {
        let next = try #require(review(stars: 3, body: "ok").applying(.stars(4.5), now: 200))
        #expect(next.stars == 4.5)
        #expect(next.ratedAt == 200)
        #expect(next.updatedAt == 200)
        #expect(next.bodyMd == "ok")
    }

    @Test("clearing the stars keeps the text and notes")
    func clearingStarsKeepsText() throws {
        let next = try #require(
            review(stars: 3, body: "ok", notes: "n").applying(.stars(0), now: 200)
        )
        #expect(next.stars == nil)
        #expect(next.ratedAt == nil)
        #expect(next.bodyMd == "ok")
        #expect(next.notesMd == "n")
    }

    @Test("edited text shows its Markdown until the server renders it")
    func editedTextDropsStaleHTML() throws {
        let next = try #require(
            review(body: "old").applying(ReviewPatch(bodyMd: .set("**new**")), now: 200)
        )
        #expect(next.bodyMd == "**new**")
        #expect(next.bodyHtml == nil)
    }

    @Test("an edit to the private notes alone moves no public clock")
    func notesOnlyEditIsPrivate() throws {
        let next = try #require(
            review(stars: 4, notes: "a").applying(ReviewPatch(notesMd: .set("b")), now: 200)
        )
        #expect(next.notesMd == "b")
        #expect(next.notesHtml == nil)
        #expect(next.updatedAt == 100)
    }

    @Test("raising the spoiler flag lands and moves the public clock")
    func spoilerFlagIsPublic() throws {
        let next = try #require(review(body: "x").applying(ReviewPatch(spoiler: true), now: 200))
        #expect(next.spoiler)
        #expect(next.updatedAt == 200)
        #expect(next.bodyMd == "x")
    }

    @Test("a patch that empties the review deletes it, as the server does")
    func emptiedReviewIsGone() {
        let only = review(stars: 4)
        #expect(only.applying(.stars(0), now: 200) == nil)
        let text = review(body: "x")
        #expect(text.applying(ReviewPatch(bodyMd: .set("   ")), now: 200) == nil)
    }

    @Test("the first write creates your review and leaves everyone else alone")
    func firstWriteCreatesTheReview() throws {
        let page = BookReviews(
            mine: nil, others: [other(2, stars: 5)],
            summary: ReviewSummary(averageStars: 4.5, ratings: 2, buckets: [])
        )
        let next = page.applying(.stars(2), uuid: uuid, now: 300)
        let mine = try #require(next.mine)
        #expect(mine.bookUUID == uuid)
        #expect(mine.stars == 2)
        #expect(mine.createdAt == 300)
        #expect(next.others == page.others)
        // The summary is the server's arithmetic, refetched once the write lands.
        #expect(next.summary == page.summary)
    }
}

// MARK: - The tab's decisions

@Suite("Reviews tab")
struct DetailReviewsTests {
    @Test("a spoiler review stays collapsed until the viewer has finished a read")
    func spoilerCollapsesUntilFinished() {
        #expect(DetailReviews.hidesText(spoiler: true, hasFinishedRead: false))
        #expect(!DetailReviews.hidesText(spoiler: true, hasFinishedRead: true))
        #expect(!DetailReviews.hidesText(spoiler: false, hasFinishedRead: false))
    }

    @Test("spoilers stay open while rereading, and shut after only a DNF")
    func spoilersFollowAFinishedReadNotTheStatus() {
        let rereading = ReadStatusRecord(
            bookUUID: "b", status: .reading, readingStatus: .rereading, updatedAt: 0,
            hasFinishedRead: true
        )
        let dnf = ReadStatusRecord(
            bookUUID: "b", status: .reading, readingStatus: .dnf, updatedAt: 0, hasFinishedRead: false
        )
        #expect(!DetailReviews.hidesText(spoiler: true, hasFinishedRead: rereading.finishedBefore))
        #expect(DetailReviews.hidesText(spoiler: true, hasFinishedRead: dnf.finishedBefore))
    }

    @Test("an excerpt veils spoilers and resolves Markdown")
    func excerptIsSafe() {
        let md = "# Verdict\n\nThe **ending** — ||she lives|| — got me."
        #expect(DetailReviews.excerpt(md) == [
            .text("Verdict"), .text("\n"),
            .text("The ending — "), .veiled("lorem ips"), .text(" — got me."),
        ])
    }

    @Test("Read more is offered exactly when the set text runs past the collapsed height")
    func readMoreWhenTruncated() {
        #expect(!DetailReviews.isTruncated(fullHeight: 0))
        #expect(!DetailReviews.isTruncated(fullHeight: DetailReviews.collapsedTextHeight))
        #expect(DetailReviews.isTruncated(fullHeight: DetailReviews.collapsedTextHeight + 20))
    }

    @Test("an image-only review has no text to set, and one with words does")
    func imageOnlyReviewHasNoText() {
        #expect(!DetailReviews.hasVisibleText("![](/api/journals/images/a.png)"))
        #expect(DetailReviews.hasVisibleText("Look: ![](/api/journals/images/a.png) the map"))
        #expect(DetailReviews.excerpt("![](/x.png)\nwords") == [.text("words")])
    }

    @Test("the stage takes the server's summary when there is one")
    func headlineFromSummary() {
        let summary = ReviewSummary(averageStars: 4.333, ratings: 3, buckets: [])
        let page = BookReviews(mine: nil, others: [], summary: summary)
        let headline = DetailReviews.headline(page)
        #expect(headline?.count == 3)
        #expect(headline?.rounded == 4.5)
        #expect(DetailReviews.headlineSpoken(headline, state: .ready(nil)) == "Average rating 4.3 of 5, from 3 reviews")
    }

    @Test("below the server's threshold the stage means what the page already lists")
    func headlineFromTheList() {
        let page = BookReviews(
            mine: review(stars: 4), others: [other(1, stars: 5), other(2, body: "no stars")],
            summary: nil
        )
        let headline = DetailReviews.headline(page)
        #expect(headline == ReviewHeadline(average: 4.5, count: 2))
        #expect(DetailReviews.headlineSpoken(headline, state: .ready(nil)) == "Average rating 4.5 of 5, from 2 reviews")
        // One rating is a review, not reviews.
        let lone = DetailReviews.headline(BookReviews(mine: review(stars: 4.5), others: [], summary: nil))
        #expect(DetailReviews.headlineSpoken(lone, state: .ready(nil)) == "Average rating 4.5 of 5, from 1 review")
    }

    @Test("the stage says when nobody has rated, and when it doesn't know yet")
    func headlineStates() {
        #expect(DetailReviews.headline(nil) == nil)
        #expect(DetailReviews.headline(.empty) == nil)
        #expect(DetailReviews.headlineSpoken(nil, state: .ready(nil)) == "No reviews yet")
        #expect(DetailReviews.headlineSpoken(nil, state: .loading) == "Checking reviews…")
        #expect(DetailReviews.headlineSpoken(nil, state: .unavailable(.offline)) == "Reviews need a connection")
        #expect(DetailReviews.headlineSpoken(nil, state: .unavailable(.failed)) == "Couldn't load reviews")
    }

    @Test("the note under your stars says whether you have rated")
    func starsNote() {
        #expect(DetailReviews.starsNote(nil) == "Not rated yet")
        #expect(DetailReviews.starsNote(0) == "Not rated yet")
        #expect(DetailReviews.starsNote(4.5) == "You rated it 4.5")
    }

    @Test("your card is unwritten until there is text or notes")
    func compactUnwritten() {
        #expect(DetailReviews.compactState(nil) == .unwritten)
        #expect(DetailReviews.compactState(review(stars: 4)) == .unwritten)
        #expect(DetailReviews.compactState(review(stars: 4, body: " \n ")) == .unwritten)
    }

    @Test("text makes a preview whether or not there are notes")
    func compactPreview() {
        #expect(DetailReviews.compactState(review(body: "Loved it")) == .preview)
        #expect(DetailReviews.compactState(review(stars: 4, body: "Loved it", notes: "reread ch 3")) == .preview)
    }

    @Test("notes alone make a notes-only card")
    func compactNotesOnly() {
        #expect(DetailReviews.compactState(review(notes: "reread ch 3")) == .notesOnly)
        #expect(DetailReviews.compactState(review(stars: 4, body: " ", notes: "reread ch 3")) == .notesOnly)
    }

    @Test("Read your review is offered for notes or text past five lines")
    func readYourReview() {
        let fiveLines = DetailReviews.collapsedTextHeight
        #expect(DetailReviews.expandsPreview(hasNotes: true, fullHeight: 0))
        #expect(DetailReviews.expandsPreview(hasNotes: false, fullHeight: fiveLines + 20))
        #expect(!DetailReviews.expandsPreview(hasNotes: false, fullHeight: fiveLines))
        #expect(!DetailReviews.expandsPreview(hasNotes: false, fullHeight: 0))
    }
}

// MARK: - An unknown review

@Suite("Unknown review")
struct UnknownReviewTests {
    @Test("no read yet is loading, a settled read with nothing is unavailable, an answer is ready")
    func cardStateResolves() {
        #expect(ReviewCardState.resolve(nil, failure: nil) == .loading)
        #expect(ReviewCardState.resolve(nil, failure: .offline) == .unavailable(.offline))
        #expect(ReviewCardState.resolve(nil, failure: .failed) == .unavailable(.failed))
        // An answer wins over a stale failure flag, and "no review" is known.
        #expect(ReviewCardState.resolve(.empty, failure: .offline) == .ready(nil))
        let mine = review(stars: 4)
        let page = BookReviews(mine: mine, others: [], summary: nil)
        #expect(ReviewCardState.resolve(page, failure: nil) == .ready(mine))
    }

    @Test("only a known review is writable")
    func onlyKnownIsInteractive() {
        #expect(!ReviewCardState.loading.isInteractive)
        #expect(!ReviewCardState.unavailable(.offline).isInteractive)
        #expect(ReviewCardState.ready(nil).isInteractive)
        #expect(ReviewCardState.loading.review == nil)
    }

    @Test("the composer opens only on a known review, seeded from it")
    func composerNeedsAKnownBaseline() throws {
        #expect(ReviewComposerTarget.make(for: .loading) == nil)
        #expect(ReviewComposerTarget.make(for: .unavailable(.failed)) == nil)
        let blank = try #require(ReviewComposerTarget.make(for: .ready(nil)))
        #expect(blank.original == nil)
        let mine = review(body: "kept")
        let seeded = try #require(ReviewComposerTarget.make(for: .ready(mine)))
        #expect(seeded.original == mine)
    }

    @Test("a read that answered, or was only cancelled, leaves no failure behind")
    func classifyLeavesNothingWithoutAFailure() {
        #expect(ReviewsReadFailure.classify(APIError.offline, answered: true, cancelled: false) == nil)
        #expect(ReviewsReadFailure.classify(APIError.offline, answered: false, cancelled: true) == nil)
        #expect(ReviewsReadFailure.classify(CancellationError(), answered: false, cancelled: false) == nil)
        // Finished with no answer and no error: the stream was torn down.
        #expect(ReviewsReadFailure.classify(nil, answered: false, cancelled: false) == nil)
    }

    @Test("no connection reads as offline; anything else the server did reads as failed")
    func classifySeparatesOfflineFromFailed() {
        #expect(ReviewsReadFailure.classify(APIError.offline, answered: false, cancelled: false) == .offline)
        #expect(
            ReviewsReadFailure.classify(APIError.transport("reset"), answered: false, cancelled: false)
                == .offline
        )
        #expect(
            ReviewsReadFailure.classify(
                APIError.http(status: 500, message: ""), answered: false, cancelled: false
            ) == .failed
        )
        #expect(ReviewsReadFailure.classify(APIError.unauthorized, answered: false, cancelled: false) == .failed)
        #expect(
            ReviewsReadFailure.classify(APIError.decoding("x"), answered: false, cancelled: false) == .failed
        )
    }

    @Test("coming back online rereads only a review that is still unknown")
    func rereadOnReconnect() {
        #expect(DetailReviews.rereadsOnReconnect(wasOnline: false, isOnline: true, known: false))
        #expect(!DetailReviews.rereadsOnReconnect(wasOnline: false, isOnline: true, known: true))
        #expect(!DetailReviews.rereadsOnReconnect(wasOnline: true, isOnline: false, known: false))
        #expect(!DetailReviews.rereadsOnReconnect(wasOnline: true, isOnline: true, known: false))
    }

    @MainActor
    @Test("the page writes nothing against an unknown review")
    func modelRefusesWritesWhileUnknown() async {
        let model = BookDetailModel()
        await model.patchReview(ReviewPatch(bodyMd: .set("typed")), uuid: uuid)
        #expect(model.reviews == nil)
        await model.deleteReview(uuid: uuid)
        #expect(model.reviews == nil)
    }
}

// MARK: - The sheet's draft

@Suite("Review draft")
struct ReviewDraftTests {
    @Test("stars set in the sheet go with the text, in one patch")
    func starsJoinThePatch() {
        var draft = ReviewDraft(review(body: "old"))
        draft.stars = 4.5
        draft.body = "new"
        #expect(draft.patch == ReviewPatch(stars: .set(4.5), bodyMd: .set("new")))
        #expect(draft.touched == [.stars, .body])
    }

    @Test("clearing the stars clears them, and stars left alone send nothing")
    func starsClearOrStay() {
        var draft = ReviewDraft(review(stars: 4))
        #expect(draft.patch.isEmpty)
        draft.stars = 0
        #expect(draft.patch == ReviewPatch(stars: .cleared))
        // A first review with no stars has nothing to clear.
        #expect(ReviewDraft(nil).patch.isEmpty)
    }

    @Test("stars you didn't touch follow a fresher review; stars you did are kept and named")
    func starsRebase() {
        var untouched = ReviewDraft(review(stars: 3))
        #expect(untouched.rebase(onto: review(stars: 5)).isEmpty)
        #expect(untouched.stars == 5)
        #expect(untouched.patch.isEmpty)

        var touched = ReviewDraft(review(stars: 3))
        touched.stars = 4
        #expect(touched.rebase(onto: review(stars: 5)) == [.stars])
        #expect(touched.stars == 4)
        #expect(touched.patch == ReviewPatch(stars: .set(4)))
    }

    @Test("a field you haven't touched follows a fresher review, and Save sends nothing for it")
    func untouchedFieldsFollow() {
        var draft = ReviewDraft(review(body: "replica", notes: "n"))
        let conflicts = draft.rebase(onto: review(body: "fresh", notes: "n", spoiler: true))
        #expect(conflicts.isEmpty)
        #expect(draft.body == "fresh")
        #expect(draft.spoiler)
        #expect(draft.patch.isEmpty)
    }

    @Test("a field you typed in is kept, and diffed against the fresher review")
    func typedFieldIsKept() {
        var draft = ReviewDraft(review(body: "old", notes: "n"))
        draft.body = "mine"
        // Only the notes moved underneath: no conflict over the text.
        let conflicts = draft.rebase(onto: review(body: "old", notes: "moved"))
        #expect(conflicts.isEmpty)
        #expect(draft.body == "mine")
        #expect(draft.notes == "moved")
        #expect(draft.patch == ReviewPatch(bodyMd: .set("mine")))
    }

    @Test("a field you typed in that also changed elsewhere is kept and reported")
    func typedFieldThatMovedConflicts() {
        var draft = ReviewDraft(review(body: "old"))
        draft.body = "mine"
        let conflicts = draft.rebase(onto: review(body: "theirs"))
        #expect(conflicts == [.body])
        #expect(draft.body == "mine")
        #expect(draft.patch == ReviewPatch(bodyMd: .set("mine")))
    }

    @Test("edited text keeps the spoiler flag it was written under, and a moved flag is named")
    func editedTextKeepsItsFlag() {
        var draft = ReviewDraft(review(body: "old", spoiler: true))
        draft.body = "mine"
        let conflicts = draft.rebase(onto: review(body: "theirs", spoiler: false))
        #expect(conflicts == [.body, .spoiler])
        #expect(draft.spoiler)
        // Sent explicitly: the server's flag would otherwise publish this
        // text as spoiler-free.
        #expect(draft.patch == ReviewPatch(bodyMd: .set("mine"), spoiler: true))
    }

    @Test("a flag moved under edited text is named even when the text itself didn't move")
    func flagMovedUnderEditedText() {
        var draft = ReviewDraft(review(body: "old", spoiler: false))
        draft.body = "mine"
        let conflicts = draft.rebase(onto: review(body: "old", spoiler: true))
        #expect(conflicts == [.spoiler])
        #expect(!draft.spoiler)
        #expect(draft.patch == ReviewPatch(bodyMd: .set("mine"), spoiler: false))
    }

    @Test("clearing your text lets the flag follow, and claims no spoiler conflict")
    func clearedTextReleasesTheFlag() {
        var draft = ReviewDraft(review(body: "old", spoiler: true))
        draft.body = ""
        let conflicts = draft.rebase(onto: review(body: "old", spoiler: false))
        #expect(conflicts.isEmpty)
        #expect(!draft.spoiler)
        #expect(draft.patch == ReviewPatch(bodyMd: .cleared))
    }

    @Test("blank text over no text is no edit, so a fresher review fills it and nothing is cleared")
    func blankOverNothingIsUntouched() {
        var draft = ReviewDraft(nil)
        draft.body = "   "
        draft.notes = "\n"
        #expect(draft.touched.isEmpty)
        let conflicts = draft.rebase(onto: review(body: "theirs", notes: "their notes"))
        #expect(conflicts.isEmpty)
        #expect(draft.body == "theirs")
        #expect(draft.notes == "their notes")
        #expect(draft.patch.isEmpty)
    }

    @Test("the conflict note names what changed, or is absent")
    func conflictNote() {
        #expect(DetailReviews.conflictNote([]) == nil)
        #expect(
            DetailReviews.conflictNote([.body])
                == "Your review text changed elsewhere while this was open. Save keeps yours."
        )
        #expect(
            DetailReviews.conflictNote([.spoiler, .body, .notes])
                == "Your review text, private notes and spoiler flag changed elsewhere while this was open. Save keeps yours."
        )
    }
}

// MARK: - How review writes queue

@Suite("Review outbox ops")
struct ReviewOutboxOpTests {
    @Test("a review patch absorbs the book's pre-review rating op")
    func patchAbsorbsLegacy() {
        let op = ReviewOutbox.patch(uuid: uuid)
        #expect(op.kind == OpKind.review(uuid))
        #expect(op.path == "/api/reviews/\(uuid)")
        #expect(op.method == "PATCH")
        #expect(op.legacyStars == OpKind.rating(uuid))
    }

    @Test("a review delete supersedes the book's pre-review rating op")
    func deleteSupersedesLegacy() {
        let op = ReviewOutbox.delete(uuid: uuid)
        #expect(op.kind == OpKind.review(uuid))
        #expect(op.method == "DELETE")
        #expect(op.superseding == [OpKind.rating(uuid)])
        #expect(op.legacyStars == nil)
    }
}

// MARK: - The page read

/// Counts a fake fetch's calls.
private actor CallCount {
    private(set) var count = 0
    func next() -> Int {
        count += 1
        return count
    }
}

/// `.serialized`: these read and write the shared replica, under keys of
/// their own.
@Suite("Review page read", .serialized)
struct ReviewPageReadTests {
    private func stars(_ value: Double, for uuid: String) -> BookReviews {
        BookReviews(
            mine: Review(
                bookUUID: uuid, stars: value, bodyMd: nil, bodyHtml: nil, notesMd: nil,
                notesHtml: nil, spoiler: false, ratedAt: 1, createdAt: 1, updatedAt: 1
            ),
            others: [], summary: nil
        )
    }

    @Test("a page read overtaken by a landed tap shows the tap, then asks the server again")
    func overtakenPageReadShowsTheTapThenAsksAgain() async throws {
        await OfflineStore.shared.open()
        let uuid = "overtaken-read-\(UUID().uuidString)"
        let key = CacheKey.reviews(uuid)
        await Cache.write(key, stars(2, for: uuid))

        let calls = CallCount()
        let stale = stars(2, for: uuid)
        let landed = stars(5, for: uuid)
        let reads = UserDataService.reviewsReads(uuid: uuid) {
            guard await calls.next() == 1 else { return landed }
            // The tap, made while the first request was out.
            await UserDataService.mutateLocalReviews(uuid) {
                $0 = $0.applying(.stars(5), uuid: uuid, now: 2)
            }
            return stale
        }
        var shown: [Double?] = []
        for try await read in reads { shown.append(read.value.mine?.stars) }

        let stored: BookReviews? = await Cache.read(key)
        await OfflineStore.shared.cacheDelete(key)
        // Replica, the tap, then the server's answer — never the old stars again.
        #expect(await calls.count == 2)
        #expect(shown == [2, 5, 5])
        #expect(stored == landed)
    }
}

// MARK: - The sheet's wording and marks

@Suite("Review sheet")
struct ReviewSheetTests {
    @Test("a touch maps to the half star under it, never less than half a star")
    func starsFromATouch() {
        #expect(ReviewWords.stars(at: 0, width: 270) == 0.5)
        #expect(ReviewWords.stars(at: 27, width: 270) == 0.5)
        #expect(ReviewWords.stars(at: 28, width: 270) == 1)
        #expect(ReviewWords.stars(at: 135, width: 270) == 2.5)
        #expect(ReviewWords.stars(at: 400, width: 270) == 5)
        #expect(ReviewWords.stars(at: 10, width: 0) == 0.5)
    }

    @Test("the bubble stands over the star, or over its filled half")
    func bubble() {
        #expect(ReviewWords.bubblePosition(1) == 0.1)
        #expect(ReviewWords.bubblePosition(5) == 0.9)
        #expect(abs(ReviewWords.bubblePosition(3.5) - 0.65) < 0.001)
    }

    @Test("a mark wraps the selection and keeps it selected")
    func markWrapsTheSelection() {
        let text = "a fine book"
        let start = text.index(text.startIndex, offsetBy: 2)
        let end = text.index(start, offsetBy: 4)
        let result = ReviewMarkup.wrap(text, selection: start..<end, marker: "**")
        #expect(result.text == "a **fine** book")
        #expect(result.text[result.selection] == "fine")
    }

    @Test("a mark with nothing selected sets a pair with the caret inside")
    func markWithACaret() {
        let text = "ab"
        let caret = text.index(after: text.startIndex)
        let result = ReviewMarkup.wrap(text, selection: caret..<caret, marker: "||")
        #expect(result.text == "a||||b")
        #expect(result.selection.isEmpty)
        #expect(result.text.distance(from: result.text.startIndex, to: result.selection.lowerBound) == 3)
    }

    @Test("a mark with no selection known goes on the end")
    func markWithNoSelection() {
        let result = ReviewMarkup.wrap("ab", selection: nil, marker: "*")
        #expect(result.text == "ab**")
        #expect(result.text.distance(from: result.text.startIndex, to: result.selection.lowerBound) == 3)
    }

    @Test("a quote goes above what is written, line by line")
    func quoting() {
        #expect(ReviewMarkup.quoted("A line", above: "Mine") == "> A line\n\nMine")
        #expect(ReviewMarkup.quoted("One\nTwo", above: "") == "> One\n> Two\n\n")
    }
}

@Suite("Star pop")
struct StarPopTests {
    /// Where a fast drag catches a pop when it starts the next one.
    private let midFlight = StarPop(scale: 1.2, turn: -5.5, lift: -7)

    private func expectStaysAStar(isPopping: Bool, wave: Bool, delay: Double) {
        let timeline = KeyframeTimeline(initialValue: midFlight) {
            StarPop.keyframes(isPopping: isPopping, wave: wave, delay: delay)
        }
        for step in 0...400 {
            let pop = timeline.value(progress: Double(step) / 400)
            #expect(pop.scale >= 0.99 && pop.scale <= 1.23)
            #expect(pop.turn >= -6.5 && pop.turn <= 0.5)
            #expect(pop.lift >= -9.5 && pop.lift <= 0.5)
        }
    }

    @Test("a pop restarted mid-flight stays the size of a star")
    func restartedPopStaysBounded() {
        expectStaysAStar(isPopping: true, wave: false, delay: 0)
    }

    @Test("the row's wave restarted mid-flight stays the size of a star")
    func restartedWaveStaysBounded() {
        expectStaysAStar(isPopping: true, wave: true, delay: 0.22)
    }
}
