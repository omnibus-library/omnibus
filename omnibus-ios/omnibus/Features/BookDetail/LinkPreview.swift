//  LinkPreview.swift
//  What the Position sync sheet draws for a choice of audio files: both
//  lanes, the reader's places on them, and how exact a jump would be. Pure,
//  so it is tested without a view or a server. The web and Android build the
//  same preview from the same cases, which are the format-linking spec's
//  scenarios.

import Foundation

/// How a book's audio files fit together.
enum LinkChoice: Hashable, Sendable {
    case sequence
    case narration(Int64)

    var mode: CrossFormatLinkMode {
        switch self {
        case .sequence: .sequence
        case .narration: .narrations
        }
    }

    var primaryBookFileID: Int64? {
        switch self {
        case .sequence: nil
        case let .narration(id): id
        }
    }
}

struct LinkPreview: Equatable {
    /// One format from start to end. Every place on it is a fraction of its length.
    struct Lane: Equatable {
        var label: String
        /// Where chapters start, thinned to what the lane can separate.
        var ticks: [Double] = []
        /// Where one audio file ends and the next begins.
        var boundaries: [Double] = []
        var markers: [Marker] = []
    }

    enum MarkerKind: Equatable {
        case reading
        /// Where the reading place lands in the audio. Drawn dashed, as it is never exact.
        case mapped
        case listened
    }

    struct Marker: Equatable {
        var kind: MarkerKind
        var at: Double
    }

    struct LegendRow: Equatable {
        var kind: MarkerKind
        var label: String
        var value: String
    }

    var ebook: Lane
    var audio: Lane
    /// Every marker drawn, by name. Empty for a book opened in neither format.
    var legend: [LegendRow]
    var note: LinkNote

    /// The lanes read aloud: what each measures, then every marker by name.
    var spoken: String {
        ([ebook.label, audio.label] + legend.map { "\($0.label): \($0.value)" })
            .joined(separator: ". ")
    }
}

/// How exact a jump will be, or why there is none.
enum LinkNote: Equatable {
    case filesChanged
    /// The choice on screen is not the one the server matched chapters for.
    case unsavedChoice
    case syncPoints
    case matched(Int64, of: Int64)
    case marksDontAlign
    case noMarks

    /// Set apart by shape as well as colour: exact, paused, or an estimate.
    var mark: String {
        switch self {
        case .syncPoints, .matched: "\u{2713}"
        case .filesChanged: "!"
        case .unsavedChoice, .marksDontAlign, .noMarks: "\u{2248}"
        }
    }

    var text: String {
        switch self {
        case .filesChanged:
            "The audio files changed since you linked — sync is paused, and the alignment re-checks when you confirm again."
        case .unsavedChoice:
            "This preview is an estimate. The chapters of the files you've chosen are matched when you confirm."
        case .syncPoints:
            "Using your sync points — the audiobook's chapters didn't line up with the book's, so they're set aside."
        case let .matched(matched, chapters):
            "\(matched) of \(chapters) chapters matched — jumps land chapter-accurately."
        case .marksDontAlign:
            "The audio's chapter marks couldn't be aligned with this ebook — the mapping is a straight percent-for-percent estimate, so jumps land close, not exact."
        case .noMarks:
            "No chapter marks in the audio — the mapping is a straight percent-for-percent estimate, so jumps land close, not exact."
        }
    }
}

// MARK: - Building

extension LinkPreview {
    /// Past this many, ticks merge into a smear.
    private static let maxTicks = 48

    /// The choice the sheet opens on: the saved one, with the first file
    /// standing in for a narration that is gone.
    static func savedChoice(_ view: AlignmentView) -> LinkChoice {
        // One file has nothing to choose, so it never confirms a mode the reader can't see.
        guard view.link?.mode == .narrations, view.audioFiles.count > 1,
              let first = view.audioFiles.first
        else { return .sequence }
        let saved = view.audioFiles.first { $0.bookFileID == view.link?.primaryBookFileID }
        return .narration((saved ?? first).bookFileID)
    }

    static func make(_ view: AlignmentView, choice: LinkChoice) -> LinkPreview {
        let files = switch choice {
        case .sequence: view.audioFiles
        case let .narration(id): view.audioFiles.filter { $0.bookFileID == id }
        }
        let total = files.reduce(0.0) { $0 + $1.durationSeconds }
        let served = isServed(view, choice)
        let stale = view.link?.stale == true
        let percent = view.reading?.percent

        var ticks: [Double] = []
        var boundaries: [Double] = []
        var start = 0.0
        for file in total > 0 ? files : [] {
            if start > 0 { boundaries.append(start / total) }
            ticks += file.chapterStarts.map { (start + $0) / total }
            start += file.durationSeconds
        }

        var ebookMarkers: [Marker] = []
        var audioMarkers: [Marker] = []
        var legend: [LegendRow] = []
        if let percent {
            let reading = Double(percent) / 100
            ebookMarkers.append(Marker(kind: .reading, at: reading))
            legend.append(LegendRow(kind: .reading, label: "You're reading", value: "\(percent)%"))
            if total > 0 {
                let mapped = interpolate(served && !stale ? view.anchorPairs : [], at: reading)
                audioMarkers.append(Marker(kind: .mapped, at: mapped))
                legend.append(LegendRow(
                    kind: .mapped, label: "Maps to the audio", value: "\u{2248} \(length(mapped * total))"
                ))
            }
        }
        if let seconds = listened(view, in: files), total > 0 {
            audioMarkers.append(Marker(kind: .listened, at: seconds / total))
            legend.append(LegendRow(kind: .listened, label: "Last listened", value: length(seconds)))
        }

        return LinkPreview(
            ebook: Lane(
                label: ebookLabel(view.ebook),
                ticks: thinned((view.ebook?.chapters ?? []).map { $0.percent / 100 }),
                markers: ebookMarkers
            ),
            audio: Lane(
                label: audioLabel(files, choice: choice, total: total),
                ticks: thinned(ticks),
                boundaries: boundaries,
                markers: audioMarkers
            ),
            legend: legend,
            note: note(view, served: served, stale: stale)
        )
    }

    /// An audio file by name, without the folders it is stored in.
    static func fileName(_ file: AlignmentAudioFile) -> String {
        file.label.split(separator: "/").last.map(String.init) ?? file.label
    }

    static func length(_ seconds: Double) -> String {
        Format.humanDuration(Int64(max(seconds, 0).rounded()))
    }

    /// Whether the server worked its anchors out for `choice`: it does so for
    /// the saved link, or for a sequence without one.
    private static func isServed(_ view: AlignmentView, _ choice: LinkChoice) -> Bool {
        guard view.audioFiles.count > 1 else { return true }
        guard let link = view.link, link.mode == .narrations else { return choice == .sequence }
        return choice.mode == .narrations && choice.primaryBookFileID == link.primaryBookFileID
    }

    /// How far into `files` the reader last listened, when that was in one of them.
    private static func listened(_ view: AlignmentView, in files: [AlignmentAudioFile]) -> Double? {
        guard let position = view.listening else { return nil }
        // A position naming no file could be in any of several.
        let only = view.audioFiles.count == 1 ? view.audioFiles.first?.bookFileID : nil
        guard let fileID = position.bookFileID ?? only else { return nil }
        var start = 0.0
        for file in files {
            if file.bookFileID == fileID {
                return start + min(max(position.seconds, 0), file.durationSeconds)
            }
            start += file.durationSeconds
        }
        return nil
    }

    /// Where `fraction` of the ebook lands in the audio, going straight
    /// between the `[text, audio]` pairs and the two ends.
    private static func interpolate(_ pairs: [[Double]], at fraction: Double) -> Double {
        let at = min(max(fraction, 0), 1)
        var previous = (text: 0.0, audio: 0.0)
        for pair in pairs + [[1, 1]] where pair.count == 2 {
            let next = (text: pair[0], audio: pair[1])
            if at <= next.text {
                let span = next.text - previous.text
                guard span > 1e-12 else { return previous.audio }
                let along = (at - previous.text) / span
                return min(max(previous.audio + along * (next.audio - previous.audio), 0), 1)
            }
            previous = next
        }
        return at
    }

    private static func thinned(_ ticks: [Double]) -> [Double] {
        let step = (ticks.count + maxTicks - 1) / maxTicks
        guard step > 1 else { return ticks }
        return stride(from: 0, to: ticks.count, by: step).map { ticks[$0] }
    }

    private static func ebookLabel(_ ebook: AlignmentEbook?) -> String {
        guard let count = ebook?.chapters.count else { return "Ebook · percent of text" }
        return "Ebook · \(count) \(count == 1 ? "chapter" : "chapters")"
    }

    private static func audioLabel(
        _ files: [AlignmentAudioFile], choice: LinkChoice, total: Double
    ) -> String {
        if case .narration = choice, let file = files.first {
            return "Audiobook · \(fileName(file)) · \(length(total))"
        }
        return files.count > 1
            ? "Audiobook · \(files.count) files · \(length(total))"
            : "Audiobook · \(length(total))"
    }

    private static func note(_ view: AlignmentView, served: Bool, stale: Bool) -> LinkNote {
        if stale { return .filesChanged }
        if !served { return .unsavedChoice }
        if let match = view.anchorMatch {
            return match.confidence == .userAnchored
                ? .syncPoints : .matched(match.matched, of: match.ebookChapters)
        }
        return (view.audioChapterMarks ?? 0) > 0 ? .marksDontAlign : .noMarks
    }
}

// MARK: - Writes

/// What the sheet sends. Never queued (rule 08), so one that gets no answer failed.
enum LinkWrite: Sendable {
    case confirm, unlink, follow

    func failure(_ error: Error) -> String {
        guard let error = error as? APIError else { return error.localizedDescription }
        guard error.isRecoverableOffline else { return error.errorDescription ?? "" }
        let outcome = switch self {
        case .confirm: "The link wasn't saved."
        case .unlink: "They're still linked."
        case .follow: "The setting wasn't saved."
        }
        return "No answer from the server. \(outcome)"
    }
}

// MARK: - Copy

/// The sheet's sentences that depend on the link or the connection.
enum LinkSheetCopy {
    static let nothingToCompare =
        "Nothing to compare yet — read or listen a little first, and the positions will land on these lanes."
    static let offline = "You're offline. Linking needs a connection."

    /// A stale link reads as off, because nothing syncs until it is confirmed again.
    static func intro(_ link: AlignmentLink?) -> String {
        if let link, !link.stale {
            return "Check that the mapped position lands about where it should. Confirm again after a change, or unlink any time."
        }
        return "Check that the mapped position lands about where it should, then confirm. Sync stays off until you do, and you can unlink any time."
    }

    /// What Unlink says will happen.
    static func unlinkQuestion(syncPoints: Int64) -> String {
        let apart = "Your ebook and audiobook will keep separate places again."
        guard syncPoints > 0 else { return apart }
        return syncPoints == 1
            ? "\(apart) The sync point you set is discarded."
            : "\(apart) The \(syncPoints) sync points you set are discarded."
    }
}
