//  ClubFormSheet.swift
//  New club and Edit club: one form — name, description, who it's open to —
//  built on the app's plate vocabulary, with the one action at its foot.

import SwiftUI

/// What the form holds, and the request bodies it turns into.
struct ClubForm: Equatable {
    var name = ""
    var description = ""
    var visibility: ClubVisibility = .private

    init(name: String = "", description: String = "", visibility: ClubVisibility = .private) {
        self.name = name
        self.description = description
        self.visibility = visibility
    }

    init(_ club: ClubSummary) {
        self.init(name: club.name, description: club.description, visibility: club.visibility)
    }

    /// Why it can't be sent yet, or nil when it can.
    var problem: String? {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return "A club needs a name." }
        if trimmed.count > ClubLimits.nameMaxLength { return "A name is at most \(ClubLimits.nameMaxLength) characters." }
        if description.trimmingCharacters(in: .whitespacesAndNewlines).count > ClubLimits.descriptionMaxLength {
            return "A description is at most \(ClubLimits.descriptionMaxLength) characters."
        }
        return nil
    }

    var createRequest: CreateClubRequest {
        CreateClubRequest(
            name: name.trimmingCharacters(in: .whitespacesAndNewlines),
            description: description.nilIfBlank,
            visibility: visibility
        )
    }

    /// Only what changed from `original`; nil when nothing did.
    func updateRequest(from original: ClubForm) -> UpdateClubRequest? {
        let name = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let description = description.trimmingCharacters(in: .whitespacesAndNewlines)
        let request = UpdateClubRequest(
            name: name == original.name ? nil : name,
            description: description == original.description.trimmingCharacters(in: .whitespacesAndNewlines)
                ? nil : description,
            visibility: visibility == original.visibility ? nil : visibility
        )
        return request.name == nil && request.description == nil && request.visibility == nil ? nil : request
    }
}

struct ClubFormSheet: View {
    enum Mode: Equatable {
        case create
        case edit(ClubForm)
    }

    let mode: Mode
    /// Sends the form; a throw keeps the sheet up with the message.
    let onSave: (ClubForm) async throws -> Void

    @Environment(\.palette) private var palette
    @Environment(\.dismiss) private var dismiss
    @State private var form = ClubForm()
    @State private var isSaving = false
    @State private var error: String?

    private var title: String { mode == .create ? "New club" : "Edit club" }
    private var actionTitle: String { mode == .create ? "Create" : "Save" }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 24) {
                    Plate {
                        PlateField(
                            label: "Name", text: $form.name, isFirst: true,
                            autofocus: mode == .create, identifier: "club-form-name"
                        )
                        PlateField(
                            label: "Description", text: $form.description, hint: "Optional",
                            multiline: true, identifier: "club-form-description"
                        )
                    }

                    VStack(alignment: .leading, spacing: Spacing.md) {
                        SectionLabel("Open to")
                        Plate {
                            choice(.private, isFirst: true)
                            choice(.open, isFirst: false)
                        }
                    }

                    if let error {
                        Text(error).font(.ui(13)).foregroundStyle(palette.badColor)
                    }
                }
                .screenPadding()
                .padding(.top, Spacing.md)
                .padding(.bottom, 24)
            }
            .scrollIndicators(.hidden)
            .scrollDismissesKeyboard(.interactively)
            .background(ScreenBackground())
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button { dismiss() } label: { Image(systemName: "xmark") }
                        .accessibilityLabel("Close")
                        .disabled(isSaving)
                }
            }
            .safeAreaInset(edge: .bottom, spacing: 0) {
                Button(actionTitle) { Task { await save() } }
                    .buttonStyle(FilledButtonStyle())
                    .disabled(form.problem != nil || isSaving || !changed)
                    .opacity(form.problem != nil || !changed ? 0.5 : 1)
                    .screenPadding()
                    .padding(.vertical, Spacing.md)
                    .background(ScreenBackground())
                    .accessibilityIdentifier("club-form-save")
            }
        }
        .interactiveDismissDisabled(isSaving)
        .tint(palette.accentColor)
        .onAppear {
            if case let .edit(original) = mode { form = original }
        }
    }

    private var changed: Bool {
        guard case let .edit(original) = mode else { return true }
        return form.updateRequest(from: original) != nil
    }

    private func choice(_ visibility: ClubVisibility, isFirst: Bool) -> some View {
        Button {
            Haptics.select()
            form.visibility = visibility
        } label: {
            VStack(spacing: 0) {
                if !isFirst { Hairline() }
                HStack(spacing: Spacing.md) {
                    Text(ClubsFlow.openTo(visibility))
                        .font(.ui(15.5, weight: .semibold))
                        .foregroundStyle(palette.ink0Color)
                    Spacer(minLength: Spacing.sm)
                    RadioMark(isOn: form.visibility == visibility)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 13)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(form.visibility == visibility ? .isSelected : [])
        .accessibilityIdentifier("club-form-\(visibility.rawValue)")
    }

    private func save() async {
        isSaving = true
        error = nil
        defer { isSaving = false }
        do {
            try await onSave(form)
            Haptics.success()
            dismiss()
        } catch {
            self.error = ClubFailure(error).message
        }
    }
}
