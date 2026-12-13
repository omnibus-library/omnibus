//  UITestBook.swift
//  DEBUG-only `--uitest-book` launch argument: writes one fixture book, its
//  household reviews and its journal into the replica and queues its page, so
//  omnibusUITests can assert a book page with no server. Pair it with
//  `--uitest-reset --uitest-shell`, whose cached identity the shell needs.

#if DEBUG
import Foundation

enum UITestBook {
    static let argument = "--uitest-book"
    static let uuid = "uitest-book"

    /// Seeds the fixture into the replica and queues its book page.
    @MainActor
    static func seed() async {
        await Cache.write(CacheKey.book(uuid), book)
        await Cache.write(CacheKey.reviews(uuid), reviews)
        await Cache.write(CacheKey.journals(uuid), journals)
        DebugScreenLink.shared.pending = ScreenRoute(tab: .library, path: [.book(uuid: uuid)])
    }

    private static let book = Book(
        id: 9001, filename: "uitest.epub", title: "Fixture Book",
        uniqueIdentifier: uuid, formats: ["epub"]
    )

    /// Ada's runs past five lines, Bea's is a spoiler, Cy's is a rating alone.
    private static let reviews = BookReviews(
        mine: nil,
        others: [
            AttributedReview(
                userId: 2, username: "Ada", stars: 4,
                bodyMd: """
                    A slow start that earns every page. The first third sets out the house and \
                    the people in it, and the second turns all of it over.

                    The prose is plain and exact, and it never hurries to tell you what to feel.

                    I read the last chapter twice, once for the plot and once to see how it was done.
                    """,
                spoiler: false, ratedAt: nil, createdAt: 1_700_000_300, updatedAt: 1_700_000_300
            ),
            AttributedReview(
                userId: 3, username: "Bea", stars: 3.5,
                bodyMd: "The twist in the last act was not what I expected, and I liked it more than I thought I would.",
                spoiler: true, ratedAt: nil, createdAt: 1_700_000_200, updatedAt: 1_700_000_200
            ),
            AttributedReview(
                userId: 4, username: "Cy", stars: 5, bodyMd: nil,
                spoiler: false, ratedAt: nil, createdAt: 1_700_000_100, updatedAt: 1_700_000_100
            ),
        ],
        summary: nil
    )

    private static let journals = [
        JournalEntry(
            id: 1, bookUUID: uuid, authorId: 2, authorName: "Ada",
            bodyMd: "Halfway in, and the house is the main character.", bodyHtml: "",
            progress: 40, createdAt: 1_700_000_400, updatedAt: 1_700_000_400
        ),
    ]
}
#endif
