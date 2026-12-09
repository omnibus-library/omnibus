//  ClubNotesMapView.swift
//  The club Notes tab's map of the book and the controls under it, drawn after
//  the Book Map's phone layout: a column per chapter, sized by its share of the
//  book, with its notes as dots (or bars once a column is busy), clubmates'
//  avatars over it and the reader's place as a marker; then the colour filter,
//  the By chapter / All switch, Jump to chapter and the sort. On a phone the map
//  is a picture: assistive tech skips it, and Jump to chapter does its job.

import SwiftUI

struct ClubNotesMapView: View {
    let columns: [MapColumn]
    /// The notes the map shows, by chapter index: the colour filter's, and while searching only the matches.
    let byColumn: [Int: [ClubNoteItem]]
    let searching: Bool
    let readerPercent: Double?
    /// `2 matches in 2 chapters`, while searching.
    var summary: String?

    @Environment(\.palette) private var palette

    private let boxTop: CGFloat = 24
    private let boxHeight: CGFloat = 44
    private var dots: Bool { ClubNotesMap.drawsDots(byColumn) }
    private var busiest: Int { max(byColumn.values.map(\.count).max() ?? 1, 1) }

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            GeometryReader { geometry in
                canvas(frames: frames(width: geometry.size.width), width: geometry.size.width)
            }
            .frame(height: boxTop + boxHeight + (searching ? 4 : 22))
            if searching, let summary {
                HStack(spacing: 6) {
                    RoundedRectangle(cornerRadius: 2).fill(HighlightColor.amber.tint).frame(width: 10, height: 6)
                    Text(summary).font(.ui(12.5)).foregroundStyle(palette.ink2Color)
                }
                .accessibilityIdentifier("club-notes-summary")
            }
        }
        .padding(.horizontal, 12)
        .padding(.top, 8)
        .padding(.bottom, 10)
        .background(palette.bg1Color)
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(palette.line.color, lineWidth: 0.5))
        .accessibilityElement(children: .ignore)
        .accessibilityHidden(true)
    }

    /// Each column's x and width: its share of the book over a minimum width, with gaps that shrink as columns multiply.
    private func frames(width: CGFloat) -> [(x: CGFloat, w: CGFloat)] {
        let count = columns.count
        guard count > 0 else { return [] }
        let gap: CGFloat = count > 24 ? 1 : count > 12 ? 2 : 4
        let minimum: CGFloat = count > 24 ? 2 : 6
        let available = max(width - gap * CGFloat(count - 1), 0)
        let spare = max(available - minimum * CGFloat(count), 0)
        let total = columns.reduce(0) { $0 + $1.weight }
        var x: CGFloat = 0
        return columns.map { column in
            let share = total > 0 ? column.weight / total : 1 / Double(count)
            let w = minimum + spare * share
            defer { x += w + gap }
            return (x, w)
        }
    }

    private func canvas(frames: [(x: CGFloat, w: CGFloat)], width: CGFloat) -> some View {
        ZStack(alignment: .topLeading) {
            ForEach(Array(columns.enumerated()), id: \.element.id) { offset, column in
                let frame = frames[offset]
                let notes = byColumn[column.index] ?? []
                let dimmed = searching && notes.isEmpty
                RoundedRectangle(cornerRadius: 5)
                    .fill(palette.bg2Color)
                    .frame(width: frame.w, height: boxHeight)
                    .offset(x: frame.x, y: boxTop)
                    .opacity(dimmed ? 0.35 : 1)
                marks(notes, frame: frame)
                if searching, !notes.isEmpty {
                    Text("\(notes.count)")
                        .font(.ui(11, weight: .medium))
                        .foregroundStyle(palette.accentColor)
                        .offset(x: frame.x + 2, y: 6)
                } else if !searching {
                    avatars(notes).offset(x: frame.x + 1, y: 2)
                }
                if !searching, showsLabel(offset) {
                    Text("\(column.index + 1)")
                        .font(.ui(11))
                        .foregroundStyle(palette.ink2Color)
                        .offset(x: frame.x + 1, y: boxTop + boxHeight + 5)
                }
            }
            marker(frames: frames, width: width)
        }
    }

    /// Every label up to twelve columns; past that, the first and the last.
    private func showsLabel(_ offset: Int) -> Bool {
        columns.count <= 12 || offset == 0 || offset == columns.count - 1
    }

    @ViewBuilder
    private func marks(_ notes: [ClubNoteItem], frame: (x: CGFloat, w: CGFloat)) -> some View {
        if dots {
            let size: CGFloat = 7, step: CGFloat = 11
            let perRow = max(Int((frame.w - 8 + (step - size)) / step), 1)
            ForEach(Array(notes.enumerated()), id: \.element.id) { index, note in
                Circle()
                    .fill(note.color.tint)
                    .frame(width: size, height: size)
                    .offset(
                        x: frame.x + 4 + CGFloat(index % perRow) * step,
                        y: boxTop + boxHeight - 6 - size - CGFloat(index / perRow) * step
                    )
            }
        } else if !notes.isEmpty {
            let height = (boxHeight - 8) * CGFloat(notes.count) / CGFloat(busiest)
            VStack(spacing: 0) {
                ForEach(ClubNotesMap.colours.reversed(), id: \.self) { colour in
                    let share = notes.filter { $0.color == colour }.count
                    if share > 0 {
                        Rectangle().fill(colour.tint).frame(height: height * CGFloat(share) / CGFloat(notes.count))
                    }
                }
            }
            .frame(width: max(frame.w - 6, 1), height: height)
            .clipShape(RoundedRectangle(cornerRadius: 2))
            .offset(x: frame.x + 3, y: boxTop + boxHeight - 4 - height)
        }
    }

    /// Up to three clubmates with notes in the column, then `+N`.
    @ViewBuilder
    private func avatars(_ notes: [ClubNoteItem]) -> some View {
        let people = notes.compactMap(\.clubmate).reduce(into: [ClubPerson]()) { seen, person in
            if !seen.contains(where: { $0.userId == person.userId }) { seen.append(person) }
        }
        if !people.isEmpty {
            HStack(spacing: -5) {
                ForEach(people.prefix(3), id: \.userId) { person in
                    UserAvatar(id: person.userId, name: person.name, hasAvatar: person.hasAvatar, size: 16)
                }
                if people.count > 3 {
                    Text("+\(people.count - 3)")
                        .font(.ui(10, weight: .medium))
                        .foregroundStyle(palette.ink2Color)
                        .padding(.leading, 8)
                }
            }
        }
    }

    /// `62%` over a line at the reader's place, kept inside the map.
    @ViewBuilder
    private func marker(frames: [(x: CGFloat, w: CGFloat)], width: CGFloat) -> some View {
        if let readerPercent, let at = columns.lastIndex(where: { $0.start <= readerPercent }) ?? columns.indices.first {
            let column = columns[at]
            let frame = frames[at]
            let within = column.weight > 0 ? min(max((readerPercent - column.start) / column.weight, 0), 1) : 0
            let x = frame.x + frame.w * within
            Rectangle()
                .fill(palette.ink0Color)
                .frame(width: 1.5, height: boxHeight + 8)
                .offset(x: x - 0.75, y: boxTop - 4)
            Text("\(Int(readerPercent))%")
                .font(.ui(12, weight: .semibold))
                .foregroundStyle(palette.bg1Color)
                .padding(.horizontal, 7)
                .padding(.vertical, 1)
                .background(Capsule().fill(palette.ink0Color))
                .fixedSize()
                .frame(width: 44)
                .offset(x: min(max(x - 22, 0), max(width - 44, 0)), y: 0)
        }
    }
}

// MARK: - Controls

/// All, then the five colours: one tap narrows the tab to a colour.
struct NoteColourFilter: View {
    @Binding var colour: HighlightColor?

    @Environment(\.palette) private var palette

    var body: some View {
        HStack(spacing: 0) {
            Button { pick(nil) } label: {
                Text("All")
                    .font(.ui(15))
                    .foregroundStyle(colour == nil ? palette.ink0Color : palette.ink1Color)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 8)
                    .background(Capsule().fill(colour == nil ? palette.bg2Color : .clear))
                    .contentShape(Capsule())
            }
            .buttonStyle(.plain)
            .accessibilityAddTraits(colour == nil ? .isSelected : [])
            .accessibilityIdentifier("club-notes-colour-all")
            ForEach(ClubNotesMap.colours, id: \.self) { choice in
                Spacer(minLength: 0)
                Button { pick(choice) } label: {
                    Circle()
                        .fill(choice.tint)
                        .frame(width: 13, height: 13)
                        .overlay {
                            if colour == choice { Circle().strokeBorder(palette.ink0Color, lineWidth: 2).frame(width: 21, height: 21) }
                        }
                        .frame(width: 40, height: 36)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(choice.label)
                .accessibilityAddTraits(colour == choice ? .isSelected : [])
                .accessibilityIdentifier("club-notes-colour-\(choice.rawValue)")
            }
        }
        .padding(4)
        .padding(.trailing, 6)
        .background(Capsule().fill(palette.bg1Color))
        .overlay(Capsule().strokeBorder(palette.line.color, lineWidth: 0.5))
    }

    private func pick(_ choice: HighlightColor?) {
        Haptics.select()
        colour = choice
    }
}

/// How the tab lists its notes: by chapter, or one list.
enum NotesLayout: String {
    case chapters, all
}

/// By chapter / All, then Jump to chapter (by chapter) or the sort (all).
struct NotesLayoutRow: View {
    @Binding var layout: NotesLayout
    @Binding var sort: NoteSort
    /// The chapters with notes, for Jump to chapter.
    let jumpTargets: [ClubNoteGroup]
    let onJump: (ClubNoteGroup) -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        HStack(spacing: 8) {
            HStack(spacing: 2) {
                segment(.chapters, "By chapter", "list.bullet.indent")
                segment(.all, "All", "list.bullet")
            }
            .padding(3)
            .background(Capsule().fill(palette.bg1Color))
            .overlay(Capsule().strokeBorder(palette.line.color, lineWidth: 0.5))
            Spacer(minLength: 0)
            switch layout {
            case .chapters:
                if !jumpTargets.isEmpty {
                    Menu {
                        ForEach(jumpTargets) { group in
                            Button(ClubChapterRow.eyebrow(group).map { "\($0) \u{b7} \(ClubChapterRow.title(group))" }
                                ?? ClubChapterRow.title(group)) { onJump(group) }
                        }
                    } label: {
                        pill("Jump to chapter")
                    }
                    .accessibilityIdentifier("club-notes-jump")
                }
            case .all:
                Menu {
                    Picker("Sort", selection: $sort) {
                        ForEach(NoteSort.allCases) { Text($0.label).tag($0) }
                    }
                } label: {
                    pill(sort.label)
                }
                .accessibilityLabel("Sort, \(sort.label)")
                .accessibilityIdentifier("club-notes-sort")
            }
        }
    }

    private func segment(_ value: NotesLayout, _ title: String, _ symbol: String) -> some View {
        let on = layout == value
        return Button {
            Haptics.select()
            layout = value
        } label: {
            HStack(spacing: 6) {
                Image(systemName: symbol).font(.system(size: 12, weight: .medium))
                Text(title).font(.ui(14)).lineLimit(1).fixedSize()
            }
            .foregroundStyle(on ? palette.ink0Color : palette.ink1Color)
            .padding(.horizontal, 11)
            .padding(.vertical, 8)
            .background(Capsule().fill(on ? palette.bg2Color : .clear))
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
        .accessibilityIdentifier("club-notes-layout-\(value.rawValue)")
    }

    private func pill(_ title: String) -> some View {
        HStack(spacing: 6) {
            Text(title).font(.ui(14)).lineLimit(1).fixedSize()
            Image(systemName: "chevron.down").font(.system(size: 11, weight: .semibold)).foregroundStyle(palette.ink2Color)
        }
        .foregroundStyle(palette.ink1Color)
        .padding(.horizontal, 12)
        .frame(minHeight: 44)
        .background(Capsule().fill(palette.bg1Color).padding(.vertical, 2))
        .overlay(Capsule().strokeBorder(palette.line.color, lineWidth: 0.5).padding(.vertical, 2))
        .contentShape(Capsule())
    }
}

/// The search field the tab swaps in for its heading, and the scope under it.
struct NoteSearchBar: View {
    @Binding var query: String
    @Binding var scope: NoteScope
    let onClose: () -> Void

    @Environment(\.palette) private var palette
    @FocusState private var focused: Bool

    var body: some View {
        VStack(spacing: 8) {
            HStack(spacing: 9) {
                Image(systemName: "magnifyingglass").font(.system(size: 15, weight: .medium)).foregroundStyle(palette.ink1Color)
                TextField("", text: $query, prompt: Text("Search passages and notes").foregroundStyle(palette.ink2Color))
                    .font(.ui(16))
                    .foregroundStyle(palette.ink0Color)
                    .tint(palette.accentColor)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.search)
                    .focused($focused)
                    .accessibilityIdentifier("club-notes-search-field")
                Button(action: onClose) {
                    Image(systemName: "xmark.circle.fill")
                        .font(.system(size: 17))
                        .foregroundStyle(palette.ink2Color)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .padding(.trailing, -12)
                .accessibilityLabel("Clear search")
                .accessibilityIdentifier("club-notes-search-clear")
            }
            .padding(.leading, 14)
            .padding(.trailing, 12)
            .frame(height: 44)
            .background(Capsule().fill(palette.bg1Color))
            .overlay(Capsule().strokeBorder(palette.line.color, lineWidth: 0.5))

            SharedSlackRow(spacing: 2) {
                ForEach(NoteScope.allCases) { choice in
                    let on = scope == choice
                    Button {
                        Haptics.select()
                        scope = choice
                    } label: {
                        Text(choice.label)
                            .font(.ui(14.5))
                            .lineLimit(1)
                            .fixedSize()
                            .foregroundStyle(on ? palette.ink0Color : palette.ink1Color)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 8)
                            .frame(maxWidth: .infinity)
                            .background(Capsule().fill(on ? palette.bg2Color : .clear))
                            .contentShape(Capsule())
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(on ? .isSelected : [])
                    .accessibilityIdentifier("club-notes-scope-\(choice.rawValue)")
                }
            }
            .padding(3)
            .background(Capsule().fill(palette.bg1Color))
            .overlay(Capsule().strokeBorder(palette.line.color, lineWidth: 0.5))
        }
        .onAppear { focused = true }
    }
}

/// Its children at their natural widths, with the spare width shared among them
/// equally: a long label keeps its padding instead of being squeezed into an equal third.
struct SharedSlackRow: Layout {
    var spacing: CGFloat = 0

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let sizes = subviews.map { $0.sizeThatFits(.unspecified) }
        let natural = sizes.reduce(0) { $0 + $1.width } + spacing * CGFloat(max(subviews.count - 1, 0))
        return CGSize(width: max(proposal.width ?? natural, natural), height: sizes.map(\.height).max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let sizes = subviews.map { $0.sizeThatFits(.unspecified) }
        let natural = sizes.reduce(0) { $0 + $1.width } + spacing * CGFloat(max(subviews.count - 1, 0))
        let slack = max(bounds.width - natural, 0) / CGFloat(max(subviews.count, 1))
        var x = bounds.minX
        for (subview, size) in zip(subviews, sizes) {
            let width = size.width + slack
            subview.place(
                at: CGPoint(x: x, y: bounds.midY), anchor: .leading,
                proposal: ProposedViewSize(width: width, height: bounds.height)
            )
            x += width + spacing
        }
    }
}
