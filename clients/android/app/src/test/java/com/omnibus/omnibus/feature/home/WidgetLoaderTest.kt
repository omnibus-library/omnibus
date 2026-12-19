package com.omnibus.omnibus.feature.home

import com.omnibus.omnibus.testing.randomString
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher

@OptIn(ExperimentalCoroutinesApi::class)
class WidgetLoaderTest : DescribeSpec({

    fun scope() = CoroutineScope(UnconfinedTestDispatcher())

    describe("a widget's loader") {

        context("when nothing is cached") {
            it("starts loading, then holds the value that loaded") {
                val gate = CompletableDeferred<String?>()
                val value = randomString()
                val loader = WidgetLoader(scope(), cached = null) { gate.await() }
                val first = loader.state.value

                gate.complete(value)

                listOf(first, loader.state.value) shouldBe listOf(WidgetState.Loading, WidgetState.Loaded(value))
            }

            // Scenario: home-screen › One widget fails
            it("fails when the first load fails") {
                WidgetLoader<String>(scope(), cached = null) { null }.state.value shouldBe WidgetState.Failed
            }

            it("loads again on retry after a failure") {
                val value = randomString()
                val answers = ArrayDeque(listOf(null, value))
                val loader = WidgetLoader(scope(), cached = null) { answers.removeFirst() }
                val failed = loader.state.value

                loader.retry()

                listOf(failed, loader.state.value) shouldBe listOf(WidgetState.Failed, WidgetState.Loaded(value))
            }
        }

        context("when a value is cached") {
            it("shows the cached value while it loads") {
                val cached = randomString()

                WidgetLoader(scope(), cached) { CompletableDeferred<String?>().await() }.state.value shouldBe
                    WidgetState.Loaded(cached)
            }

            // Scenario: home-screen › One widget fails
            it("keeps the cached value when the load fails") {
                val cached = randomString()

                WidgetLoader<String>(scope(), cached) { null }.state.value shouldBe WidgetState.Loaded(cached)
            }

            it("replaces the cached value when the load succeeds") {
                val loaded = randomString()

                WidgetLoader(scope(), cached = randomString()) { loaded }.state.value shouldBe WidgetState.Loaded(loaded)
            }
        }

        context("when a load is already in flight") {
            it("ignores a second request to load") {
                var loads = 0
                val loader = WidgetLoader(scope(), cached = null) {
                    loads++
                    CompletableDeferred<String?>().await()
                }

                loader.retry()

                loads shouldBe 1
            }
        }
    }

    describe("two widgets' loaders") {
        // Scenario: home-screen › One widget fails
        it("leave one loaded when the other fails") {
            val value = randomString()

            val failing = WidgetLoader<String>(scope(), cached = null) { null }
            val working = WidgetLoader(scope(), cached = null) { value }

            listOf(failing.state.value, working.state.value) shouldBe listOf(WidgetState.Failed, WidgetState.Loaded(value))
        }
    }
})
