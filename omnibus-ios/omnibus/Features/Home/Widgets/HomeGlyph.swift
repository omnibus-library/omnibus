//  HomeGlyph.swift
//  Home's line icons, drawn in code on a 24-point grid from the same path data
//  as the web's Glyphs.tsx and the Android widget vectors, so a widget's header
//  and buttons match the comps rather than the nearest SF Symbol. Each draws in
//  the foreground style and is hidden from VoiceOver: the control around it
//  carries the name.

import SwiftUI

enum HomeGlyphShape {
    case book, people, download, heart, barChart, shelf, stack, search, scan
    case sparkle, finished, note, plus, play
}

struct HomeGlyph: View {
    let shape: HomeGlyphShape
    let size: CGFloat

    init(_ shape: HomeGlyphShape, size: CGFloat = 18) {
        self.shape = shape
        self.size = size
    }

    var body: some View {
        Canvas { context, canvas in
            let unit = canvas.width / 24
            context.scaleBy(x: unit, y: unit)
            HomeGlyph.draw(shape, in: context)
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }

    private static func draw(_ shape: HomeGlyphShape, in context: GraphicsContext) {
        let ink = GraphicsContext.Shading.foreground
        func stroke(_ path: Path, _ width: CGFloat) {
            context.stroke(path, with: ink, style: StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round))
        }
        switch shape {
        case .book: stroke(book, 2)
        case .people: stroke(people, 2)
        case .download: stroke(lines([(12, 3), (12, 15)], [(7, 12), (12, 17), (17, 12)], [(4, 21), (20, 21)]), 1.7)
        case .heart: stroke(heart, 1.7)
        case .barChart: stroke(lines([(3, 21), (21, 21)], [(7, 21), (7, 9)], [(12, 21), (12, 5)], [(17, 21), (17, 13)]), 1.7)
        case .shelf: stroke(shelf, 1.7)
        case .stack: stroke(stack, 2)
        case .search:
            var p = Path(ellipseIn: CGRect(x: 3, y: 3, width: 16, height: 16))
            p.addPath(lines([(21, 21), (16.65, 16.65)]))
            stroke(p, 2)
        case .scan: stroke(scan, 1.7)
        case .sparkle: stroke(sparkle, 1.7)
        case .finished:
            var p = Path(ellipseIn: CGRect(x: 3, y: 3, width: 18, height: 18))
            p.addPath(lines([(8.5, 12.5), (11, 15), (15.5, 10)]))
            stroke(p, 1.7)
        case .note: stroke(note, 1.7)
        case .plus: stroke(lines([(12, 5), (12, 19)], [(5, 12), (19, 12)]), 2.2)
        case .play: context.fill(closed([(6.4, 4), (6.4, 20), (19.2, 12)]), with: ink)
        }
    }

    private static func point(_ xy: (CGFloat, CGFloat)) -> CGPoint { CGPoint(x: xy.0, y: xy.1) }

    /// Each run of points as an open polyline.
    private static func lines(_ runs: [(CGFloat, CGFloat)]...) -> Path {
        Path { p in
            for run in runs { p.addLines(run.map(point)) }
        }
    }

    private static func closed(_ points: [(CGFloat, CGFloat)]) -> Path {
        Path { p in
            p.addLines(points.map(point))
            p.closeSubpath()
        }
    }

    /// Rounds the corner at `vertex` on the way to `toward`, from the current point.
    private static func corner(_ p: inout Path, _ vertex: (CGFloat, CGFloat), _ toward: (CGFloat, CGFloat), _ radius: CGFloat) {
        p.addArc(tangent1End: point(vertex), tangent2End: point(toward), radius: radius)
    }

    /// An arc of the circle at `center`; angles are y-down degrees, so a falling angle turns anticlockwise on screen.
    private static func arc(_ p: inout Path, _ center: (CGFloat, CGFloat), _ radius: CGFloat, from: Double, to: Double) {
        p.addArc(
            center: point(center), radius: radius, startAngle: .degrees(from), endAngle: .degrees(to),
            clockwise: to < from)
    }

    /// A closed book seen from the front, its spine curling under the pages.
    private static let book: Path = {
        var p = Path()
        p.move(to: CGPoint(x: 4, y: 19.5))
        HomeGlyph.corner(&p, (4, 17), (6.5, 17), 2.5)
        p.addLine(to: CGPoint(x: 20, y: 17))
        p.move(to: CGPoint(x: 6.5, y: 2))
        p.addLine(to: CGPoint(x: 20, y: 2))
        p.addLine(to: CGPoint(x: 20, y: 22))
        p.addLine(to: CGPoint(x: 6.5, y: 22))
        HomeGlyph.corner(&p, (4, 22), (4, 19.5), 2.5)
        p.addLine(to: CGPoint(x: 4, y: 4.5))
        HomeGlyph.corner(&p, (4, 2), (6.5, 2), 2.5)
        p.closeSubpath()
        return p
    }()

    private static let people: Path = {
        var p = Path()
        p.move(to: CGPoint(x: 17, y: 21))
        p.addLine(to: CGPoint(x: 17, y: 19))
        HomeGlyph.corner(&p, (17, 15), (13, 15), 4)
        p.addLine(to: CGPoint(x: 5, y: 15))
        HomeGlyph.corner(&p, (1, 15), (1, 19), 4)
        p.addLine(to: CGPoint(x: 1, y: 21))
        p.addPath(Path(ellipseIn: CGRect(x: 5, y: 3, width: 8, height: 8)))
        p.move(to: CGPoint(x: 23, y: 21))
        p.addLine(to: CGPoint(x: 23, y: 19))
        HomeGlyph.arc(&p, (19, 19), 4, from: 0, to: -75.5)
        p.move(to: CGPoint(x: 16, y: 3.13))
        HomeGlyph.arc(&p, (15, 7), 4, from: -75.5, to: 75.5)
        return p
    }()

    /// Two lobes of radius 5.5 meeting at a point, as Glyphs.tsx's heart.
    private static let heart: Path = {
        var p = Path()
        p.move(to: CGPoint(x: 20.84, y: 4.61))
        HomeGlyph.arc(&p, (16.95, 8.5), 5.5, from: -45, to: -135)
        p.addLine(to: CGPoint(x: 12, y: 5.67))
        p.addLine(to: CGPoint(x: 10.94, y: 4.61))
        HomeGlyph.arc(&p, (7.05, 8.5), 5.5, from: -45, to: -225)
        p.addLine(to: CGPoint(x: 4.22, y: 13.45))
        p.addLine(to: CGPoint(x: 12, y: 21.23))
        p.addLine(to: CGPoint(x: 19.78, y: 13.45))
        p.addLine(to: CGPoint(x: 20.84, y: 12.39))
        HomeGlyph.arc(&p, (16.95, 8.5), 5.5, from: 45, to: -45)
        p.closeSubpath()
        return p
    }()

    /// Two spines standing and a third book leaning on them.
    private static let shelf: Path = {
        var p = Path(roundedRect: CGRect(x: 3, y: 4, width: 4, height: 16), cornerRadius: 1)
        p.addPath(Path(roundedRect: CGRect(x: 9, y: 4, width: 4, height: 16), cornerRadius: 1))
        p.addPath(HomeGlyph.closed([(15.2, 5.1), (19, 4.1), (22.6, 19.1), (18.8, 20.1)]))
        return p
    }()

    /// A card in front of the corner of another.
    private static let stack: Path = {
        var p = Path(roundedRect: CGRect(x: 4, y: 8, width: 12, height: 12), cornerRadius: 1)
        p.move(to: CGPoint(x: 8, y: 7))
        p.addLine(to: CGPoint(x: 8, y: 5))
        HomeGlyph.corner(&p, (8, 4), (9, 4), 1)
        p.addLine(to: CGPoint(x: 19, y: 4))
        HomeGlyph.corner(&p, (20, 4), (20, 5), 1)
        p.addLine(to: CGPoint(x: 20, y: 15))
        HomeGlyph.corner(&p, (20, 16), (19, 16), 1)
        p.addLine(to: CGPoint(x: 17, y: 16))
        return p
    }()

    /// A viewfinder's four corners around three barcode bars.
    private static let scan: Path = {
        var p = Path()
        p.move(to: CGPoint(x: 3, y: 7))
        p.addLine(to: CGPoint(x: 3, y: 5))
        HomeGlyph.corner(&p, (3, 3), (5, 3), 2)
        p.addLine(to: CGPoint(x: 7, y: 3))
        p.move(to: CGPoint(x: 17, y: 3))
        p.addLine(to: CGPoint(x: 19, y: 3))
        HomeGlyph.corner(&p, (21, 3), (21, 5), 2)
        p.addLine(to: CGPoint(x: 21, y: 7))
        p.move(to: CGPoint(x: 21, y: 17))
        p.addLine(to: CGPoint(x: 21, y: 19))
        HomeGlyph.corner(&p, (21, 21), (19, 21), 2)
        p.addLine(to: CGPoint(x: 17, y: 21))
        p.move(to: CGPoint(x: 7, y: 21))
        p.addLine(to: CGPoint(x: 5, y: 21))
        HomeGlyph.corner(&p, (3, 21), (3, 19), 2)
        p.addLine(to: CGPoint(x: 3, y: 17))
        p.addPath(HomeGlyph.lines([(8, 8), (8, 16)], [(12, 8), (12, 16)], [(16, 8), (16, 16)]))
        return p
    }()

    private static let sparkle: Path = {
        var p = HomeGlyph.closed([
            (12, 3), (13.7, 7.8), (18.5, 9.5), (13.7, 11.2), (12, 16), (10.3, 11.2), (5.5, 9.5), (10.3, 7.8),
        ])
        p.addPath(HomeGlyph.closed([
            (18.5, 14.5), (19.35, 16.65), (21.5, 17.5), (19.35, 18.35), (18.5, 20.5), (17.65, 18.35), (15.5, 17.5),
            (17.65, 16.65),
        ]))
        return p
    }()

    /// A page with a folded corner and two lines of writing.
    private static let note: Path = {
        var p = Path()
        p.move(to: CGPoint(x: 14, y: 3))
        p.addLine(to: CGPoint(x: 7, y: 3))
        HomeGlyph.corner(&p, (5, 3), (5, 5), 2)
        p.addLine(to: CGPoint(x: 5, y: 19))
        HomeGlyph.corner(&p, (5, 21), (7, 21), 2)
        p.addLine(to: CGPoint(x: 17, y: 21))
        HomeGlyph.corner(&p, (19, 21), (19, 19), 2)
        p.addLine(to: CGPoint(x: 19, y: 8))
        p.closeSubpath()
        p.addPath(HomeGlyph.lines([(14, 3), (14, 8), (19, 8)], [(9, 13), (15, 13)], [(9, 17), (13, 17)]))
        return p
    }()
}
