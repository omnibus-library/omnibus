//  SharedHighlightsTests.swift
//  Others' highlights in the reader, off the page: when the server is asked for them, which the
//  account's choice marks, what a tapped line lists, how tall that list stands, and what the page
//  is told. How they are drawn and grouped is the glue's, tested in `ui_tests/playwright/tests/ios_glue`.

import CoreGraphics
import Foundation
import Testing

@testable import omnibus

/// The end of a page, `character` characters into the book's one long paragraph.
private func pageEnd(_ character: Int) -> String { "epubcfi(/6/4!/4/2/1:\(character))" }

private func highlight(
    _ id: Int64, by author: Int64 = 2, name: String = "Maya Lin", audience: NoteAudience = .club,
    note: String? = "A note", text: String? = "the passage", cfi: String? = "epubcfi(/6/4!/4/2,/1:0,/1:11)"
) -> SharedNote {
    SharedNote(
        id: id, bookUUID: "book-uuid", author: person(author, name), byAssistant: false, audience: audience,
        clubs: audience == .club ? [NoteClub(id: 1, name: "Sunday Readers")] : [], color: .rose, text: text,
        note: note, epubCFIRange: cfi, bookPositionBp: 100, createdAt: 1_792_000_000 + id
    )
}

/// The page ends a fake server was asked about, and what it answers.
private actor Server {
    private(set) var asked: [String] = []
    private var answer: Result<[SharedNote], APIError> = .success([])
    /// Page ends whose answers wait for `release`.
    private var held: [String: CheckedContinuation<Void, Never>] = [:]
    private var holding = false

    func answers(_ answer: Result<[SharedNote], APIError>) { self.answer = answer }

    func hold() { holding = true }

    func release() {
        holding = false
        held.values.forEach { $0.resume() }
        held = [:]
    }

    func ask(_ through: String) async throws -> SharedNotes {
        asked.append(through)
        if holding { await withCheckedContinuation { held[through] = $0 } }
        return SharedNotes(notes: try answer.get(), lockedCount: 0)
    }
}

@MainActor
private func model(_ server: Server, online: @escaping @MainActor () -> Bool = { true }) -> SharedHighlightsModel {
    SharedHighlightsModel(
        bookUUID: "book-uuid", api: fakeClubsAPI(pageHighlights: { _, through in try await server.ask(through) }),
        isOnline: online
    )
}

@Suite("Others' highlights: fetching")
@MainActor
struct SharedHighlightsFetchTests {
    @Test("asks as the book opens, then only once a page ends past every one asked about")
    func asksOnlyPastTheFurthestPage() async {
        let server = Server()
        let shared = model(server)
        await shared.choose(.everyone)
        #expect(await server.asked.isEmpty)

        for end in [900, 1800, 900, 1800, 2700] { await shared.pageEnds(at: pageEnd(end)) }
        #expect(await server.asked == [pageEnd(900), pageEnd(1800), pageEnd(2700)])
    }

    @Test("asks nothing under None, and asks for the page on screen once that changes")
    func asksNothingUnderNone() async {
        let server = Server()
        await server.answers(.success([highlight(1)]))
        let shared = model(server)
        await shared.choose(.nobody)
        await shared.pageEnds(at: pageEnd(900))
        #expect(await server.asked.isEmpty)

        await shared.choose(.clubs)
        #expect(await server.asked == [pageEnd(900)])
        #expect(shared.marks.map(\.id) == [1])
    }

    @Test("asks nothing offline, and catches up once the connection is back")
    func asksNothingOffline() async {
        let server = Server()
        var online = false
        let shared = model(server, online: { online })
        await shared.choose(.everyone)
        await shared.pageEnds(at: pageEnd(900))
        #expect(await server.asked.isEmpty)

        online = true
        await shared.catchUp()
        #expect(await server.asked == [pageEnd(900)])
    }

    @Test("keeps the marks through a failure, and the next page asks again")
    func keepsTheMarksThroughAFailure() async {
        let server = Server()
        await server.answers(.success([highlight(1)]))
        let shared = model(server)
        await shared.choose(.everyone)
        await shared.pageEnds(at: pageEnd(900))

        await server.answers(.failure(.offline))
        await shared.pageEnds(at: pageEnd(1800))
        #expect(shared.marks.map(\.id) == [1])

        await server.answers(.success([highlight(1), highlight(2)]))
        await shared.pageEnds(at: pageEnd(1801))
        #expect(shared.marks.map(\.id) == [1, 2])
        #expect(await server.asked == [pageEnd(900), pageEnd(1800), pageEnd(1801)])
    }

    @Test("asks about pages turned during a request after it, one at a time, the last page only")
    func asksOneAtATime() async {
        let server = Server()
        await server.hold()
        let shared = model(server)
        await shared.choose(.everyone)
        let first = Task { await shared.pageEnds(at: pageEnd(900)) }
        while await server.asked.isEmpty { await Task.yield() }
        await shared.pageEnds(at: pageEnd(1800))
        await shared.pageEnds(at: pageEnd(2700))
        #expect(await server.asked == [pageEnd(900)])

        await server.release()
        await first.value
        #expect(await server.asked == [pageEnd(900), pageEnd(2700)])
    }

    @Test("orders page ends by document, place in it, then character")
    func ordersPageEnds() {
        let ends = [
            "epubcfi(/6/4!/4/2/1:9)", "epubcfi(/6/4!/4/2/1:10)", "epubcfi(/6/4!/4/2[p,2]/3:0)",
            "epubcfi(/6/4!/4/10/1:0)", "epubcfi(/6/10[ch4]!/4/2/1:0)",
        ]
        for (earlier, later) in zip(ends, ends.dropFirst()) {
            #expect(SharedHighlightsModel.isPast(later, earlier))
            #expect(!SharedHighlightsModel.isPast(earlier, later))
        }
        #expect(!SharedHighlightsModel.isPast(ends[0], ends[0]))
        #expect(SharedHighlightsModel.isPast(ends[0], nil))
        #expect(!SharedHighlightsModel.isPast("pdf-page:12", nil))
    }

    @Test("sends the page's end whole, whatever characters it holds")
    func sendsThePageEndWhole() throws {
        let end = "epubcfi(/6/14[chap+1;s=b]!/4/2[a&b]/1:9)"
        let url = try #require(APIClient.requestURL(
            base: "https://books.example", path: "/api/books/u/shared-notes", query: ["through": end]
        ))
        let sent = try #require(URLComponents(url: url, resolvingAgainstBaseURL: false)?.percentEncodedQuery)
        // The server reads a bare `+` as a space and a bare `&` as the next parameter.
        #expect(sent.contains("chap%2B1"))
        #expect(sent.contains("a%26b"))
        #expect(sent.removingPercentEncoding == "through=\(end)")
    }
}

@Suite("Others' highlights: whose")
@MainActor
struct OthersHighlightsChoiceTests {
    private let club = highlight(1)
    private let everyone = highlight(2, audience: .everyone)

    @Test("marks clubs' alone under Book clubs, all under Everyone, none under None", arguments: [
        (OthersHighlights.nobody, [Int64]()), (.clubs, [1]), (.everyone, [1, 2]),
    ])
    func marksWhatTheChoiceIncludes(_ whose: OthersHighlights, _ ids: [Int64]) async {
        let server = Server()
        await server.answers(.success([club, everyone]))
        let shared = model(server)
        await shared.choose(.everyone)
        await shared.pageEnds(at: pageEnd(900))

        await shared.choose(whose)
        #expect(shared.marks.map(\.id) == ids)
        // Kept for the session, so changing one's mind asks nothing.
        #expect(await server.asked == [pageEnd(900)])
    }

    @Test("marks only what has a place in the EPUB and words to check it by")
    func marksOnlyPlacedHighlights() throws {
        #expect(SharedMark(highlight(1, cfi: nil)) == nil)
        #expect(SharedMark(highlight(1, cfi: "pdf:12:0,0")) == nil)
        #expect(SharedMark(highlight(1, text: nil)) == nil)
        let mark = try #require(SharedMark(highlight(1, note: " ")))
        #expect(!mark.hasNote)
        #expect(mark.createdAt == 1_792_000_001)
    }

    private func user(_ field: String) throws -> UserSummary {
        try JSONDecoder().decode(UserSummary.self, from: Data(#"""
        {"id":1,"username":"a","is_admin":false,"can_upload":false,"can_edit":false,"can_download":true\#(field)}
        """#.utf8))
    }

    @Test("reads the account's choice, a missing or unknown one as everyone's")
    func readsTheAccountsChoice() throws {
        #expect(try user(#","others_highlights":"clubs""#).othersHighlights == .clubs)
        #expect(try user(#","others_highlights":"none""#).othersHighlights == .nobody)
        #expect(try user(#","others_highlights":"friends""#).othersHighlights == .everyone)
        let older = try user("")
        #expect(older.othersHighlights == .everyone)
        #expect(older.othersHighlightsSetting == nil)
    }

    @Test("a cached account keeps its choice")
    func aCachedAccountKeepsItsChoice() throws {
        let cached = try JSONEncoder().encode(try user(#","others_highlights":"clubs""#))
        #expect(try JSONDecoder().decode(UserSummary.self, from: cached).othersHighlights == .clubs)
    }

    @Test("posts each choice as the server spells it", arguments: [
        (OthersHighlights.nobody, "none"), (.clubs, "clubs"), (.everyone, "everyone"),
    ])
    func postsEachChoice(_ whose: OthersHighlights, _ wire: String) throws {
        let body = try JSONEncoder().encode(OthersHighlightsUpdate(othersHighlights: whose))
        #expect(String(decoding: body, as: UTF8.self) == #"{"others_highlights":"\#(wire)"}"#)
    }

    @Test("a change that can't be saved goes back, saying why")
    func anUnsavedChangeGoesBack() {
        var setting = AccountSetting(value: OthersHighlights.everyone, saved: .everyone)
        setting.seed(.clubs)
        setting.value = .nobody
        let started = setting.beginSave()
        #expect(started)
        setting.saveFailed(revertTo: .clubs, message: APIError.offline.errorDescription ?? "")
        setting.finishSave()
        #expect(setting.value == .clubs)
        #expect(UserSettingsSection.caption(setting.value, error: setting.error) == "You're offline.")
    }

    @Test("a saved change reaches everything that reads the account")
    func aSavedChangeReachesTheAccount() throws {
        let user = AppState.applying({ $0.othersHighlightsSetting = .nobody }, to: try user(""))
        #expect(user?.othersHighlights == .nobody)
    }
}

@Suite("Others' highlights: what a tapped line lists")
struct SharedLineListTests {
    private func line(_ ids: [Int64], _ passages: [(String, [Int64])] = []) -> SharedLine {
        SharedLine(ids: ids, passages: passages.map { SharedLine.Passage(text: $0.0, ids: $0.1) }, rects: [])
    }

    @Test("keeps the glue's order of passages and of the notes in each")
    func keepsTheGluesOrder() throws {
        let held = (1...3).map { highlight($0, by: $0 + 10) }
        let list = try #require(SharedLineList(line([3, 2, 1], [("two", [3, 1]), ("one", [2])]), from: held))
        #expect(list.passages.map(\.text) == ["two", "one"])
        #expect(list.passages.map { $0.notes.map(\.id) } == [[3, 1], [2]])
        #expect(list.quotesPassages)
        #expect(list.others.isEmpty)
    }

    @Test("quotes no passage when every note is on one")
    func quotesNoLonePassage() throws {
        let list = try #require(SharedLineList(line([2, 1], [("one", [2, 1])]), from: [highlight(1), highlight(2)]))
        #expect(!list.quotesPassages)
    }

    @Test("names each reader without a note once, never one whose note is listed")
    func namesEachReaderOnce() throws {
        let held = [
            highlight(1, by: 2, name: "Maya Lin"), highlight(2, by: 2, name: "Maya Lin", note: nil),
            highlight(3, by: 3, name: "Jonah", note: nil), highlight(4, by: 3, name: "Jonah", note: nil),
            highlight(5, by: 4, name: "Omar Said", note: nil),
        ]
        let list = try #require(SharedLineList(line([5, 4, 3, 2, 1], [("one", [1])]), from: held))
        #expect(list.others.map(\.userId) == [4, 3])
        #expect(list.othersSentence == "Omar and Jonah highlighted this too")
    }

    @Test("names three readers, then counts the rest", arguments: [
        (1, "R1 highlighted this"), (2, "R1 and R2 highlighted this"), (3, "R1, R2 and R3 highlighted this"),
        (4, "R1, R2, R3 and 1 other highlighted this"), (8, "R1, R2, R3 and 5 others highlighted this"),
    ])
    func namesThreeThenCounts(_ readers: Int, _ sentence: String) throws {
        let held = (1...readers).map { highlight(Int64($0), by: Int64($0), name: "R\($0) Smith", note: nil) }
        let list = try #require(SharedLineList(line(held.map(\.id)), from: held))
        #expect(list.othersSentence == sentence)
    }

    @Test("leaves out highlights no longer held, and lists nothing once all are gone")
    func leavesOutWhatIsGone() throws {
        let tapped = line([3, 2, 1], [("two", [3]), ("one", [2, 1])])
        let list = try #require(SharedLineList(tapped, from: [highlight(1)]))
        #expect(list.passages.map { $0.notes.map(\.id) } == [[1]])
        #expect(SharedLineList(tapped, from: []) == nil)
    }
}

@Suite("Others' highlights: how tall the list stands")
struct SharedListHeightTests {
    private let page = CGSize(width: 402, height: 874)
    /// An iPhone Duo opened flat, which shows two pages side by side.
    private let duo = CGSize(width: 951, height: 669)
    /// The menu's fixed parts and a one-line note of the reader's own.
    private let rest: CGFloat = 220

    private func passage(_ top: Double, _ bottom: Double, x: Double = 20, width: Double = 300) -> [PageRect] {
        [PageRect(x: x, y: top, width: width, height: bottom - top)]
    }

    private func height(
        _ natural: CGFloat, rest: CGFloat, beside rects: [PageRect], in bounds: CGSize
    ) -> CGFloat {
        PanelPlacement.listHeight(natural: natural, rest: rest, width: 300, rects: rects, in: bounds)
    }

    /// The box of a menu with a long list, placed as the anchor places it.
    private func menu(beside rects: [PageRect], in bounds: CGSize) -> CGRect {
        let size = CGSize(width: 300, height: rest + height(900, rest: rest, beside: rects, in: bounds))
        let center = PanelPlacement.resolve(rects: rects, panel: size, in: bounds).center
        return CGRect(
            x: center.x - size.width / 2, y: center.y - size.height / 2, width: size.width, height: size.height
        )
    }

    @Test("stands at its own height where it fits on one side")
    func standsWholeWhereItFits() {
        #expect(height(200, rest: 8, beside: passage(300, 350), in: page) == 200)
    }

    @Test("cuts to the roomier side and clears the passage, with the rest of the menu whole")
    func cutsToTheRoomierSide() {
        let box = menu(beside: passage(170, 260), in: page)
        #expect(box.height - rest > PanelPlacement.minimumList)
        #expect(box.minY >= 260 + PanelPlacement.gap)
        #expect(box.maxY <= page.height - PanelPlacement.chromeBand)
    }

    @Test("squeezes a little further on a page of its own rather than cover the passage")
    func squeezesToClearThePassage() {
        let box = menu(beside: passage(380, 482), in: page)
        #expect(box.height - rest < PanelPlacement.minimumList)
        #expect(box.height - rest >= PanelPlacement.tightestList)
        #expect(box.minY >= 482 + PanelPlacement.gap || box.maxY <= 380 - PanelPlacement.gap)
    }

    @Test("opens on the facing page when a spread leaves no room above or below", arguments: [48.0, 514.0])
    func opensOnTheFacingPage(x: Double) {
        let rects = passage(152, 276, x: x, width: 389)
        let box = menu(beside: rects, in: duo)
        #expect(!box.intersects(rects[0].cgRect))
        #expect((box.midX > duo.width / 2) == (x < duo.width / 2))
        #expect(box.height == duo.height - 2 * PanelPlacement.chromeBand)
        #expect(box.minX >= PanelPlacement.screenEdge && box.maxX <= duo.width - PanelPlacement.screenEdge)
    }

    @Test("stays beside the passage on a spread while a fair share of the list fits there")
    func staysBesideThePassageOnASpread() {
        let box = menu(beside: passage(80, 150, x: 48, width: 389), in: duo)
        #expect(box.minY == 150 + PanelPlacement.gap)
        #expect(box.midX < duo.width / 2)
    }

    @Test("covers a passage that fills the page rather than vanish")
    func coversAPassageThatFillsThePage() {
        #expect(height(900, rest: rest, beside: passage(70, 800), in: page) == PanelPlacement.minimumList)
        #expect(height(60, rest: rest, beside: passage(70, 800), in: page) == 60)
        let bothPages = passage(70, 600, x: 48, width: 855)
        #expect(height(900, rest: rest, beside: bothPages, in: duo) == PanelPlacement.minimumList)
    }

    @Test("scrolls a long note of the reader's own, so the colours and actions stay in view")
    func capsTheReadersOwnNote() {
        let natural = ScrolledHeights(list: 900, note: 700)
        let fitted = natural.fitted(rest: 154, width: 300, beside: passage(170, 260), in: page)
        #expect(fitted.note == ScrolledHeights.maxNote)
        #expect(154 + fitted.note + fitted.list <= page.height - 2 * PanelPlacement.chromeBand)
    }
}

@Suite("Others' highlights: what the page is told")
@MainActor
struct SharedMarksPageTests {
    private func reader(at cfi: String? = nil) -> ReaderController {
        let controller = ReaderController()
        controller.configure(
            book: Book(id: 1, filename: "piranesi.epub", title: "Piranesi", uniqueIdentifier: "book-uuid"),
            startCFI: cfi, highlights: []
        )
        controller.handle(message: ["type": "hostReady"])
        return controller
    }

    private func ready(_ controller: ReaderController) {
        controller.handle(message: ["type": "status", "payload": "ready"])
    }

    private func sent(_ controller: ReaderController, _ call: String) -> [String] {
        controller.evaluatedScripts.filter { $0.hasPrefix("OmnibusReader.\(call)(") }
    }

    private func tap(_ controller: ReaderController, _ payload: String) {
        controller.handle(message: ["type": "annotationTap", "payload": payload])
    }

    private let lineTap = #"""
    {"cfiRange":null,"rects":[],"line":{"ids":[7,5],"passages":[{"text":"the rooms","ids":[5]}],
     "rects":[{"x":20,"y":300,"width":200,"height":24}]}}
    """#

    @Test("marks wait for the page, go once, and go again to a page that replaces it")
    func marksWaitForThePage() throws {
        let controller = reader()
        let marks = [try #require(SharedMark(highlight(1)))]
        controller.setSharedHighlights(marks)
        #expect(sent(controller, "setSharedHighlights").isEmpty)

        ready(controller)
        controller.setSharedHighlights(marks)
        let script = try #require(sent(controller, "setSharedHighlights").first)
        #expect(sent(controller, "setSharedHighlights").count == 1)
        for part in [#""id":1"#, #""hasNote":true"#, #""text":"the passage""#, #""createdAt":1792000001"#] {
            #expect(script.contains(part))
        }

        controller.handle(message: ["type": "hostReady"])
        ready(controller)
        #expect(sent(controller, "setSharedHighlights").count == 2)

        controller.setSharedHighlights([])
        #expect(controller.evaluatedScripts.last == "OmnibusReader.setSharedHighlights([])")
    }

    @Test("the reader's own highlights changing never touches others'")
    func ownHighlightsLeaveOthersAlone() throws {
        let controller = reader()
        ready(controller)
        controller.setSharedHighlights([try #require(SharedMark(highlight(1)))])
        let before = controller.evaluatedScripts.filter { $0.contains("Shared") }

        let own = Highlight(
            id: 9, bookUUID: "book-uuid", epubCFIRange: "epubcfi(/6/4!/4/2,/1:0,/1:11)", color: .amber,
            note: nil, text: "the passage", clientID: nil, createdAt: 1
        )
        controller.applyHighlights([own])
        controller.applyHighlights([])
        #expect(controller.evaluatedScripts.filter { $0.contains("Shared") } == before)
        #expect(controller.sharedMarks.count == 1)
    }

    @Test("a tapped line is tinted until its list closes")
    func aTappedLineIsTinted() {
        let controller = reader()
        ready(controller)
        tap(controller, lineTap)
        #expect(controller.tappedAnnotation?.cfiRange == nil)
        #expect(controller.tappedAnnotation?.line?.ids == [7, 5])
        #expect(controller.tappedAnnotation?.line?.passages.first?.text == "the rooms")
        #expect(sent(controller, "openSharedHighlight") == ["OmnibusReader.openSharedHighlight(7)"])

        controller.tappedAnnotation = nil
        #expect(sent(controller, "openSharedHighlight").last == "OmnibusReader.openSharedHighlight(null)")
    }

    @Test("a tap on the reader's own highlight alone tints nothing")
    func anOwnHighlightTintsNothing() {
        let controller = reader()
        ready(controller)
        tap(controller, #"{"cfiRange":"epubcfi(/6/4!/4/2,/1:0,/1:11)","rects":[],"line":null}"#)
        #expect(controller.tappedAnnotation?.line == nil)
        controller.tappedAnnotation = nil
        #expect(sent(controller, "openSharedHighlight").isEmpty)
    }

    /// Open in book lands on the page holding the passage, which the glue reports as an echo. The
    /// reader hasn't read there yet, so a close must leave the place they were at alone.
    @Test("opening at a passage saves no position until a page turns")
    func openingAtAPassageSavesNothing() throws {
        let passage = "epubcfi(/6/4!/4/2,/1:0,/1:11)"
        let controller = reader(at: passage)
        #expect(controller.restoreCFI == passage)
        ready(controller)

        func unsaved() -> String? {
            ReaderController.unsavedCFI(
                location: controller.location, saved: passage, stored: .somewhere, seekPending: false
            )
        }
        func relocate(_ data: RelocateData) throws {
            let json = String(decoding: try JSONEncoder().encode(data), as: UTF8.self)
            controller.handle(message: ["type": "relocate", "payload": json])
        }

        try relocate(RelocateData(cfi: pageEnd(0), endCfi: pageEnd(900), echo: true))
        #expect(controller.location?.endCfi == pageEnd(900))
        #expect(unsaved() == nil)

        try relocate(RelocateData(cfi: pageEnd(900), endCfi: pageEnd(1800)))
        #expect(unsaved() == pageEnd(900))
    }
}
