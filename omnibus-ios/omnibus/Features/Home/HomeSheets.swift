//  HomeSheets.swift
//  What edit mode opens: the size picker, a popover over the widget with a tile
//  per size it allows and, for a widget with a setting, an Options row; and Add a
//  Widget, a sheet listing what isn't on Home with a size page behind each row.

import SwiftUI

extension WidgetSize {
    /// "2×1", columns by rows.
    var label: String { "\(columns)\u{d7}\(rows)" }
}

extension StatsFigure {
    var label: String {
        switch self {
        case .streak: "Day streak"
        case .booksThisYear: "Books this year"
        case .minutesToday: "Minutes today"
        case .hoursThisMonth: "Hours this month"
        case .sessionsThisWeek: "Sessions this week"
        }
    }
}

/// The name an Options row gives a widget's setting.
func optionTitle(for kind: HomeWidgetKind) -> String {
    kind == .library ? "Sort" : "Shows"
}

/// How a stored option value reads in the Options row and its menu.
func optionLabel(for kind: HomeWidgetKind, value: String) -> String {
    switch kind {
    case .requests: RequestScope(rawValue: value) == .everyone ? "Everyone" : "Mine"
    case .stats: StatsFigure.from(value).label
    case .library: SortKey(rawValue: value)?.label ?? value
    default: value
    }
}

private let sizeCaptions: [HomeWidgetKind: [String]] = [
    .clubs: ["Your progress", "+ the book", "+ who\u{2019}s in", "+ progress", "+ everyone\u{2019}s progress"],
    .requests: ["The pie", "+ each state", "+ the newest", "+ newest two", "+ newest two"],
    .stats: ["The figure", "+ today, the week", "+ today, the week", "+ goal ring", "+ year, month"],
    .library: ["The count", "+ a row of covers", "+ a row of covers", "+ a second row", "+ a second row"],
    .series: ["How far in", "+ up next", "+ Resume", "Two series", "+ Resume"],
]

/// The few words under a size's tile, for the widgets whose comps draw them.
func sizeCaption(kind: HomeWidgetKind, size: WidgetSize) -> String? {
    guard let captions = sizeCaptions[kind], let index = WidgetSize.allCases.firstIndex(of: size) else { return nil }
    return captions[index]
}

private func widgetDescription(of kind: HomeWidgetKind) -> String {
    switch kind {
    case .currentRead: "The book you are in the middle of"
    case .clubs: "Your clubs and how far each member is"
    case .requests: "Where book requests stand"
    case .wishlist: "What you want next, and what has arrived"
    case .stats: "A figure and the week\u{2019}s reading"
    case .library: "Counts and covers, in your sort"
    case .shelves: "Your shelves, favorites first"
    case .series: "Series in progress, next book first"
    case .search: "Opens Search, ready to type"
    case .scanner: "Opens the scanner, camera ready"
    }
}

/// One size as a tile: its footprint on the grid, its name and, for some widgets, what it adds.
private struct SizeTile: View {
    let size: WidgetSize
    let caption: String?
    let selected: Bool
    let identifier: String
    let action: () -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        Button(action: action) {
            VStack(spacing: 6) {
                footprint
                Text(size.label)
                    .font(.monoUI(11, weight: .bold))
                    .foregroundStyle(selected ? palette.accentColor : palette.ink1Color)
                if let caption {
                    Text(caption)
                        .font(.ui(9.5))
                        .foregroundStyle(palette.ink2Color)
                        .multilineTextAlignment(.center)
                        .lineLimit(2)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .padding(.vertical, 10)
            .padding(.horizontal, 4)
            .frame(maxWidth: .infinity, minHeight: 64)
            .background(RoundedRectangle(cornerRadius: 14, style: .continuous).fill(selected ? palette.accentSoftColor : palette.bg3Color))
            .overlay {
                if selected {
                    RoundedRectangle(cornerRadius: 14, style: .continuous).strokeBorder(palette.accentColor, lineWidth: 1.5)
                }
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(size.columns) by \(size.rows)\(caption.map { ", \($0)" } ?? "")")
        .accessibilityAddTraits(selected ? .isSelected : [])
        .accessibilityIdentifier(identifier)
    }

    /// The three-by-two grid with the squares the widget covers filled in.
    private var footprint: some View {
        VStack(spacing: 2) {
            ForEach(0..<2, id: \.self) { row in
                HStack(spacing: 2) {
                    ForEach(0..<3, id: \.self) { column in
                        RoundedRectangle(cornerRadius: 2, style: .continuous)
                            .fill(column < size.columns && row < size.rows
                                ? (selected ? palette.accentColor : palette.ink2Color)
                                : palette.ink3Color.opacity(0.18))
                            .frame(width: 9, height: 9)
                    }
                }
            }
        }
        .accessibilityHidden(true)
    }
}

/// The size picker a tapped widget opens in edit mode.
struct SizePicker: View {
    let model: HomeModel
    let kind: HomeWidgetKind
    let dismiss: () -> Void

    @Environment(\.palette) private var palette

    private var item: HomeItem? { model.layout.items.first { $0.kind == kind } }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 8) {
                HomeGlyph(kind.glyph, size: 16)
                    .foregroundStyle(palette.accentColor)
                Text(kind.title)
                    .font(.display(22, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
            }
            HStack(spacing: 6) {
                ForEach(kind.sizes, id: \.self) { size in
                    SizeTile(
                        size: size, caption: sizeCaption(kind: kind, size: size), selected: item?.size == size,
                        identifier: "home-size-\(size.rawValue)"
                    ) {
                        Haptics.select()
                        model.resize(kind, to: size)
                        dismiss()
                    }
                }
            }
            if let option = kind.option, let item {
                optionsRow(option, item: item)
            }
        }
        .padding(16)
        .frame(width: 340)
        .background(palette.bg2Color)
        .presentationCompactAdaptation(.popover)
    }

    private func optionsRow(_ option: WidgetOption, item: HomeItem) -> some View {
        let current = item.optionValue ?? option.defaultValue
        return Menu {
            ForEach(option.values, id: \.self) { value in
                Button {
                    model.setOption(kind, key: option.key, value: value)
                } label: {
                    if value == current {
                        Label(optionLabel(for: kind, value: value), systemImage: "checkmark")
                    } else {
                        Text(optionLabel(for: kind, value: value))
                    }
                }
                .accessibilityIdentifier("home-option-\(value)")
            }
        } label: {
            HStack(spacing: 6) {
                Text(optionTitle(for: kind))
                    .font(.ui(13))
                    .foregroundStyle(palette.ink1Color)
                Spacer(minLength: 8)
                Text(optionLabel(for: kind, value: current))
                    .font(.ui(13, weight: .semibold))
                    .foregroundStyle(palette.accentColor)
                Image(systemName: "chevron.right")
                    .font(.system(size: 11, weight: .semibold))
                    .foregroundStyle(palette.ink2Color)
            }
            .padding(.horizontal, 12)
            .frame(minHeight: 44)
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(palette.bg3Color))
            .contentShape(Rectangle())
        }
        .accessibilityLabel("\(optionTitle(for: kind)), \(optionLabel(for: kind, value: current))")
        .accessibilityIdentifier("home-options")
    }
}

/// Add a Widget: what isn't on Home, each row leading to a page that picks its size.
struct AddWidgetSheet: View {
    let model: HomeModel
    let dismiss: () -> Void

    @Environment(\.palette) private var palette
    @State private var path: [HomeWidgetKind] = []

    var body: some View {
        NavigationStack(path: $path) {
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    Text("Add a Widget")
                        .font(.display(26, weight: .semibold))
                        .foregroundStyle(palette.ink0Color)
                        .accessibilityAddTraits(.isHeader)
                        .padding(.bottom, 12)
                    if model.addableWidgets.isEmpty {
                        Text("Every widget is on Home.")
                            .font(.ui(14))
                            .foregroundStyle(palette.ink2Color)
                    }
                    ForEach(model.addableWidgets, id: \.kind) { addable in
                        row(addable)
                    }
                }
                .padding(.horizontal, Spacing.screen)
                .padding(.top, 28)
                .padding(.bottom, 24)
            }
            .background(palette.bg1Color)
            .navigationTitle("Widgets")
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(for: HomeWidgetKind.self) { kind in
                AddSizePage(model: model, kind: kind, dismiss: dismiss)
            }
        }
        .presentationDragIndicator(.visible)
    }

    private func row(_ addable: AddableWidget) -> some View {
        NavigationLink(value: addable.kind) {
            HStack(spacing: 12) {
                WidgetPlate(kind: addable.kind, size: .oneByOne, scale: 0.8)
                VStack(alignment: .leading, spacing: 2) {
                    Text(addable.kind.title)
                        .font(.ui(15, weight: .semibold))
                        .foregroundStyle(palette.ink0Color)
                    Text(widgetDescription(of: addable.kind))
                        .font(.ui(12))
                        .foregroundStyle(palette.ink2Color)
                        .multilineTextAlignment(.leading)
                }
                Spacer(minLength: 8)
                Image(systemName: "plus")
                    .font(.system(size: 14, weight: .bold))
                    .foregroundStyle(palette.accentInkColor)
                    .frame(width: 34, height: 34)
                    .background(Circle().fill(palette.accentColor))
            }
            .padding(.vertical, 10)
            .frame(minHeight: 64)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(addable.kind.title). \(widgetDescription(of: addable.kind))")
        .accessibilityIdentifier("home-add-row-\(addable.kind.rawValue)")
    }
}

/// A widget drawn schematically: its plate with its icon and name, for Add a Widget's list rows.
private struct WidgetPlate: View {
    let kind: HomeWidgetKind
    let size: WidgetSize
    var scale: CGFloat = 1

    @Environment(\.palette) private var palette

    private var cell: CGFloat { 34 * scale }
    private var width: CGFloat { cell * CGFloat(size.columns) + 6 * scale * CGFloat(size.columns - 1) }
    private var height: CGFloat { cell * CGFloat(size.rows) + 6 * scale * CGFloat(size.rows - 1) }

    var body: some View {
        RoundedRectangle(cornerRadius: 12 * scale + 4, style: .continuous)
            .fill(palette.bg2Color)
            .frame(width: width + 22 * scale, height: height + 22 * scale)
            .overlay {
                VStack(spacing: 4) {
                    HomeGlyph(kind.glyph, size: 18 * scale + 2)
                        .foregroundStyle(palette.accentColor)
                    if size.columns > 1 {
                        Text(kind.title)
                            .font(.ui(11, weight: .semibold))
                            .foregroundStyle(palette.ink0Color)
                    }
                }
            }
            .accessibilityHidden(true)
    }
}

/// The page behind a row: the widget at the size picked, the sizes it allows, and Add to Home.
private struct AddSizePage: View {
    let model: HomeModel
    let kind: HomeWidgetKind
    let dismiss: () -> Void

    @Environment(\.palette) private var palette
    @State private var picked: WidgetSize?

    private var size: WidgetSize { picked ?? model.layout.addSizeStart(for: kind) }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text(kind.title)
                    .font(.display(26, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
                    .accessibilityAddTraits(.isHeader)
                Text(widgetDescription(of: kind))
                    .font(.ui(13))
                    .foregroundStyle(palette.ink2Color)
                LivePreview(model: model, kind: kind, size: size)
                VStack(alignment: .leading, spacing: 10) {
                    Text("\(kind.title) \u{b7} size".uppercased())
                        .font(.monoUI(10))
                        .tracking(0.6)
                        .foregroundStyle(palette.ink2Color)
                    HStack(spacing: 6) {
                        ForEach(kind.sizes, id: \.self) { option in
                            SizeTile(
                                size: option, caption: sizeCaption(kind: kind, size: option), selected: option == size,
                                identifier: "home-add-size-\(option.rawValue)"
                            ) {
                                Haptics.select()
                                picked = option
                            }
                        }
                    }
                }
                .padding(16)
                .background(RoundedRectangle(cornerRadius: 20, style: .continuous).fill(palette.ink0Color.opacity(0.04)))
                Button {
                    Haptics.success()
                    model.add(kind, size: size)
                    dismiss()
                } label: {
                    Text("Add to Home")
                        .font(.ui(15, weight: .semibold))
                        .foregroundStyle(palette.accentInkColor)
                        .frame(maxWidth: .infinity, minHeight: 50)
                        .background(Capsule().fill(palette.accentColor))
                }
                .buttonStyle(PressableStyle())
                .accessibilityIdentifier("home-add-confirm")
            }
            .padding(.horizontal, Spacing.screen)
            .padding(.top, 8)
            .padding(.bottom, 24)
        }
        .background(palette.bg1Color)
        .navigationBarTitleDisplayMode(.inline)
        .task { await model.preview(kind) }
        .onDisappear { model.endPreview(kind) }
    }
}

/// The widget as it will sit on Home at `size`, drawn from the reader's own data in an area up to 360 wide and
/// 236 tall and shrunk only as far as it takes to fit. It is for looking at: no touch reaches it and VoiceOver skips it.
private struct LivePreview: View {
    let model: HomeModel
    let kind: HomeWidgetKind
    let size: WidgetSize

    /// The side of a cell on a phone.
    private static let cell: CGFloat = 116
    private static let area = CGSize(width: 360, height: 236)

    private var item: HomeItem { HomeItem(kind: kind, size: size) }
    private var width: CGFloat { Self.cell * CGFloat(size.columns) + homeGutter * CGFloat(size.columns - 1) }
    /// Home clamps the hero to its slot, so the preview does too.
    private var height: CGFloat {
        let rows = Self.cell * CGFloat(size.rows) + homeGutter * CGFloat(size.rows - 1)
        return item.isHero ? min(heroSlotHeight, rows) : rows
    }
    /// How far the widget shrinks to fit the width the page has, up to the area's own.
    private func scale(fitting available: CGFloat) -> CGFloat {
        min(1, min(available, Self.area.width) / width, Self.area.height / height)
    }

    var body: some View {
        GeometryReader { geometry in
            let fitted = scale(fitting: geometry.size.width)
            HomeWidgetView(model: model, item: item, openScanner: {})
                .frame(width: width, height: height)
                .scaleEffect(fitted)
                .frame(width: width * fitted, height: height * fitted)
                .frame(width: geometry.size.width, height: geometry.size.height)
        }
        .frame(height: Self.area.height)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}
