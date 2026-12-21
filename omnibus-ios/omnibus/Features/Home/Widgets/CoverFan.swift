//  CoverFan.swift
//  Up to three covers fanned out, the first in front: a series, a shelf or a
//  wishlist at a glance. `FannedCovers` is fixed to the club stage's size, so
//  Home's small widgets draw their own at the width they have.

import SwiftUI

struct CoverFan: View {
    let books: [Book]
    /// The front cover's width.
    var coverWidth: CGFloat = 40

    var body: some View {
        ZStack {
            ForEach(Array(books.prefix(3).enumerated().reversed()), id: \.offset) { index, book in
                let side: CGFloat = index == 0 ? 0 : (index == 1 ? -1 : 1)
                BookCover(identity: CoverIdentity(book), size: .sm, cornerRadius: 3)
                    .frame(width: index == 0 ? coverWidth : coverWidth * 0.82)
                    .shadow(color: .black.opacity(0.35), radius: 4, y: 2)
                    .rotationEffect(.degrees(Double(side) * 7), anchor: .bottom)
                    .offset(x: side * coverWidth * 0.5, y: index == 0 ? 0 : 3)
                    .zIndex(index == 0 ? 1 : 0)
            }
        }
        .frame(width: coverWidth * 1.7, height: coverWidth * 1.5 + 3)
        .accessibilityHidden(true)
    }

    /// How far the drawn fan reaches past its frame's trailing edge, negative where it stops short of it:
    /// a third cover's tilt carries its top corner out past the frame.
    static func trailingReach(covers: Int, coverWidth: CGFloat) -> CGFloat {
        let half = coverWidth * 0.85
        guard covers >= 3 else { return coverWidth / 2 - half }
        let side = coverWidth * 0.82
        let tilt = 7.0 * Double.pi / 180
        return coverWidth / 2 + side / 2 * CGFloat(cos(tilt)) + side * 1.5 * CGFloat(sin(tilt)) - half
    }
}

/// A `CoverFan` as large as the space it is given, up to a front cover `maxCoverWidth` wide, centred in it.
struct FittedCoverFan: View {
    let books: [Book]
    let maxCoverWidth: CGFloat

    var body: some View {
        GeometryReader { space in
            CoverFan(
                books: books,
                coverWidth: max(0, min(maxCoverWidth, space.size.width / 1.7, (space.size.height - 3) / 1.5)))
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .frame(maxWidth: maxCoverWidth * 1.7, maxHeight: maxCoverWidth * 1.5 + 3)
    }
}
