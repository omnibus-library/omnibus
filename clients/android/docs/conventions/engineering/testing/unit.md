---
description: How to write JVM unit tests in app/src/test/ — Kotest DescribeSpec structure, spec-scenario mapping, neutral sut() defaults, checkAll, Turbine and random fixtures.
paths:
  - "app/src/test/**"
  - "clients/android/app/src/test/**"
---

# Unit tests

Unit tests cover pure Kotlin: presentation models, mappers, formatters, ViewModels, repositories and anything else
that runs without an Android `Context`. They run on the JVM in milliseconds. [principles.md](principles.md) applies
too.

Run them with `./gradlew test`.

## Stack

| Need | Use |
|---|---|
| Runner and structure | Kotest `DescribeSpec` on the JUnit 5 platform |
| Assertions | Kotest matchers (`shouldBe`, `shouldHaveSize`, …); write a custom matcher when it makes tests read better |
| Invariants over a domain | Kotest property testing: `checkAll` with `Exhaustive` or `Arb` |
| Flows | Turbine (`flow.test { awaitItem() … }`) |
| Collaborators | Hand-written `Test*` fakes implementing the interface; MockK only as [principles.md](principles.md) allows |
| HTTP | `MockWebServer` with `TestServerBaseUrlProvider` (see [Feature Layers](../../../engineering/feature-layers.md#testing-each-layer)) |
| Time | A fake clock and a test dispatcher, never real delays |

## DescribeSpec structure

Each block type has one job. Don't cross lanes.

- **`describe`** names a behaviour the caller sees, in plain English: `describe("adding foos")`, not
  `describe("addFoo")`. Domain words that happen to match an identifier are fine when they read naturally
  (`describe("the location flow")`). No preconditions in a `describe`.
- **`context`** states exactly one precondition: `context("when no foos have been added")`. Two preconditions are two
  nested `context` blocks, never one joined with "and". Put each `it` under the innermost `context` whose preconditions
  all apply. With no precondition, put `it` directly under `describe`.
- **`it`** states one outcome. A "when …" clause inside an `it` is a missing `context`. An "and" means two tests: split
  it so that neither test incidentally verifies the other.
- Don't repeat a `describe` or `context`. Tests that share them are sibling `it` blocks.

### From a spec scenario

```
### Requirement: Run
#### Scenario: Read yesterday, not yet today
- WHEN the reader read on each of the last three days before today, and not yet today
- THEN the header shows "YOU ARE ON A RUN" and "3 days."
```

```kotlin
describe("the run") {
    context("when the reader read on each of the last three days before today") {
        context("when the reader has not read yet today") {
            // Scenario: stats-streak › Read yesterday, not yet today
            it("reads You are on a run") { … }

            // Scenario: stats-streak › Read yesterday, not yet today
            it("reads 3 days.") { … }
        }
    }
}
```

## The subject under test

Build the subject with a local `sut()` factory whose defaults are neutral. Each test passes only the inputs its
`context` path constrains, and everything else stays at its default.

```kotlin
class FooRepositoryTest : DescribeSpec({

    fun sut(
        maxFoos: Int = randomInt(),
        backingStore: FooStore = TestFooStore(),
    ): FooRepository = FooRepository(maxFoos, backingStore)

    describe("observing the foos by flow") {
        context("when foos are added") {
            it("emits the collection of added foos") {
                val store = TestFooStore()
                val subject = sut(backingStore = store)
                // …
            }
        }
    }
})
```

- **Value parameters** default to a random fixture (`randomInt()`, `randomFoo()`), never a pinned constant. A constant
  locks in an assumption the test doesn't claim; a random value surfaces it.
- **Collaborator parameters** default to a fresh, empty fake. The default never pre-stages data or behaviour. A test
  that needs a particular state builds the fake locally, configures it, and passes it in.
- **Self-contained tests.** Each test does its own setup and teardown and never reads state on the test class, even
  immutable state. The exception is process-wide state a test can't scope to itself: `Dispatchers.setMain` and the
  `android.util.Log` mock may be set and restored in `beforeSpec`/`afterSpec`.

## Invariants with `checkAll`

`checkAll` runs one test body for every value a generator yields. Use it when the `it` claims something holds
*regardless* of an input, and name the quantified inputs in the description so a reader can check the body matches
the claim.

```kotlin
context("when a part's duration is unusable") {
    it("fails with TimelineFailed for sub-millisecond, zero, negative, NaN or infinite durations") {
        checkAll(Exhaustive.of(0.0004, 0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) { seconds ->
            planAudioSource(randomString(), manifestWithFirstPart(seconds)) shouldBe
                SourcePlan.Failed(PlaybackError.TimelineFailed)
        }
    }
}
```

- `Exhaustive` (`.of(…)`, `.enum<T>()`, `.collection(…)`) for a small, finite domain: every value runs, every time.
- `Arb` for an open or large domain. Pass `seeded()` from `com.omnibus.omnibus.testing` (`PropTestConfig(seed = TEST_SEED)`)
  so a failure can be replayed. When a `checkAll` takes noticeable time, lower its count with `seeded(iterations = …)`.
- Random `sut()` defaults are a safety net for unstated assumptions. `checkAll` is the explicit claim. Don't rely on
  the first to make the second.

## Random fixtures

Every model a test needs has a fixture factory in a `RandomFixtures.kt` in the model's package under `app/src/test/`.

- Name it `random` + the model, with an explicit type: `fun randomUser(): User`.
- Randomize **every** property, enums and units included (`Arb.enum<Unit>()`). A fixture that pins any property
  misses the bugs that only show with other values.
- No parameters that map to properties; tests use `copy`: `randomUser().copy(email = "bob@example.com")`. Parameters
  that shape the generation are fine: `randomSentence(wordCount: IntRange)`.
- Always draw from `TEST_RANDOM` / `TEST_RANDOM_SOURCE` in `com.omnibus.omnibus.testing`. The seed changes each run and
  is printed as `TEST_SEED=` in the report; to replay a failure, hard-code that seed in `TEST_SEED`.
- Shared primitives (`randomString()`, `randomInt()`) live in `com.omnibus.omnibus.testing`. Add a new one there when
  it's generally useful.

A test that fails only for some random values has found a bug, or an assumption the test should state in a `context`.
Fix whichever it is. Never pin the value to make the failure go away.

Don't assert exact 8-bit channel equality on a colour converted from a random continuous value (hue, chroma,
lightness). Float conversion lands a channel one step off for a few percent of values. Compare within a step, or use
fixed inputs with `Exhaustive`.

## Per layer

- **Presentation model / mapper:** construct it from random fixtures, assert on its fields. Most spec scenarios are
  proven here.
- **ViewModel:** inject fake repositories, drive intents, assert on `uiState` emissions with Turbine.
- **Repository:** construct `Default<Name>Repository` directly (no Hilt), pass `Dispatchers.Unconfined`, use
  `MockWebServer` for HTTP and fakes for local data sources.
- **Android-only collaborators** (`Log`, `Build`, `PackageManager`): stub with MockK, e.g. `mockkStatic(Log::class)`.
  Real implementations that need a `Context` are tested in [instrumented.md](instrumented.md).

## Reopening a DataStore

To test that a value survives a restart, close the first DataStore and open a second on the same file. Join the first
scope (`dataStoreScope.coroutineContext.job.cancelAndJoin()`) before reopening. `cancel()` alone returns before the
file is released, so the reopen sometimes fails with "multiple DataStores active for the same file", mostly on loaded
CI runners.
