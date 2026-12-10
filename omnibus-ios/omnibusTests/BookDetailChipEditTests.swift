//  BookDetailChipEditTests.swift
//  The book detail's quick genre / tag editor: which list each kind writes,
//  and the override body a change files.

import Testing

@testable import omnibus

struct BookDetailChipEditTests {
    // MARK: - Which list a kind edits

    @Test func genresPayloadReplacesGenresAndLeavesSubjectsAlone() {
        let payload = ChipEditKind.genres.payload(["Fantasy", "Romance"])
        #expect(payload.genres == ["Fantasy", "Romance"])
        #expect(payload.subjects == nil)
    }

    @Test func tagsPayloadReplacesSubjectsAndLeavesGenresAlone() {
        let payload = ChipEditKind.tags.payload(["epic", "dragons"])
        #expect(payload.subjects == ["epic", "dragons"])
        #expect(payload.genres == nil)
    }

    @Test func anEmptyListStillFilesAsAReplacementNotANoOp() {
        // Removing the last chip must clear the override list, not send `{}`
        // — which the server treats as an empty-but-present override row.
        let payload = ChipEditKind.tags.payload([])
        #expect(payload.subjects == [])
        #expect(!payload.isEmpty)
    }

    // MARK: - Chip rows

    @Test func anEmptyRowStillShowsForAnEditorSoTheFirstChipCanBeAdded() {
        #expect(DetailRead.showsChipRow(values: [], canEdit: true))
    }

    @Test func anEmptyRowIsHiddenFromAReaderWhoCannotEdit() {
        #expect(!DetailRead.showsChipRow(values: [], canEdit: false))
    }
}
