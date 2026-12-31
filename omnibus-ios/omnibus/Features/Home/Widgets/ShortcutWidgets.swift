//  ShortcutWidgets.swift
//  Search and Scanner: widgets that read nothing and only lead somewhere. Search
//  opens the Search tab with its field ready to type in; Scanner opens the
//  check-in scanner over Home.

import SwiftUI

struct SearchWidget: View {
    let item: HomeItem

    @Environment(\.palette) private var palette

    var body: some View {
        WidgetFrame(
            item: item, state: WidgetState<Void>.loaded(()), showsHeader: item.size != .oneByOne,
            open: open, retry: {}
        ) { _ in
            Button(action: open) {
                if item.size == .oneByOne {
                    ShortcutGlyph(glyph: .search, name: "Search")
                } else {
                    HStack(spacing: 8) {
                        HomeGlyph(.search, size: 18)
                            .foregroundStyle(palette.ink3Color)
                        Text("Books, authors, notes\u{2026}")
                            .font(.ui(14))
                            .foregroundStyle(palette.ink3Color)
                            .lineLimit(1)
                        Spacer(minLength: 0)
                    }
                    .padding(.horizontal, 14)
                    .frame(height: 44)
                    .background(Capsule().fill(palette.bg3Color))
                    .frame(maxHeight: .infinity, alignment: .center)
                }
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Search")
        }
    }

    /// Search opens with its field focused.
    private func open() {
        Presentation.shared.searchFocusRequested = true
        Presentation.shared.requestedTab = .search
    }
}

struct ScannerWidget: View {
    let item: HomeItem
    let scan: () -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        WidgetFrame(
            item: item, state: WidgetState<Void>.loaded(()), showsHeader: item.size != .oneByOne,
            open: scan, retry: {}
        ) { _ in
            if item.size == .oneByOne {
                Button(action: scan) { ShortcutGlyph(glyph: .scan, name: "Scanner") }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Scanner")
            } else {
                HStack(spacing: 10) {
                    Text("Check in a copy, look a book up, or add it to your wishlist")
                        .font(.ui(12.5))
                        .foregroundStyle(palette.ink1Color)
                        .lineLimit(3)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    Button(action: scan) {
                        HomeGlyph(.scan, size: 24)
                            .foregroundStyle(palette.accentInkColor)
                            .frame(width: 48, height: 48)
                            .background(Circle().fill(palette.accentColor))
                            .frame(width: 48, height: 48)
                    }
                    .buttonStyle(PressableStyle())
                    // Its only child is a hidden glyph, so the button is its own element, named and a button.
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel("Scan a barcode")
                    .accessibilityAddTraits(.isButton)
                }
            }
        }
    }
}

/// An accent icon over a name, a 1x1 shortcut's whole face.
private struct ShortcutGlyph: View {
    let glyph: HomeGlyphShape
    let name: String

    @Environment(\.palette) private var palette

    var body: some View {
        VStack(spacing: 6) {
            HomeGlyph(glyph, size: 30)
                .foregroundStyle(palette.accentColor)
            Text(name)
                .font(.ui(13, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .contentShape(Rectangle())
    }
}
