//  ClubLists.swift
//  The club page's full lists, pushed from its "All" links: every member, all
//  of up next — where a member swipes away their own suggestion and the owner
//  taps Edit to reorder or remove any — and past books grouped by year.

import SwiftUI

/// Which full list is open.
enum ClubList: Hashable, Identifiable {
    case members, upNext, pastBooks

    var id: Self { self }
}

struct ClubMembersList: View {
    let model: ClubDetailModel

    @Environment(\.palette) private var palette

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                CountedHeading(title: "Members", count: model.club?.members.count)
                ForEach(model.club?.members ?? []) { member in
                    MemberNameRow(member: member)
                    Hairline()
                }
            }
            .screenPadding()
            .padding(.vertical, Spacing.md)
        }
        .background(ScreenBackground())
        .navigationTitle("Members")
        .navigationBarTitleDisplayMode(.inline)
    }
}

struct ClubUpNextList: View {
    let model: ClubDetailModel
    let viewerId: Int64?
    var onSuggest: () -> Void

    @Environment(\.palette) private var palette
    @State private var editMode: EditMode = .inactive

    private var suggestions: [ClubSuggestion] { model.club?.upNext ?? [] }

    var body: some View {
        List {
            Section {
                DashedAddRow(title: "Suggest a book", identifier: "club-upnext-suggest", action: onSuggest)
                    .listRowBackground(Color.clear)
            }
            Section {
                ForEach(suggestions) { suggestion in
                    suggestionRow(suggestion)
                }
                .onMove(perform: mover)
                .onDelete(perform: deleter)
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .background(ScreenBackground())
        .environment(\.editMode, $editMode)
        .navigationTitle("Up next")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if model.canRun, suggestions.count > 0 {
                ToolbarItem(placement: .topBarTrailing) {
                    Button(editMode.isEditing ? "Done" : "Edit") {
                        withAnimation(Motion.settle) {
                            editMode = editMode.isEditing ? .inactive : .active
                        }
                    }
                    .accessibilityIdentifier("club-upnext-edit")
                }
            }
        }
    }

    private func suggestionRow(_ suggestion: ClubSuggestion) -> some View {
        let removable = model.canRemove(suggestion, viewerId: viewerId)
        return SuggestionRow(suggestion: suggestion)
            .listRowBackground(Color.clear)
            .deleteDisabled(!removable)
            .swipeActions(edge: .trailing, allowsFullSwipe: true) {
                if removable {
                    Button("Remove", role: .destructive) {
                        Task { await model.removeSuggestion(suggestion.id) }
                    }
                }
            }
            .accessibilityIdentifier("club-upnext-\(suggestion.id)")
    }

    /// Only the owner reorders or deletes in Edit; a member swipes their own away.
    private var mover: ((IndexSet, Int) -> Void)? {
        guard model.canRun else { return nil }
        return { move(from: $0, to: $1) }
    }

    private var deleter: ((IndexSet) -> Void)? {
        guard model.canRun else { return nil }
        return { delete(at: $0) }
    }

    private func move(from source: IndexSet, to destination: Int) {
        var uuids = suggestions.map(\.id)
        uuids.move(fromOffsets: source, toOffset: destination)
        Task { await model.reorder(uuids) }
    }

    private func delete(at offsets: IndexSet) {
        let doomed = offsets.map { suggestions[$0].id }
        Task {
            for uuid in doomed { await model.removeSuggestion(uuid) }
        }
    }
}

struct ClubPastBooksList: View {
    let model: ClubDetailModel
    var onOpenBook: (Book) -> Void

    @Environment(\.palette) private var palette

    /// Finished books by the year each was finished, the latest year first.
    private var years: [(year: Int, books: [ClubBook])] {
        let books = model.club?.pastBooks ?? []
        let grouped = Dictionary(grouping: books) { ClubsFlow.finishYear($0) }
        return grouped.keys.sorted(by: >).map { ($0, grouped[$0] ?? []) }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 28) {
                ForEach(years, id: \.year) { group in
                    VStack(alignment: .leading, spacing: 14) {
                        CountedHeading(title: String(group.year), count: group.books.count)
                        LazyVGrid(
                            columns: Array(repeating: GridItem(.flexible(), spacing: 14, alignment: .top), count: 3),
                            alignment: .leading,
                            spacing: 20
                        ) {
                            ForEach(Array(group.books.enumerated()), id: \.offset) { _, past in
                                PastBookTile(past: past) { onOpenBook(past.book) }
                            }
                        }
                    }
                }
            }
            .screenPadding()
            .padding(.vertical, Spacing.md)
        }
        .background(ScreenBackground())
        .navigationTitle("Past books")
        .navigationBarTitleDisplayMode(.inline)
    }
}
