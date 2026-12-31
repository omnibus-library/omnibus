//  ReadHandleStore.swift
//  One read handle per book: a UUID this device mints and sends as
//  `read_client_id` on every status, position and session write for the book,
//  so a read it opens offline has a name a queued delete can use before the
//  server has given it an id. Account-scoped in the offline kv store, so an
//  account switch wipes it.
//
//  A new handle is minted whenever the current read closes or is removed, so
//  every read this device opens carries a handle of its own.

import Foundation

enum ReadHandleStore {
    static let prefix = "readhandle:"

    static func key(_ uuid: String) -> String { "\(prefix)\(uuid)" }

    /// The book's current handle, minted on first use. One actor step, so two
    /// writes racing for the first handle agree on it.
    static func current(_ uuid: String, in store: OfflineStore = .shared) async -> String {
        // Read first: every position save asks, and a write each time would churn the kv.
        if let held = await store.cacheGet(key(uuid)),
           let handle = String(data: held, encoding: .utf8)?.nilIfBlank
        {
            return handle
        }
        let minted = AnnotationID.mint()
        let stored = await store.cacheUpdate(key(uuid)) { held in
            if let held, String(data: held, encoding: .utf8)?.nilIfBlank != nil { return held }
            return Data(minted.utf8)
        }
        // A store that never opened keeps nothing; the minted handle still names this write.
        return stored.flatMap { String(data: $0, encoding: .utf8) } ?? minted
    }

    /// Replace the book's handle, after the read it named closed or was removed.
    static func rotate(_ uuid: String, in store: OfflineStore = .shared) async {
        await store.cachePut(key(uuid), Data(AnnotationID.mint().utf8))
    }
}
