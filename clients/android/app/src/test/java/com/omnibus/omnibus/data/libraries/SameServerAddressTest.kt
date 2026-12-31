package com.omnibus.omnibus.data.libraries

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.property.Exhaustive
import io.kotest.property.checkAll
import io.kotest.property.exhaustive.of

class SameServerAddressTest : DescribeSpec({

    describe("matching a stored address to a typed one") {
        it("TC-23: matches the same server however its scheme, host case, slash or default port are written") {
            checkAll(
                Exhaustive.of(
                    "https://books.home.lan",
                    "HTTPS://Books.Home.LAN/",
                    "https://books.home.lan:443",
                ),
            ) { typed ->
                sameServerAddress("https://books.home.lan", typed) shouldBe true
            }
        }

        it("TC-23: matches an address typed with no scheme") {
            sameServerAddress("http://10.0.0.12:3000", "10.0.0.12:3000") shouldBe true
        }

        it("TC-24: tells apart a different host, port, scheme or path case") {
            checkAll(
                Exhaustive.of(
                    "https://other.lan",
                    "https://books.home.lan:8443",
                    "http://books.home.lan",
                    "https://books.home.lan/Lib",
                ),
            ) { typed ->
                sameServerAddress("https://books.home.lan/lib", typed) shouldBe false
            }
        }

        context("when the typed address is not an address") {
            it("TC-24: matches nothing") {
                sameServerAddress("https://books.home.lan/lib", "http://") shouldBe false
            }
        }
    }
})
