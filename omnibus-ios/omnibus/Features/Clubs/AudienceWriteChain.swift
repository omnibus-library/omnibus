//  AudienceWriteChain.swift
//  "Who can see it" changes, sent one after another so quick ticks land in
//  the order they were made. A tick shows at once; this answers what a screen
//  may do once its write answers — whether a later tick was made since (then
//  that one settles what is shown), and, for the reader, which has no list to
//  read back, what the server last stored for each highlight.
//
//  A screen that does read its list back keeps its ticks as drafts over it,
//  and clears them only after a reload no tick was made during: a fetch can
//  answer before a later write lands, and adopting it would undo that tick.

import Foundation
import Observation

@MainActor
final class AudienceWriteChain {
    private var tail: Task<Void, Never>?
    /// Bumped by every write queued.
    private(set) var generation = 0

    /// Run `write` once every earlier write has answered; true when none was queued after it.
    func send(_ write: @escaping @MainActor () async -> Void) async -> Bool {
        generation += 1
        let mark = generation
        let previous = tail
        let task = Task { @MainActor in
            await previous?.value
            await write()
        }
        tail = task
        await task.value
        return generation == mark
    }

    /// Whether no write was queued since `generation` read `mark`.
    func isCurrent(_ mark: Int) -> Bool { generation == mark }
}

/// Each highlight's audience as the server last stored it, while writes to it are in flight.
@MainActor
final class StoredAudiences<Value> {
    private let chain = AudienceWriteChain()
    private var stored: [Int64: Value] = [:]
    private var inFlight: [Int64: Int] = [:]

    /// Send `target` for highlight `id`; `shown` is what it showed before this tick. Once nothing
    /// for `id` is left in flight, answers what the server last stored for it; nil until then.
    func change(
        _ id: Int64, from shown: Value, to target: Value,
        send: @escaping @MainActor () async throws -> Void,
        failed: @escaping @MainActor (Error) -> Void
    ) async -> Value? {
        // With nothing in flight, what shows is what the server holds.
        if inFlight[id, default: 0] == 0 { stored[id] = shown }
        inFlight[id, default: 0] += 1
        _ = await chain.send {
            do {
                try await send()
                self.stored[id] = target
            } catch {
                failed(error)
            }
        }
        inFlight[id, default: 1] -= 1
        guard inFlight[id] == 0 else { return nil }
        inFlight[id] = nil
        return stored.removeValue(forKey: id)
    }
}

/// Audiences ticked but not yet read back, shown over a list the screen reloads once a burst of writes answers.
@Observable @MainActor
final class AudienceDrafts {
    private(set) var drafts: [Int64: Highlight] = [:]
    @ObservationIgnored private let chain = AudienceWriteChain()

    /// `highlight` with the audience last ticked for it.
    func shown(_ highlight: Highlight) -> Highlight {
        guard let draft = drafts[highlight.id] else { return highlight }
        var shown = highlight
        shown.audience = draft.audience
        shown.audienceClubs = draft.audienceClubs
        return shown
    }

    /// Show `target` on `highlights` at once, then `send` it after every earlier write. The last of a
    /// burst `reload`s, and the drafts clear only if no tick was made meanwhile — that tick's reload will.
    @discardableResult
    func change(
        _ highlights: [Highlight], to target: SetAudience, clubs: [ClubSummary],
        send: @escaping @MainActor () async -> Void,
        reload: @escaping @MainActor () async -> Void
    ) -> Task<Void, Never> {
        for highlight in highlights {
            var draft = shown(highlight)
            draft.setAudience(target, clubs: clubs)
            drafts[highlight.id] = draft
        }
        return Task { @MainActor in
            guard await chain.send(send) else { return }
            let mark = chain.generation
            await reload()
            if chain.isCurrent(mark) { drafts = [:] }
        }
    }
}
