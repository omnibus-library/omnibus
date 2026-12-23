//  StatsView.swift
//  Reading stats, in two bands.
//
//  The period switcher governs only part of this screen, and the screen says
//  so. Windowed figures live under one boundary — the accent "In this window"
//  header, whose control pins while you are inside it and releases the moment
//  the standing rule reaches the top. Everything else — the streak, the goals,
//  the heatmap, the trailing twelve months, the library's own scale — sits
//  outside it, because those figures are not windowed (the heatmap on the
//  wire is, so it is read off the all-time summary; see `standingSummary`),
//  and a page that interleaved the two left a reader unable to tell what a
//  period switch would move.

import SwiftUI

/// No session log, unlike the web's `/stats`, on purpose: a keyset-paged list
/// of every sitting is a different kind of surface from a page of aggregates.
struct StatsView: View {
    /// Owned by `MainTabView` (see `isImmersiveDetail` there) and read here so
    /// the tab can tell a pop apart from a tab switch: the goals are edited on
    /// a screen pushed onto this stack, and returning from it has to re-read a
    /// summary the write has already invalidated.
    @Binding var path: [Destination]

    /// Whether this screen is a tab's root and owns its navigation stack. Pushed from Home it
    /// is not, and a nested stack would draw a second navigation layer.
    private let stacked: Bool

    init(path: Binding<[Destination]>, stacked: Bool = true) {
        _path = path
        self.stacked = stacked
    }

    @Environment(\.openDestination) private var openDestination

    @Environment(\.palette) private var palette

    @State private var range: StatsRange = .month
    /// Whose stats this tab shows. Not persisted — iOS has no URL analogue for
    /// the picker's choice, so a relaunch opens back on your own.
    @State private var subject: StatsSubject = .you
    /// Every household reader currently sharing, "you" first — the picker's
    /// menu and the gate on whether it shows at all.
    @State private var readers: [HouseholdReader] = []
    @State private var summary: StatsSummary?
    /// Fetched separately from `summary`: library-scoped rather than
    /// per-user, so it must not re-fetch when the range picker moves.
    @State private var librarySize: LibrarySize?
    /// Fetched separately for the same reason: what the collection is *made
    /// of* is a library-wide answer that only moves on a reindex.
    @State private var libraryComposition: LibraryComposition?
    /// What is open right now, for the picked reader. Its own read for the
    /// third time over: being mid-book is a standing fact, so it belongs
    /// below the standing rule and must not reload on a period switch.
    @State private var resumePoints: [ResumePoint] = []
    /// The all-time summary, held only for the two surfaces drawn off
    /// `heatmap` — the activity grid and the four-week strip.
    ///
    /// `db::stats::compute` scopes the heatmap to the *window's* start, so on
    /// Week the payload carries only the days since Monday and the grid a
    /// reader is told is "not tied to the window" would visibly empty out on a
    /// period switch.
    /// Reading those two off the widest window instead is what makes the claim
    /// true. Cached like `librarySize`, so it costs a replica read after the
    /// first fetch — and it is the same entry the All pill warms anyway.
    @State private var standingSummary: StatsSummary?
    @State private var isLoading = true
    /// Why the requested subject's stats produced no figures, if they didn't.
    @State private var failure: StatsReadFailure?
    /// Which tile's drill-in is open, if any.
    @State private var drill: DrillMetric?
    /// Whether the tab has been on screen once. `onAppear` and `task` both
    /// fire on the first appearance, so without this the reload below doubles
    /// the opening fetch on every launch.
    @State private var hasAppeared = false

    var body: some View {
        container
        .task {
            await load()
            await loadReaders()
            await loadLibrarySize()
            await loadLibraryComposition()
            await loadStandingSummary()
            await loadResumePoints()
        }
        .onChange(of: range) { _, _ in Task { await load() } }
        // Switching subjects starts over: the figures, the unwindowed
        // summary and any failure all belonged to whoever was picked before.
        .onChange(of: subject) { _, _ in
            summary = nil
            standingSummary = nil
            resumePoints = []
            failure = nil
            isLoading = true
            Task {
                await load()
                await loadStandingSummary()
            }
            Task { await loadResumePoints() }
        }
        .sheet(item: $drill) { metric in
            if let summary {
                StatsDrillInSheet(metric: metric, summary: summary) { uuid in
                    openDestination(.book(uuid: uuid))
                }
            }
        }
        // Popping back from the goals screen. The write already dropped every
        // cached summary, so a plain read is a fetch — and without this the
        // rings would keep drawing the target the reader just changed.
        .onChange(of: path.isEmpty) { _, isRoot in
            if isRoot { Task { await load() } }
        }
        // And the same thing reached the other way. The goals screen is also
        // pushed from You › Reading, which is a *different* stack — popping
        // there never touches `path`, and returning to this tab does not
        // re-fire `.task`, so the rings kept the target the reader had just
        // changed until a pull-to-refresh. Cheap to repeat: a cached read
        // unless a write invalidated the entry, which is exactly the case
        // this exists for. The first appearance is `task`'s, not this one's.
        .onAppear {
            guard hasAppeared else {
                hasAppeared = true
                return
            }
            Task { await load() }
        }
    }

    // MARK: - The screen

    /// The screen in its own stack as a tab's root, or bare where Home has pushed it.
    @ViewBuilder
    private var container: some View {
        if stacked {
            NavigationStack(path: $path) { screen.withDestinations() }
        } else {
            screen
        }
    }

    private var screen: some View {
        // A spread wherever there is room for one: the glance on the
        // leading page, the period bands on the trailing one, each
        // scrolling alone so a band header still pins inside the page it
        // governs. Kept while a reader switch reloads, so the masthead and
        // its picker aren't rebuilt and neither page loses its place.
        SpreadPages(spreads: failure != .notSharing) {
            page {
                masthead
                if let summary { glance(summary) } else { pending }
            }
        } trailing: { headerHeight in
            page {
                // Level with the streak beside it, below the masthead.
                Color.clear.frame(height: headerHeight)
                if let summary { bands(summary) }
            }
        } column: {
            page { column }
        }
        .background(ScreenBackground())
        // Pushed, it keeps the system bar for the way back.
        .toolbar(stacked ? .hidden : .automatic, for: .navigationBar)
        .navigationBarTitleDisplayMode(.inline)
        .topEdgeScrim()
    }

    /// The whole page as one column: the masthead, then whichever state it is in.
    /// The masthead is outside every state branch, so a refusal or an error for
    /// another reader never takes the way back to your own stats with it.
    @ViewBuilder
    private var column: some View {
        masthead

        if failure == .notSharing {
            StatsRefusalView { subject = .you }
        } else if let summary {
            glance(summary)
            bands(summary)
        } else {
            pending
        }
    }

    /// What stands in for the figures until they land: loading, or why they didn't.
    @ViewBuilder
    private var pending: some View {
        if isLoading {
            LoadingView()
        } else if let failure, case let .error(message) = failure {
            ErrorStateView(message: message) {
                Task {
                    await load()
                    await loadStandingSummary()
                    await loadResumePoints()
                }
            }
        }
    }

    /// One scrolling page of the screen, its bands' headers pinning as they pass.
    private func page(@ViewBuilder _ content: () -> some View) -> some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 30, pinnedViews: [.sectionHeaders]) {
                content()
            }
            .padding(.bottom, 40)
        }
        .scrollIndicators(.hidden)
        .refreshTask {
            await load(force: true)
            await loadReaders()
            await loadStandingSummary()
            await loadResumePoints()
        }
    }


    /// The masthead: the subject's own title, and the picker in its trailing
    /// slot whenever there's someone else to switch to.
    private var masthead: some View {
        Masthead(title: subject.title) {
            if StatsSubject.pickerIsVisible(readers: readers, current: subject) {
                StatsReaderPicker(subject: $subject, readers: readers)
            }
        }
        .padding(.bottom, -Spacing.lg)
        .spreadHeader()
    }

    /// The standing glance below the masthead: streak, goals, the last four weeks, activity.
    @ViewBuilder
    private func glance(_ summary: StatsSummary) -> some View {
        // Off the unwindowed summary — see `standingSummary`. The
        // streak card needs it too: `current_streak_days` is unwindowed
        // but `longest_streak_days` is *not* (`db/src/stats/streak.rs`:
        // "active_days and the longest run are windowed"), so fed the
        // rendered summary the card's "best N" dropped from 23 to 7 on
        // a Week switch — inside the band that must not move.
        let unwindowed = standingSummary ?? summary
        StreakHeadline(summary: unwindowed)
        DailyGoalsCard(summary: summary, canEditGoals: subject.canEditGoals)
        if let year = Self.goalYear(summary) {
            YearGoalCard(summary: summary, year: year, canEditGoals: subject.canEditGoals)
        }
        LastFourWeeksCard(summary: unwindowed)

        if !unwindowed.heatmap.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                StatsSectionLabel("Activity").screenPadding()
                HeatmapView(days: unwindowed.heatmap, asOf: unwindowed.asOfDay)
            }
        }
    }

    /// The two bands: what the period control governs, then what it doesn't.
    @ViewBuilder
    private func bands(_ summary: StatsSummary) -> some View {
        Section {
            windowed(summary)
        } header: {
            WindowBandHeader(range: $range, caption: Self.rangeCaption(summary))
        }

        // Its own section, and that is the whole mechanism: a pinned
        // header is displaced by the *next* one, so the standing rule
        // being a header is what makes the period control release
        // exactly as the rule reaches the top. Left as loose content
        // the control stayed pinned over the sections it does not
        // govern, which is the one thing this layout must not do.
        Section {
            standing(summary)
        } header: {
            StandingBandHeader()
        }
    }

    /// Everything the control above it governs.
    @ViewBuilder
    private func windowed(_ summary: StatsSummary) -> some View {
        WindowHeadline(summary: summary, eyebrow: Self.windowLabel(range))
        tiles(summary)

        if let note = Self.pagesCutoverNote(summary) {
            Text(note)
                .font(.footnote)
                .foregroundStyle(palette.ink3Color)
                .screenPadding()
        }

        if summary.hasTimePatterns || summary.unzonedSeconds > 0 {
            StatsSection("When you read") {
                StatsCard { ReadingClock(summary: summary) }
            }
        }

        if !summary.genreShare.isEmpty {
            StatsSection("How you spent it") { GenreDonut(summary: summary) }
        }

        // Omitted rather than emptied: the section's own length is what
        // reports how much the window holds.
        let standouts = Self.standoutRows(summary)
        if !standouts.isEmpty {
            StatsSection("The standouts") {
                StandoutsCard(
                    rows: standouts,
                    showFastestReadNote: summary.superlatives.fastestRead != nil
                )
            }
        }

        if !summary.topAuthors.isEmpty {
            StatsSection("Top authors") {
                RankedList(entries: summary.topAuthors) { .searchResults(query: $0.name) }
            }
        }
        if !summary.topTags.isEmpty {
            StatsSection("Top tags") {
                RankedList(entries: summary.topTags) { .tag(name: $0.name) }
            }
        }
        if !summary.finishedBooks.isEmpty {
            FinishedRail(books: summary.finishedBooks)
        }
    }

    /// Everything it does not. The absence of the accent boundary is the
    /// signal, and the rule above says it in words.
    @ViewBuilder
    private func standing(_ summary: StatsSummary) -> some View {
        if !resumePoints.isEmpty {
            StatsSection("In progress") { InProgressCard(points: resumePoints) }
        }

        if !summary.booksPerMonth.isEmpty {
            StatsSection("Books finished") { TrailingYearCard(months: summary.booksPerMonth) }
        }

        // Absent until it lands, and absent when the library has been measured
        // for nothing — three zeroes would read as a claim about the
        // collection rather than about the backfill.
        if let librarySize, !librarySize.isEmpty {
            StatsSection("Your library, in reading terms") {
                LibrarySizeSection(size: librarySize)
            }
        }
        // Named apart from "How you spent it" above, which is the reader's own
        // genre mix in the window. This is the shelf's own make-up.
        if let libraryComposition, !libraryComposition.isEmpty {
            StatsSection("What your library is made of", spacing: 18) {
                LibraryCompositionSection(composition: libraryComposition)
            }
        }
    }

    /// The four web tiles first, each opening its drill-in, then the two
    /// figures this surface carries on its own. Pages an hour is not a tile
    /// of its own any more: it is the Pages drill-in's reading-speed line,
    /// where the web keeps it, and a tile that restated one line of the sheet
    /// under it left the grid a cell short.
    private func tiles(_ summary: StatsSummary) -> some View {
        // The drill-in's own delta, so a tile and the sheet behind it state one
        // figure. `nil` on Lifetime, which has no window before all of them.
        func delta(_ metric: DrillMetric) -> String? {
            StatsDrill.delta(for: metric, in: summary)?.label
        }
        return LazyVGrid(
            columns: [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)],
            spacing: 12
        ) {
            WindowTile(
                label: "Books finished",
                value: "\(summary.booksFinished)",
                icon: "checkmark.circle",
                delta: delta(.finished),
                action: { drill = .finished }
            )
            WindowTile(
                label: "Pages read",
                value: Self.pagesValue(summary),
                icon: "doc.text",
                delta: delta(.pages),
                action: { drill = .pages }
            )
            WindowTile(
                label: "Listening",
                value: summary.listeningSeconds > 0
                    ? Format.humanDuration(summary.listeningSeconds) : "\u{2014}",
                icon: "headphones",
                delta: delta(.listening),
                action: { drill = .listening }
            )
            WindowTile(
                label: "Avg rating",
                value: summary.avgStars.map { String(format: "%.1f", $0) } ?? "\u{2014}",
                icon: "star",
                delta: delta(.avgRating),
                action: { drill = .avgRating }
            )
            WindowTile(
                label: "Days active",
                value: summary.activeDays > 0 ? "\(summary.activeDays)" : "\u{2014}",
                icon: "calendar"
            )
            WindowTile(
                label: "Books open",
                value: summary.booksActive > 0 ? "\(summary.booksActive)" : "\u{2014}",
                icon: "book"
            )
        }
        .screenPadding()
    }

    // MARK: - Window labels

    /// What the band's eyebrow calls the period. `StatsRange.label` is the
    /// control's own short form ("Week"); the headline wants the sentence
    /// form, and "Lifetime" is already one.
    static func windowLabel(_ range: StatsRange) -> String {
        switch range {
        case .week: "This week"
        case .month: "This month"
        case .year: "This year"
        case .allTime: "All time"
        }
    }

    /// The window the control currently names, spelled out beside it — a
    /// switcher that says "Week" without saying *which* week is a control
    /// whose effect you have to infer from the figures moving.
    ///
    /// Every bound is read off `asOfDay`, the server's own day, and matches
    /// `window_start_expr` in `db/src/stats/calendar.rs`: Week is the calendar
    /// week to date, opening on the Monday the server's weeks are keyed on —
    /// never the device's `firstWeekday`, which is Sunday in half the world.
    static func rangeCaption(_ summary: StatsSummary) -> String {
        guard let asOf = StatsFormat.wireDay.date(from: summary.asOfDay) else {
            return windowLabel(summary.range)
        }
        switch summary.range {
        case .week:
            // Gregorian `weekday` is 1 for Sunday, so Monday is 2 and Sunday
            // closes the week six days after it.
            let weekday = StatsFormat.utc.component(.weekday, from: asOf)
            let sinceMonday = (weekday + 5) % 7
            guard let monday = StatsFormat.utc.date(byAdding: .day, value: -sinceMonday, to: asOf)
            else { return windowLabel(summary.range) }
            return "Week of \(StatsFormat.day(monday, "d MMM")) to date"
        case .month:
            return StatsFormat.day(asOf, "MMMM yyyy")
        case .year:
            return "\(StatsFormat.day(asOf, "yyyy")) to date"
        case .allTime:
            return "Everything recorded"
        }
    }

    /// The calendar year the goal card labels itself with, taken from the
    /// server's `asOfDay` rather than the device clock so the card and the
    /// count it renders can never straddle different years. `nil` on a server
    /// too old to send the day, which also hides the card.
    static func goalYear(_ summary: StatsSummary) -> String? {
        let day = summary.asOfDay
        guard day.count >= 4 else { return nil }
        return String(day.prefix(4))
    }

    // MARK: - Tile values

    /// A reading rate for display: one decimal under ten pages an hour, whole
    /// pages above. Mirrors the web drill-in's `rate_value` — nobody reads at
    /// 32.4 pages an hour reproducibly, and the decimal would dress an
    /// estimate as a measurement.
    ///
    /// The branch tests the **rounded** figure, not the raw one: 9.96 at one
    /// decimal is "10.0", which is not "under ten" however it got there.
    static func rateValue(_ rate: Double) -> String {
        let oneDecimal = (rate * 10).rounded() / 10
        return oneDecimal < 10
            ? String(format: "%.1f", oneDecimal)
            : String(format: "%.0f", rate.rounded())
    }

    /// The Pages read tile's value. Two empty states, not one: a window whose
    /// only activity was listening turned exactly zero pages — audio has no
    /// page analogue, so that is an answer — while anything else unmeasurable
    /// is a genuine em-dash. Kept in step with the web tile's `pages_value`;
    /// the server owns the `audioOnly` distinction so neither surface invents
    /// its own.
    static func pagesValue(_ summary: StatsSummary) -> String {
        if let pages = summary.pagesRead { return "\(pages)" }
        return summary.pagesDetail.audioOnly ? "0" : "\u{2014}"
    }

    /// The cutover caption, or `nil` when the window is fully covered. Page
    /// progress is differenced from stored positions and none exist before the
    /// ledger began, so a window reaching past that day is only partly
    /// measurable and says so rather than reading as complete.
    ///
    /// Gated on the server's own overlap answer, not on the range: a Year
    /// window in the calendar year after the epoch is fully covered and must
    /// not carry the caveat, while a Week window in the days right after it is
    /// not covered and must.
    static func pagesCutoverNote(_ summary: StatsSummary) -> String? {
        guard summary.pagesDetail.predatesLedger,
            let since = summary.pagesDetail.sinceDay
        else { return nil }
        return "Page tracking began \(since); reading before then isn\u{2019}t counted."
    }

    // MARK: - Standouts

    /// Every standout the window supports, in the same order as the web card,
    /// so a reader switching surfaces reads the same list.
    ///
    /// The two rankings the web card ends with are deliberately absent: this
    /// tab already renders `topAuthors` / `topTags` in full below, and a
    /// one-line restatement above a whole list is noise.
    static func standoutRows(_ summary: StatsSummary) -> [StandoutRow] {
        let s = summary.superlatives
        let book = { (label: String, sup: BookSuperlative?, detail: (Int64) -> String) in
            sup.map { StandoutRow(label: label, headline: $0.title, detail: detail($0.value)) }
        }
        // Zero seconds means the window has no busiest week, whatever date
        // rode along beside it.
        let busiestWeek = summary.busiestWeekSeconds > 0
            ? summary.busiestWeekStart.map {
                StandoutRow(
                    label: "Busiest week",
                    headline: "Week of \(Self.prettyDay($0))",
                    detail: Format.humanDuration(summary.busiestWeekSeconds)
                )
            }
            : nil
        return [
            book("Longest book", s.longestBook, Self.pagesDetail),
            book("Shortest book", s.shortestBook, Self.pagesDetail),
            book("Fastest read", s.fastestRead, Self.daysDetail),
            book("Longest sitting", s.longestSit, Format.humanDuration),
            s.biggestDay.map {
                StandoutRow(
                    label: "Biggest day",
                    headline: Self.prettyDay($0.day),
                    detail: Format.humanDuration($0.seconds)
                )
            },
            busiestWeek,
        ].compactMap { $0 }
    }

    /// A UTC `YYYY-MM-DD` as "14 Nov 2023", passing anything unparseable
    /// through — a malformed day is better company for its figure than none.
    static func prettyDay(_ day: String) -> String {
        guard let date = StatsFormat.wireDay.date(from: day) else { return day }
        return StatsFormat.day(date, "d MMM yyyy")
    }

    /// "412 pages" / "1 page" — the unit is the row's, since
    /// `BookSuperlative.value` carries a bare number.
    static func pagesDetail(_ pages: Int64) -> String {
        StatsFormat.counted(pages, "page")
    }

    /// "in 3 days" / "in a day" — the server already collapses a same-day
    /// read to 1, so zero never reaches here.
    static func daysDetail(_ days: Int64) -> String {
        days == 1 ? "in a day" : "in \(days) days"
    }

    // MARK: - Loading

    private func load(force: Bool = false) async {
        // Captured so a stale answer — the subject or the range moved while
        // this was in flight — is dropped rather than painted over whatever
        // is now picked.
        let requestedSubject = subject
        let requestedRange = range
        // `cacheKey` is `nil` for another reader, so a pull-to-refresh while
        // viewing them deletes nothing and never touches `CacheKey.stats`.
        if force, let key = requestedSubject.cacheKey(requestedRange) {
            await OfflineStore.shared.cacheDelete(key)
        }
        do {
            for try await read in UserDataService.stats(
                range: requestedRange, subject: requestedSubject
            ) {
                guard requestedSubject == subject, requestedRange == range else { return }
                summary = read.value
                failure = nil
                isLoading = false
            }
        } catch {
            guard requestedSubject == subject, requestedRange == range else { return }
            let result = StatsReadFailure(error, subject: requestedSubject)
            failure = result
            // A refusal, or a subject with no replica to fall back on, clears
            // whatever was on screen rather than leaving another window's
            // figures under a new label. Your own stats keep the replica.
            if result == .notSharing || requestedSubject.cacheKey(requestedRange) == nil {
                summary = nil
            }
        }
        if requestedSubject == subject, requestedRange == range { isLoading = false }
    }

    /// Every household reader currently sharing, "you" first. Best-effort: a
    /// failure keeps the previous list, which starts empty — so the picker
    /// stays hidden rather than offering a reader whose `user_id` a server
    /// too old to have `/api/users` wouldn't understand.
    private func loadReaders() async {
        do {
            readers = try await UserDataService.householdReaders()
        } catch {
            // Nothing to say: the picker simply stays as it was.
        }
    }

    /// Best-effort by design: this card is context beside the reader's own
    /// numbers, so a library-size fetch that fails must not take the tab's
    /// error state with it. The cached read lands first and the live one
    /// replaces it, same as `load`.
    private func loadLibrarySize() async {
        do {
            for try await read in UserDataService.librarySize() {
                librarySize = read.value
            }
        } catch {
            // Nothing to say: the section simply doesn't appear.
        }
    }

    /// Best-effort by design, exactly like `loadLibrarySize`.
    private func loadLibraryComposition() async {
        do {
            for try await read in UserDataService.libraryComposition() {
                libraryComposition = read.value
            }
        } catch {
            // Nothing to say: the section simply doesn't appear.
        }
    }

    /// The widest window, for the heatmap alone. Best-effort: the two strips
    /// fall back to the rendered summary's own heatmap if it never lands.
    private func loadStandingSummary() async {
        let requestedSubject = subject
        do {
            for try await read in UserDataService.stats(range: .allTime, subject: requestedSubject) {
                guard requestedSubject == subject else { return }
                standingSummary = read.value
            }
        } catch {
            // Nothing to say: the grid falls back to the window's own days.
        }
    }

    /// Best-effort by design, exactly like `loadLibrarySize`.
    private func loadResumePoints() async {
        let requestedSubject = subject
        do {
            for try await read in UserDataService.recentProgress(subject: requestedSubject) {
                guard requestedSubject == subject else { return }
                resumePoints = read.value
            }
        } catch {
            // Nothing to say: the section simply doesn't appear.
        }
    }
}

/// One standout: what it measures, what won, and by how much. Built by
/// `StatsView.standoutRows`, which is where the units live.
struct StandoutRow: Identifiable, Hashable {
    let label: String
    let headline: String
    let detail: String

    var id: String { label }
}

/// What renders in place of the figures once the picked reader has turned
/// sharing off, or no longer exists.
private struct StatsRefusalView: View {
    let backToYourStats: () -> Void

    var body: some View {
        EmptyStateView(
            icon: "eye.slash",
            title: StatsReadFailure.notSharingTitle,
            actionTitle: "Back to your stats",
            action: backToYourStats
        )
    }
}
