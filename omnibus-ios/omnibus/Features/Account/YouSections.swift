//  YouSections.swift
//  The sections You lists under its title, so a screen that left the tab bar
//  (Stats) stays one tap from You. Clubs and Requests appear only while the
//  server has them on.

import Foundation

enum YouSection: String, CaseIterable {
    case library, shelves, series, stats, clubs, wishlist, requests

    /// The sections to list, in order.
    static func visible(clubsAvailable: Bool, bookRequests: Bool) -> [YouSection] {
        allCases.filter { section in
            switch section {
            case .clubs: clubsAvailable
            case .requests: bookRequests
            default: true
            }
        }
    }

    var title: String {
        switch self {
        case .library: "Library"
        case .shelves: "Shelves"
        case .series: "Series"
        case .stats: "Stats"
        case .clubs: "Clubs"
        case .wishlist: "Wishlist"
        case .requests: "Requests"
        }
    }

    var icon: String {
        switch self {
        case .library: "books.vertical"
        case .shelves: "square.stack"
        case .series: "square.grid.2x2"
        case .stats: "chart.bar"
        case .clubs: "quote.bubble"
        case .wishlist: "heart"
        case .requests: "tray.and.arrow.down"
        }
    }

    /// The screen the row pushes, or nil for Library, which is a tab.
    var destination: Destination? {
        switch self {
        case .library: nil
        case .shelves: .shelves
        case .series: .seriesIndex
        case .stats: .stats
        case .clubs: .clubs
        case .wishlist: .wishlists
        case .requests: .requests
        }
    }
}
