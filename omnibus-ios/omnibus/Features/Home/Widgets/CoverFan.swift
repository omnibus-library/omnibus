//  CoverFan.swift
//  Up to three covers fanned out, the first in front: a series, a shelf or a
//  wishlist at a glance. `FannedCovers` is fixed to the club stage's size, so
//  Home's small widgets draw their own at the width they have.

import SwiftUI

struct CoverFan: View {
    let books: [Book]
    /// The front cover's width.
    var coverWidth: CGFloat = 40

    // The fan's shape against the front cover's width, shared by the drawing and by `trailingReach`.
    /// A cover's height over its width: the 2:3 every `BookCover` keeps.
    static let aspect: CGFloat = 1.5
    /// A side cover's width.
    static let sideScale: CGFloat = 0.82
    /// How far each side cover's centre sits out from the front one's.
    static let spread: CGFloat = 0.5
    /// How far each side cover leans out, in degrees.
    static let tilt: Double = 7
    /// How far the side covers sit below the front one, in points.
    static let drop: CGFloat = 3
    /// The frame's width.
    static let frameScale: CGFloat = 1.7

    var body: some View {
        ZStack {
            ForEach(Array(books.prefix(3).enumerated().reversed()), id: \.offset) { index, book in
                let side: CGFloat = index == 0 ? 0 : (index == 1 ? -1 : 1)
                BookCover(identity: CoverIdentity(book), size: .sm, cornerRadius: 3)
                    .frame(width: index == 0 ? coverWidth : coverWidth * Self.sideScale)
                    .shadow(color: .black.opacity(0.35), radius: 4, y: 2)
                    .rotationEffect(.degrees(Double(side) * Self.tilt), anchor: .bottom)
                    .offset(x: side * coverWidth * Self.spread, y: index == 0 ? 0 : Self.drop)
                    .zIndex(index == 0 ? 1 : 0)
            }
        }
        .frame(width: coverWidth * Self.frameScale, height: Self.height(coverWidth: coverWidth))
        .accessibilityHidden(true)
    }

    /// The frame's height for a front cover `coverWidth` wide.
    nonisolated static func height(coverWidth: CGFloat) -> CGFloat { coverWidth * aspect + drop }

    /// How far a fan of `covers` reaches past its frame's trailing edge, negative where it stops short of it:
    /// a third cover's tilt carries its top corner out past the frame.
    nonisolated static func trailingReach(covers: Int, coverWidth: CGFloat) -> CGFloat {
        let half = coverWidth * frameScale / 2
        guard covers >= 3 else { return coverWidth / 2 - half }
        let side = coverWidth * sideScale
        let lean = tilt * Double.pi / 180
        return coverWidth * spread + side / 2 * CGFloat(cos(lean)) + side * aspect * CGFloat(sin(lean)) - half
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
                coverWidth: max(0, min(
                    maxCoverWidth, space.size.width / CoverFan.frameScale,
                    (space.size.height - CoverFan.drop) / CoverFan.aspect)))
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .frame(maxWidth: maxCoverWidth * CoverFan.frameScale, maxHeight: CoverFan.height(coverWidth: maxCoverWidth))
    }
}
