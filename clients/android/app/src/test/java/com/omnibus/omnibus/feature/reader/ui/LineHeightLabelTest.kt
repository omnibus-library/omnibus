package com.omnibus.omnibus.feature.reader.ui

import com.omnibus.omnibus.data.reader.ReaderSettings
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.collection
import io.kotest.property.exhaustive.of
import java.util.Locale

class LineHeightLabelTest : DescribeSpec({

    describe("the line height's label") {

        it("reads the height to one decimal, for every height the sheet allows") {
            checkAll(Exhaustive.collection(ReaderSettings.LINE_HEIGHT_TENTHS.toList())) { tenths ->
                lineHeightLabel(tenths / 10.0) shouldBe "${tenths / 10}.${tenths % 10}"
            }
        }

        context("when the default locale writes decimals with a comma") {

            it("still uses a point, whichever such locale") {
                val previous = Locale.getDefault()
                try {
                    checkAll(Exhaustive.of(Locale.GERMANY, Locale.FRANCE, Locale.forLanguageTag("pt-BR"))) { locale ->
                        Locale.setDefault(locale)
                        lineHeightLabel(1.6) shouldBe "1.6"
                    }
                } finally {
                    Locale.setDefault(previous)
                }
            }
        }
    }
})
