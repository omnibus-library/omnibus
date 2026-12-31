//  ClubsFlow.swift
//  What the club screens say, worked out from the wire types without a view:
//  card lines, the invitation's kicker, a lane's state and date, the finish
//  sheet's count. Pure, so each line is pinned by a test rather than a screenshot.

import Foundation

enum ClubsFlow {
    /// The consent line wherever a reader joins or accepts. There is no way to
    /// hide your progress from a club you're in; leaving is the opt-out.
    static let consentLine = "Joining shares your progress on the club\u{2019}s book."

    /// `1 reader`, `5 readers`.
    static func readers(_ count: Int64) -> String {
        count == 1 ? "1 reader" : "\(count) readers"
    }

    /// A card's second line: who's in it, and what it's reading.
    static func cardSubtitle(_ club: ClubSummary) -> String {
        let reading = club.currentBook?.book.displayTitle ?? "Between books"
        return "\(readers(club.memberCount)) \u{b7} \(reading)"
    }

    /// A card's third line: where you are and how many have finished, or that anyone may join.
    static func cardStatus(_ club: ClubSummary, viewerId: Int64?) -> String? {
        if club.yourRole == .outsider { return "Open to everyone" }
        guard club.currentBook != nil else { return nil }
        let finished = club.progress.filter { $0.state == .finished }.count
        let mine = club.progress.first { $0.userId == viewerId }
        var parts: [String] = []
        switch mine?.state {
        case .reading: parts.append("You\u{2019}re at \(mine?.percent ?? 0)%")
        case .finished: parts.append("You finished")
        case .notTracked, nil: break
        }
        // Your own finish is already said; the count is everyone who has.
        if finished > 0, mine?.state != .finished || finished > 1 {
            parts.append("\(finished) finished")
        }
        return parts.isEmpty ? nil : parts.joined(separator: " \u{b7} ")
    }

    /// `Invitation from Theo`, or just `Invitation` once the inviter's account is gone.
    static func invitationKicker(_ invitation: ClubInvitation) -> String {
        guard let name = invitation.invitedBy?.name.nilIfBlank else { return "Invitation" }
        return "Invitation from \(firstName(name))"
    }

    /// `Private · 4 readers · The Martian`.
    static func invitationDetail(_ club: ClubSummary) -> String {
        var parts = [visibilityWord(club.visibility), readers(club.memberCount)]
        if let book = club.currentBook?.book { parts.append(book.displayTitle) }
        return parts.joined(separator: " \u{b7} ")
    }

    static func visibilityWord(_ visibility: ClubVisibility) -> String {
        visibility == .open ? "Open" : "Private"
    }

    /// The About plate's "Open to" value, and the form's two choices.
    static func openTo(_ visibility: ClubVisibility) -> String {
        visibility == .open ? "Everyone here" : "Invited readers"
    }

    /// A display name's first word: `Theo` for `Theo Park`.
    static func firstName(_ name: String) -> String {
        name.split(separator: " ").first.map(String.init) ?? name
    }

    // MARK: - Dates

    /// `January 2025`.
    static func monthYear(_ unix: Int64, calendar: Calendar = .current) -> String {
        let formatter = DateFormatter()
        formatter.calendar = calendar
        formatter.timeZone = calendar.timeZone
        formatter.locale = calendar.locale ?? .current
        formatter.setLocalizedDateFormatFromTemplate("MMMMyyyy")
        return formatter.string(from: date(unix))
    }

    /// `today`, `yesterday`, else `2 Dec` — with the year once it isn't this one.
    static func day(_ unix: Int64, now: Date = Date(), calendar: Calendar = .current) -> String {
        let when = date(unix)
        if calendar.isDate(when, inSameDayAs: now) { return "today" }
        if let yesterday = calendar.date(byAdding: .day, value: -1, to: now),
           calendar.isDate(when, inSameDayAs: yesterday) {
            return "yesterday"
        }
        let formatter = DateFormatter()
        formatter.calendar = calendar
        formatter.timeZone = calendar.timeZone
        formatter.locale = calendar.locale ?? .current
        let sameYear = calendar.component(.year, from: when) == calendar.component(.year, from: now)
        formatter.setLocalizedDateFormatFromTemplate(sameYear ? "dMMM" : "dMMMyyyy")
        return formatter.string(from: when)
    }

    /// `Oct – Nov`, or `Oct` when a book was started and finished in one month.
    static func span(_ book: ClubBook, calendar: Calendar = .current) -> String {
        let formatter = DateFormatter()
        formatter.calendar = calendar
        formatter.timeZone = calendar.timeZone
        formatter.locale = calendar.locale ?? .current
        formatter.setLocalizedDateFormatFromTemplate("MMM")
        let start = formatter.string(from: date(book.startedAt))
        guard let finishedAt = book.finishedAt else { return start }
        let end = formatter.string(from: date(finishedAt))
        let sameMonth = calendar.isDate(date(book.startedAt), equalTo: date(finishedAt), toGranularity: .month)
        return sameMonth ? start : "\(start) \u{2013} \(end)"
    }

    /// The year a past book was finished in, which the full list groups by.
    static func finishYear(_ book: ClubBook, calendar: Calendar = .current) -> Int {
        calendar.component(.year, from: date(book.finishedAt ?? book.startedAt))
    }

    private static func date(_ unix: Int64) -> Date {
        Date(timeIntervalSince1970: TimeInterval(unix))
    }

    // MARK: - Finishing

    /// The finish sheet's line: how many members are still reading. Nil when no one is.
    static func stillReading(_ progress: [ClubMemberProgress]) -> String? {
        let count = progress.filter { $0.state == .reading }.count
        guard count > 0 else { return nil }
        let formatter = NumberFormatter()
        formatter.numberStyle = .spellOut
        let word = (formatter.string(from: NSNumber(value: count)) ?? "\(count)").capitalizedFirst
        return count == 1 ? "\(word) member is still reading." : "\(word) members are still reading."
    }

    // MARK: - Chapters

    /// The 1-based chapter `percent` falls in, from where each chapter starts. Nil without chapters.
    static func chapter(at percent: Double, starts: [Double]) -> Int? {
        let sorted = starts.sorted()
        guard !sorted.isEmpty else { return nil }
        let index = sorted.lastIndex { $0 <= percent } ?? 0
        return index + 1
    }
}

extension String {
    /// The first letter upper-cased, the rest left alone.
    fileprivate var capitalizedFirst: String {
        prefix(1).uppercased() + dropFirst()
    }
}
