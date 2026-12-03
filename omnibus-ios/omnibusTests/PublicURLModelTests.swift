//  PublicURLModelTests.swift
//  The Public server URL screen against a hand-written fake of its API: what
//  a load fills the field with, and how a save and a clear land and fail.

import Foundation
import Testing

@testable import omnibus

private let noneStatus = PublicURLStatus(url: nil, source: .none)

private func fakePublicURLAPI(
    read: @escaping @Sendable () async throws -> PublicURLStatus = { noneStatus },
    save: @escaping @Sendable (String?) async throws -> PublicURLStatus = { _ in throw FakeFailure() }
) -> PublicURLAPI {
    PublicURLAPI(read: read, save: save)
}

@MainActor
private func loadedModel(_ status: PublicURLStatus = noneStatus, api: PublicURLAPI? = nil) async -> PublicURLModel {
    let model = PublicURLModel(api: api ?? fakePublicURLAPI(read: { status }))
    await model.load()
    return model
}

@MainActor
struct PublicURLModelTests {
    @Test func aSavedURLFillsTheField() async {
        let model = await loadedModel(PublicURLStatus(url: "https://b.example", source: .settings))
        #expect(model.text == "https://b.example")
        #expect(!model.isEdited)
        #expect(model.failure == nil)
    }

    @Test func anEnvironmentURLDoesNotFillTheField() async {
        let model = await loadedModel(PublicURLStatus(url: "https://env.example", source: .env))
        #expect(model.text.isEmpty)
        #expect(model.status?.source == .env)
    }

    @Test func aFailedFirstLoadShowsTheFailure() async {
        let model = PublicURLModel(api: fakePublicURLAPI(read: { throw FakeFailure() }))
        await model.load()
        #expect(model.status == nil)
        #expect(model.failure == "boom")
    }

    @Test func aRefreshDoesNotOverwriteWhatIsBeingTyped() async {
        let model = await loadedModel(PublicURLStatus(url: "https://a.example", source: .settings))
        model.text = "https://typing"
        await model.load()
        #expect(model.text == "https://typing")
    }

    @Test func aRefusedURLShowsTheServersReasonAndKeepsWhatWasTyped() async {
        let model = await loadedModel(api: fakePublicURLAPI(save: { _ in
            throw APIError.http(status: 422, message: "public url must start with http:// or https://")
        }))
        model.text = "ftp://books"
        await model.save()
        #expect(model.error == "public url must start with http:// or https://")
        #expect(model.text == "ftp://books")
        #expect(!model.saved)
        #expect(model.status == noneStatus)

        model.text = "https://books"
        #expect(model.error == nil)
    }

    @Test func aSavedURLTakesTheServersNormalisedValue() async {
        let sent = Sent<String?>()
        let model = await loadedModel(api: fakePublicURLAPI(save: { url in
            await sent.record(url)
            return PublicURLStatus(url: "https://books.example", source: .settings)
        }))
        model.text = "  https://books.example/  "
        await model.save()
        #expect(await sent.values == ["https://books.example/"])
        #expect(model.text == "https://books.example")
        #expect(model.saved)
        #expect(!model.isEdited)

        model.text = "https://other"
        #expect(!model.saved)
    }

    @Test func clearingSendsNilAndEmptiesTheField() async {
        let sent = Sent<String?>()
        let model = await loadedModel(
            PublicURLStatus(url: "https://b.example", source: .settings),
            api: fakePublicURLAPI(
                read: { PublicURLStatus(url: "https://b.example", source: .settings) },
                save: { url in
                    await sent.record(url)
                    return noneStatus
                }
            )
        )
        await model.clear()
        #expect(await sent.values == [nil])
        #expect(model.text.isEmpty)
        #expect(model.status?.source == PublicURLSource.none)
    }

    @Test func aForbiddenSaveSaysOnlyAnAdminMay() async {
        let model = await loadedModel(api: fakePublicURLAPI(save: { _ in
            throw APIError.http(status: 403, message: "")
        }))
        model.text = "https://books"
        await model.save()
        #expect(model.error == "Only an admin can change the public server URL.")
    }

    @Test func aLandedSaveHandsItsAnswerOnAndAFailedOneDoesNot() async {
        let answer = PublicURLStatus(url: "https://books.example", source: .settings)
        let calls = CallCounter()
        let model = await loadedModel(api: fakePublicURLAPI(save: { _ in
            if await calls.next() == 1 { throw FakeFailure() }
            return answer
        }))
        var handed: [PublicURLStatus] = []
        model.onAnswer = { handed.append($0) }
        model.text = "https://books.example"
        await model.save()
        #expect(handed.isEmpty)
        await model.save()
        #expect(handed == [answer])
    }

    @Test func aLandedReadHandsItsAnswerOnAndAFailedOneDoesNot() async {
        let answer = PublicURLStatus(url: "https://b.example", source: .settings)
        let calls = CallCounter()
        let model = PublicURLModel(api: fakePublicURLAPI(read: {
            if await calls.next() == 1 { throw FakeFailure() }
            return answer
        }))
        var handed: [PublicURLStatus] = []
        model.onAnswer = { handed.append($0) }
        await model.load()
        #expect(handed.isEmpty)
        await model.load()
        #expect(handed == [answer])
    }

    @Test func aFailedFirstLoadShowsTheLastKnownURLInsteadOfTheFailure() async {
        let known = PublicURLStatus(url: "https://b.example", source: .settings)
        let model = PublicURLModel(api: fakePublicURLAPI(read: { throw FakeFailure() }))
        var handed: [PublicURLStatus] = []
        model.onAnswer = { handed.append($0) }
        await model.load(fallback: known)
        #expect(model.status == known)
        #expect(model.text == "https://b.example")
        #expect(!model.isEdited)
        #expect(model.failure == nil)
        #expect(handed.isEmpty)
    }

    @Test func aServerRefusalOnTheFirstLoadShowsWhyEvenWithALastKnownURL() async {
        let known = PublicURLStatus(url: "https://b.example", source: .settings)
        let model = PublicURLModel(api: fakePublicURLAPI(read: { throw APIError.http(status: 403, message: "") }))
        await model.load(fallback: known)
        #expect(model.status == nil)
        #expect(model.failure == "Only an admin can change the public server URL.")
    }

    @Test func aFailedClearAfterALandedSaveDropsTheSavedTick() async {
        let calls = CallCounter()
        let model = await loadedModel(api: fakePublicURLAPI(save: { _ in
            if await calls.next() == 2 { throw FakeFailure() }
            return PublicURLStatus(url: "https://books.example", source: .settings)
        }))
        model.text = "https://books.example"
        await model.save()
        #expect(model.saved)
        await model.clear()
        #expect(model.error == "boom")
        #expect(!model.saved)
    }

    @Test func aSaveAfterAFailedOneClearsTheError() async {
        let calls = CallCounter()
        let model = await loadedModel(api: fakePublicURLAPI(save: { _ in
            if await calls.next() == 1 { throw FakeFailure() }
            return PublicURLStatus(url: "https://books.example", source: .settings)
        }))
        model.text = "https://books.example"
        await model.save()
        #expect(model.error == "boom")
        await model.save()
        #expect(model.error == nil)
        #expect(model.saved)
    }

    @Test func aServerWithoutTheRouteSaysUpdatingItAddsIt() async {
        let model = PublicURLModel(api: fakePublicURLAPI(read: { throw APIError.http(status: 404, message: "") }))
        await model.load()
        #expect(model.failure
            == "The public server URL isn\u{2019}t available on this server. Updating the server adds it.")
    }

    @Test func notificationsNameTheAddressTheirLinksOpenAt() {
        #expect(NotificationsFlow.linksNote(PublicURLStatus(url: "https://b.example", source: .settings))
            == "A notification\u{2019}s link opens the request at https://b.example.")
        #expect(NotificationsFlow.linksNote(noneStatus).hasPrefix("No public server URL is set."))
    }
}
