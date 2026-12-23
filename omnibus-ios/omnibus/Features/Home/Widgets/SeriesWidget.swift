//  SeriesWidget.swift
//  The series the reader is partway through: a fan of its covers, its name, the
//  next book, a segment per book, and from 3x1 a button to start or resume the
//  next one. A row opens the series, the header the series list.

import SwiftUI

/// What the control on a series row says: Start for a next book with no position, Resume with one.
enum SeriesControl: Equatable {
    case start, resume
}

/// Where the control sends the reader; the player gets a file only when the reader's place is in one.
enum SeriesOpen: Equatable {
    case reader, player(fileID: Int64?), bookDetail
}

/// One series as its row shows it.
struct SeriesRow: Equatable {
    var id: Int64
    var name: String
    var nextNumber: String
    var nextTitle: String
    /// One per book in reading order, true for a book the reader has finished.
    var segments: [Bool]
    var nextBook: Book?
    /// The reader's place in the next book, which says whether to resume in the reader or the player.
    var nextReading: SeriesBookReading?
    var books: [Book]

    var control: SeriesControl { nextReading?.percent == nil ? .start : .resume }
}

func seriesRow(_ series: SeriesInProgress) -> SeriesRow {
    let index = series.books.firstIndex { $0.uuid == series.nextBookUUID }
    let next = index.map { series.books[$0] }
    let state = { (uuid: String) in series.reading.first { $0.bookUUID == uuid } }
    return SeriesRow(
        id: series.id, name: series.name,
        nextNumber: next?.seriesIndex?.nilIfBlank ?? String((index ?? -1) + 1),
        nextTitle: next?.displayTitle ?? "",
        segments: series.books.map { state($0.uuid)?.status == "finished" },
        nextBook: next, nextReading: state(series.nextBookUUID), books: series.books)
}

/// Where the reader's place says to resume, as `resumeFromHome` decides, when the book has a file for it;
/// else the reader for an EPUB, else the player for an audiobook, else the book's page.
func seriesOpen(for book: Book, reading: SeriesBookReading?) -> SeriesOpen {
    switch reading?.format {
    case .audio where book.hasAudiobook: return .player(fileID: reading?.bookFileID)
    case .epub where book.hasEbook: return .reader
    default: break
    }
    if book.hasEpub { return .reader }
    if book.hasAudiobook { return .player(fileID: nil) }
    return .bookDetail
}

/// One series up to 3x1, two with a second row.
func seriesRowCount(size: WidgetSize) -> Int { size.rows > 1 ? 2 : 1 }

/// The Start or Resume control needs three columns to fit beside a row.
func showsSeriesControl(size: WidgetSize) -> Bool { size.columns == 3 }

struct SeriesWidget: View {
    let item: HomeItem
    let state: WidgetState<[SeriesInProgress]>
    let retry: () -> Void

    @Environment(\.openDestination) private var openDestination
    @Environment(\.palette) private var palette

    var body: some View {
        WidgetFrame(
            item: item, state: state,
            trailing: { series in
                item.size == .oneByOne || series.isEmpty ? nil : .label(series.count == 1 ? "In progress" : "\(series.count) in progress")
            },
            open: open, retry: retry
        ) { series in
            if series.isEmpty {
                WidgetNudge(text: "No series in progress", open: open)
            } else {
                content(series.prefix(seriesRowCount(size: item.size)).map(seriesRow))
            }
        }
    }

    private func open() { openDestination(.seriesIndex) }

    @ViewBuilder
    private func content(_ rows: [SeriesRow]) -> some View {
        if item.size == .oneByOne, let row = rows.first {
            Button { openDestination(.series(id: row.id)) } label: {
                VStack(alignment: .leading, spacing: 4) {
                    FittedCoverFan(books: row.books, maxCoverWidth: 26)
                    Text("\(row.name) \u{b7} \(row.segments.filter { $0 }.count) of \(row.segments.count)")
                        .font(.ui(10.5))
                        .foregroundStyle(palette.ink1Color)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        } else {
            VStack(alignment: .leading, spacing: 8) {
                ForEach(rows, id: \.id) { row in
                    if row.id != rows.first?.id { Rectangle().fill(palette.line2Color).frame(height: 1) }
                    rowView(row)
                }
                Spacer(minLength: 0)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
    }

    private func fill(_ row: SeriesRow) -> Color {
        row.nextBook.map { OKLCH(0.80, CoverIdentity($0).tone.c * 0.95, CoverIdentity($0).tone.h).color } ?? palette.accentColor
    }

    private func rowView(_ row: SeriesRow) -> some View {
        HStack(spacing: 10) {
            Button { openDestination(.series(id: row.id)) } label: {
                HStack(spacing: 10) {
                    FittedCoverFan(books: row.books, maxCoverWidth: 32)
                    // The segments go first when the card runs short, then the line naming the next book.
                    ViewThatFits(in: .vertical) {
                        rowLines(row, upNext: true, segments: true)
                        rowLines(row, upNext: true, segments: false)
                        rowLines(row, upNext: false, segments: false)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("\(row.name), up next book \(row.nextNumber)")
            if showsSeriesControl(size: item.size), let next = row.nextBook {
                controlButton(row.control, next: next, reading: row.nextReading, tint: fill(row))
            }
        }
    }

    private func rowLines(_ row: SeriesRow, upNext: Bool, segments showsSegments: Bool) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(row.name)
                .font(.display(20, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
                .lineLimit(1)
            if upNext {
                Text("Up next \u{b7} Book \(row.nextNumber)\(row.nextTitle.isEmpty ? "" : " \u{b7} \(row.nextTitle)")")
                    .font(.ui(11))
                    .foregroundStyle(palette.ink2Color)
                    .lineLimit(1)
            }
            if showsSegments { segments(row) }
            if item.size.rows > 1 {
                Text("\(row.segments.filter { $0 }.count) of \(row.segments.count) read")
                    .font(.ui(10))
                    .foregroundStyle(palette.ink2Color)
            }
        }
    }

    private func segments(_ row: SeriesRow) -> some View {
        HStack(spacing: 2) {
            ForEach(Array(row.segments.enumerated()), id: \.offset) { _, done in
                Capsule().fill(done ? fill(row) : palette.bg3Color).frame(height: 3)
            }
        }
        .accessibilityHidden(true)
    }

    private func controlButton(
        _ control: SeriesControl, next: Book, reading: SeriesBookReading?, tint: Color
    ) -> some View {
        Button { start(next, reading: reading) } label: {
            Text(control == .resume ? "Resume" : "Start")
                .font(.ui(13, weight: .semibold))
                .foregroundStyle(OKLCH(0.18, 0.02, CoverIdentity(next).tone.h).color)
                .frame(width: 84, height: 32)
                .background(Capsule().fill(tint))
                .padding(.vertical, 6)
                .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle())
        .padding(.vertical, -6)
        .accessibilityLabel("\(control == .resume ? "Resume" : "Start") \(next.displayTitle)")
    }

    private func start(_ book: Book, reading: SeriesBookReading?) {
        Haptics.tap()
        switch seriesOpen(for: book, reading: reading) {
        case .reader: Presentation.shared.openReader(book)
        case let .player(fileID): Presentation.shared.openPlayer(book, fileID: fileID)
        case .bookDetail: openDestination(.book(uuid: book.uuid))
        }
    }
}
