//  RereadSheet.swift
//  "Start a reread?": the prompt every way into a reread goes through — the
//  status menu's Reading or Rereading on a finished book, and the stage's Read
//  again / Listen again. Ticked, it also puts the reader back at the start of
//  every format they have a place in. Two queued writes, so it works offline.

import SwiftUI

/// What opened the prompt, and so what happens once it is confirmed.
enum RereadEntry: String, Identifiable {
    /// The status menu: confirming only changes the status.
    case menu
    /// Read again: confirming also opens the reader.
    case read
    /// Listen again: confirming also opens the player.
    case listen

    var id: Self { self }
}

struct RereadSheet: View {
    var onConfirm: (_ fromBeginning: Bool) -> Void

    @Environment(\.dismiss) private var dismiss
    @Environment(\.palette) private var palette
    @State private var fromBeginning = true

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top, spacing: Spacing.sm) {
                Text("Start a reread?")
                    .font(.display(28, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
                    .accessibilityAddTraits(.isHeader)
                Spacer(minLength: 0)
                RereadStamps()
            }

            Toggle("Start from the beginning", isOn: $fromBeginning)
                .toggleStyle(CheckboxToggleStyle())
                .font(.ui(16))
                .foregroundStyle(palette.ink0Color)
                .frame(minHeight: 44)
                .padding(.top, 18)
                .accessibilityIdentifier("reread-from-beginning")

            Button("Reread") {
                Haptics.success()
                onConfirm(fromBeginning)
                dismiss()
            }
            .buttonStyle(RereadButtonStyle())
            .padding(.top, 20)
            .accessibilityIdentifier("reread-confirm")

            Button("Cancel") { dismiss() }
                .font(.ui(16, weight: .medium))
                .foregroundStyle(palette.ink1Color)
                .frame(maxWidth: .infinity, minHeight: 44)
                .padding(.top, 6)
                .accessibilityIdentifier("reread-cancel")
        }
        .padding(.horizontal, 20)
        .padding(.top, 26)
        .padding(.bottom, 12)
        .bookSheet([.height(300)])
    }
}

/// The two stamps over the prompt: the finish, and the read about to start.
private struct RereadStamps: View {
    @Environment(\.palette) private var palette

    var body: some View {
        VStack(alignment: .trailing, spacing: 6) {
            Text("FINISHED")
                .font(.monoUI(8.5, weight: .bold))
                .foregroundStyle(palette.ink2Color)
                .padding(.horizontal, 6)
                .padding(.vertical, 3)
                .overlay(RoundedRectangle(cornerRadius: 2).strokeBorder(palette.ink2Color, lineWidth: 1))
                .rotationEffect(.degrees(-2))
            Text("READING NOW")
                .font(.monoUI(8.5, weight: .bold))
                .foregroundStyle(palette.bookText)
                .padding(.horizontal, 6)
                .padding(.vertical, 3)
                .overlay(
                    RoundedRectangle(cornerRadius: 2)
                        .strokeBorder(palette.bookText, style: StrokeStyle(lineWidth: 1, dash: [3, 2]))
                )
                .rotationEffect(.degrees(3))
                .offset(x: 6)
        }
        .padding(.top, 2)
        .accessibilityHidden(true)
    }
}

/// The prompt's one action, filled in the book's deep tone.
private struct RereadButtonStyle: ButtonStyle {
    @Environment(\.palette) private var palette

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.ui(17, weight: .semibold))
            .foregroundStyle(.white)
            .frame(maxWidth: .infinity)
            .frame(height: 50)
            .background(RoundedRectangle(cornerRadius: Radius.md, style: .continuous).fill(palette.bookDeep))
            .scaleEffect(configuration.isPressed ? 0.97 : 1)
            .animation(Motion.lift, value: configuration.isPressed)
    }
}
