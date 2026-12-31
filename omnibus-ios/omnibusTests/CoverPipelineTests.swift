//  CoverPipelineTests.swift
//  The cover path a scrolling grid leans on: bitmaps decoded ready to draw,
//  answered from memory without an actor hop, and warmed from disk ahead of
//  the cells that will show them.

import Foundation
import Testing
import UIKit

@testable import omnibus

@Suite("Cover pipeline")
struct CoverPipelineTests {
    /// An 8×12 picture's bytes: a JPEG has no alpha channel, a PNG keeps one.
    private func bytes(opaque: Bool) -> (UIImage, Data) {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = opaque
        let image = UIGraphicsImageRenderer(size: CGSize(width: 8, height: 12), format: format).image { context in
            UIColor(red: 0.2, green: 0.4, blue: 0.6, alpha: opaque ? 1 : 0.5).setFill()
            context.fill(CGRect(x: 0, y: 0, width: 8, height: 12))
        }
        let data = opaque ? image.jpegData(compressionQuality: 0.9) : image.pngData()
        return (image, data ?? Data())
    }

    private func isOpaque(_ image: UIImage?) -> Bool {
        guard let info = image?.cgImage?.alphaInfo else { return false }
        return [.none, .noneSkipFirst, .noneSkipLast].contains(info)
    }

    private func scratchDirectory() -> URL {
        FileManager.default.temporaryDirectory
            .appendingPathComponent("cover-pipeline-tests/\(UUID().uuidString)", isDirectory: true)
    }

    private let key = "/api/thumbs/book-uuid/md"

    @Test("an opaque source decodes to an opaque bitmap at its own size")
    func displayReadyKeepsOpaqueSourcesOpaque() {
        let image = ImageCache.displayReady(bytes(opaque: true).1)
        #expect(isOpaque(image), "an opaque cover is what lets the plate behind it go")
        #expect(image?.cgImage?.width == 8)
        #expect(image?.cgImage?.height == 12)
    }

    @Test("a source with transparency keeps its alpha, so the plate stays under it")
    func displayReadyKeepsAlpha() {
        let image = ImageCache.displayReady(bytes(opaque: false).1)
        #expect(image != nil)
        #expect(!isOpaque(image))
    }

    @Test("bytes that are not an image decode to nothing")
    func displayReadyRejectsJunk() {
        #expect(ImageCache.displayReady(Data("not an image".utf8)) == nil)
    }

    @Test("a stored cover is answered from memory without the actor")
    func memoryImageAnswersAfterStore() async {
        let cache = ImageCache(directory: scratchDirectory())
        #expect(cache.memoryImage(for: key) == nil)
        let (image, data) = bytes(opaque: true)
        await cache.store(image, data: data, for: key)
        #expect(cache.memoryImage(for: key) != nil)
    }

    @Test("warming pulls a cover that is only on disk into memory")
    func warmLoadsDiskEntriesIntoMemory() async {
        let directory = scratchDirectory()
        let (image, data) = bytes(opaque: true)
        await ImageCache(directory: directory).store(image, data: data, for: key)

        // A second cache over the same directory has the disk tier but an empty memory tier.
        let cold = ImageCache(directory: directory)
        #expect(cold.memoryImage(for: key) == nil)
        await cold.warm([key])
        #expect(isOpaque(cold.memoryImage(for: key)))
    }
}

@MainActor
@Suite("Library model rows")
struct LibraryModelRowsTests {
    @Test("hasBooks follows the loaded rows")
    func hasBooksFollowsBooks() {
        let suite = "cover-pipeline-tests-\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suite) ?? .standard
        defer { defaults.removePersistentDomain(forName: suite) }
        let model = LibraryModel(defaults: defaults)
        #expect(!model.hasBooks)
        model.books = [Book(id: 1, filename: "1.epub", title: "One", uniqueIdentifier: "u1")]
        #expect(model.hasBooks)
        model.books = []
        #expect(!model.hasBooks)
    }
}
