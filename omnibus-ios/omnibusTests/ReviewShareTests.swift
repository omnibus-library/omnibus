//  ReviewShareTests.swift
//  Review links against hand-written fakes: the wire types' decoding, your
//  review's Share sheet (when the tool shows, making and stopping a link, and
//  how a refusal reads), and the admin's Review links screen (the switch, the
//  list and its stop).

import Foundation
import Testing

@testable import omnibus

private let link = "https://books.example/share/reviews/abc"
private let open = ReviewShare(available: true, blockedBy: nil, url: nil)
private let made = ReviewShare(available: true, blockedBy: nil, url: link)

private func fakeShareAPI(
    status: @escaping @Sendable (String) async throws -> ReviewShare = { _ in open },
    share: @escaping @Sendable (String) async throws -> ReviewShare = { _ in made },
    stop: @escaping @Sendable (String) async throws -> Void = { _ in }
) -> ReviewShareAPI {
    ReviewShareAPI(status: status, share: share, stop: stop)
}

private func review(stars: Double? = nil, body: String? = nil, notes: String? = nil) -> Review {
    Review(
        bookUUID: "b1", stars: stars, bodyMd: body, bodyHtml: nil, notesMd: notes, notesHtml: nil,
        spoiler: false, ratedAt: nil, createdAt: 0, updatedAt: 0
    )
}

private func listing(_ id: Int64, url: String? = link) -> SharedReviewListing {
    SharedReviewListing(
        reviewId: id, userId: 2, username: "Clara", bookUUID: "b\(id)", bookTitle: "Middlemarch",
        sharedAt: 1_700_000_000, url: url
    )
}

private func fakeLinksAPI(
    enabled: Bool = true,
    url: String? = "https://books.example",
    shared: @escaping @Sendable () async throws -> [SharedReviewListing] = { [listing(1), listing(2)] },
    setLinks: @escaping @Sendable (Bool) async throws -> Void = { _ in },
    stop: @escaping @Sendable (Int64) async throws -> Void = { _ in }
) -> ReviewLinksAPI {
    ReviewLinksAPI(
        links: { ReviewLinksStatus(enabled: enabled) },
        setLinks: setLinks,
        publicURL: { PublicURLStatus(url: url, source: url == nil ? .none : .settings) },
        shared: shared,
        stop: stop
    )
}

struct ReviewShareCodecTests {
    @Test func aBlockedShareDecodesItsReason() throws {
        let json = Data(#"{"available":false,"blocked_by":"no_public_url","url":null}"#.utf8)
        let share = try JSONDecoder().decode(ReviewShare.self, from: json)
        #expect(share == ReviewShare(available: false, blockedBy: .noPublicURL, url: nil))
    }

    @Test func aReasonANewerServerNamesDecodesAsUnknown() throws {
        let json = Data(#"{"available":false,"blocked_by":"quota","url":null}"#.utf8)
        let share = try JSONDecoder().decode(ReviewShare.self, from: json)
        #expect(share.blockedBy == .unknown("quota"))
    }

    @Test func aSharedReviewListingDecodes() throws {
        let json = Data(#"""
        {"review_id":7,"user_id":2,"username":"Clara","book_uuid":"u1","book_title":null,
         "shared_at":1700000000,"shared_at_iso":"2023-11-14T22:13:20Z","url":null}
        """#.utf8)
        let shared = try JSONDecoder().decode(SharedReviewListing.self, from: json)
        #expect(shared.reviewId == 7)
        #expect(shared.bookTitle == nil)
        #expect(ReviewLinksCopy.title(shared) == "Untitled")
    }
}

@MainActor
struct ReviewShareModelTests {
    @Test func onlyStarsOrTextAreShareable() {
        #expect(DetailReviews.isShareable(.ready(review(stars: 4))))
        #expect(DetailReviews.isShareable(.ready(review(body: "Loved it"))))
        #expect(!DetailReviews.isShareable(.ready(review(notes: "Lend to Sam."))))
        #expect(!DetailReviews.isShareable(.ready(review(body: "  "))))
        #expect(!DetailReviews.isShareable(.ready(nil)))
        #expect(!DetailReviews.isShareable(.loading))
    }

    @Test func theToolShowsAnAdminEvenWhileLinksAreOff() async {
        let model = ReviewShareModel(uuid: "b1", api: fakeShareAPI(status: { _ in
            ReviewShare(available: false, blockedBy: .disabled, url: nil)
        }))
        await model.load()
        #expect(model.offersShare(isAdmin: true))
        #expect(!model.offersShare(isAdmin: false))
    }

    @Test func theToolShowsAReaderOnceLinksWork() async {
        let model = ReviewShareModel(uuid: "b1", api: fakeShareAPI())
        #expect(!model.offersShare(isAdmin: false))
        await model.load()
        #expect(model.offersShare(isAdmin: false))
    }

    @Test func creatingALinkShowsIt() async {
        let model = ReviewShareModel(uuid: "b1", api: fakeShareAPI())
        await model.load()
        #expect(await model.create())
        #expect(model.share?.url == link)
        #expect(!model.stopped)
    }

    @Test func stoppingALinkForgetsItAndSaysSo() async {
        let sent = Sent<String>()
        let model = ReviewShareModel(uuid: "b1", api: fakeShareAPI(
            status: { _ in made }, stop: { await sent.record($0) }
        ))
        await model.load()
        #expect(await model.stop())
        #expect(await sent.values == ["b1"])
        #expect(model.share?.url == nil)
        #expect(model.share?.available == true)
        #expect(model.stopped)

        #expect(await model.create())
        #expect(!model.stopped)
    }

    @Test func aRefusedCreateShowsTheServersSentenceAndKeepsTheSheet() async {
        let model = ReviewShareModel(uuid: "b1", api: fakeShareAPI(share: { _ in
            throw APIError.http(status: 409, message: "your review has no stars or text to share")
        }))
        await model.load()
        #expect(!(await model.create()))
        #expect(model.error == "your review has no stars or text to share")
        #expect(model.share == open)
    }

    @Test func aFailedFirstReadOffersARetry() async {
        let model = ReviewShareModel(uuid: "b1", api: fakeShareAPI(status: { _ in throw FakeFailure() }))
        await model.load()
        #expect(model.loadFailed)
        #expect(model.share == nil)
    }

    @Test func aReviewThatStopsBeingShareableForgetsItsLink() async {
        let model = ReviewShareModel(uuid: "b1", api: fakeShareAPI(status: { _ in made }))
        await model.load()
        model.reset()
        #expect(model.share == nil)
        #expect(!model.offersShare(isAdmin: false))
    }

    @Test func theUnavailableCopyPointsAnAdminAtTheMissingSetting() {
        #expect(ReviewShareCopy.unavailable(.disabled, isAdmin: true).hasSuffix("Server settings \u{203A} Review links."))
        #expect(ReviewShareCopy.unavailable(.noPublicURL, isAdmin: true).hasSuffix("Server settings \u{203A} Public server URL."))
        #expect(ReviewShareCopy.unavailable(.unknown("quota"), isAdmin: false).hasPrefix("Review links are turned off"))
        #expect(ReviewShareCopy.fix(.noPublicURL).destination == .publicServerURL)
        #expect(ReviewShareCopy.fix(.disabled).destination == .reviewLinks)
    }
}

@MainActor
struct ReviewLinksModelTests {
    @Test func loadShowsTheSwitchTheURLAndTheList() async {
        let model = ReviewLinksModel(api: fakeLinksAPI())
        await model.load()
        #expect(model.isLoaded)
        #expect(model.enabled == true)
        #expect(model.publicURL?.url == "https://books.example")
        #expect(model.shares?.count == 2)
    }

    @Test func aFailedFirstLoadShowsTheFailure() async {
        let model = ReviewLinksModel(api: fakeLinksAPI(shared: { throw FakeFailure() }))
        await model.load()
        #expect(!model.isLoaded)
        #expect(model.failure == "boom")
    }

    @Test func turningLinksOffRereadsTheList() async {
        let sent = Sent<Bool>()
        let calls = CallCounter()
        let model = ReviewLinksModel(api: fakeLinksAPI(
            shared: {
                await calls.next() == 1 ? [listing(1)] : [listing(1, url: nil)]
            },
            setLinks: { await sent.record($0) }
        ))
        await model.load()
        await model.setEnabled(false)
        #expect(await sent.values == [false])
        #expect(model.enabled == false)
        #expect(model.shares?.first?.url == nil)
    }

    @Test func aRefusedSwitchTurnsBackAndSaysWhy() async {
        let model = ReviewLinksModel(api: fakeLinksAPI(setLinks: { _ in
            throw APIError.http(status: 403, message: "")
        }))
        await model.load()
        await model.setEnabled(false)
        #expect(model.enabled == true)
        #expect(model.toggleError == "Only an admin can change review links.")
    }

    @Test func stoppingALinkTakesItOffTheList() async {
        let sent = Sent<Int64>()
        let model = ReviewLinksModel(api: fakeLinksAPI(stop: { await sent.record($0) }))
        await model.load()
        #expect(await model.stop(listing(1)))
        #expect(await sent.values == [1])
        #expect(model.shares?.map(\.reviewId) == [2])
        #expect(model.notice == "Stopped sharing Clara\u{2019}s review of Middlemarch.")
    }

    @Test func aLinkAlreadyGoneCountsAsStopped() async {
        let model = ReviewLinksModel(api: fakeLinksAPI(stop: { _ in
            throw APIError.http(status: 404, message: "")
        }))
        await model.load()
        #expect(await model.stop(listing(1)))
        #expect(model.shares?.map(\.reviewId) == [2])
    }

    @Test func aFailedStopKeepsTheRowAndSaysWhy() async {
        let model = ReviewLinksModel(api: fakeLinksAPI(stop: { _ in throw FakeFailure() }))
        await model.load()
        #expect(!(await model.stop(listing(1))))
        #expect(model.shares?.count == 2)
        #expect(model.stopError == "Couldn\u{2019}t stop sharing it: boom")
    }

    @Test func serverSettingsSummarisesTheSwitch() {
        #expect(ReviewLinksCopy.summary(enabled: false, count: 3) == "Off \u{00B7} readers can\u{2019}t share reviews")
        #expect(ReviewLinksCopy.summary(enabled: true, count: 0) == "On \u{00B7} no reviews shared")
        #expect(ReviewLinksCopy.summary(enabled: true, count: 1) == "On \u{00B7} 1 review shared")
        #expect(ReviewLinksCopy.summary(enabled: true, count: 2) == "On \u{00B7} 2 reviews shared")
    }
}
