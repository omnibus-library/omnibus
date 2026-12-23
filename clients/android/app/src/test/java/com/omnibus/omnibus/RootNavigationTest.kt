package com.omnibus.omnibus

import androidx.navigation3.runtime.NavKey
import com.omnibus.omnibus.feature.audiobook.player.PlayerRoute
import com.omnibus.omnibus.feature.auth.ui.LoginScreenRoute
import com.omnibus.omnibus.feature.auth.ui.ReSignInRoute
import com.omnibus.omnibus.feature.libraries.add.AddLibraryConnectRoute
import com.omnibus.omnibus.feature.configuration.ui.ServerConfigurationScreenRoute
import com.omnibus.omnibus.feature.libraries.add.closeAddLibrary
import com.omnibus.omnibus.feature.libraries.add.openAddLibrary
import com.omnibus.omnibus.data.libraries.SwitchKind
import com.omnibus.omnibus.feature.libraries.switching.SwitchingRoute
import com.omnibus.omnibus.feature.libraries.switching.openRemoveActive
import com.omnibus.omnibus.feature.reader.ui.ReaderRoute
import com.omnibus.omnibus.feature.scan.ScanRoute
import com.omnibus.omnibus.feature.shell.ui.SignedInShellRoute
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class RootNavigationTest : DescribeSpec({

    describe("closing the reader") {

        it("TC-75: pops its own route a single time, for repeated closes") {
            val route = ReaderRoute("a")
            val stack = mutableListOf<NavKey>(SignedInShellRoute, route)

            stack.closeReader(route)
            stack shouldContainExactly listOf(SignedInShellRoute)

            stack.closeReader(route)
            stack shouldContainExactly listOf(SignedInShellRoute)
        }

        it("TC-75: a reader that is not on top is not removed") {
            val route = ReaderRoute("a")
            val stack = mutableListOf<NavKey>(SignedInShellRoute, route, LoginScreenRoute)

            stack.closeReader(route)

            stack shouldContainExactly listOf(SignedInShellRoute, route, LoginScreenRoute)
        }
    }

    describe("opening the player") {

        it("#165 TC-1: ignores an identical PlayerRoute already on top") {
            val stack = mutableListOf<NavKey>(SignedInShellRoute)

            stack.openPlayer("a", 9L, 120.0)
            stack.openPlayer("a", 9L, 120.0)

            stack shouldContainExactly listOf(SignedInShellRoute, PlayerRoute("a", 9L, 120.0))
        }

        it("#165 TC-2: pushes a route that differs in position or file") {
            val stack = mutableListOf<NavKey>(SignedInShellRoute)

            stack.openPlayer("a", 9L, 120.0)
            stack.openPlayer("a", 9L, 240.0)
            stack.openPlayer("a", 10L, 240.0)

            stack shouldContainExactly listOf(
                SignedInShellRoute,
                PlayerRoute("a", 9L, 120.0),
                PlayerRoute("a", 9L, 240.0),
                PlayerRoute("a", 10L, 240.0),
            )
        }
    }

    describe("closing the player") {

        it("#165 TC-3: pops its own route only from the top, a single time") {
            val route = PlayerRoute("a", 9L)
            val stack = mutableListOf<NavKey>(SignedInShellRoute, route)

            stack.closePlayer(route)
            stack shouldContainExactly listOf(SignedInShellRoute)

            stack.closePlayer(route)
            stack shouldContainExactly listOf(SignedInShellRoute)

            val buried = mutableListOf<NavKey>(SignedInShellRoute, route, LoginScreenRoute)
            buried.closePlayer(route)
            buried shouldContainExactly listOf(SignedInShellRoute, route, LoginScreenRoute)
        }
    }

    describe("opening the reader") {

        it("TC-75: pushes the same book once") {
            val stack = mutableListOf<NavKey>(SignedInShellRoute)

            stack.openReader("a")
            stack.openReader("a")

            stack shouldContainExactly listOf(SignedInShellRoute, ReaderRoute("a"))
        }

        it("#117 TC-57: pushes one route per start cfi") {
            val stack = mutableListOf<NavKey>(SignedInShellRoute)

            stack.openReader("a", "epubcfi(/6/4)")
            stack.openReader("a", "epubcfi(/6/4)")
            stack.openReader("a", "epubcfi(/6/8)")

            stack shouldContainExactly listOf(
                SignedInShellRoute,
                ReaderRoute("a", "epubcfi(/6/4)"),
                ReaderRoute("a", "epubcfi(/6/8)"),
            )
        }
    }

    describe("route serialization") {

        it("#117 TC-58: decodes current and old payloads") {
            val route = ReaderRoute("a", "epubcfi(/6/4)")
            Json.decodeFromString<ReaderRoute>(Json.encodeToString(route)) shouldBe route
            Json.decodeFromString<ReaderRoute>(Json.encodeToString(ReaderRoute("a"))) shouldBe ReaderRoute("a", null)
            Json.decodeFromString<ReaderRoute>("{\"bookUuid\":\"a\"}") shouldBe ReaderRoute("a", null)

            // #165 TC-5: the stub's payloads decode into PlayerRoute.
            val player = PlayerRoute("a", 9L, 4332.5)
            Json.decodeFromString<PlayerRoute>(Json.encodeToString(player)) shouldBe player
            Json.decodeFromString<PlayerRoute>("{\"bookUuid\":\"a\",\"bookFileId\":9}") shouldBe
                PlayerRoute("a", 9L, null)
        }
    }

    describe("leaving for login") {

        it("TC-83: leaves only for a signed-out user with the shell on the stack") {
            shouldLeaveForLogin(listOf(SignedInShellRoute), isSignedIn = false) shouldBe true
            shouldLeaveForLogin(listOf(SignedInShellRoute, ReaderRoute("a")), isSignedIn = false) shouldBe true
            shouldLeaveForLogin(listOf(SignedInShellRoute), isSignedIn = true) shouldBe false
            shouldLeaveForLogin(listOf(SignedInShellRoute), isSignedIn = null) shouldBe false
            shouldLeaveForLogin(listOf(LoginScreenRoute), isSignedIn = false) shouldBe false
            shouldLeaveForLogin(listOf(ServerConfigurationScreenRoute), isSignedIn = false) shouldBe false
        }

        // #3296
        context("when the sign-out is held back for a deleted account") {
            it("doesn't leave, though the user is signed out with the shell on the stack") {
                shouldLeaveForLogin(listOf(SignedInShellRoute), isSignedIn = false, signOutHeld = true) shouldBe false
            }
        }

        // #3296
        context("when the hold is released") {
            it("leaves for a signed-out user with the shell on the stack") {
                shouldLeaveForLogin(listOf(SignedInShellRoute), isSignedIn = false, signOutHeld = false) shouldBe true
            }
        }

        it("TC-83: leaveForLogin replaces a stack with the reader on top with Login") {
            val stack = mutableListOf<NavKey>(SignedInShellRoute, ReaderRoute("a"))

            stack.leaveForLogin()

            stack shouldContainExactly listOf(LoginScreenRoute)
        }

        it("#372 TC-9: leaveForLogin with a library replaces the reader with its re-sign-in screen") {
            val stack = mutableListOf<NavKey>(SignedInShellRoute, ReaderRoute("a"))

            stack.leaveForLogin("lib")

            stack shouldContainExactly listOf(ReSignInRoute("lib"))
        }
    }

    describe("which routes draw their own insets") {

        it("TC-85: includes the shell and the reader, not login, server configuration or no route") {
            drawsOwnInsets(SignedInShellRoute) shouldBe true
            drawsOwnInsets(ReaderRoute("x")) shouldBe true
            drawsOwnInsets(LoginScreenRoute) shouldBe false
            drawsOwnInsets(ServerConfigurationScreenRoute) shouldBe false
            drawsOwnInsets(null) shouldBe false
        }

        it("#165 TC-4: is true for PlayerRoute") {
            drawsOwnInsets(PlayerRoute("x", null)) shouldBe true
        }

        it("#317 TC-3: is true for ScanRoute") {
            drawsOwnInsets(ScanRoute) shouldBe true
        }
    }

    describe("opening and closing the scanner") {

        it("#317 TC-3: pushes ScanRoute, and ignores a second open while it is on top") {
            val stack = mutableListOf<NavKey>(SignedInShellRoute)

            stack.openScanner()
            stack.openScanner()

            stack shouldContainExactly listOf(SignedInShellRoute, ScanRoute)
        }

        it("#317 TC-3: pops ScanRoute once, and ignores a close while it is not on top") {
            val stack = mutableListOf<NavKey>(SignedInShellRoute, ScanRoute)

            stack.closeScanner()
            stack.closeScanner()

            stack shouldContainExactly listOf(SignedInShellRoute)
        }

        it("#317 TC-3: a close does not pop another route on top of the scanner") {
            val stack = mutableListOf<NavKey>(SignedInShellRoute, ScanRoute, LoginScreenRoute)

            stack.closeScanner()

            stack shouldContainExactly listOf(SignedInShellRoute, ScanRoute, LoginScreenRoute)
        }
    }

    describe("switching libraries") {

        it("#369 TC-16: pushes a switching route for the library over the shell") {
            val stack = mutableListOf<NavKey>(SignedInShellRoute)

            stack.openSwitching("b")

            stack shouldContainExactly listOf(SignedInShellRoute, SwitchingRoute("b"))
        }

        it("#369 TC-16: ignores a second open while a switching route is on top") {
            val stack = mutableListOf<NavKey>(SignedInShellRoute)

            stack.openSwitching("b")
            stack.openSwitching("c")

            stack shouldContainExactly listOf(SignedInShellRoute, SwitchingRoute("b"))
        }

        it("#369 TC-17: pops the switching route once, and ignores a close while it is not on top") {
            val route = SwitchingRoute("b")
            val stack = mutableListOf<NavKey>(SignedInShellRoute, route)

            stack.closeSwitching(route)
            stack.closeSwitching(route)

            stack shouldContainExactly listOf(SignedInShellRoute)
        }

        it("#369 TC-17: a close does not pop another route on top of the switching route") {
            val route = SwitchingRoute("b")
            val stack = mutableListOf<NavKey>(SignedInShellRoute, route, LoginScreenRoute)

            stack.closeSwitching(route)

            stack shouldContainExactly listOf(SignedInShellRoute, route, LoginScreenRoute)
        }

        it("#369 TC-18: finishing an opening from a restarted root leaves only the shell") {
            val stack = mutableListOf<NavKey>(SwitchingRoute("b", atOpening = true))

            stack.finishOpening()

            stack shouldContainExactly listOf(SignedInShellRoute)
        }

        it("#369 TC-18: finishing an opening over the shell leaves only the shell") {
            val stack = mutableListOf<NavKey>(SignedInShellRoute, SwitchingRoute("b"))

            stack.finishOpening()

            stack shouldContainExactly listOf(SignedInShellRoute)
        }
    }

    // #3296
    describe("removing the active library") {

        context("when the account was not deleted") {
            it("pushes a removal route over the shell") {
                val stack = mutableListOf<NavKey>(SignedInShellRoute)

                stack.openRemoveActive("a")

                stack shouldContainExactly listOf(SignedInShellRoute, SwitchingRoute("a", SwitchKind.RemoveActive))
            }
        }

        context("when the account was deleted") {
            it("pushes a removal route that carries the flag") {
                val stack = mutableListOf<NavKey>(SignedInShellRoute)

                stack.openRemoveActive("a", accountDeleted = true)

                stack shouldContainExactly listOf(
                    SignedInShellRoute,
                    SwitchingRoute("a", SwitchKind.RemoveActive, accountDeleted = true),
                )
            }
        }

        context("when a switching route is on top") {
            it("ignores a second open") {
                val stack = mutableListOf<NavKey>(SignedInShellRoute)

                stack.openRemoveActive("a", accountDeleted = true)
                stack.openRemoveActive("a")

                stack shouldContainExactly listOf(
                    SignedInShellRoute,
                    SwitchingRoute("a", SwitchKind.RemoveActive, accountDeleted = true),
                )
            }
        }

        context("when a switching route was saved before the flag existed") {
            it("decodes with the account not deleted") {
                Json.decodeFromString<SwitchingRoute>("{\"toLibraryId\":\"a\",\"kind\":\"RemoveActive\"}") shouldBe
                    SwitchingRoute("a", SwitchKind.RemoveActive, accountDeleted = false)
            }
        }
    }

    describe("re-sign-in") {

        // #372 TC-9
        it("#372 TC-9: finishing an opening from a restarted root for a signed-out library leaves only its re-sign-in") {
            val stack = mutableListOf<NavKey>(SwitchingRoute("lib", atOpening = true))

            stack.finishOpening("lib")

            stack shouldContainExactly listOf(ReSignInRoute("lib"))
        }

        it("#372 TC-9: finishing an opening over the shell for a signed-out library leaves only its re-sign-in") {
            val stack = mutableListOf<NavKey>(SignedInShellRoute, SwitchingRoute("lib"))

            stack.finishOpening("lib")

            stack shouldContainExactly listOf(ReSignInRoute("lib"))
        }

        // #372 TC-10
        it("#372 TC-10: a switch opened over re-sign-in pops back to it") {
            val stack = mutableListOf<NavKey>(ReSignInRoute("a"))
            val route = SwitchingRoute("b")

            stack.openSwitching("b")
            stack.closeSwitching(route)

            stack shouldContainExactly listOf(ReSignInRoute("a"))
        }

        it("#372 TC-10: the add flow opened over re-sign-in pops back to it") {
            val stack = mutableListOf<NavKey>(ReSignInRoute("a"))

            stack.openAddLibrary()
            stack shouldContainExactly listOf(ReSignInRoute("a"), AddLibraryConnectRoute)

            stack.closeAddLibrary()

            stack shouldContainExactly listOf(ReSignInRoute("a"))
        }
    }
})
