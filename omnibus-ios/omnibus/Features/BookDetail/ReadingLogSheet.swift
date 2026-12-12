//  ReadingLogSheet.swift
//  The reading log, opened from the Your reading card: every read of the book
//  as a ribbon hung from a rod — newest first, scrolling sideways when they
//  don't fit — its length how far the read got, and under it the picked
//  read's sittings on a slip, with Delete read behind a confirmation.
//
//  The reads come from the book page's model, so a delete or a status choice
//  shows here at once; each read's sittings are their own replica-first read.

import SwiftUI

struct ReadingLogSheet: View {
    let book: Book
    let model: BookDetailModel

    @Environment(\.dismiss) private var dismiss
    @Environment(\.palette) private var palette
    @State private var pickedID: String?
    @State private var deleting: ReadingAttempt?

    private var picked: ReadingAttempt? {
        guard let reads = model.reads else { return nil }
        return ReadingLogText.picked(pickedID, in: reads)
    }

    var body: some View {
        VStack(spacing: 0) {
            BookSheetHeader(title: "Reading log") { dismiss() }
                .padding(.horizontal, 20)
                .padding(.top, 18)
            content
        }
        .bookSheet([.large])
        // The alert's Cancel takes the tint; the app's accent reads faint on the dark sheet.
        .tint(palette.ink0Color)
        .alert(
            "Delete this read?",
            isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }),
            presenting: deleting
        ) { read in
            Button("Delete", role: .destructive) { delete(read) }
            Button("Cancel", role: .cancel) {}
        } message: { read in
            if let warning = ReadingLogText.deleteMessage(read) { Text(warning) }
        }
    }

    @ViewBuilder
    private var content: some View {
        if let reads = model.reads, !reads.isEmpty {
            ScrollView {
                VStack(alignment: .leading, spacing: 8) {
                    ReadsRail(reads: reads, pickedID: picked?.id) { read in
                        Haptics.select()
                        pickedID = read.id
                    }
                    if let picked {
                        ReadSlip(read: picked) { deleting = picked }
                            .id(picked.id)
                    }
                }
                .padding(.horizontal, 20)
                .padding(.top, 8)
                .padding(.bottom, 32)
            }
            .scrollIndicators(.hidden)
        } else if model.reads != nil {
            // The last read went; the card has no log to open any more.
            Color.clear.onAppear { dismiss() }
        } else if model.readsAnswer == .failed {
            ErrorStateView(message: "Your reads couldn\u{2019}t be loaded.") {
                Task { await model.loadReads(uuid: book.uuid) }
            }
        } else {
            LoadingView()
        }
    }

    private func delete(_ read: ReadingAttempt) {
        Haptics.warning()
        if read.id == pickedID { pickedID = nil }
        Task { await model.deleteRead(read, uuid: book.uuid) }
    }
}

// MARK: - Text

/// What the log says about a read, apart from the views so the suite can pin it.
enum ReadingLogText {
    /// The read the slip shows: the one picked, else the newest.
    static func picked(_ id: String?, in reads: [ReadingAttempt]) -> ReadingAttempt? {
        reads.first { $0.id == id } ?? reads.first
    }

    static func title(_ read: ReadingAttempt) -> String { "Read \(read.number)" }

    /// How the read ended: "Reading now", "Finished", "Stopped at 34%".
    static func outcome(_ read: ReadingAttempt) -> String {
        switch read.outcome {
        case .open: "Reading now"
        case .finished: "Finished"
        case .dnf: read.furthestPercent.map { "Stopped at \($0)%" } ?? "Stopped"
        }
    }

    static func start(_ read: ReadingAttempt, locale: Locale = .current) -> String {
        read.startedAt.map { DetailFormat.fullDay(unix: $0, locale: locale) } ?? "Unknown"
    }

    /// "to Jul 2, 2025" for a closed read; nothing for the open one.
    static func end(_ read: ReadingAttempt, locale: Locale = .current) -> String? {
        guard !read.isOpen else { return nil }
        return "to " + (read.endedAt.map { DetailFormat.fullDay(unix: $0, locale: locale) } ?? "Unknown")
    }

    /// "4 h 12 m", or "0 m" for a read with no sittings yet.
    static func time(_ read: ReadingAttempt) -> String {
        read.seconds < 60 ? "0 m" : DetailFormat.duration(read.seconds)
    }

    /// What VoiceOver reads for a read's column: its whole caption.
    static func spoken(_ read: ReadingAttempt, locale: Locale = .current) -> String {
        var parts = [title(read), outcome(read).lowercasedFirst, start(read, locale: locale)]
        if let end = end(read, locale: locale) { parts[2] += " " + end }
        parts.append(time(read))
        return parts.joined(separator: ", ")
    }

    /// "Read 03 · 9 sessions"; no count for a read the server hasn't
    /// numbered, whose sittings it can't list yet.
    static func head(_ read: ReadingAttempt, sessions: Int?) -> String {
        let number = String(format: "Read %02lld", read.number)
        guard let sessions, read.serverID != nil else { return number }
        return "\(number) · \(StatsFormat.counted(Int64(sessions), "session"))"
    }

    /// Whether the slip says "No sessions in this read": only once the server
    /// has the read and answered none, never for one only this device knows.
    static func saysNoSessions(_ read: ReadingAttempt, sessions: [SessionLogEntry]?) -> Bool {
        read.serverID != nil && sessions?.isEmpty == true
    }

    /// A sitting's start as a 24-hour "17:05", whatever the locale's clock.
    static func sessionTime(unix: Int64, timeZone: TimeZone = .current) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = timeZone
        let date = Date(timeIntervalSince1970: TimeInterval(unix))
        let parts = calendar.dateComponents([.hour, .minute], from: date)
        return String(format: "%02d:%02d", parts.hour ?? 0, parts.minute ?? 0)
    }

    /// The delete confirmation's message: only a finish has stats to lose.
    static func deleteMessage(_ read: ReadingAttempt) -> String? {
        read.outcome == .finished ? "Its finish comes out of your stats. Your reading time stays." : nil
    }
}

private extension String {
    var lowercasedFirst: String { prefix(1).lowercased() + dropFirst() }
}

// MARK: - Rail

/// The reads hung from one rod, newest first; more than fit scroll sideways.
private struct ReadsRail: View {
    let reads: [ReadingAttempt]
    let pickedID: String?
    var pick: (ReadingAttempt) -> Void

    static let height: CGFloat = 240

    var body: some View {
        GeometryReader { geometry in
            let width = max(112, geometry.size.width / 3)
            ScrollViewReader { proxy in
                ScrollView(.horizontal) {
                    HStack(spacing: 0) {
                        ForEach(reads) { read in
                            ReadColumn(read: read, picked: read.id == pickedID, width: width) { pick(read) }
                                .id(read.id)
                        }
                    }
                    .frame(minWidth: geometry.size.width, alignment: .leading)
                    .background(alignment: .top) { RailRod() }
                }
                .scrollIndicators(.hidden)
                .onAppear { if let pickedID { proxy.scrollTo(pickedID) } }
                .onChange(of: pickedID) { _, id in
                    guard let id else { return }
                    withAnimation(Motion.settle) { proxy.scrollTo(id) }
                }
            }
        }
        .frame(height: Self.height)
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Reads")
    }
}

/// The rod the ribbons hang from, with a finial at each end.
private struct RailRod: View {
    @Environment(\.palette) private var palette

    var body: some View {
        ZStack {
            Rectangle()
                .fill(palette.ink0Color.opacity(0.38))
                .frame(height: 2)
                .padding(.horizontal, 6)
            HStack {
                Circle().fill(palette.ink0Color.opacity(0.54)).frame(width: 6, height: 6)
                Spacer(minLength: 0)
                Circle().fill(palette.ink0Color.opacity(0.54)).frame(width: 6, height: 6)
            }
            .padding(.horizontal, 3)
        }
        .padding(.top, 10)
        .accessibilityHidden(true)
    }
}

/// One read: its ribbon, and the caption under it.
private struct ReadColumn: View {
    let read: ReadingAttempt
    let picked: Bool
    let width: CGFloat
    var pick: () -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        Button(action: pick) {
            VStack(spacing: 0) {
                RibbonView(read: read, picked: picked)
                    .frame(width: 28, height: 116, alignment: .top)
                    .padding(.top, 9)
                caption
                    .padding(.top, 7)
                Spacer(minLength: 0)
            }
            .frame(width: width, height: ReadsRail.height)
            .background {
                if picked {
                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                        .fill(palette.ink0Color.opacity(0.06))
                        .overlay(
                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                .strokeBorder(palette.ink0Color.opacity(0.08), lineWidth: 1)
                        )
                        .padding(.horizontal, 3)
                }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(ReadingLogText.spoken(read))
        .accessibilityAddTraits(picked ? [.isSelected] : [])
        .accessibilityIdentifier("read-column-\(read.number)")
    }

    private var caption: some View {
        VStack(spacing: 2) {
            Text(ReadingLogText.title(read))
                .font(.ui(15, weight: picked ? .semibold : .medium))
                .foregroundStyle(picked ? palette.ink0Color : palette.ink0Color.opacity(0.72))
                .padding(.bottom, 2)
            Text(ReadingLogText.outcome(read))
                .font(.ui(13, weight: .medium))
                .foregroundStyle(read.isOpen ? palette.bookText : palette.ink0Color.opacity(0.85))
            Text(ReadingLogText.start(read))
                .font(.ui(12.5))
                .foregroundStyle(palette.ink0Color.opacity(0.54))
            if let end = ReadingLogText.end(read) {
                Text(end)
                    .font(.ui(12.5))
                    .foregroundStyle(palette.ink0Color.opacity(0.54))
            }
            Text(ReadingLogText.time(read))
                .font(.ui(13, weight: .medium))
                .foregroundStyle(palette.ink0Color)
                .monospacedDigit()
                .padding(.top, 4)
        }
        .multilineTextAlignment(.center)
        .lineLimit(1)
        .minimumScaleFactor(0.8)
        .padding(.horizontal, 6)
    }
}

/// A read's ribbon: its length is how far the read got, a point per percent.
/// A finish hangs the whole length with a swallowtail; a DNF is cut short with
/// loose threads; the open read is solid to where it has got, then dashed to
/// the length it has left.
private struct RibbonView: View {
    let read: ReadingAttempt
    let picked: Bool

    @Environment(\.palette) private var palette

    var body: some View {
        let tone = picked ? palette.bookRibbon : palette.ink0Color.opacity(0.22)
        Canvas { context, _ in
            switch read.outcome {
            case .finished:
                fill(Ribbon.swallowtail(top: 0, bottom: 100), tone, &context)
            case .dnf:
                let cut = read.furthestPercent.map { CGFloat(max(8, min(100, $0))) } ?? 12
                fill(Ribbon.frayed(length: cut), tone, &context)
                context.stroke(Ribbon.threads(below: cut), with: .color(tone), style: StrokeStyle(lineWidth: 1, lineCap: .round))
            case .open:
                let reached = CGFloat(max(0, min(100, read.furthestPercent ?? 0)))
                if reached > 0 {
                    fill(Path(CGRect(x: 0, y: 0, width: 28, height: reached)), tone, &context)
                }
                // What is left to read, dashed; nothing once the read has reached the end.
                if reached < 90 {
                    context.stroke(
                        Ribbon.swallowtail(top: reached > 0 ? reached + 3 : 0, bottom: 100, inset: 0.6),
                        with: .color(tone), style: StrokeStyle(lineWidth: 1.2, dash: [3, 3])
                    )
                }
            }
        }
        .accessibilityHidden(true)
    }

    /// The ribbon, with the darker fold where it passes over the rod.
    private func fill(_ path: Path, _ tone: Color, _ context: inout GraphicsContext) {
        context.fill(path, with: .color(tone))
        var fold = context
        fold.clip(to: path)
        fold.fill(Path(CGRect(x: 0, y: 0, width: 28, height: 7)), with: .color(.black.opacity(0.22)))
    }
}

/// The ribbon outlines, 28 points wide.
enum Ribbon {
    /// A strip from `top` to `bottom` ending in a swallowtail notch.
    static func swallowtail(top: CGFloat, bottom: CGFloat, inset: CGFloat = 0) -> Path {
        let notch = min(10, max(0, (bottom - top) / 3))
        return Path { p in
            p.move(to: CGPoint(x: inset, y: top))
            p.addLine(to: CGPoint(x: inset, y: bottom))
            p.addLine(to: CGPoint(x: 14, y: bottom - notch))
            p.addLine(to: CGPoint(x: 28 - inset, y: bottom))
            p.addLine(to: CGPoint(x: 28 - inset, y: top))
            if inset == 0 { p.closeSubpath() }
        }
    }

    /// A strip cut off at `length` with a zig-zag edge.
    static func frayed(length h: CGFloat) -> Path {
        Path { p in
            p.move(to: .zero)
            p.addLine(to: CGPoint(x: 28, y: 0))
            p.addLine(to: CGPoint(x: 28, y: h))
            for (x, dip) in [(23.29, true), (18.6, false), (14, true), (9.3, false), (4.69, true), (0, false)] {
                p.addLine(to: CGPoint(x: x, y: dip ? h - 4 : h))
            }
            p.closeSubpath()
        }
    }

    /// The loose threads under a cut.
    static func threads(below h: CGFloat) -> Path {
        Path { p in
            for (x, from, to) in [(7.0, 1.0, 8.0), (16.0, 0.0, 12.0), (22.5, 1.0, 6.0)] {
                p.move(to: CGPoint(x: x, y: h + 2 + from))
                p.addLine(to: CGPoint(x: x, y: h + 2 + to))
            }
        }
    }
}

// MARK: - Slip

/// The picked read's sittings, all of them, with its Delete read.
private struct ReadSlip: View {
    let read: ReadingAttempt
    var onDelete: () -> Void

    @Environment(\.palette) private var palette
    @State private var sessions: [SessionLogEntry]?
    @State private var failure: String?
    @State private var attempt = 0

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .firstTextBaseline) {
                Text(ReadingLogText.head(read, sessions: sessions?.count).uppercased())
                    .font(.monoUI(10.5))
                    .tracking(1)
                    .foregroundStyle(palette.ink0Color.opacity(0.54))
                Spacer(minLength: 8)
                Button("Delete read", action: onDelete)
                    .font(.ui(13, weight: .medium))
                    .foregroundStyle(palette.bookText)
                    .frame(minHeight: 44)
                    // Every read the replica shows has a name; one without could never reach the server.
                    .disabled(ReadOutbox.deletePath(read) == nil)
                    .accessibilityLabel("Delete read \(read.number)")
                    .accessibilityIdentifier("read-delete")
            }
            .padding(.bottom, -8)
            SessionTable(read: read, sessions: sessions, failure: failure) { attempt += 1 }
        }
        .padding(.top, 4)
        .padding([.horizontal, .bottom], 14)
        .background(
            RoundedRectangle(cornerRadius: 10, style: .continuous)
                .fill(palette.ink0Color.opacity(0.06))
        )
        .task(id: attempt) { await load() }
    }

    /// Read the sittings, replica first. A read only this device knows has
    /// none the server could have recorded yet.
    private func load() async {
        failure = nil
        guard let id = read.serverID else {
            sessions = []
            return
        }
        do {
            for try await answer in UserDataService.readSessions(readID: id) {
                sessions = answer.value
            }
        } catch {
            guard sessions == nil, !Task.isCancelled else { return }
            let offline = (error as? APIError)?.isRecoverableOffline ?? false
            failure = offline
                ? "Sessions aren\u{2019}t available offline."
                : "Sessions couldn\u{2019}t be loaded."
        }
    }
}

/// Date · Time · Kind · Length, newest first.
private struct SessionTable: View {
    let read: ReadingAttempt
    let sessions: [SessionLogEntry]?
    let failure: String?
    var retry: () -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        VStack(spacing: 0) {
            row(date: heading("Date"), time: heading("Time"), kind: heading("Kind"), length: heading("Length"), height: 27)
                .accessibilityHidden(true)
            if let sessions {
                if read.isOpen { nextSessionRow }
                if sessions.isEmpty {
                    emptyRows(note: ReadingLogText.saysNoSessions(read, sessions: sessions))
                } else {
                    ForEach(sessions) { session in sessionRow(session) }
                }
            } else if let failure {
                VStack(spacing: 8) {
                    Text(failure)
                        .font(.ui(13.5))
                        .foregroundStyle(palette.ink1Color)
                    Button("Try again", action: retry)
                        .font(.ui(14, weight: .semibold))
                        .foregroundStyle(palette.bookText)
                        .frame(minHeight: 44)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 18)
            } else {
                ProgressView()
                    .tint(palette.ink2Color)
                    .frame(maxWidth: .infinity, minHeight: 120)
            }
        }
        .overlay(
            RoundedRectangle(cornerRadius: 6)
                .strokeBorder(palette.ink0Color.opacity(0.12), lineWidth: 1)
        )
    }

    private func sessionRow(_ session: SessionLogEntry) -> some View {
        let date = Date(timeIntervalSince1970: TimeInterval(session.startedAt))
        return row(
            date: Text(date, format: .dateTime.month(.abbreviated).day().year()),
            time: Text(ReadingLogText.sessionTime(unix: session.startedAt)),
            kind: SessionStamp(format: session.format),
            length: Text(DetailFormat.duration(session.seconds))
        )
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(
            "\(date.formatted(date: .abbreviated, time: .shortened)), "
                + "\(session.format.label), \(DetailFormat.duration(session.seconds))"
        )
    }

    /// Where the open read's next sitting lands.
    private var nextSessionRow: some View {
        row(
            date: Text(""), time: Text(""),
            kind: RoundedRectangle(cornerRadius: 2)
                .strokeBorder(palette.ink0Color.opacity(0.38), style: StrokeStyle(lineWidth: 1, dash: [3, 3]))
                .frame(width: 40, height: 22),
            length: Text("")
        )
        .accessibilityHidden(true)
    }

    /// Three blank rules, the middle one saying there are no sessions when that is known.
    private func emptyRows(note: Bool) -> some View {
        VStack(spacing: 0) {
            ForEach(0..<3, id: \.self) { index in
                if index == 1, note {
                    // The middle row carries the note, unruled, so no column line runs through it.
                    Text("No sessions in this read")
                        .font(.ui(13.5))
                        .foregroundStyle(palette.ink1Color)
                        .frame(maxWidth: .infinity, minHeight: 40)
                        .overlay(alignment: .bottom) {
                            Rectangle().fill(palette.ink0Color.opacity(0.12)).frame(height: 0.5)
                        }
                } else {
                    row(date: Text(""), time: Text(""), kind: Text(""), length: Text(""))
                }
            }
        }
    }

    /// A column heading: small caps in the slip's quiet ink.
    private func heading(_ text: String) -> some View {
        Text(text.uppercased())
            .font(.monoUI(9))
            .foregroundStyle(palette.ink0Color.opacity(0.54))
    }

    private func row(
        date: some View, time: some View, kind: some View, length: some View, height: CGFloat = 40
    ) -> some View {
        HStack(spacing: 0) {
            date
                .font(.monoUI(10.5))
                .textCase(.uppercase)
                .foregroundStyle(palette.ink0Color)
                .padding(.leading, 10)
                .frame(width: 104, alignment: .leading)
                .frame(maxHeight: .infinity)
            time
                .font(.monoUI(10.5))
                .foregroundStyle(palette.ink0Color.opacity(0.72))
                .padding(.leading, 8)
                .frame(width: 52, alignment: .leading)
                .frame(maxHeight: .infinity)
                .overlay(alignment: .leading) { rule }
            kind
                .padding(.leading, 8)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
                .overlay(alignment: .leading) { rule }
            length
                .font(.ui(12.5, weight: .medium))
                .foregroundStyle(palette.ink0Color)
                .monospacedDigit()
                .padding(.trailing, 10)
                .frame(width: 70, alignment: .trailing)
                .frame(maxHeight: .infinity)
                .overlay(alignment: .leading) { rule }
        }
        .lineLimit(1)
        .frame(height: height)
        .overlay(alignment: .bottom) {
            Rectangle().fill(palette.ink0Color.opacity(0.12)).frame(height: 0.5)
        }
    }

    private var rule: some View {
        Rectangle().fill(palette.ink0Color.opacity(0.1)).frame(width: 0.5).frame(maxHeight: .infinity)
    }
}

/// Read, Listened or Read & listened, stamped in outline.
private struct SessionStamp: View {
    let format: SessionFormat

    @Environment(\.palette) private var palette

    private var tone: Color {
        switch format {
        case .reading: palette.ink0Color.opacity(0.88)
        case .listening: palette.ink0Color.opacity(0.61)
        case .mixed: palette.bookText
        }
    }

    var body: some View {
        Text(format.label.uppercased())
            .font(.monoUI(9, weight: .bold))
            .foregroundStyle(tone)
            .padding(.horizontal, 6)
            .frame(height: 22)
            .overlay(RoundedRectangle(cornerRadius: 2).strokeBorder(tone, lineWidth: 1))
            .rotationEffect(.degrees(format == .mixed ? -2 : 0))
    }
}
