//  StatusGlyph.swift
//  The six read-status marks, drawn in code on a 16-point grid from the comps:
//  a card for Unread (dashed), Want to read (with a dotted line), Finished
//  (filled, ticked) and DNF (struck through); a half-open book for Reading,
//  and the book with a turning arrow for Rereading. The tally mark beside the
//  reads line lives here too. All decoration: hidden from VoiceOver, whose
//  label comes from the status's own text.

import SwiftUI
import UIKit

struct StatusGlyph: View {
    let status: ReadingStatus
    var size: CGFloat = 16

    var body: some View {
        Canvas { context, canvas in
            let unit = canvas.width / 16
            context.scaleBy(x: unit, y: unit)
            StatusGlyph.draw(status, in: &context)
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }

    /// Each glyph as a template image a `Menu` or `Picker` row can carry, which
    /// draw a row's icon from an image rather than a view. Rendered once.
    @MainActor
    static func templateImage(_ status: ReadingStatus) -> Image {
        if let cached = templates[status] { return Image(uiImage: cached).renderingMode(.template) }
        let renderer = ImageRenderer(content: StatusGlyph(status: status).foregroundStyle(.black))
        renderer.scale = UIScreen.main.scale
        let image = renderer.uiImage?.withRenderingMode(.alwaysTemplate) ?? UIImage()
        templates[status] = image
        return Image(uiImage: image).renderingMode(.template)
    }

    @MainActor private static var templates: [ReadingStatus: UIImage] = [:]

    private static let card = Path(
        roundedRect: CGRect(x: 2, y: 3.5, width: 12, height: 9), cornerRadius: 1.6
    )

    private static func stroke(_ width: CGFloat, dash: [CGFloat] = []) -> StrokeStyle {
        StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round, dash: dash)
    }

    private static func draw(_ status: ReadingStatus, in context: inout GraphicsContext) {
        let ink = GraphicsContext.Shading.foreground
        switch status {
        case .unread:
            context.stroke(card, with: ink, style: StrokeStyle(lineWidth: 1.3, dash: [2, 1.8]))
        case .wantToRead:
            context.stroke(card, with: ink, lineWidth: 1.3)
            context.stroke(line(5, 8, 11, 8), with: ink, style: stroke(1.2, dash: [1, 2]))
        case .reading:
            context.fill(leftPage, with: ink)
            context.stroke(openBook, with: ink, style: stroke(1.3))
            context.stroke(line(8, 4.4, 8, 13.6), with: ink, style: stroke(1.3))
        case .rereading:
            context.fill(leftPage, with: ink)
            context.stroke(turningBook, with: ink, style: stroke(1.3))
            context.stroke(line(8, 4.4, 8, 13.6), with: ink, style: stroke(1.3))
            context.stroke(arrow, with: ink, style: stroke(1))
        case .finished:
            context.fill(card, with: ink)
            var cut = context
            cut.blendMode = .destinationOut
            cut.stroke(tick, with: .color(.black), style: stroke(1.5))
        case .dnf:
            context.stroke(card, with: ink, lineWidth: 1.3)
            context.stroke(line(1, 11.5, 15, 4.5), with: ink, style: stroke(1.4))
        }
    }

    private static func line(_ x1: CGFloat, _ y1: CGFloat, _ x2: CGFloat, _ y2: CGFloat) -> Path {
        Path { p in
            p.move(to: CGPoint(x: x1, y: y1))
            p.addLine(to: CGPoint(x: x2, y: y2))
        }
    }

    /// Points of the half-open book, from its corner at (3, 2.9).
    private static func book(_ points: [(CGFloat, CGFloat)], closed: Bool) -> Path {
        Path { p in
            p.addLines(points.map { CGPoint(x: 3 + $0.0, y: 2.9 + $0.1) })
            if closed { p.closeSubpath() }
        }
    }

    private static let leftPage = book([(5, 1.5), (0, 0), (0, 8.89), (5, 10.7)], closed: true)
    private static let openBook = book(
        [(5, 1.5), (0, 0), (0, 8.89), (5, 10.7), (10, 8.89), (10, 0), (5, 1.5)], closed: false
    )
    private static let turningBook = book(
        [(5, 10.7), (0, 8.89), (0, 0), (5, 1.5), (10, 0), (10, 3.19)], closed: false
    )

    private static let arrow: Path = {
        var p = Path()
        let o = CGPoint(x: 10.57, y: 8.82)
        func at(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: o.x + x, y: o.y + y) }
        p.move(to: at(4.65, 1.57))
        p.addCurve(to: at(4.7, 3.07), control1: at(4.82, 2.05), control2: at(4.84, 2.58))
        p.addCurve(to: at(3.86, 4.3), control1: at(4.56, 3.56), control2: at(4.26, 3.99))
        p.addCurve(to: at(2.45, 4.79), control1: at(3.45, 4.61), control2: at(2.96, 4.78))
        p.addCurve(to: at(1.02, 4.36), control1: at(1.94, 4.81), control2: at(1.44, 4.65))
        p.addCurve(to: at(0.12, 3.17), control1: at(0.6, 4.07), control2: at(0.29, 3.65))
        p.addCurve(to: at(0.11, 1.68), control1: at(-0.03, 2.69), control2: at(-0.04, 2.16))
        p.addCurve(to: at(0.97, 0.46), control1: at(0.26, 1.19), control2: at(0.56, 0.76))
        p.addCurve(to: at(2.39, 0), control1: at(1.38, 0.16), control2: at(1.88, 0))
        p.addLine(to: at(2.99, 0))
        // The head, at (12.43, 7.8).
        p.move(to: CGPoint(x: 12.43, y: 7.8))
        p.addLine(to: CGPoint(x: 14.03, y: 9.39))
        p.addLine(to: CGPoint(x: 12.43, y: 11))
        return p
    }()

    private static let tick = Path { p in
        p.move(to: CGPoint(x: 5.2, y: 8.1))
        p.addLine(to: CGPoint(x: 7.1, y: 10))
        p.addLine(to: CGPoint(x: 10.7, y: 6))
    }
}

/// The tally beside the reads line: a card holding a bar per kind of read —
/// finished, stopped short, and the open one in the book's colour.
struct ReadsMark: View {
    var accent: Color

    @Environment(\.palette) private var palette

    var body: some View {
        Canvas { context, _ in
            let card = Path(
                roundedRect: CGRect(x: 0.6, y: 0.6, width: 23.8, height: 12.8), cornerRadius: 2
            )
            context.stroke(card, with: .color(palette.ink2Color), lineWidth: 1)
            for (x, height, color) in [
                (7.0, 7.0, palette.ink1Color), (12.0, 3.0, palette.ink1Color.opacity(0.8)), (17.0, 7.0, accent),
            ] {
                var p = Path()
                p.move(to: CGPoint(x: x, y: 3.5))
                p.addLine(to: CGPoint(x: x, y: 3.5 + height))
                context.stroke(p, with: .color(color), lineWidth: 1.6)
            }
        }
        .frame(width: 25, height: 14)
        .accessibilityHidden(true)
    }
}
