//  AlignmentSheet.swift
//  The cross-format alignment sheet: both lanes with chapter ticks and
//  position markers, the sequence-vs-narrations declaration for multi-file
//  audio, the anchor-match readout, and confirm/unlink. What it shows comes
//  from LinkPreview. Sync stays off until the user confirms here.
//  Configuration-shaped writes (rule 08): online-only, never queued — every
//  one is disabled offline.

import SwiftUI

struct AlignmentSheet: View {
    let book: Book
    var onChanged: () -> Void

    @Environment(\.dismiss) private var dismiss
    @Environment(\.palette) private var palette
    private var connectivity = Connectivity.shared

    @State private var view: AlignmentView?
    @State private var loadError: String?
    @State private var writeError: String?
    /// The confirm or unlink in flight; the sheet closes when it lands.
    @State private var write: LinkWrite?
    @State private var askingUnlink = false
    @State private var mode: CrossFormatLinkMode = .sequence
    @State private var primary: Int64?
    /// The value of an in-flight follow write, shown over the stored one for
    /// the round trip and cleared either way when it settles. Doubles as the
    /// in-flight guard; `write` belongs to confirm/unlink and must not
    /// disable those for this one.
    @State private var followPending: Bool?
    @State private var followError: String?

    private var busy: Bool { write != nil }

    /// The audio files as they stand on the sheet, saved or not.
    private var choice: LinkChoice {
        guard mode == .narrations, let primary else { return .sequence }
        return .narration(primary)
    }

    init(book: Book, onChanged: @escaping () -> Void) {
        self.book = book
        self.onChanged = onChanged
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: Spacing.lg) {
                    if let view {
                        let preview = LinkPreview.make(view, choice: choice)
                        Text(LinkSheetCopy.intro(view.link))
                            .font(.ui(13))
                            .foregroundStyle(palette.ink2Color)
                        lanes(preview)
                        legend(preview)
                        if view.audioFiles.count > 1 { fileChoice(view) }
                        matchNote(preview.note)
                        actions(view)
                    } else if let loadError {
                        ErrorStateView(message: loadError) {
                            self.loadError = nil
                            Task { await load() }
                        }
                        .accessibilityIdentifier("alignment-load-error")
                    } else {
                        ProgressView()
                            .frame(maxWidth: .infinity, minHeight: 120)
                            .accessibilityLabel("Loading position sync")
                    }
                }
                .screenPadding()
                .padding(.vertical, Spacing.lg)
            }
            .background(ScreenBackground())
            .navigationTitle("Position sync")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }.disabled(busy)
                }
            }
        }
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .task { await load() }
        .alert("Unlink the formats?", isPresented: $askingUnlink) {
            Button("Keep linked", role: .cancel) {}
            Button("Unlink", role: .destructive) { unlink() }
        } message: {
            Text(LinkSheetCopy.unlinkQuestion(syncPoints: view?.link?.userAnchors ?? 0))
        }
    }

    @MainActor
    private func load() async {
        do {
            let v = try await UserDataService.alignment(uuid: book.uuid)
            let saved = LinkPreview.savedChoice(v)
            mode = saved.mode
            primary = saved.primaryBookFileID ?? v.audioFiles.first?.bookFileID
            view = v
        } catch where !isCancellation(error) {
            loadError = (error as? APIError)?.errorDescription ?? error.localizedDescription
        } catch {}
    }

    // MARK: Lanes

    /// One item to VoiceOver, saying what the legend says: the ticks and
    /// lines mean nothing read one by one.
    private func lanes(_ preview: LinkPreview) -> some View {
        VStack(alignment: .leading, spacing: Spacing.sm) {
            laneLabel(preview.ebook.label)
            lane(preview.ebook)
            // Room for the ≈ that stands over the mapped marker.
            lane(preview.audio).padding(.top, 14)
            laneLabel(preview.audio.label)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(preview.spoken)
        .accessibilityIdentifier("alignment-lanes")
    }

    private func laneLabel(_ text: String) -> some View {
        Text(text)
            .font(.ui(12))
            .foregroundStyle(palette.ink2Color)
    }

    /// One horizontal lane: a track with chapter ticks, heavier lines between
    /// files, and the position markers.
    private func lane(_ lane: LinkPreview.Lane) -> some View {
        GeometryReader { geo in
            ZStack(alignment: .leading) {
                RoundedRectangle(cornerRadius: 8)
                    .fill(palette.ink2Color.opacity(0.12))
                RoundedRectangle(cornerRadius: 8)
                    .strokeBorder(palette.ink2Color.opacity(0.25), lineWidth: 1)
                ForEach(Array(lane.ticks.enumerated()), id: \.offset) { _, tick in
                    Rectangle()
                        .fill(palette.ink2Color.opacity(0.4))
                        .frame(width: 1, height: 16)
                        .offset(x: geo.size.width * min(max(tick, 0), 1))
                }
                ForEach(Array(lane.boundaries.enumerated()), id: \.offset) { _, boundary in
                    Rectangle()
                        .fill(palette.ink2Color.opacity(0.8))
                        .frame(width: 2, height: geo.size.height)
                        .offset(x: geo.size.width * boundary - 1)
                }
                ForEach(Array(lane.markers.enumerated()), id: \.offset) { _, marker in
                    markerLine(marker.kind, height: 38)
                        .overlay(alignment: .top) {
                            if marker.kind == .mapped {
                                Text("\u{2248}")
                                    .font(.ui(11))
                                    .foregroundStyle(palette.ink1Color)
                                    .fixedSize()
                                    .offset(y: -14)
                            }
                        }
                        .offset(x: geo.size.width * min(max(marker.at, 0), 1) - 1)
                }
            }
            .frame(width: geo.size.width, height: geo.size.height)
        }
        .frame(height: 30)
    }

    /// Dashed for the mapped place, so it is told from the two known ones
    /// without colour.
    private func markerLine(_ kind: LinkPreview.MarkerKind, height: CGFloat) -> some View {
        Path { path in
            path.move(to: CGPoint(x: 1, y: 0))
            path.addLine(to: CGPoint(x: 1, y: height))
        }
        .stroke(
            palette.accentColor,
            style: StrokeStyle(lineWidth: 2, dash: kind == .mapped ? [4, 3] : [])
        )
        .frame(width: 2, height: height)
    }

    // MARK: Declaration + actions

    private func fileChoice(_ view: AlignmentView) -> some View {
        VStack(alignment: .leading, spacing: Spacing.sm) {
            SectionLabel("This book has \(view.audioFiles.count) audio files")
            PillSelector(
                options: [CrossFormatLinkMode.sequence, .narrations],
                label: { option in
                    switch option {
                    case .sequence: "One book, in sequence"
                    case .narrations: "Different narrations"
                    }
                },
                selection: $mode
            )
            if mode == .narrations {
                VStack(spacing: 0) {
                    ForEach(Array(view.audioFiles.enumerated()), id: \.element.id) { index, file in
                        if index > 0 { Hairline() }
                        narrationRow(file)
                    }
                    RecordRule()
                }
            }
        }
        // A choice made while it saves would not be the one that was saved.
        .disabled(busy)
    }

    /// Not a `RecordRow`: its small-caps label would change the file's name.
    private func narrationRow(_ file: AlignmentAudioFile) -> some View {
        let isOn = primary == file.bookFileID

        return Button {
            Haptics.select()
            primary = file.bookFileID
        } label: {
            HStack(spacing: Spacing.md) {
                Image(systemName: isOn ? "largecircle.fill.circle" : "circle")
                    .foregroundStyle(palette.accentColor)
                Text(LinkPreview.fileName(file))
                    .font(.ui(14))
                    .foregroundStyle(palette.ink1Color)
                    .multilineTextAlignment(.leading)
                Spacer(minLength: Spacing.sm)
                Text(LinkPreview.length(file.durationSeconds))
                    .font(.ui(13))
                    .foregroundStyle(palette.ink2Color)
            }
            .padding(.vertical, 14)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isOn ? [.isSelected, .isButton] : .isButton)
    }

    private func matchNote(_ note: LinkNote) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: Spacing.sm) {
            Text(note.mark)
                .foregroundStyle(markColor(note))
                .accessibilityHidden(true)
            Text(note.text)
                .foregroundStyle(palette.ink2Color)
                .fixedSize(horizontal: false, vertical: true)
        }
        .font(.ui(12))
        .accessibilityIdentifier("alignment-note")
    }

    private func markColor(_ note: LinkNote) -> Color {
        switch note {
        case .matched, .syncPoints: palette.okColor
        case .filesChanged: palette.warnColor
        case .unsavedChoice, .marksDontAlign, .noMarks: palette.ink2Color
        }
    }

    /// The al-mobile artboard's legend: each marker named with its value,
    /// so the lanes read without decoding line styles.
    @ViewBuilder
    private func legend(_ preview: LinkPreview) -> some View {
        if preview.legend.isEmpty {
            Text(LinkSheetCopy.nothingToCompare)
                .font(.ui(12))
                .foregroundStyle(palette.ink2Color)
        } else {
            VStack(spacing: 0) {
                ForEach(Array(preview.legend.enumerated()), id: \.offset) { _, row in
                    legendRow(row)
                }
            }
            .padding(.top, Spacing.xs)
        }
    }

    private func legendRow(_ row: LinkPreview.LegendRow) -> some View {
        HStack(spacing: Spacing.sm) {
            markerLine(row.kind, height: 14)
            Text(row.label)
                .font(.ui(12))
                .foregroundStyle(palette.ink2Color)
            Spacer()
            Text(row.value)
                .font(.ui(12, weight: .medium))
                .foregroundStyle(palette.ink1Color)
        }
        .padding(.vertical, 5)
        .accessibilityElement(children: .combine)
    }

    private func actions(_ view: AlignmentView) -> some View {
        VStack(spacing: Spacing.sm) {
            if !connectivity.isOnline { statusLine(LinkSheetCopy.offline) }
            if let writeError { statusLine(writeError) }

            Button {
                confirm()
            } label: {
                Text(write == .confirm ? "Saving…" : "Looks right — sync positions")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(FilledButtonStyle())
            .disabled(busy || !connectivity.isOnline)
            .accessibilityIdentifier("alignment-confirm")

            Button("Not now") { dismiss() }
                .disabled(busy)
                .accessibilityIdentifier("alignment-not-now")

            if view.link != nil {
                if view.link?.stale != true { followSwitch }

                Button(write == .unlink ? "Unlinking…" : "Unlink", role: .destructive) {
                    askingUnlink = true
                }
                .disabled(busy || !connectivity.isOnline)
                .accessibilityIdentifier("alignment-unlink")
            }
        }
    }

    private func statusLine(_ text: String) -> some View {
        Text(text)
            .font(.ui(13))
            .foregroundStyle(palette.warnColor)
            .frame(maxWidth: .infinity, alignment: .leading)
    }

    /// The off-switch for the automatic jumps. Distinct from Unlink below
    /// it, and the caption has to say so: off keeps the alignment the reader
    /// confirmed, Unlink throws it away. Hidden while the link is stale —
    /// sync is already paused there, so the switch would govern nothing.
    private var followSwitch: some View {
        VStack(alignment: .leading, spacing: Spacing.xs) {
            // Reads the loaded link, with the in-flight request's value laid
            // over it for the round trip. Not an optimistic apply: the knob
            // is disabled while `followPending` is set and drops back to the
            // stored value if the write fails, so it never reports a setting
            // as saved that isn't. Reading the link alone would snap the knob
            // back under the reader's finger on every tap and then move again
            // when the response landed. The setter is the write trigger — no
            // `onChange`, so a value the server hands back can't echo into a
            // second request.
            Toggle(
                isOn: Binding(
                    get: { followPending ?? view?.link?.follow ?? false },
                    set: { setFollow(to: $0) }
                )
            ) {
                Text("Follow the other format")
                    .font(.ui(14.5))
                    .foregroundStyle(palette.ink1Color)
            }
            .tint(palette.accentColor)
            .disabled(busy || followPending != nil || !connectivity.isOnline)
            .accessibilityIdentifier("alignment-follow")

            Text(
                followError
                    ?? "On, opening one format picks up where the other left off. Off keeps this alignment and just stops the jumps — Unlink is what discards it."
            )
            .font(.ui(12))
            .foregroundStyle(followError == nil ? palette.ink3Color : palette.badColor)
        }
        .padding(.top, Spacing.xs)
    }

    /// Whether a switch movement is a real change rather than the echo of the
    /// value the link already carries. Static and pure so the rule is
    /// assertable without a view or a server, mirroring
    /// `SyncPromptStore.shouldOffer`.
    static func followWriteNeeded(current: Bool?, next: Bool) -> Bool {
        next != (current ?? false)
    }

    /// Write a follow flip through. Configuration-shaped (rule 08 test 1):
    /// never queued, failure surfaced rather than swallowed. The switch is
    /// held disabled for the round trip, so a second tap cannot race the
    /// first and leave the two responses settling on the loser's value.
    private func setFollow(to next: Bool) {
        guard Self.followWriteNeeded(current: view?.link?.follow, next: next) else { return }
        followPending = next
        Task {
            // Clears on every path, so a failure can't leave the knob stuck
            // showing a value it only asked for.
            defer { followPending = nil }
            do {
                try await UserDataService.setCrossFormatFollow(
                    uuid: book.uuid,
                    enabled: next
                )
                view?.link?.follow = next
                followError = nil
                onChanged()
                Haptics.success()
            } catch {
                // Nothing to revert — dropping `followPending` drops the knob
                // back to the stored value on its own.
                followError = LinkWrite.follow.failure(error)
                Haptics.warning()
            }
        }
    }

    private func confirm() {
        let saving = choice
        send(.confirm) {
            try await UserDataService.confirmCrossFormatLink(
                uuid: book.uuid,
                mode: saving.mode,
                primaryBookFileID: saving.primaryBookFileID
            )
        }
    }

    private func unlink() {
        send(.unlink) { try await UserDataService.unlinkCrossFormat(uuid: book.uuid) }
    }

    /// Runs a write and closes the sheet when it lands. A failure stays on
    /// the sheet with its reason and the reader's choice.
    private func send(_ kind: LinkWrite, _ request: @escaping @MainActor () async throws -> Void) {
        guard write == nil else { return }
        write = kind
        writeError = nil
        Task {
            defer { write = nil }
            do {
                try await request()
                onChanged()
                dismiss()
            } catch {
                writeError = kind.failure(error)
            }
        }
    }
}
