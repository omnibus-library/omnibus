package com.omnibus.omnibus.feature.bookdetail.highlights

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

/** A chapter that starts in spine document [spine], at CFI step path [anchor] when it shares the document. */
private fun chapter(spine: Int, anchor: String? = null): MapChapter =
    randomMapChapter().copy(spineIndex = spine, anchorPath = anchor)

private fun spines(vararg indices: Int): List<MapChapter> = indices.map { chapter(it) }

class EpubAnchorsTest : DescribeSpec({

    describe("finding the chapter a CFI sits in") {
        it("picks the chapter by spine document, not by percent") {
            chapterIndexForCfi(spines(2, 4, 6), "epubcfi(/6/10!/4/2:0)") shouldBe 1
        }

        it("keeps a CFI past the last chapter on the last chapter") {
            chapterIndexForCfi(spines(2, 4, 6), "epubcfi(/6/20!/4)") shouldBe 2
        }

        context("when the CFI can't be placed") {
            it("gives null, whether it is before the first chapter or unreadable") {
                checkAll(
                    Exhaustive.of(
                        "epubcfi(/6/2!/4)",
                        "epubcfi(/6/13!/4)",
                        "epubcfi(/6/0!/4)",
                        "not-a-cfi",
                    ),
                ) { cfi ->
                    chapterIndexForCfi(spines(2, 4, 6), cfi) shouldBe null
                }
            }
        }

        context("when chapters share a spine document") {
            // Front matter opens document 3; chapters one and two follow at /4/32 and /4/68.
            val shared = listOf(chapter(0), chapter(3), chapter(3, "/4/32"), chapter(3, "/4/68"), chapter(5))

            it("picks the entry whose anchor is at or before the CFI") {
                checkAll(
                    Exhaustive.of(
                        "epubcfi(/6/8!/4/24/1:0)" to 1,
                        "epubcfi(/6/8!/4/32)" to 2,
                        "epubcfi(/6/8[item4]!/4/50/1:120)" to 2,
                        "epubcfi(/6/8!/4/50,/1:0,/1:20)" to 2,
                        "epubcfi(/6/8!/4/68/1:0)" to 3,
                        "epubcfi(/6/8!/4/300/3:9)" to 3,
                        "epubcfi(/6/12!/4/2/1:0)" to 4,
                    ),
                ) { (cfi, index) ->
                    chapterIndexForCfi(shared, cfi) shouldBe index
                }
            }

            it("opens on the first entry ahead of every anchor") {
                val chapters = listOf(chapter(3, "/4/32"), chapter(3, "/4/68"))

                chapterIndexForCfi(chapters, "epubcfi(/6/8!/4/2/1:0)") shouldBe 0
            }

            context("when no anchors were recorded") {
                it("names the last entry of the document") {
                    chapterIndexForCfi(spines(0, 3, 3, 5), "epubcfi(/6/8!/4)") shouldBe 2
                }
            }
        }
    }

    describe("reading a CFI's spine document") {
        it("halves the package step, ignoring its assertion") {
            cfiSpineOrdinal("epubcfi(/6/14[chap03]!/4/2)") shouldBe 7
        }

        it("ignores the whitespace around the CFI") {
            cfiSpineOrdinal("  epubcfi(/6/8!/4)  ") shouldBe 4
        }

        context("when the package step can't name a document") {
            it("gives null for an unclosed CFI, an odd step, a zero step, a non-numeric step and prose") {
                checkAll(
                    Exhaustive.of("epubcfi(/6/14!/4/2", "epubcfi(/6/7!/4/2)", "epubcfi(/6/0!/4/2)", "epubcfi(/6/x!/4/2)", ""),
                ) { cfi ->
                    cfiSpineOrdinal(cfi) shouldBe null
                }
            }
        }
    }

    describe("reading the steps after the document") {
        it("gives the path to the start of a range") {
            cfiDocSteps("epubcfi(/6/8!/4/2[c1]/10,/1:5,/1:9)") shouldBe listOf(4, 2, 10, 1)
        }

        it("keeps a slash or comma inside an assertion out of the path") {
            cfiDocSteps("epubcfi(/6/8!/4/2[a,b/c]/10:3)") shouldBe listOf(4, 2, 10)
        }

        context("when the CFI has no document part") {
            it("gives null") {
                cfiDocSteps("epubcfi(/6/8)") shouldBe null
            }
        }
    }

    describe("ordering two step paths") {
        it("puts the path with the smaller first differing step first") {
            notAfter(listOf(4, 2), listOf(4, 10)) shouldBe true
            notAfter(listOf(4, 10), listOf(4, 2)) shouldBe false
        }

        it("puts a path before the longer path it starts") {
            notAfter(listOf(4), listOf(4, 2)) shouldBe true
            notAfter(listOf(4, 2), listOf(4)) shouldBe false
        }

        it("counts two equal paths as not after each other") {
            notAfter(listOf(4, 2), listOf(4, 2)) shouldBe true
        }
    }

    describe("reading a PDF anchor's page") {
        it("reads a position anchor, a page-only highlight and a highlight with quads") {
            checkAll(
                Exhaustive.of(
                    "pdf-page:9" to 9,
                    "pdf:9" to 9,
                    "pdf:9:0,0,1,0,0,1,1,1" to 9,
                ),
            ) { (anchor, page) ->
                pdfAnchorPage(anchor) shouldBe page
            }
        }

        context("when the anchor is not a PDF anchor, or is malformed") {
            it("gives null") {
                checkAll(
                    Exhaustive.of(
                        "comic-page:9",
                        "epubcfi(/6/4)",
                        "pdf:x",
                        "pdf:1:1,2,3",
                        "pdf:1:1,2,3,4,5,6,7,NaN",
                    ),
                ) { anchor ->
                    pdfAnchorPage(anchor) shouldBe null
                }
            }
        }

        context("when the anchor names more quads than the limit") {
            it("gives null") {
                val quad = "0,0,1,0,0,1,1,1"
                val quads = List(MAX_QUADS + 1) { quad }.joinToString(";")

                pdfAnchorPage("pdf:3:$quads") shouldBe null
            }
        }
    }
})
