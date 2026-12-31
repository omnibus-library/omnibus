//  HouseholdReviewsView.swift
//  "See all" on a book's Reviews tab: every household review of the book, full
//  width under the household heading. Pushed as `Destination.householdReviews`
//  and read from the replica first, like the page it opens from.

import SwiftUI

struct HouseholdReviewsView: View {
    let uuid: String

    /// `nil` until the read answers, which is not the same as a household with no reviews.
    @State private var reviews: BookReviews?
    /// False until the status answers, so a spoiler stays veiled until it says you finished a read.
    @State private var hasFinishedRead = false

    var body: some View {
        Group {
            if let reviews {
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        HouseholdHeading(reviews: reviews)
                        ForEach(reviews.others) { review in
                            OtherReviewRow(review: review, hasFinishedRead: hasFinishedRead)
                        }
                    }
                    .screenPadding()
                    .padding(.top, Spacing.md)
                    .padding(.bottom, 40)
                }
                .scrollIndicators(.hidden)
                .accessibilityIdentifier("household-list")
            } else {
                LoadingView()
            }
        }
        .background(ScreenBackground())
        .navigationTitle("Household")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            for await value in UserDataService.reviews(uuid: uuid).values() { reviews = value }
        }
        .task {
            for await record in UserDataService.readStatus(uuid: uuid).values() {
                hasFinishedRead = record.finishedBefore
            }
        }
    }
}
