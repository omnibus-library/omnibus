//  ReaderWebView.swift
//  WKWebView host for the vendored epub.js reader.
//
//  The rendering engine is a fork of the web client's glue
//  (`frontend-js/src/vendor/reader/epub-reader-glue.js`) — iOS ships no native EPUB
//  renderer, and epub.js already implements CFI positions, pagination, and
//  annotations against the exact contract the server expects. Everything
//  around it (chrome, gestures, sheets, persistence) is native.
//
//  Assets and the book itself are served over a custom `omnibus-reader://`
//  scheme so epub.js sees one same-origin space and needs no cookie.

import SwiftUI
import WebKit

/// Cross-view channel for "open the reader at this position", used by the
/// bookmark sheet, which is presented outside the reader's own hierarchy.
@Observable
@MainActor
final class ReaderBridge {
    static let shared = ReaderBridge()
    var pendingCFI: String?
}

/// Column width. `OmnibusReader.setMargins` assigns this straight to CSS
/// `max-width`, so the values have to be valid CSS lengths — the web build
/// uses these same three percentages.
enum ReaderMargins: String, Codable, CaseIterable {
    case narrow, normal, wide

    var css: String {
        switch self {
        case .narrow: "95%"
        case .normal: "80%"
        case .wide: "65%"
        }
    }

    var label: String {
        switch self {
        case .narrow: "Narrow"
        case .normal: "Normal"
        case .wide: "Wide"
        }
    }
}

/// Single vs two-page layout. `OmnibusReader.init`'s `spread` option and
/// `setSpread` take this literally: "none" forces a single column, "auto"
/// pairs columns once the stage reaches `minSpreadWidth`, which the host hands
/// epub.js at boot; `SpreadFit` decides where that can happen. Without an
/// explicit value the reader silently inherited "auto" (issue #2081, finding 3);
/// mirrors the web reader's spread in
/// `frontend-js/src/pages/Reader/typography.ts`.
enum ReaderSpread: String, Codable, CaseIterable {
    case single, double

    /// The stage width epub.js pairs columns at, handed to it at boot so the
    /// sheet's rule and the layout's can't drift.
    static let minSpreadWidth: CGFloat = 800

    var css: String {
        switch self {
        case .single: "none"
        case .double: "auto"
        }
    }

    var label: String {
        switch self {
        case .single: "Single Page"
        case .double: "Two Pages"
        }
    }
}

/// How a page turn is drawn: the glue's own slide, or Books' curl, which
/// `PageCurlHost` draws over the web view.
enum ReaderPageTurn: String, Codable, CaseIterable {
    case slide, curl

    var label: String {
        switch self {
        case .slide: "Slide"
        case .curl: "Curl"
        }
    }
}

/// The reader's typeface choice. `original` is the absence of an override —
/// the publisher's embedded faces and the book's own CSS win — and the
/// default, as in Apple Books. Mirrors the typefaces in
/// `frontend-js/src/pages/Reader/typography.ts`; keep the stacks identical.
enum ReaderTypeface: String, Codable, CaseIterable {
    case original, editorial, classic, modern, sans, mono

    /// The `font-family` stack the glue applies, `nil` for no override.
    var css: String? {
        switch self {
        case .original: nil
        // Georgia sits ahead of the generic `serif` so a webfont that fails to
        // load in the section degrades to a real book serif, not Times.
        case .editorial: "'Instrument Serif',Georgia,serif"
        case .classic: "'EB Garamond',Georgia,serif"
        case .modern: "Georgia,serif"
        case .sans: "system-ui,-apple-system,'Helvetica Neue',Arial,sans-serif"
        case .mono: "ui-monospace,'SF Mono',Menlo,Consolas,monospace"
        }
    }

    var label: String {
        switch self {
        case .original: "Original"
        case .editorial: "Editorial"
        case .classic: "Classic"
        case .modern: "Modern"
        case .sans: "Sans"
        case .mono: "Mono"
        }
    }

    /// A build before this enum stored the raw CSS value. `serif` was both that
    /// build's default and what an explicit "Serif" pick wrote — indistinguishable,
    /// so it maps to the new default rather than to a face nobody may have chosen.
    init?(legacy token: String) {
        switch token {
        case "serif": self = .original
        case "sans-serif": self = .sans
        case "monospace": self = .mono
        default: return nil
        }
    }
}

struct ReaderSettings: Codable, Equatable {
    var fontSize: Int = 19
    var typeface: ReaderTypeface = .original
    var lineHeight: Double = 1.6
    var margins: ReaderMargins = .normal
    var justify: Bool = true
    /// epub.js theme token — matches the four `themes.register` names.
    var theme: String = "dark"
    /// Matches epub.js's own default ("auto"), which is what a build predating
    /// the setting rendered.
    var spread: ReaderSpread = .double
    /// Slide, the only turn a build predating the setting drew.
    var pageTurn: ReaderPageTurn = .slide

    static let storageKey = "omnibus.readerSettings"

    enum CodingKeys: String, CodingKey {
        case fontSize, lineHeight, margins, justify, theme, spread, pageTurn
        /// The JSON key is unchanged so an upgraded blob keeps its value; only
        /// what it holds changed, from a raw CSS stack to a token.
        case typeface = "fontFamily"
    }

    static func load() -> ReaderSettings {
        guard let data = UserDefaults.standard.data(forKey: storageKey),
              let decoded = try? JSONDecoder().decode(ReaderSettings.self, from: data)
        else { return ReaderSettings() }
        return decoded
    }

    func save() {
        guard let data = try? JSONEncoder().encode(self) else { return }
        UserDefaults.standard.set(data, forKey: Self.storageKey)
    }
}

/// Decoded field by field, so one unreadable value costs one setting instead of
/// all of them.
///
/// Swift's synthesized decoder ignores property defaults: a key the stored blob
/// doesn't carry throws `keyNotFound`, and `load()`'s `try?` then hands back a
/// fresh `ReaderSettings()` — every *other* setting reset with it. Adding
/// `spread` (#2081) did exactly that to the theme, face, and size of anyone who
/// had ever changed one. A new field must stay additive, so it goes here too.
/// Written in an extension to keep the struct's synthesized initializers.
extension ReaderSettings {
    init(from decoder: any Decoder) throws {
        self.init()
        let container = try decoder.container(keyedBy: CodingKeys.self)
        // Each `or:` reads what `self.init()` just seeded, so the property
        // defaults above stay the one place a default is written down.
        fontSize = container.value(.fontSize, or: fontSize)
        // Read by hand rather than through `value(_:or:)`: a blob written
        // before the enum existed holds a raw CSS stack, which decodes as
        // neither the token nor a miss.
        let rawTypeface = try? container.decode(String.self, forKey: .typeface)
        typeface = rawTypeface.flatMap { ReaderTypeface(rawValue: $0) ?? ReaderTypeface(legacy: $0) }
            ?? typeface
        lineHeight = container.value(.lineHeight, or: lineHeight)
        margins = container.value(.margins, or: margins)
        justify = container.value(.justify, or: justify)
        theme = container.value(.theme, or: theme)
        spread = container.value(.spread, or: spread)
        pageTurn = container.value(.pageTurn, or: pageTurn)
    }
}

private extension KeyedDecodingContainer where K == ReaderSettings.CodingKeys {
    /// The stored value, or `fallback` when the key is absent, holds the wrong
    /// type, or carries a rawValue this build doesn't know (a downgrade).
    func value<T: Decodable>(_ key: K, or fallback: T) -> T {
        (try? decode(T.self, forKey: key)) ?? fallback
    }
}

struct TocItem: Codable, Hashable, Identifiable {
    var label: String
    var href: String
    var level: Int
    /// Where the entry starts. Absent until epub.js's whole-book locations pass
    /// lands, so the contents list is usable before positions are known.
    var page: Int?
    var pct: Int?
    var id: String { href + label }
}

/// Mirrors `buildRelocateData` in `epub-reader-glue.js`. Note `pct` is an
/// integer 0–100 (not a fraction) and `chapter` is a 1-based index — the
/// human-readable name is `chapterTitle`.
struct RelocateData: Codable {
    var cfi: String?
    /// Where the page on screen ends, which is how far others' highlights are asked for.
    var endCfi: String?
    var page: Int = 0
    var totalPages: Int = 0
    var pct: Int = 0
    /// True when the rendered range reaches the book's end (epub.js
    /// `location.atEnd`) — the auto `finished` trigger. `pct` can't stand in:
    /// it tracks the start of the visible range, so it tops out below 100.
    var atEnd: Bool = false
    var chapter: Int = 0
    var totalChapters: Int = 0
    var chapterTitle: String = ""
    /// Pages between here and the end of the current chapter; 0 when unknown
    /// (locations still generating) or already on the chapter's last page.
    var chapterPagesLeft: Int = 0
    /// True when the glue is re-stating a position it already reported — a
    /// boot restore settling, or a rotation/resize's corrected re-pagination
    /// — rather than reporting real reading movement (issue #2081). Render
    /// it like any relocate, but never persist it or move `restoreCFI`: an
    /// echo write stamps a fresh clock on an unmoved position, which
    /// out-orders a newer counterpart-format position at the cross-format
    /// clock gate (the same #1972 class the web reader suppresses the same
    /// way — `echo` in `frontend-js/src/pages/Reader/relocate.ts`).
    var echo: Bool = false
    /// The id of the last host seek the glue applied or dropped, so the host
    /// stops re-sending it (`ReaderController.pendingSeek`). Absent until one is.
    var settledSeek: Int?

    /// `0...1` for the progress bar. Page numbers only exist once epub.js has
    /// finished its whole-book locations pass, so this is the reliable one.
    var fraction: Double { Double(pct) / 100 }

    var hasPageNumbers: Bool { totalPages > 0 }

    /// The whole-book percent a saved position carries, the figure the reader
    /// shows and the web reader sends. `nil` until the locations pass lands:
    /// before it epub.js has no percentage and `pct` is a placeholder 0.
    var savedPercent: Int64? {
        hasPageNumbers ? Int64(min(100, max(0, pct))) : nil
    }

    var chapterName: String? { chapterTitle.nilIfBlank }

    /// Whether this position is worth persisting or worth moving the
    /// restore anchor for — real reading movement, not an echo.
    var isMovement: Bool { !echo }
}

/// A box on the page, in web-view coordinates — the same space the reader's
/// own overlay is laid out in, so a rect crosses the bridge ready to draw.
struct PageRect: Codable, Equatable, Hashable {
    var x: Double
    var y: Double
    var width: Double
    var height: Double

    var cgRect: CGRect {
        CGRect(x: x, y: y, width: width, height: height)
    }
}

/// Where one end of a selection sits: the caret box the host hangs a handle
/// off. `x` is the outer edge — the left of the first line, the right of the
/// last.
struct SelectionCaret: Codable, Equatable, Hashable {
    var x: Double
    var y: Double
    var height: Double
}

/// The live selection, as the glue reports it. One rect per visual line, of
/// whatever part of the range is on the page in front of the reader — a range
/// may run across the page break.
struct SelectionData: Codable, Equatable {
    /// Absent while a drag is in flight — deriving it costs a CFI walk the
    /// glue skips until the range settles.
    var cfiRange: String?
    var text: String
    var rects: [PageRect] = []
    /// Absent while that end of the range is on another page, or mid-drag.
    var start: SelectionCaret?
    var end: SelectionCaret?
    /// A highlight this selection runs through, if any.
    var existing: String?
    /// True while the finger is still moving, so the host can hold the menu
    /// back until the range settles.
    var dragging: Bool = false

    /// Whether a change of text crossed a word boundary — the moment a drag
    /// deserves a tick. Counted rather than compared: a handle drags by the
    /// character and changes the text on every move, but only takes in or
    /// lets go of a word now and then, and that is what a finger can feel.
    static func crossesWordBoundary(from previous: String, to next: String) -> Bool {
        wordCount(previous) != wordCount(next)
    }

    private static func wordCount(_ text: String) -> Int {
        text.split(whereSeparator: \.isWhitespace).count
    }
}

/// A tap on a highlight already on the page: the reader's own, a dotted line under others', or both.
struct AnnotationTapData: Codable, Equatable {
    /// The reader's own highlight there; `nil` where only others marked the words.
    var cfiRange: String?
    var rects: [PageRect] = []
    /// The dotted line there; `nil` off every one.
    var line: SharedLine?
}

/// Which end of a selection a handle drag is moving.
enum SelectionEdge: String {
    case start
    case end
}

/// A `WKWebView` with no edit menu of its own.
///
/// Selection is drawn by the app, not by WebKit: `makeConfiguration` switches
/// WebKit's text interaction off, and the glue's per-section stylesheet keeps
/// the section unselectable beneath that. This is the last resort behind both:
/// even if a stray selection were ever made, no system callout can appear over
/// the reader's own menu.
final class AnnotatingWebView: WKWebView {
    override func canPerformAction(_ action: Selector, withSender sender: Any?) -> Bool {
        false
    }

    /// `super` first, then remove — the responder chain's contract. Removing
    /// ahead of it only takes out what is in the builder at that moment, and
    /// `WKWebView`'s own implementation puts its edit menu in afterwards.
    override func buildMenu(with builder: any UIMenuBuilder) {
        super.buildMenu(with: builder)
        builder.remove(menu: .standardEdit)
    }
}

/// Owns the web view and exposes a typed command surface to SwiftUI.
@Observable
@MainActor
final class ReaderController: NSObject {
    private(set) var isReady = false
    private(set) var failed = false
    /// What to say about a failure, when we know something more useful than
    /// "couldn't open".
    private(set) var failureMessage: String?

    /// Record that a resource the reader needs could not be served.
    ///
    /// The scheme handler is the only place that learns this: it hands the
    /// failure to WebKit and epub.js is left to notice, which for a book whose
    /// bytes never arrive it does not — the promise it would reject is never
    /// created, so nothing emitted `status: "error"` and the loading overlay
    /// stayed up for good. Reporting it directly from the handler is what makes
    /// the failure visible at all.
    func noteResourceFailure(_ message: String?) {
        guard !isReady else { return }
        failureMessage = message
        failed = true
    }
    private(set) var toc: [TocItem] = []
    private(set) var location: RelocateData?
    /// The live host-drawn selection. The glue owns the range; this is the
    /// geometry the reader draws it from.
    private(set) var selection: SelectionData?
    /// Set when a highlight already on the page is tapped; cleared by the host
    /// once it dismisses the menu. The page tints the tapped line meanwhile.
    var tappedAnnotation: AnnotationTapData? {
        didSet {
            let line = tappedAnnotation?.line?.ids.first
            guard line != oldValue?.line?.ids.first else { return }
            run("OmnibusReader.openSharedHighlight(\(line.map(String.init) ?? "null"))")
            // A page snapshotted meanwhile holds the tint.
            if line == nil { pageCurl?.pageChanged() }
        }
    }

    /// Incremented on every centre tap inside the page. The glue owns the tap
    /// zones and swipe-to-turn; a SwiftUI overlay on top of the web view would
    /// swallow the touches those depend on.
    private(set) var chromeToggleToken = 0

    /// The curl drawn over the page, when the stage has one.
    @ObservationIgnored weak var pageCurl: PageCurlHost?

    /// The window the stage is in; `nil` until it has laid out.
    var screen: ReaderScreen?

    /// Whether a hinged phone is folded, which a build without the hinge API
    /// never learns.
    var isFolded = false

    /// Where Two Pages fits on that screen. Offered until the screen is known,
    /// as it was before the sheet looked.
    var spreadFit: SpreadFit {
        screen.map { SpreadFit(screen: $0, folded: isFolded) } ?? .now
    }

    /// Whether the page's own top inset holds the status bar's room, and the window size that
    /// was learnt at; nil until a report with the bar hidden. The page's inset, not the
    /// window's: the two differ on an open iPhone Duo.
    private var statusBarFit: (fits: Bool, size: CGSize)?

    /// Whether the status bar is hidden: it joins the chrome only where that can't move the page.
    ///
    /// Learnt from reports taken with the bar hidden alone; with it showing, another screen's
    /// bar (the audio player's) can raise the top inset and keep the decision up. A "doesn't
    /// fit" holds until the window's size changes.
    func hidesStatusBar(chromeVisible: Bool) -> Bool {
        Self.hidesStatusBar(
            chromeVisible: chromeVisible,
            fitsInTopInset: statusBarFit?.fits ?? false,
            reclaimingSideColumn: sideColumnEdge != nil
        )
    }

    /// The status-bar policy: always hidden while a side column is taken back, whose
    /// width would otherwise come and go with the chrome; else shown with the chrome
    /// only where the bar fits in the top inset.
    nonisolated static func hidesStatusBar(
        chromeVisible: Bool, fitsInTopInset: Bool, reclaimingSideColumn: Bool
    ) -> Bool {
        reclaimingSideColumn || !(chromeVisible && fitsInTopInset)
    }

    /// Whether the bar fits, from a report taken with it hidden: the page's top inset says,
    /// except that a "doesn't fit" already learnt at this size stands.
    nonisolated static func statusBarFits(
        pageTop: CGFloat, size: CGSize, learnt: (fits: Bool, size: CGSize)?
    ) -> Bool {
        // The bar can hide before the page's inset drops (an open iPhone Duo leaving the
        // audio player), and believing that report moves the page; a missing clock is cheaper.
        if let learnt, !learnt.fits, learnt.size == size { return false }
        return pageTop > 0
    }

    /// Listens to the window and hinge the stage reports.
    func observe(_ stage: ReaderStageView) {
        self.stage = stage
        stage.sideColumnEdge = sideColumnEdge
        stage.onScreenChange = { [weak self] screen, statusBarHidden, pageTop in
            guard let self else { return }
            self.screen = screen
            if statusBarHidden {
                let fits = Self.statusBarFits(
                    pageTop: pageTop, size: screen.size, learnt: statusBarFit)
                statusBarFit = (fits, screen.size)
            }
            applyStageInsets()
        }
        stage.onFoldChange = { [weak self] folded in self?.isFolded = folded }
    }

    @ObservationIgnored private weak var stage: ReaderStageView?

    /// The edge an iPhone Duo runs its bars down, which the reader view reads
    /// from its environment; the stage takes that column back, and the status
    /// bar stays hidden while it does. Setting it re-reports the screen at once.
    var sideColumnEdge: UIRectEdge? {
        didSet { stage?.sideColumnEdge = sideColumnEdge }
    }

    /// The `#stage` insets the page was last handed; nil while it keeps the safe area's.
    @ObservationIgnored private var appliedStageInsets: UIEdgeInsets?

    /// Hands the page the insets `screen` cuts its stage from, when they changed.
    /// The glue's resize watch re-paginates to the stage that results.
    private func applyStageInsets() {
        let wanted = screen?.stageInsets
        guard wanted != appliedStageInsets else { return }
        appliedStageInsets = wanted
        run(Self.stageInsetsScript(wanted))
        // The prose reflows inside an unresized web view, often at the same CFI.
        pageCurl?.pageChanged()
    }

    /// The script that sets `--rd-inset-*`, or clears them back to the safe area for nil.
    nonisolated static func stageInsetsScript(_ insets: UIEdgeInsets?) -> String {
        guard let insets else {
            return "['--rd-inset-top','--rd-inset-left','--rd-inset-right']"
                + ".forEach(function(n){document.documentElement.style.removeProperty(n)})"
        }
        return "(function(s){"
            + "s.setProperty('--rd-inset-top','\(insets.top)px');"
            + "s.setProperty('--rd-inset-left','\(insets.left)px');"
            + "s.setProperty('--rd-inset-right','\(insets.right)px')"
            + "})(document.documentElement.style)"
    }

    var settings: ReaderSettings {
        didSet {
            guard settings != oldValue else { return }
            settings.save()
            syncSettings()
            pageCurl?.isEnabled = settings.pageTurn == .curl
            // Any other setting repaints the page under the snapshots.
            pageCurl?.pageChanged()
        }
    }

    /// The typography the page was last handed, or `nil` when no page is holding
    /// ours — before the first boot, and after a teardown.
    ///
    /// This, rather than `didSet`'s `oldValue`, is what a sync diffs against. A
    /// change made while the page is rebooting has to survive until there is a
    /// page to receive it, and `oldValue` forgets it the moment the next change
    /// lands (#2191).
    private(set) var appliedSettings: ReaderSettings?

    /// Internal rather than fileprivate so a test can stand a controller up with
    /// a real page attached — `hasLivePage` gates the settings handover on it,
    /// so a controller without one can't be driven through that path at all.
    var webView: WKWebView?
    private var book: Book?
    /// Where a boot of the page picks up — the position the book opened at,
    /// then every position the reader reaches.
    ///
    /// Kept current because the page is booted more than once: iOS reclaims the
    /// web-content process of an app that has been in the background a while,
    /// and the reader comes back to a reloaded `reader.html`. Booting that fresh
    /// page from the *opening* position threw away everything read since — and
    /// the relocate that followed the restore persisted the revert and pushed it
    /// to every other device (#1656).
    private(set) var restoreCFI: String?
    /// Whether the stored position must be left alone until the reader moves.
    ///
    /// Set when the row the book opened on names no CFI of its own — a Kobo's
    /// percent-only write, or another reader's page anchor on a mixed book.
    /// Wherever the page lands for it is where the reader was put, not where
    /// they went: the derived CFI's page starts at or before the stored
    /// percent, and with nothing derived it is the cover. Writing that landing
    /// on close replaced the stored position with an earlier one (#2446).
    /// Cleared by the first relocate that moves off the landing.
    private(set) var holdsStoredPosition = false
    /// The marks the next `ready` has to paint. Refilled from what the outgoing
    /// page was holding whenever the page is replaced.
    private(set) var pendingHighlights: [Highlight] = []
    /// What is currently drawn on the page, so a set arriving after first paint
    /// can be applied as a diff instead of a redraw.
    private var drawnHighlights: [Highlight] = []
    /// The last seek asked for, until the glue reports it applied or dropped.
    /// The follow jump's answer arrives before the book has loaded, and the glue
    /// parks it through the locations pass, so every `ready` sends it again: a
    /// page rebooted meanwhile would otherwise lose it. Other navigation drops it.
    private(set) var pendingSeek: Double?
    /// Names each seek to the glue, which reports back the last one it settled.
    private var seekID = 0
    /// A reload owed to a web-content process that went away while the app was
    /// in the background, where reloading would only feed another one to the
    /// same reclaim. Settled by `reloadIfNeeded` on the way back.
    private(set) var awaitingReload = false

    /// `settings` is a parameter so a test can pin the typography instead of
    /// inheriting whatever the host's stored blob holds — every controller in a
    /// suite otherwise reads one shared `UserDefaults` key.
    init(settings: ReaderSettings = .load()) {
        self.settings = settings
        super.init()
    }

    func configure(
        book: Book, startCFI: String?, holdStoredPosition: Bool = false, highlights: [Highlight]
    ) {
        self.book = book
        holdsStoredPosition = holdStoredPosition
        // A progress row can hold a blank position, and only the remote read
        // normalizes one away. "No position" has to reach the glue as an absent
        // `cfi` rather than an empty one — today `opts.cfi || null` absorbs it,
        // but that is JS falsiness standing in for a decision this side owes.
        // A mixed EPUB+PDF (or +CBZ) book shares one progress row across its
        // readers, so the slot can hold a `pdf-page:`/`comic-page:` anchor
        // another reader wrote; only a real CFI may reach epub.js.
        restoreCFI = startCFI?.nilIfBlank.flatMap { Self.isEpubCFI($0) ? $0 : nil }
        pendingHighlights = Self.paintable(highlights)
    }

    /// The rows epub.js can place: a real CFI, not a `pdf:` anchor from the
    /// same book's PDF reader (a mixed book shares one highlight list).
    /// Anchorless Kobo rows are kept — they are never drawn, but they still
    /// list, and the reconcile filters them itself.
    static func paintable(_ highlights: [Highlight]) -> [Highlight] {
        highlights.filter { $0.epubCFIRange.map(isEpubCFI) ?? true }
    }

    // MARK: - Commands

    // Each navigation drops a held seek: the reader's own move outranks it.
    func next() {
        pendingSeek = nil
        run("OmnibusReader.next()")
    }

    func previous() {
        pendingSeek = nil
        run("OmnibusReader.prev()")
    }

    /// The glue's own animated turn, for when the curl can't draw one.
    func slide(_ dir: Int) {
        pendingSeek = nil
        run("OmnibusReader.turnSlide(\(dir))")
    }

    /// Whether a stored position is an EPUB CFI at all — the mirror of
    /// `omnibus_shared::is_epub_cfi`.
    nonisolated static func isEpubCFI(_ anchor: String) -> Bool {
        anchor.trimmingCharacters(in: .whitespaces).hasPrefix("epubcfi(")
    }

    /// Where a stored row opens: its own CFI, else the one the server derived
    /// for a percent-only row. A `pdf-page:`/`comic-page:` anchor another
    /// reader wrote is neither, and never reaches epub.js.
    static func openingCFI(for record: ProgressRecord?) -> String? {
        guard let record else { return nil }
        return [record.epubCFI, record.derivedEpubCFI]
            .compactMap { $0?.nilIfBlank }
            .first(where: isEpubCFI)
    }

    /// Whether a stored row is somewhere past the start that this reader
    /// can't name with a CFI of the row's own — see ``holdsStoredPosition``.
    static func storesPositionWithoutCFI(_ record: ProgressRecord?) -> Bool {
        guard let record else { return false }
        let ownCFI = record.epubCFI?.nilIfBlank.map(isEpubCFI) ?? false
        return !ownCFI && (record.progressPercent ?? 0) > 0
    }

    func display(_ target: String) {
        pendingSeek = nil
        run("OmnibusReader.display(\(target.jsQuoted))")
    }

    /// Jump to a fraction (0–1) of the whole book, for the scrubber and the
    /// cross-format jumps. Held until the glue settles it — see `pendingSeek`.
    func seek(toFraction fraction: Double) {
        seekID += 1
        pendingSeek = min(1, max(0, fraction))
        if isReady { sendPendingSeek() }
    }

    private func sendPendingSeek() {
        guard let pendingSeek else { return }
        run("OmnibusReader.seek(\(pendingSeek), \(seekID))")
    }

    /// The position a save would write, or `nil` when there is nothing new: an echo
    /// of a saved spot (the restore's landing, a rotation) or the spot itself.
    /// Writing either stamps a fresh clock on an unmoved row, which out-orders a
    /// newer audiobook position at the cross-format clock gate (#1972). An echo is
    /// new only with `saved == nil`, `stored == .nowhere` and no seek pending.
    static func unsavedCFI(
        location: RelocateData?, saved: String?, stored: PositionSync.Stored, seekPending: Bool
    ) -> String? {
        guard let location, let cfi = location.cfi, cfi != saved else { return nil }
        if location.isMovement { return cfi }
        return saved == nil && stored == .nowhere && !seekPending ? cfi : nil
    }

    /// The contents entry a fraction of the way through the book lands in.
    ///
    /// The last entry that starts at or before the target — entries arrive in
    /// reading order, and only carry positions once the locations pass has run,
    /// so unpositioned ones are skipped rather than guessed at.
    func tocEntry(atFraction fraction: Double) -> TocItem? {
        let target = Int((fraction * 100).rounded())
        var landed: TocItem?
        for item in toc {
            guard let pct = item.pct else { continue }
            if pct <= target { landed = item } else { break }
        }
        return landed
    }

    func addAnnotation(cfiRange: String, color: HighlightColor, hasNote: Bool = false) {
        run(
            "OmnibusReader.addAnnotation("
                + "\(cfiRange.jsQuoted), \(color.rawValue.jsQuoted), \(hasNote))"
        )
        pageCurl?.pageChanged()
    }

    func removeAnnotation(cfiRange: String) {
        run("OmnibusReader.removeAnnotation(\(cfiRange.jsQuoted))")
        pageCurl?.pageChanged()
    }

    /// Reconcile the drawn annotations against `items`, touching only what
    /// changed. Used when the server's set lands after the page is already up;
    /// before the reader is ready it just replaces the queue.
    func applyHighlights(_ items: [Highlight]) {
        guard isReady else {
            pendingHighlights = Self.paintable(items)
            return
        }
        // Kobo-origin rows have no CFI and are never drawn, and a mixed
        // book's `pdf:` rows belong to its other reader; only CFI-anchored
        // rows participate in the reconcile.
        let anchored = items.filter { $0.epubCFIRange.map(Self.isEpubCFI) == true }
        let previous = Dictionary(
            drawnHighlights.compactMap { h in h.epubCFIRange.map { ($0, h) } },
            uniquingKeysWith: { _, latest in latest }
        )
        let next = Dictionary(
            anchored.compactMap { h in h.epubCFIRange.map { ($0, h) } },
            uniquingKeysWith: { _, latest in latest }
        )

        for range in previous.keys where next[range] == nil {
            removeAnnotation(cfiRange: range)
        }
        for (range, highlight) in next {
            let hasNote = highlight.note?.nilIfBlank != nil
            if let before = previous[range] {
                guard before.color != highlight.color
                    || (before.note?.nilIfBlank != nil) != hasNote
                else { continue }
                removeAnnotation(cfiRange: range)
            }
            addAnnotation(cfiRange: range, color: highlight.color, hasNote: hasNote)
        }
        drawnHighlights = anchored
    }

    /// Others' highlights the page is to mark, sent again to a page that replaces it.
    private(set) var sharedMarks: [SharedMark] = []

    /// Replace the marks under others' highlights. They never touch the reader's own above.
    func setSharedHighlights(_ marks: [SharedMark]) {
        guard marks != sharedMarks else { return }
        sharedMarks = marks
        if isReady { sendSharedMarks() }
    }

    private func sendSharedMarks() {
        guard let data = try? JSONEncoder().encode(sharedMarks) else { return }
        run("OmnibusReader.setSharedHighlights(\(String(decoding: data, as: UTF8.self)))")
        pageCurl?.pageChanged()
    }

    // MARK: - Selection

    /// Pin the edge the reader is *not* dragging, so pulling one handle moves
    /// only that end of the range.
    func beginEdgeDrag(_ edge: SelectionEdge) {
        run("OmnibusReader.beginEdgeDrag(\(edge.rawValue.jsQuoted))")
    }

    /// Extend the selection to a point in web-view coordinates, with the
    /// finger's own position alongside — the point is the caret the finger
    /// carries, and it trails the finger by the grab offset, so the glue
    /// turns the page on where the finger is. Called on every handle-drag
    /// change; the glue coalesces to one layout read a frame.
    func dragEdge(to point: CGPoint, finger: CGPoint) {
        run("OmnibusReader.extendSelectionTo(\(point.x), \(point.y), \(finger.x))")
    }

    /// Settle a handle drag. This is the emit that carries the CFI and the
    /// overlapping highlight, both of which the in-flight emits leave out.
    func endEdgeDrag() {
        run("OmnibusReader.endSelectionDrag()")
    }

    func clearSelection() {
        selection = nil
        pageCurl?.selectionCleared()
        // The range lives in the glue, so dropping our copy isn't enough —
        // left standing, the next tap on the page would only dismiss it.
        run("OmnibusReader.clearSelection()")
    }

    func teardown() {
        run("OmnibusReader.destroy()")
        webView?.stopLoading()
        webView = nil
        // Nothing is holding our typography any more. Left standing, the next
        // change would diff against a page that no longer exists and mark
        // itself applied without ever having been sent.
        appliedSettings = nil
    }

    // MARK: - Page lifetime

    /// WebKit tore down the process the page was living in.
    ///
    /// The routine end of a long backgrounding rather than a crash of ours — iOS
    /// reclaims the memory of a web-content process whose app is away — and what
    /// it leaves behind is a blank view. Recover deliberately rather than
    /// relying on WebKit's own reload-when-visible, but not while the app is
    /// still in the background: a process launched there is only fed to the same
    /// reclaim, and the book's bytes are re-read to no purpose.
    func webContentProcessDidTerminate(
        state: UIApplication.State = UIApplication.shared.applicationState
    ) {
        prepareForReboot()
        awaitingReload = true
        reloadIfNeeded(state: state)
    }

    /// Reload a page WebKit took away, if one is owed. Called on the way back to
    /// the foreground, and a no-op when nothing is owed.
    ///
    /// `state` is a parameter so the deferral can be exercised from a test,
    /// which can't foreground or background its host app.
    func reloadIfNeeded(state: UIApplication.State = UIApplication.shared.applicationState) {
        guard awaitingReload, state != .background else { return }
        awaitingReload = false
        guard let webView, let url = ReaderWebView.entryURL else { return }
        // `reload()` is unreliable after a terminated process — the URL it would
        // reload can already be gone. Loading the entry point again is the same
        // navigation and doesn't depend on what survived.
        webView.load(URLRequest(url: url))
    }

    /// Hand what an outgoing page was holding to the one replacing it: the marks
    /// it had painted go back on the queue, and the reader is not ready again
    /// until the new page says so — so the loading overlay covers the reboot
    /// instead of a blank stage standing in for the book.
    private func prepareForReboot() {
        guard isReady else { return }
        isReady = false
        pendingHighlights = drawnHighlights
        drawnHighlights = []
    }

    /// Whether a page is up and holding our typography.
    ///
    /// Both halves are needed and each is dropped by a different path — a
    /// reclaimed process clears `isReady` and leaves the view, a teardown clears
    /// the view and leaves `isReady`. Asking one is how a half-dead page gets
    /// treated as live.
    private var hasLivePage: Bool { webView != nil && isReady }

    /// Bring the page up to the settings in force, if it isn't already there.
    ///
    /// Runs both when a setting changes and when a page reports ready. A boot
    /// bakes a *snapshot* of the settings into its options (`bootScript`), so
    /// anything changed between that snapshot and first paint is on disk and
    /// nowhere else — dropping it left the sheet showing one size and the page
    /// rendering another until the next reboot (#2191).
    private func syncSettings() {
        guard hasLivePage, let shown = appliedSettings, shown != settings else { return }
        for script in Self.settingsScripts(from: shown, to: settings) { run(script) }
        appliedSettings = settings
    }

    /// The calls that bring a page showing `shown` up to `wanted`.
    ///
    /// Static, so it is genuinely a function of its two arguments — no
    /// controller, no stored settings, and nothing to build in order to assert
    /// what a sync would send.
    static func settingsScripts(
        from shown: ReaderSettings, to wanted: ReaderSettings
    ) -> [String] {
        var scripts: [String] = []
        if wanted.fontSize != shown.fontSize {
            scripts.append("OmnibusReader.setFontSize(\(wanted.fontSize))")
        }
        if wanted.theme != shown.theme {
            scripts.append("OmnibusReader.setTheme(\(wanted.theme.jsQuoted))")
        }
        if wanted.typeface != shown.typeface {
            // Original goes over as `null`, which clears the override rather
            // than setting one.
            scripts.append("OmnibusReader.setFont(\(wanted.typeface.css?.jsQuoted ?? "null"))")
        }
        if wanted.lineHeight != shown.lineHeight {
            scripts.append("OmnibusReader.setLineHeight(\(wanted.lineHeight))")
        }
        if wanted.margins != shown.margins {
            scripts.append("OmnibusReader.setMargins(\(wanted.margins.css.jsQuoted))")
        }
        if wanted.justify != shown.justify {
            scripts.append("OmnibusReader.setJustify(\(wanted.justify))")
        }
        if wanted.spread != shown.spread {
            scripts.append("OmnibusReader.setSpread(\(wanted.spread.css.jsQuoted))")
        }
        return scripts
    }

    #if DEBUG
    /// Scripts handed to the page, newest last — a test seam, read by nothing in
    /// the app. Capped, because a reading session evaluates one of these per page
    /// turn and an unbounded log would be a leak in every debug build.
    ///
    /// It exists because a settings sync's whole job is the JS it emits, and
    /// asserting only the bookkeeping that follows leaves the emission itself
    /// free to be deleted with the suite still green.
    private(set) var evaluatedScripts: [String] = []
    private static let evaluatedScriptsCap = 64
    #endif

    fileprivate func run(_ script: String) {
        #if DEBUG
        evaluatedScripts.append(script)
        if evaluatedScripts.count > Self.evaluatedScriptsCap { evaluatedScripts.removeFirst() }
        #endif
        webView?.evaluateJavaScript(script)
    }

    fileprivate func bootReader() {
        // No page means nothing received the boot, so nothing may be recorded as
        // holding it — a `hostReady` still in flight when the reader tore down
        // would otherwise re-arm the diff base against a page that is gone.
        guard webView != nil, let script = bootScript() else { return }
        // A fresh page holds no stage insets of its own yet.
        appliedStageInsets = nil
        applyStageInsets()
        run(script)
        // `bootScript` baked the settings in force into its options, so the page
        // answering this call is showing exactly these — and a change arriving
        // before it reports ready is a diff against them.
        appliedSettings = settings
    }

    /// The `OmnibusReader.init` call that boots the page, at `restoreCFI` and in
    /// the settings in force now — both read at boot time, so a reboot lands
    /// where the reader actually is rather than where the book was opened.
    func bootScript() -> String? {
        guard let book else { return nil }
        var options: [String: Any] = [
            "theme": settings.theme,
            "fontSize": settings.fontSize,
            "fontsHref": ReaderWebView.fontsHref,
            "lineHeight": settings.lineHeight,
            "maxWidth": settings.margins.css,
            "justify": settings.justify,
            "spread": settings.spread.css,
            "minSpreadWidth": ReaderSpread.minSpreadWidth,
            // Without allow-scripts on the section iframe WebKit dispatches no
            // events into it — selection and gestures are dead on iOS.
            "allowScriptedContent": true,
            "locationsKey": book.uuid,
        ]
        if let restoreCFI { options["cfi"] = restoreCFI }
        // Omitted under Original, like `cfi`: the glue reads an absent
        // `fontFamily` as "no override".
        if let css = settings.typeface.css { options["fontFamily"] = css }

        let json = (try? JSONSerialization.data(withJSONObject: options))
            .flatMap { String(data: $0, encoding: .utf8) } ?? "{}"
        let fileURL = "omnibus-reader://book/\(book.uuid).epub"
        return "OmnibusReader.init('stage', \(fileURL.jsQuoted), \(json))"
    }

    /// Route one message from the glue — the single entry point for everything
    /// the page reports.
    func handle(message: [String: Any]) {
        guard let type = message["type"] as? String else { return }
        let payload = message["payload"] as? String

        switch type {
        case "hostReady":
            // Announced on every load of `reader.html`, so a second one is the
            // page having been replaced under us — whether we asked for the
            // reload or WebKit did it on its own when the view came back.
            prepareForReboot()
            awaitingReload = false
            bootReader()

        case "status":
            switch payload {
            case "ready":
                isReady = true
                failed = false
                for highlight in pendingHighlights {
                    guard let cfiRange = highlight.epubCFIRange else { continue }
                    addAnnotation(
                        cfiRange: cfiRange,
                        color: highlight.color,
                        hasNote: highlight.note?.nilIfBlank != nil
                    )
                }
                drawnHighlights = pendingHighlights.filter { $0.epubCFIRange != nil }
                pendingHighlights = []
                if !sharedMarks.isEmpty { sendSharedMarks() }
                // A setting changed between this page's boot snapshot and its
                // first paint reaches it here, or not at all until the next
                // reboot (#2191).
                //
                // After the marks, not before: a size or spread change reflows
                // the page, and this fork of the glue has no annotation repaint
                // (the web one's `scheduleAnnotationRepaint` was never ported),
                // so marks laid into a reflow that is still settling keep the
                // rects they were given. Painting first makes this the same
                // order as changing a setting with the book already open —
                // which has the same repaint gap (#2193), but is at least the
                // one path the reader already exercises.
                syncSettings()
                pageCurl?.pageChanged()
                sendPendingSeek()
            case "error":
                failed = true
            default:
                break
            }

        case "relocate":
            guard let payload, let data = payload.data(using: .utf8),
                  let decoded = try? JSONDecoder().decode(RelocateData.self, from: data)
            else { return }
            // Moving off the landing releases the hold; the landing itself
            // doesn't, even untagged — with nothing to restore, the open's
            // first relocate is not an echo.
            if holdsStoredPosition, decoded.isMovement,
               let from = location?.cfi, from != decoded.cfi {
                holdsStoredPosition = false
            }
            // Only the glue's word settles a seek: a no-restore open's first
            // landing is movement that comes before the glue has taken it.
            if decoded.settledSeek == seekID { pendingSeek = nil }
            location = decoded
            pageCurl?.pageChanged(byRelocate: true)
            // Where a reboot of the page picks up. Relocates are muted until a
            // restore has settled, so this only ever moves to a position the
            // reader was actually shown. An echo (a rotation's corrected
            // re-pagination, or the restore settling) doesn't count: moving
            // the anchor for one would reboot the page onto a position that
            // is, for a rotation, a spread short of the page the reader was
            // actually shown (issue #2081, AC3).
            if decoded.isMovement, let cfi = decoded.cfi?.nilIfBlank { restoreCFI = cfi }

        case "toc":
            guard let payload, let data = payload.data(using: .utf8),
                  let decoded = try? JSONDecoder().decode([TocItem].self, from: data)
            else { return }
            toc = decoded

        case "selection":
            guard let payload, let data = payload.data(using: .utf8),
                  let decoded = try? JSONDecoder().decode(SelectionData.self, from: data)
            else { return }
            // A live selection and a tapped highlight are mutually exclusive
            // menus; the newer one wins.
            tappedAnnotation = nil
            let previous = selection
            selection = decoded
            // A tick per word crossed is what tells a finger it landed on a
            // boundary without having to look at what is under it. Per word
            // whichever way the range is moving: the long press drags by the
            // word, but a handle drags by the character, and a tick per
            // character is a buzz.
            if let previous {
                if SelectionData.crossesWordBoundary(from: previous.text, to: decoded.text) {
                    Haptics.select()
                }
            } else {
                Haptics.tap()
            }

        case "selectionCleared":
            selection = nil
            pageCurl?.selectionCleared()

        case "turnRequest":
            if let dir = payload.flatMap({ Int($0) }), dir != 0 { pageCurl?.tapTurn(dir) }

        case "annotationTap":
            guard let payload, let data = payload.data(using: .utf8),
                  let decoded = try? JSONDecoder().decode(AnnotationTapData.self, from: data)
            else { return }
            selection = nil
            tappedAnnotation = decoded

        case "toggleChrome":
            chromeToggleToken &+= 1

        case "shareText":
            if let payload { ShareSheet.present(items: [payload]) }

        case "shareImage":
            guard let payload, let data = payload.data(using: .utf8),
                  let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let dataURL = object["dataUrl"] as? String,
                  let comma = dataURL.firstIndex(of: ","),
                  let imageData = Data(base64Encoded: String(dataURL[dataURL.index(after: comma)...])),
                  let image = UIImage(data: imageData)
            else { return }
            ShareSheet.present(items: [image])

        default:
            break
        }
    }
}

// MARK: - UIViewRepresentable

struct ReaderWebView: UIViewRepresentable {
    let controller: ReaderController
    let bookUUID: String

    func makeCoordinator() -> Coordinator {
        Coordinator(controller: controller, bookUUID: bookUUID)
    }

    func makeUIView(context: Context) -> ReaderStageView {
        let configuration = Self.makeConfiguration(coordinator: context.coordinator)
        let webView = AnnotatingWebView(frame: .zero, configuration: configuration)
        webView.navigationDelegate = context.coordinator
        webView.isOpaque = false
        webView.backgroundColor = .clear
        webView.scrollView.isScrollEnabled = false
        webView.scrollView.bounces = false
        webView.scrollView.contentInsetAdjustmentBehavior = .never
        // The glue owns page turns; the web view's own back/forward swipe would
        // fight it.
        webView.allowsBackForwardNavigationGestures = false

        controller.webView = webView

        let curl = PageCurlHost()
        curl.webView = webView
        curl.controller = controller
        curl.isEnabled = controller.settings.pageTurn == .curl
        controller.pageCurl = curl
        let stage = ReaderStageView(webView: webView, curl: curl)
        controller.observe(stage)

        guard let url = Self.entryURL else { return stage }
        webView.load(URLRequest(url: url))
        return stage
    }

    /// The reader's web view configuration, with WebKit's own text interaction
    /// switched off: the glue owns the range and the host draws it, and left on,
    /// WebKit's long-press recogniser ran wherever the glue declined a press and
    /// selected the section iframe as one block (#2655). The switch also disables
    /// editing focus, so `reader.html` must never host an editable element —
    /// text entry is native.
    ///
    /// The handlers are parameters so a test can substitute its own scheme
    /// handler and still boot on the production configuration.
    static func makeConfiguration(
        schemeHandler: any WKURLSchemeHandler, messageHandler: any WKScriptMessageHandler
    ) -> WKWebViewConfiguration {
        let configuration = WKWebViewConfiguration()
        configuration.setURLSchemeHandler(schemeHandler, forURLScheme: scheme)
        configuration.userContentController.add(messageHandler, name: "omnibus")
        configuration.allowsInlineMediaPlayback = true
        configuration.suppressesIncrementalRendering = false
        configuration.preferences.isTextInteractionEnabled = false
        return configuration
    }

    static func makeConfiguration(coordinator: Coordinator) -> WKWebViewConfiguration {
        makeConfiguration(schemeHandler: coordinator, messageHandler: coordinator)
    }

    func updateUIView(_ stage: ReaderStageView, context: Context) {}

    static func dismantleUIView(_ stage: ReaderStageView, coordinator: Coordinator) {
        stage.webView.configuration.userContentController.removeScriptMessageHandler(
            forName: "omnibus"
        )
    }

    static let scheme = "omnibus-reader"

    /// The page the web view loads, and loads again to recover from a
    /// web-content process WebKit reclaimed.
    static let entryURL = URL(string: "\(scheme)://app/reader.html")

    /// The bundled `@font-face` sheet for the reader's named faces. Its
    /// relative `url()`s resolve to the sibling woff2s the scheme handler
    /// serves flat out of the bundle root — which is what makes Editorial and
    /// Classic render with no network at all.
    static let fontsHref = "\(scheme)://app/reader-fonts.css"

    /// Serves the bundled reader assets and the book bytes. Using a custom
    /// scheme (rather than `file://` plus a private preference) keeps
    /// everything on public API and gives epub.js one same-origin space.
    @MainActor
    final class Coordinator: NSObject, WKScriptMessageHandler, WKURLSchemeHandler,
        WKNavigationDelegate
    {
        private let controller: ReaderController
        private let bookUUID: String
        private var tasks: [ObjectIdentifier: Task<Void, Never>] = [:]

        init(controller: ReaderController, bookUUID: String) {
            self.controller = controller
            self.bookUUID = bookUUID
        }

        func userContentController(
            _ controller: WKUserContentController, didReceive message: WKScriptMessage
        ) {
            guard let body = message.body as? [String: Any] else { return }
            self.controller.handle(message: body)
        }

        /// The page's process went away — see
        /// `ReaderController.webContentProcessDidTerminate`.
        func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
            controller.webContentProcessDidTerminate()
        }

        func webView(_ webView: WKWebView, start urlSchemeTask: any WKURLSchemeTask) {
            guard let url = urlSchemeTask.request.url else {
                urlSchemeTask.didFailWithError(URLError(.badURL))
                return
            }

            let task = Task { [weak self] in
                guard let self else { return }
                do {
                    let (data, mime) = try await self.payload(for: url)
                    guard !Task.isCancelled else { return }
                    let response = HTTPURLResponse(
                        url: url,
                        statusCode: 200,
                        httpVersion: "HTTP/1.1",
                        headerFields: [
                            "Content-Type": mime,
                            "Content-Length": String(data.count),
                            "Access-Control-Allow-Origin": "*",
                        ]
                    )!
                    urlSchemeTask.didReceive(response)
                    urlSchemeTask.didReceive(data)
                    urlSchemeTask.didFinish()
                } catch {
                    guard !Task.isCancelled else { return }
                    urlSchemeTask.didFailWithError(error)
                    self.controller.noteResourceFailure(
                        (error as? APIError)?.isRecoverableOffline == true
                            ? "This book isn't downloaded, and the server can't be reached."
                            : nil
                    )
                }
            }
            tasks[ObjectIdentifier(urlSchemeTask)] = task
        }

        func webView(_ webView: WKWebView, stop urlSchemeTask: any WKURLSchemeTask) {
            let key = ObjectIdentifier(urlSchemeTask)
            tasks[key]?.cancel()
            tasks[key] = nil
        }

        /// `omnibus-reader://app/<asset>` → bundle; `omnibus-reader://book/<uuid>.epub`
        /// → the downloaded file, else a bearer-authenticated fetch.
        private func payload(for url: URL) async throws -> (Data, String) {
            let name = url.lastPathComponent

            if url.host == "book" {
                if let local = DownloadManager.shared.localURL(for: bookUUID, kind: .ebook),
                   let data = try? Data(contentsOf: local) {
                    return (data, "application/epub+zip")
                }
                let data = try await APIClient.shared.data(for: "/api/ebooks/\(bookUUID)/file")
                return (data, "application/epub+zip")
            }

            guard let assetURL = Self.bundledAssetURL(named: name),
                let data = try? Data(contentsOf: assetURL)
            else { throw URLError(.fileDoesNotExist) }

            return (data, Self.mime(for: name))
        }

        /// Where a reader asset lives in the app bundle: flat at the root, or
        /// under `Web/` if Xcode kept the folder.
        static func bundledAssetURL(named name: String) -> URL? {
            Bundle.main.url(forResource: name, withExtension: nil)
                ?? Bundle.main.url(
                    forResource: (name as NSString).deletingPathExtension,
                    withExtension: (name as NSString).pathExtension,
                    subdirectory: "Web"
                )
        }

        private static func mime(for name: String) -> String {
            if name.hasSuffix(".js") { return "text/javascript; charset=utf-8" }
            if name.hasSuffix(".css") { return "text/css; charset=utf-8" }
            if name.hasSuffix(".html") { return "text/html; charset=utf-8" }
            if name.hasSuffix(".woff2") { return "font/woff2" }
            if name.hasSuffix(".woff") { return "font/woff" }
            if name.hasSuffix(".ttf") { return "font/ttf" }
            return "application/octet-stream"
        }
    }
}

private extension String {
    /// JSON-quotes a string for safe interpolation into an evaluated script.
    var jsQuoted: String {
        guard let data = try? JSONSerialization.data(
            withJSONObject: self, options: [.fragmentsAllowed]
        ), let quoted = String(data: data, encoding: .utf8) else { return "\"\"" }
        return quoted
    }
}
