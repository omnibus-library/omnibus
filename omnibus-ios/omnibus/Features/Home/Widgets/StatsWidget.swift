//  StatsWidget.swift
//  One figure the reader picks, and from 2x1 the last week's reading as seven
//  bars. At 2x2 a second figure joins it (the streak beside minutes today, else
//  today's minutes against the goal) and at 3x2 a column of the year's books and
//  the month's hours. A second figure is never one the headline already shows.

import SwiftUI

enum StatsHeadline: Equatable {
    case streak(Int64)
    case booksThisYear(Int64)
    /// Minutes read and listened today, against the goal when one is set.
    case minutes(today: Int64, goal: Int64?)
    case hours(Double)
    case sessions(Int64)
}

/// What the second slot at 2x2 holds beside the headline.
enum StatsSecondary: Equatable {
    case empty
    case streak(Int64)
    case goalRing(minutes: Int64, goal: Int64?)
}

enum StatsMonthBlock: Equatable {
    case booksThisYear(Int64)
    case hoursThisMonth(Double)
}

/// The glyph a 1x1 marks its figure with, beside the big number; larger cards say it in words.
func statsFigureGlyph(_ figure: StatsFigure) -> HomeGlyphShape {
    switch figure {
    case .streak: .sparkle
    case .booksThisYear: .finished
    case .minutesToday, .hoursThisMonth: .barChart
    case .sessionsThisWeek: .note
    }
}

/// Whether a 1x1's content is wide enough for the figure glyph beside its number.
func statsFigureGlyphFits(width: CGFloat) -> Bool { width >= 80 }

func roundedToTenth(_ value: Double) -> Double { (value * 10).rounded() / 10 }

/// The headline `figure` reads off `summary`, which was loaded for that figure's range.
func statsHeadline(figure: StatsFigure, summary: StatsSummary) -> StatsHeadline {
    switch figure {
    case .streak: .streak(summary.currentStreakDays)
    case .booksThisYear: .booksThisYear(summary.booksThisYear ?? 0)
    case .minutesToday:
        .minutes(today: summary.dailyGoals.minutesToday ?? 0, goal: summary.dailyGoals.minutes?.target)
    case .hoursThisMonth:
        .hours(roundedToTenth(Double(summary.readingSeconds + summary.listeningSeconds) / 3600))
    case .sessionsThisWeek: .sessions(summary.sessions)
    }
}

/// The second figure from 2x2: the streak when the headline is minutes today (never the minutes
/// again), else today's minutes against the goal.
func statsSecondary(figure: StatsFigure, summary: StatsSummary, size: WidgetSize) -> StatsSecondary {
    guard size.rows > 1 else { return .empty }
    if figure == .minutesToday {
        return summary.currentStreakDays > 0 ? .streak(summary.currentStreakDays) : .empty
    }
    guard let minutes = summary.dailyGoals.minutesToday else { return .empty }
    return .goalRing(minutes: minutes, goal: summary.dailyGoals.minutes?.target)
}

/// The 3x2's month column: the year's books and the month's hours, leaving out the headline's own.
func statsMonthColumn(figure: StatsFigure, data: StatsData) -> [StatsMonthBlock] {
    var blocks: [StatsMonthBlock] = []
    if figure != .booksThisYear, let books = data.figure.booksThisYear {
        blocks.append(.booksThisYear(books))
    }
    if figure != .hoursThisMonth, let month = data.month {
        blocks.append(.hoursThisMonth(roundedToTenth(Double(month.readingSeconds + month.listeningSeconds) / 3600)))
    }
    return blocks
}

/// Seconds read and listened on each of the seven days ending on `asOf`, oldest first; a day with none is zero.
func weekBars(_ days: [DayActivity], asOf: String) -> [Int64] {
    let week = weekDays(endingAt: asOf).map { StatsFormat.wireDay.string(from: $0) }
    guard week.count == 7 else { return Array(repeating: 0, count: 7) }
    let seconds = Dictionary(days.map { ($0.day, $0.seconds) }, uniquingKeysWith: +)
    return week.map { seconds[$0] ?? 0 }
}

/// The week's bars off the all-time heatmap, since a Week summary's starts at Monday; the figure's own days stand in until it lands.
func statsBars(_ data: StatsData) -> [Int64] {
    weekBars((data.standing ?? data.figure).heatmap, asOf: data.figure.asOfDay)
}

/// The narrow weekday of each of the seven days ending on `day`, oldest first.
func weekdayLetters(endingAt day: String) -> [String] {
    let week = weekDays(endingAt: day)
    guard week.count == 7 else { return Array(repeating: "", count: 7) }
    return week.map { StatsFormat.day($0, "EEEEE") }
}

func yearName(of day: String) -> String? {
    StatsFormat.wireDay.date(from: day).map { StatsFormat.day($0, "yyyy") }
}

func monthName(of day: String) -> String? {
    StatsFormat.wireDay.date(from: day).map { StatsFormat.day($0, "MMMM") }
}

private func weekDays(endingAt day: String) -> [Date] {
    guard let end = StatsFormat.wireDay.date(from: day) else { return [] }
    return (0..<7).reversed().compactMap { StatsFormat.utc.date(byAdding: .day, value: -$0, to: end) }
}

/// A headline's big value and the caption under it.
struct StatsText: Equatable {
    var value: String
    var caption: String
}

func statsText(_ headline: StatsHeadline, size: WidgetSize, asOf: String) -> StatsText {
    switch headline {
    case let .streak(days):
        return StatsText(value: "\(days)", caption: "day streak")
    case let .booksThisYear(books):
        return StatsText(value: "\(books)", caption: "books in \(yearName(of: asOf) ?? "this year")")
    case let .sessions(sessions):
        return StatsText(value: "\(sessions)", caption: "sessions this week")
    case let .hours(hours):
        let value = hours.truncatingRemainder(dividingBy: 1) == 0 ? "\(Int(hours))h" : String(format: "%.1fh", hours)
        return StatsText(value: value, caption: "read in \(monthName(of: asOf) ?? "this month")")
    case let .minutes(today, goal):
        if size == .oneByOne {
            return StatsText(value: "\(today)", caption: goal.map { "of \($0) min today" } ?? "min today")
        }
        return StatsText(value: "\(today)m", caption: goal.map { "today \u{b7} goal \($0)m" } ?? "today")
    }
}

struct StatsWidget: View {
    let item: HomeItem
    let state: WidgetState<StatsData>
    let retry: () -> Void

    @Environment(\.openDestination) private var openDestination
    @Environment(\.palette) private var palette

    private var figure: StatsFigure { StatsFigure.from(item.optionValue) }

    var body: some View {
        WidgetFrame(item: item, state: state, open: open, retry: retry) { data in
            let text = statsText(
                statsHeadline(figure: figure, summary: data.figure), size: item.size, asOf: data.figure.asOfDay)
            Button(action: open) { content(data, text: text) }
                .buttonStyle(.plain)
                .accessibilityElement(children: .ignore)
                .accessibilityLabel("\(text.value) \(text.caption)")
        }
    }

    private func open() { openDestination(.stats) }

    @ViewBuilder
    private func content(_ data: StatsData, text: StatsText) -> some View {
        let summary = data.figure
        let bars = statsBars(data)
        let streak = summary.currentStreakDays > 0 && figure != .streak ? summary.currentStreakDays : nil
        switch item.size {
        case .oneByOne:
            GeometryReader { space in
                VStack(alignment: .leading, spacing: 1) {
                    Spacer(minLength: 0)
                    // The figure's glyph at the card's trailing edge, level with the number, where the card has room.
                    HStack(alignment: .firstTextBaseline, spacing: 4) {
                        Text(text.value)
                            .font(.display(30, weight: .semibold))
                            .foregroundStyle(palette.ink0Color)
                            .lineLimit(1)
                            .minimumScaleFactor(0.7)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        if statsFigureGlyphFits(width: space.size.width) {
                            HomeGlyph(statsFigureGlyph(figure), size: 16)
                                .foregroundStyle(palette.accentColor)
                        }
                    }
                    Text(text.caption)
                        .font(.ui(11))
                        .foregroundStyle(palette.ink2Color)
                        .lineLimit(2)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
            }
        case .twoByOne, .threeByOne:
            HStack(alignment: .bottom, spacing: 8) {
                // The streak goes when the card runs short.
                ViewThatFits(in: .vertical) {
                    stripLines(text, streak: streak)
                    stripLines(text, streak: nil)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomLeading)
                weekBarsView(bars, wide: item.size == .threeByOne)
            }
        case .twoByTwo:
            tall(data, text: text, bars: bars, asOf: summary.asOfDay)
        case .threeByTwo:
            HStack(spacing: 8) {
                tall(data, text: text, bars: bars, asOf: summary.asOfDay)
                Rectangle().fill(palette.lineColor).frame(width: 1)
                monthColumn(data)
                    .frame(width: 100, alignment: .leading)
            }
        }
    }

    private func stripLines(_ text: StatsText, streak: Int64?) -> some View {
        VStack(alignment: .leading, spacing: 1) {
            Text(text.value)
                .font(.display(26, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
                .lineLimit(1)
            Text(text.caption)
                .font(.ui(11))
                .foregroundStyle(palette.ink2Color)
                .lineLimit(1)
            if let streak { streakLine(streak) }
        }
    }

    private func streakLine(_ days: Int64) -> some View {
        Text("\(days)-day streak")
            .font(.ui(11, weight: .semibold))
            .foregroundStyle(palette.accentColor)
            .lineLimit(1)
    }

    /// Seven bars up to 54pt tall, or as tall as the card leaves: past days in bg3 and today in the accent.
    private func weekBarsView(_ bars: [Int64], wide: Bool) -> some View {
        let gap: CGFloat = wide ? 8 : 4
        let barWidth: CGFloat = wide ? 12 : 8
        let busiest = max(bars.max() ?? 0, 1)
        return GeometryReader { space in
            HStack(alignment: .bottom, spacing: gap) {
                ForEach(Array(bars.enumerated()), id: \.offset) { index, seconds in
                    RoundedRectangle(cornerRadius: 3, style: .continuous)
                        .fill(index == bars.count - 1 ? palette.accentColor : palette.bg3Color)
                        .frame(width: barWidth, height: max(4, space.size.height * CGFloat(seconds) / CGFloat(busiest)))
                }
            }
            .frame(maxHeight: .infinity, alignment: .bottom)
        }
        .frame(width: barWidth * CGFloat(bars.count) + gap * CGFloat(max(bars.count - 1, 0)))
        .frame(maxHeight: 54)
        .accessibilityHidden(true)
    }

    private func tall(_ data: StatsData, text: StatsText, bars: [Int64], asOf: String) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .center, spacing: 8) {
                VStack(alignment: .leading, spacing: 1) {
                    Text(text.value)
                        .font(.display(40, weight: .semibold))
                        .foregroundStyle(palette.ink0Color)
                        .lineLimit(1)
                        .minimumScaleFactor(0.6)
                    Text(text.caption)
                        .font(.ui(12))
                        .foregroundStyle(palette.ink2Color)
                        .lineLimit(2)
                }
                Spacer(minLength: 0)
                secondary(statsSecondary(figure: figure, summary: data.figure, size: item.size))
            }
            Spacer(minLength: 0)
            dayBars(bars, asOf: asOf)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    @ViewBuilder
    private func secondary(_ secondary: StatsSecondary) -> some View {
        switch secondary {
        case .empty:
            EmptyView()
        case let .streak(days):
            VStack(alignment: .trailing, spacing: 0) {
                Text("\(days)")
                    .font(.display(28, weight: .semibold))
                    .foregroundStyle(palette.accentColor)
                Text("day streak")
                    .font(.ui(11))
                    .foregroundStyle(palette.ink2Color)
            }
        case let .goalRing(minutes, goal):
            StatsGoalRing(minutes: minutes, goal: goal)
        }
    }

    /// Seven bars up to 60pt tall, each over the letter of its weekday.
    private func dayBars(_ bars: [Int64], asOf: String) -> some View {
        let letters = weekdayLetters(endingAt: asOf)
        let busiest = max(bars.max() ?? 0, 1)
        return HStack(alignment: .bottom, spacing: 0) {
            ForEach(Array(bars.enumerated()), id: \.offset) { index, seconds in
                VStack(spacing: 4) {
                    RoundedRectangle(cornerRadius: 3, style: .continuous)
                        .fill(index == bars.count - 1 ? palette.accentColor : palette.bg3Color)
                        .frame(width: 18, height: max(4, 60 * CGFloat(seconds) / CGFloat(busiest)))
                        .frame(height: 60, alignment: .bottom)
                    Text(letters[index])
                        .font(.monoUI(9))
                        .foregroundStyle(palette.ink2Color)
                }
                .frame(maxWidth: .infinity)
            }
        }
        .accessibilityHidden(true)
    }

    private func monthColumn(_ data: StatsData) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            ForEach(Array(statsMonthColumn(figure: figure, data: data).enumerated()), id: \.offset) { _, block in
                VStack(alignment: .leading, spacing: 0) {
                    switch block {
                    case let .booksThisYear(books):
                        monthBlock("\(books)", "books in \(yearName(of: data.figure.asOfDay) ?? "this year")")
                    case let .hoursThisMonth(hours):
                        monthBlock(
                            hours.truncatingRemainder(dividingBy: 1) == 0 ? "\(Int(hours))h" : String(format: "%.1fh", hours),
                            "read this month")
                    }
                }
            }
        }
        .frame(maxHeight: .infinity, alignment: .center)
    }

    @ViewBuilder
    private func monthBlock(_ value: String, _ caption: String) -> some View {
        Text(value)
            .font(.display(24, weight: .semibold))
            .foregroundStyle(palette.ink0Color)
            .lineLimit(1)
        Text(caption)
            .font(.ui(10.5))
            .foregroundStyle(palette.ink2Color)
            .lineLimit(2)
    }
}

/// A ring of today's minutes against the goal, the minutes inside; with no goal it is only the track.
private struct StatsGoalRing: View {
    let minutes: Int64
    let goal: Int64?

    @Environment(\.palette) private var palette

    private var fraction: CGFloat {
        guard let goal, goal > 0 else { return 0 }
        return min(1, CGFloat(minutes) / CGFloat(goal))
    }

    var body: some View {
        ZStack {
            Circle().stroke(palette.bg3Color, lineWidth: 7)
            Circle()
                .trim(from: 0, to: fraction)
                .stroke(palette.accentColor, style: StrokeStyle(lineWidth: 7, lineCap: .round))
                .rotationEffect(.degrees(-90))
            Text("\(minutes)m")
                .font(.display(20, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
        }
        .padding(3.5)
        .frame(width: 72, height: 72)
        .accessibilityHidden(true)
    }
}
