//  ReaderSettingsSheet.swift
//  Reading typography: page theme, face, size, leading, margins, and whose
//  highlights the page marks, which alone is the account's rather than this
//  device's.
//
//  Was a stock `Form` of system segmented controls — grey chrome from a
//  different app, on the one surface where the reader is most likely to be
//  looking closely at how things are set. Themes are now shown in the page
//  colours they actually produce, so picking one is looking rather than
//  guessing.

import SwiftUI

struct ReaderSettingsSheet: View {
    @Bindable var controller: ReaderController

    @Environment(\.palette) private var palette
    @Environment(\.dismiss) private var dismiss
    @Environment(AppState.self) private var app

    @State private var othersHighlights = AccountSetting(value: OthersHighlights.everyone, saved: .everyone)

    /// What the resting detent is cut from: the navigation bar and the scroll
    /// content under it, as last laid out. Zero until the first layout reports.
    @State private var barHeight: CGFloat = 0
    @State private var contentHeight: CGFloat = 0
    /// Whether the reader has dragged the sheet up to `.large`.
    @State private var isExpanded = false

    private let themes: [(token: String, label: String)] = [
        ("light", "Light"), ("sepia", "Sepia"), ("dark", "Dark"), ("black", "Black"),
    ]

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 26) {
                    group("Page") {
                        HStack(spacing: Spacing.md) {
                            ForEach(themes, id: \.token) { theme in
                                PageSwatch(
                                    token: theme.token,
                                    label: theme.label,
                                    isOn: controller.settings.theme == theme.token
                                ) {
                                    guard controller.settings.theme != theme.token else { return }
                                    Haptics.select()
                                    withAnimation(Motion.settle) {
                                        controller.settings.theme = theme.token
                                    }
                                }
                            }
                        }
                    }

                    group("Type") {
                        TypefaceGrid(selection: $controller.settings.typeface)

                        Plate {
                            sizeRow
                            lineHeightRow
                        }
                    }

                    group("Layout") {
                        PillSelector(
                            options: ReaderMargins.allCases,
                            label: \.label,
                            selection: $controller.settings.margins
                        )

                        spreadChoice

                        PillSelector(
                            options: ReaderPageTurn.allCases,
                            label: \.label,
                            selection: $controller.settings.pageTurn
                        )

                        VStack(alignment: .leading, spacing: 6) {
                            Plate {
                                PlateRow(label: "Justify text", isFirst: true) {
                                    Toggle("", isOn: $controller.settings.justify)
                                        .labelsHidden()
                                        .tint(palette.accentColor)
                                }
                                // A server that never sent the setting can't save it either.
                                if app.user?.othersHighlightsSetting != nil {
                                    PlateRow(label: "Others\u{2019} highlights") {
                                        OthersHighlightsMenu(setting: $othersHighlights)
                                    }
                                }
                            }

                            if let error = othersHighlights.error {
                                Text(error)
                                    .font(.ui(12))
                                    .foregroundStyle(palette.badColor)
                                    .padding(.horizontal, 4)
                            }
                        }
                        .savesOthersHighlights($othersHighlights)
                    }
                }
                .screenPadding()
                .padding(.top, Spacing.md)
                .padding(.bottom, 32)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: {
                    contentHeight = $0
                }
            }
            .onGeometryChange(for: CGFloat.self) { $0.safeAreaInsets.top } action: {
                barHeight = $0
            }
            .scrollIndicators(.hidden)
            .background(ScreenBackground())
            .navigationTitle("Reading")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done") { dismiss() }
                }
            }
        }
        // Rests at its content's height, so every control is on screen without
        // a drag — at the cost of most of the page behind it. Measured, because
        // a fixed height goes stale the moment a row is added below it. The
        // system caps it at `.large` on a phone too short to fit it.
        .presentationDetents([restingDetent, .large], selection: detent)
        .tint(palette.accentColor)
    }

    /// Single vs Two Pages, offered only where epub.js can lay out two columns.
    /// Hidden is presentation alone: the stored choice is left as it is.
    @ViewBuilder
    private var spreadChoice: some View {
        let fit = controller.spreadFit
        if fit != .never {
            VStack(alignment: .leading, spacing: 6) {
                PillSelector(
                    options: ReaderSpread.allCases,
                    label: \.label,
                    selection: $controller.settings.spread
                )

                if let note = fit.note {
                    Text(note)
                        .font(.ui(12))
                        .foregroundStyle(palette.ink3Color)
                        .lineLimit(1)
                        .padding(.horizontal, 4)
                }
            }
        }
    }

    /// `.medium` only for the frame before the first layout reports.
    private var restingDetent: PresentationDetent {
        contentHeight > 0 ? .height(barHeight + contentHeight) : .medium
    }

    /// Derived rather than stored, so the selection always names a detent in
    /// the current set — the resting one moves whenever the content does.
    private var detent: Binding<PresentationDetent> {
        Binding(
            get: { isExpanded ? .large : restingDetent },
            set: { isExpanded = $0 == .large }
        )
    }

    /// The size is set in the face it controls, so the control previews itself.
    /// The number is there because the preview alone can't separate two adjacent
    /// sizes — 19 and 20 render as the same "Aa" — and it matches the
    /// line-height row directly beneath. Like every control here it shows what
    /// the reader has *asked for*; whether the page took it is
    /// `ReaderController.appliedSettings`, which is not a reader-facing fact.
    private var sizeRow: some View {
        PlateRow(label: "Size", isFirst: true) {
            HStack(spacing: Spacing.md) {
                Text("Aa")
                    .font(.display(CGFloat(controller.settings.fontSize)))
                    .foregroundStyle(palette.ink1Color)
                    .frame(width: 46, alignment: .trailing)
                    .animation(Motion.snap, value: controller.settings.fontSize)
                    .accessibilityHidden(true)

                // `verbatim` rather than interpolation: the sibling row formats
                // with `String(format:)`, which is locale-independent, and
                // `Text("\(int)")` goes through `LocalizedStringKey` — the two
                // adjacent readouts would render in different numeral systems.
                Text(verbatim: String(controller.settings.fontSize))
                    .font(.monoUI(12))
                    .foregroundStyle(palette.ink2Color)
                    .contentTransition(.numericText())
                    // The row is tight enough that the number is what SwiftUI
                    // compresses first — without this it wraps to a digit per
                    // line rather than pushing on anything else. Horizontal
                    // only: the height is not in question, and pinning it
                    // fights the numeric roll.
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                    .animation(Motion.snap, value: controller.settings.fontSize)
                    .accessibilityLabel("Size")
                    .accessibilityValue("\(controller.settings.fontSize) point")

                stepButton(
                    "minus", label: "Decrease size",
                    enabled: controller.settings.fontSize > 12
                ) {
                    controller.settings.fontSize = max(12, controller.settings.fontSize - 1)
                }
                stepButton(
                    "plus", label: "Increase size",
                    enabled: controller.settings.fontSize < 34
                ) {
                    controller.settings.fontSize = min(34, controller.settings.fontSize + 1)
                }
            }
        }
    }

    private var lineHeightRow: some View {
        VStack(spacing: 0) {
            Hairline()

            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    RowLabel("Line height")
                    Spacer(minLength: 0)
                    Text(String(format: "%.1f", controller.settings.lineHeight))
                        .font(.monoUI(12))
                        .foregroundStyle(palette.ink2Color)
                        .contentTransition(.numericText())
                }
                Slider(value: $controller.settings.lineHeight, in: 1.2...2.2, step: 0.1)
                    .tint(palette.accentColor)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
        }
    }

    private func stepButton(
        _ icon: String, label: String, enabled: Bool, action: @escaping () -> Void
    ) -> some View {
        Button {
            Haptics.tap()
            action()
        } label: {
            Image(systemName: icon)
                .font(.system(size: 13, weight: .bold))
                .foregroundStyle(enabled ? palette.accentColor : palette.ink3Color)
                .frame(width: 32, height: 32)
                .background(Circle().fill(palette.bg2Color))
                .overlay(Circle().strokeBorder(palette.line2.color, lineWidth: 0.5))
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        // Without this the row reads as an unattributed number followed by two
        // unnamed buttons — the glyph name is all VoiceOver would otherwise have.
        .accessibilityLabel(label)
    }

    private func group<Content: View>(
        _ title: String, @ViewBuilder content: () -> Content
    ) -> some View {
        VStack(alignment: .leading, spacing: Spacing.md) {
            SectionLabel(title)
            content()
        }
    }
}

/// The six faces, as a 3×2 grid of capsules.
///
/// A `PillSelector` row, which every other control here uses, only holds three
/// at phone widths — six truncate ("Editorial" first), and a control whose
/// labels are unreadable is not a control. The capsules are styled like its
/// segments so the grid still reads as one family with the rows around it.
private struct TypefaceGrid: View {
    @Binding var selection: ReaderTypeface

    @Environment(\.palette) private var palette

    private let columns = Array(repeating: GridItem(.flexible(), spacing: 6), count: 3)

    var body: some View {
        LazyVGrid(columns: columns, spacing: 6) {
            ForEach(ReaderTypeface.allCases, id: \.self) { face in
                capsule(face)
            }
        }
    }

    private func capsule(_ face: ReaderTypeface) -> some View {
        let isOn = selection == face

        return Button {
            guard selection != face else { return }
            Haptics.select()
            withAnimation(Motion.snap) { selection = face }
        } label: {
            Text(face.label)
                .font(.ui(13, weight: isOn ? .semibold : .medium))
                .foregroundStyle(isOn ? palette.accentInk.color : palette.ink2Color)
                .lineLimit(1)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 7)
                .background(
                    Capsule().fill(isOn ? palette.accentColor : palette.bg2Color.opacity(0.7))
                )
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isOn ? [.isSelected, .isButton] : .isButton)
    }
}

/// One reading theme, shown as the page it produces.
private struct PageSwatch: View {
    let token: String
    let label: String
    let isOn: Bool
    let action: () -> Void

    @Environment(\.palette) private var palette

    private var page: Color {
        switch token {
        case "light": Palette.light.readerPage
        case "sepia": Palette.sepia.readerPage
        case "black": Palette.black.readerPage
        default: Palette.atrium.readerPage
        }
    }

    private var ink: Color {
        token == "light" || token == "sepia"
            ? Palette.light.ink0Color
            : Palette.atrium.ink0Color
    }

    var body: some View {
        Button(action: action) {
            VStack(spacing: 7) {
                RoundedRectangle(cornerRadius: Radius.md, style: .continuous)
                    .fill(page)
                    .aspectRatio(0.82, contentMode: .fit)
                    .overlay {
                        VStack(alignment: .leading, spacing: 3.5) {
                            ForEach([1.0, 0.86, 0.94, 0.6], id: \.self) { fraction in
                                Capsule()
                                    .fill(ink.opacity(0.6))
                                    .frame(width: 30 * fraction, height: 2.5)
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .center)
                    }
                    .overlay(
                        RoundedRectangle(cornerRadius: Radius.md, style: .continuous)
                            .strokeBorder(
                                isOn ? palette.accentColor : palette.lineColor,
                                lineWidth: isOn ? 2 : 0.75
                            )
                    )

                Text(label)
                    .font(.ui(11, weight: isOn ? .semibold : .regular))
                    .foregroundStyle(isOn ? palette.ink0Color : palette.ink3Color)
            }
        }
        .buttonStyle(PressableStyle())
        .accessibilityLabel(label)
        .accessibilityAddTraits(isOn ? [.isSelected, .isButton] : .isButton)
    }
}

