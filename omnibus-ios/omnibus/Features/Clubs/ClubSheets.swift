//  ClubSheets.swift
//  The sheets the club page opens: Invite a reader, Hand over ownership,
//  Finish the book, and the library search that picks or suggests a book.

import SwiftUI

/// A write's failure, said inside the sheet that made it; the page's alert can't show over a sheet.
/// Cleared as the sheet goes, so the page doesn't say it again.
struct ClubWriteError: View {
    let model: ClubDetailModel

    @Environment(\.palette) private var palette

    var body: some View {
        Group {
            if let error = model.writeError {
                Text(error)
                    .font(.ui(13.5))
                    .foregroundStyle(palette.badColor)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.vertical, Spacing.sm)
                    .accessibilityIdentifier("club-sheet-error")
            }
        }
        .onDisappear { model.writeError = nil }
    }
}

// MARK: - Invite a reader

/// Searches the server's readers who aren't in the club; a row turns to Invited in place.
struct InviteReaderSheet: View {
    let model: ClubDetailModel

    @Environment(\.palette) private var palette
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    @State private var people: [ClubPerson]?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 0) {
                    ClubWriteError(model: model)
                    if let people {
                        if people.isEmpty {
                            Text(query.nilIfBlank == nil ? "Everyone here is in the club." : "No one matches.")
                                .font(.ui(14))
                                .foregroundStyle(palette.ink2Color)
                                .padding(.top, 30)
                        }
                        ForEach(people) { person in
                            row(person)
                            Hairline()
                        }
                    } else {
                        LoadingView().frame(height: 160)
                    }
                }
                .screenPadding()
            }
            .scrollDismissesKeyboard(.interactively)
            .background(ScreenBackground())
            .safeAreaInset(edge: .top, spacing: 0) {
                SearchField(text: $query, prompt: "Search readers", identifier: "club-invite-search")
                    .screenPadding()
                    .padding(.vertical, Spacing.sm)
                    .background(ScreenBackground())
            }
            .navigationTitle("Invite a reader")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button { dismiss() } label: { Image(systemName: "xmark") }
                        .accessibilityLabel("Close")
                }
            }
        }
        .presentationDetents([.large])
        .task(id: query) {
            if people != nil { try? await Task.sleep(for: .milliseconds(250)) }
            guard !Task.isCancelled else { return }
            let found = await model.invitable(query)
            guard !Task.isCancelled else { return }
            people = found
        }
        .onDisappear { model.endInviting() }
    }

    private func row(_ person: ClubPerson) -> some View {
        HStack(spacing: 12) {
            UserAvatar(id: person.userId, name: person.name, hasAvatar: person.hasAvatar, size: 36)
            Text(person.name)
                .font(.ui(15.5, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
            Spacer(minLength: 0)
            if model.invitedNow.contains(person.userId) {
                Text("Invited")
                    .font(.ui(14))
                    .foregroundStyle(palette.ink2Color)
                    .accessibilityIdentifier("club-invited-\(person.userId)")
            } else {
                Button("Invite") {
                    Haptics.tap()
                    Task { await model.invite(person.userId) }
                }
                .buttonStyle(QuietPillStyle(height: 34))
                .disabled(model.isBusy)
                .accessibilityIdentifier("club-invite-\(person.userId)")
            }
        }
        .padding(.vertical, 10)
    }
}

// MARK: - Hand over ownership

struct HandOverSheet: View {
    let model: ClubDetailModel

    @Environment(\.palette) private var palette
    @Environment(\.dismiss) private var dismiss
    @State private var chosen: Int64?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    ClubWriteError(model: model)
                    ForEach(model.handOverCandidates) { member in
                        Button {
                            Haptics.select()
                            chosen = member.id
                        } label: {
                            HStack(spacing: 12) {
                                MemberNameRow(member: member)
                                RadioMark(isOn: chosen == member.id)
                            }
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityAddTraits(chosen == member.id ? .isSelected : [])
                        Hairline()
                    }
                    Text("You stay a member.")
                        .font(.ui(14))
                        .foregroundStyle(palette.ink2Color)
                        .padding(.top, 14)
                }
                .screenPadding()
            }
            .background(ScreenBackground())
            .navigationTitle("Hand over ownership")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button { dismiss() } label: { Image(systemName: "xmark") }
                        .accessibilityLabel("Close")
                }
            }
            .safeAreaInset(edge: .bottom, spacing: 0) {
                Button("Hand over") {
                    guard let chosen else { return }
                    Task {
                        await model.handOver(to: chosen)
                        if model.writeError == nil { dismiss() }
                    }
                }
                .buttonStyle(FilledButtonStyle())
                .disabled(chosen == nil || model.isBusy)
                .opacity(chosen == nil ? 0.5 : 1)
                .screenPadding()
                .padding(.vertical, Spacing.md)
            }
        }
        .presentationDetents([.medium, .large])
    }
}

/// A round choice mark: filled with a check when on.
struct RadioMark: View {
    let isOn: Bool

    @Environment(\.palette) private var palette

    var body: some View {
        Image(systemName: isOn ? "checkmark.circle.fill" : "circle")
            .font(.system(size: 21))
            .foregroundStyle(isOn ? palette.accentColor : palette.ink3Color)
            .accessibilityHidden(true)
    }
}

// MARK: - Finish the book

/// Finish the current book: says how many members are still reading (nothing
/// when no one is), and what the club does next.
struct FinishBookSheet: View {
    let model: ClubDetailModel
    let book: Book
    /// Called once the finish has gone through, with whether to open the picker.
    let onFinished: (Bool) -> Void

    @Environment(\.palette) private var palette
    @Environment(\.dismiss) private var dismiss
    @State private var next: FinishNext = .later

    private var nextInLine: ClubSuggestion? { model.club?.upNext.first }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("Finish \(book.displayTitle)?")
                .font(.display(28))
                .foregroundStyle(palette.ink0Color)
                .lineLimit(2)
            if let still = ClubsFlow.stillReading(model.club?.summary.progress ?? []) {
                Text(still)
                    .font(.ui(15))
                    .foregroundStyle(palette.ink2Color)
                    .padding(.top, 6)
                    .accessibilityIdentifier("club-finish-still-reading")
            }

            Text("WHAT\u{2019}S NEXT")
                .font(.monoUI(10.5))
                .tracking(1.6)
                .foregroundStyle(palette.ink3Color)
                .padding(.top, 22)
                .padding(.bottom, 8)

            Plate {
                if let nextInLine {
                    option(.start(nextInLine.id), isFirst: true) {
                        HStack(spacing: 12) {
                            BookCover(identity: CoverIdentity(nextInLine.book), size: .sm, cornerRadius: 3)
                                .frame(width: 30)
                            VStack(alignment: .leading, spacing: 2) {
                                Text("Start \(nextInLine.book.displayTitle)")
                                    .font(.ui(15.5, weight: .semibold))
                                    .foregroundStyle(palette.ink0Color)
                                    .lineLimit(1)
                                Text("Next in line").font(.ui(13.5)).foregroundStyle(palette.ink2Color)
                            }
                        }
                    }
                }
                option(.pick, isFirst: nextInLine == nil) { optionLabel("Pick another book") }
                option(.later, isFirst: false) { optionLabel("Decide later") }
            }

            ClubWriteError(model: model)

            Spacer(minLength: 20)

            Button("Finish") {
                Task {
                    let opensPicker = await model.finish(then: next)
                    guard model.writeError == nil else { return }
                    dismiss()
                    onFinished(opensPicker)
                }
            }
            .buttonStyle(FilledButtonStyle())
            .disabled(model.isBusy)
            .accessibilityIdentifier("club-finish-confirm")

            Button("Cancel") { dismiss() }
                .font(.ui(15.5))
                .foregroundStyle(palette.ink1Color)
                .frame(maxWidth: .infinity, minHeight: 44)
                .padding(.top, 6)
        }
        .padding(.horizontal, Spacing.screen)
        .padding(.top, 28)
        .padding(.bottom, 12)
        .background(ScreenBackground())
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .onAppear { next = nextInLine.map { .start($0.id) } ?? .later }
    }

    private func optionLabel(_ text: String) -> some View {
        Text(text)
            .font(.ui(15.5, weight: .semibold))
            .foregroundStyle(palette.ink0Color)
    }

    private func option<Label: View>(
        _ value: FinishNext, isFirst: Bool, @ViewBuilder label: () -> Label
    ) -> some View {
        VStack(spacing: 0) {
            if !isFirst { Hairline() }
            Button {
                Haptics.select()
                next = value
            } label: {
                HStack(spacing: 14) {
                    RadioMark(isOn: next == value)
                    label()
                    Spacer(minLength: 0)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 13)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityAddTraits(next == value ? .isSelected : [])
        }
    }
}

// MARK: - Pick or suggest a book

/// Why the library search is open.
enum ClubBookPurpose: Identifiable {
    /// Make a book the club's current one.
    case start
    /// Put a book on up next.
    case suggest

    var id: Self { self }

    var title: String { self == .start ? "Pick a book" : "Suggest a book" }
}

/// Searches the library — a club book must already have a record there — and
/// puts one action per result: Start, or Suggest (Again for a book read before).
struct ClubBookPickerSheet: View {
    let model: ClubDetailModel
    let purpose: ClubBookPurpose

    @Environment(\.palette) private var palette
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    @State private var hits: [PaletteBookHit]?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 0) {
                    ClubWriteError(model: model)
                    if query.nilIfBlank == nil {
                        Text("Search the library by title or author.")
                            .font(.ui(14))
                            .foregroundStyle(palette.ink3Color)
                            .padding(.top, 30)
                    } else if let hits {
                        if hits.isEmpty {
                            Text("Nothing in the library matches.")
                                .font(.ui(14))
                                .foregroundStyle(palette.ink3Color)
                                .padding(.top, 30)
                        }
                        ForEach(hits) { hit in
                            row(hit)
                            Hairline()
                        }
                    } else {
                        LoadingView().frame(height: 160)
                    }
                }
                .screenPadding()
            }
            .scrollDismissesKeyboard(.interactively)
            .background(ScreenBackground())
            .safeAreaInset(edge: .top, spacing: 0) {
                SearchField(text: $query, prompt: "Search the library", identifier: "club-book-search")
                    .screenPadding()
                    .padding(.vertical, Spacing.sm)
                    .background(ScreenBackground())
            }
            .navigationTitle(purpose.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                // A close glyph: the search field already says Cancel for itself.
                ToolbarItem(placement: .cancellationAction) {
                    Button { dismiss() } label: { Image(systemName: "xmark") }
                        .accessibilityLabel("Close")
                }
            }
        }
        .presentationDetents([.large])
        .task(id: query) {
            guard query.nilIfBlank != nil else {
                hits = nil
                return
            }
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled else { return }
            hits = nil
            for await results in LibraryService.searchPalette(query: query) {
                guard !Task.isCancelled else { return }
                hits = results.books
            }
        }
    }

    private func row(_ hit: PaletteBookHit) -> some View {
        HStack(spacing: 14) {
            BookCover(
                identity: CoverIdentity(
                    uuid: hit.uuid, title: hit.title, author: hit.authorDisplay, accent: hit.accent,
                    hasCover: hit.coverURL != nil
                ),
                size: .sm, cornerRadius: 3
            )
            .frame(width: 38)
            VStack(alignment: .leading, spacing: 2) {
                Text(hit.title)
                    .font(.ui(15.5, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
                    .lineLimit(2)
                Text(byline(hit))
                    .font(.ui(13.5))
                    .foregroundStyle(palette.ink2Color)
                    .lineLimit(1)
            }
            Spacer(minLength: 0)
            trailing(hit)
        }
        .padding(.vertical, 10)
    }

    private func byline(_ hit: PaletteBookHit) -> String {
        var parts = [hit.authorDisplay]
        if model.pastUUIDs.contains(hit.uuid) { parts.append("Past book") }
        return parts.filter { !$0.isEmpty }.joined(separator: " \u{b7} ")
    }

    @ViewBuilder
    private func trailing(_ hit: PaletteBookHit) -> some View {
        if model.currentBook?.book.uuid == hit.uuid {
            note("Reading now")
        } else if purpose == .suggest, model.upNextUUIDs.contains(hit.uuid) {
            note("Up next")
        } else {
            let label = purpose == .start ? "Start" : (model.pastUUIDs.contains(hit.uuid) ? "Again" : "Suggest")
            Button(label) {
                Haptics.tap()
                Task {
                    switch purpose {
                    case .start: await model.start(hit.uuid)
                    case .suggest: await model.suggest(hit.uuid)
                    }
                    if model.writeError == nil { dismiss() }
                }
            }
            .buttonStyle(QuietPillStyle(height: 34))
            .disabled(model.isBusy)
            .accessibilityIdentifier("club-pick-\(hit.uuid)")
        }
    }

    private func note(_ text: String) -> some View {
        Text(text).font(.ui(13.5)).foregroundStyle(palette.ink2Color)
    }
}
