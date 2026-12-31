package com.omnibus.omnibus.data.libraries

import com.omnibus.omnibus.testing.randomString
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

class LibraryNameTest : DescribeSpec({

    describe("cleaning a library name") {
        it("TC-17: drops the spaces around it") {
            val name = randomString(1..40)

            cleanLibraryName("  $name \t") shouldBe name
        }

        it("TC-20: stores a blank name as empty") {
            checkAll(Exhaustive.of("", "   ", "\t\n")) { blank ->
                cleanLibraryName(blank) shouldBe ""
            }
        }

        context("when the name is at most 40 code points") {
            it("TC-17: keeps it whole") {
                checkAll(Exhaustive.of(1, 39, 40)) { length ->
                    val name = "b".repeat(length)

                    cleanLibraryName(name) shouldBe name
                }
            }
        }

        context("when the name is longer than 40 code points") {
            it("TC-17: keeps the first 40") {
                cleanLibraryName("b".repeat(41)) shouldBe "b".repeat(40)
            }

            it("TC-17: counts the spaces it drops as nothing") {
                cleanLibraryName("  " + "b".repeat(40) + "  ") shouldBe "b".repeat(40)
            }

            it("TC-17: never splits an emoji, which is two chars and one code point") {
                val emoji = "📚"

                cleanLibraryName("a".repeat(39) + emoji + "z") shouldBe "a".repeat(39) + emoji
            }
        }
    }
})
