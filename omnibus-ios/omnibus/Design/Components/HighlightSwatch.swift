//  HighlightSwatch.swift
//  A highlight colour as a disc, ringed when it is the chosen one — the one drawing of it that the
//  reader's passage menu and the Highlights tab's colour filter share.

import SwiftUI

struct HighlightSwatch: View {
    let color: HighlightColor
    /// The ring that marks this colour as the chosen one; `nil` when it is not.
    var ring: Color?
    var size: CGFloat = 26

    var body: some View {
        Circle()
            .fill(color.tint)
            .frame(width: size, height: size)
            .overlay(Circle().strokeBorder(.white.opacity(0.28), lineWidth: 1))
            .overlay {
                if let ring {
                    Circle().strokeBorder(ring, lineWidth: 2).padding(-4)
                }
            }
    }
}
