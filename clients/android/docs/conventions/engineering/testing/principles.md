---
description: What every Android test must be, which test type to use, how to derive cases from specs, and what hard-to-test code says about its design.
paths:
  - "**/*.kt"
  - "clients/android/**/*.kt"
---

# Testing principles

These rules apply to every test in the app, whatever its type. The rules for each test type are in
[unit.md](unit.md), [instrumented.md](instrumented.md) and [screenshot.md](screenshot.md).

Add or update tests in the same change as the behaviour they cover. `./gradlew test` passes before a change is done.

## Pick the test type by runtime

Use the cheapest type that can observe what you're proving.

| Type | Source set | Use it when | Never use it for |
|---|---|---|---|
| **Unit** | `app/src/test/` | The code is pure Kotlin: models, mappers, formatters, ViewModels, repositories against fakes | Anything that needs an Android `Context` |
| **Instrumented** | `app/src/androidTest/` | The code needs the Android runtime: a `Context`, DataStore, Room, the media session, Compose semantics, gestures, layout relationships | Logic you could test on the JVM |
| **Screenshot** | `app/src/screenshotTest/` | Guarding how a component looks against unintended change | Proving behaviour or a spec scenario |

Composables hold presentation logic only. Formatting, conversions and calculations live in plain Kotlin, where unit
tests reach them (see [Architecture](../../../engineering/architecture.md) and
[Feature Layers](../../../engineering/feature-layers.md)).

## When a test is worth having

A test is valuable when it would fail if a behaviour a caller or user relies on broke, and only then. Ask: "what bug
would this catch?" If there is no answer, don't write it.

Not valuable:

- Tests that restate the implementation (asserting a private call happened, or the order of internal steps).
- Tests of the framework or a library (that `copy()` copies, that a `StateFlow` holds a value).
- Tests of trivial code with no decision in it (a getter, a constructor that only assigns).
- A second test of the same aspect through the same path.

## What makes a test strong

- **Effective.** It passes only when the code is correct. A test that still passes after you break the code it covers
  is a false pass. Before you finish, break the code once and watch the test fail.
- **Stable.** It fails only when there is a bug. A flaky test is a defect: fix it or delete it, never retry it. The
  usual causes are:
  - real time or real delays (use a fake clock and a test dispatcher);
  - state shared between tests or carried in the test class;
  - an assumption about screen size, locale or time zone;
  - a random input the test silently depends on (state it in a `context` instead; see [unit.md](unit.md));
  - waiting on work you didn't wait for (a DataStore not closed, a coroutine not joined).
- **Single aspect.** Each test covers one behaviour, so a bug fails only the tests about it. "and" in a test name is a
  smell: split it.
- **Black box.** It goes through the public API only. It doesn't read private state or assume how the code works
  inside, so a refactor that keeps behaviour keeps the test green.
- **Fast.** Unit tests run in milliseconds. A slow test gets run less, and catches less.

## Deriving test cases

Cases come from two places, in this order.

### 1. Spec scenarios

Each feature is built to its spec in `openspec/specs/<capability>/spec.md`. Every `#### Scenario:` under a requirement
is proven by at least one test:

- `describe` names the requirement as a lower-case noun phrase ("the run" for `Requirement: Run`).
- Each WHEN clause becomes a `context`. A conjoined WHEN ("…, and not yet today") becomes nested `context` blocks.
- Each THEN clause becomes an `it`. A conjoined THEN becomes sibling `it` blocks.
- Directly above each test that proves a scenario, add a tag naming it verbatim:
  `// Scenario: <capability> › <scenario heading>`. Every test it splits into carries the same tag.
- Prove a scenario in the cheapest type that can observe its THEN: unit first, instrumented only when the THEN needs
  the Android runtime. Screenshot tests never prove a scenario and never carry the tag.

The tag is how `openspec-verify-change` and reviewers find a scenario's tests. Tag only a test that really exercises
the scenario; a tag on a test that doesn't is a false pass. When a scenario is renamed, its old tags stop matching on
purpose, so its tests get re-checked.

Older tests carry `TC-` and `P-` IDs from the pre-OpenSpec specs in `docs/specs/`. Leave them; new tests use the tag.

### 2. Coverage beyond the spec

Specs describe what users see, not every path the code takes. Then add cases for:

- boundaries (0, 1, max, empty, just over a threshold);
- each error a function can return, and each branch in it;
- distinct input categories (valid and invalid, present and absent);
- invariants that hold for a whole domain of inputs, with `checkAll` (see [unit.md](unit.md)).

These tests carry no scenario tag.

## Test doubles

Fakes are the default. A fake is a hand-written `Test*` class that implements the production interface, such as an
in-memory store that really stores. Because it implements the interface, it is held to the same contract as the real
implementation.

Mocks (MockK) are a source of false confidence. The test writer controls everything a mock does, so a mock can be made
to return anything, and a test that passes because a mock returned what the test told it to proves nothing about
production. Use a mock only when both hold:

- the type isn't ours, or can't be built or faked on the JVM (`Log`, `Build`, a third-party SDK class);
- the test's claim doesn't rest on what the mock returns.

Never mock a type we own; give it an interface and a fake. Never assert call order or call count on a collaborator
with `verify`. Assert the outcome the caller sees instead.

## When the test points at the code

Code that is hard to test is usually telling you something about its design. Treat these as prompts to look, not
hard rules.

- **The subject needs too many independent preconditions.** The signal is distinct `context` branches, each with its own
  outcome, not the number of inputs. More than about 8 sibling branches, or `context` nested more than about 3 deep,
  suggests the function makes too many decisions. Split it. Many inputs under one `checkAll` are fine.
- **The test only proves what its mocks return.** If every meaningful interaction is stubbed, the subject does little
  beyond passing values between collaborators. Test the collaborators instead, or fold the subject into its caller.
- **A collaborator can't be faked.** If you want a fake and can't write one, the subject depends on a concrete class or
  builds its own dependency. It should receive an interface through its constructor (Hilt binds the real one).
- **Copy or a rule can only be observed on a device.** If proving "shows 3 days." needs an instrumented test, the
  formatting lives in a composable. Move it into the presentation model and unit test it there.
- **A scenario can only be proven by a screenshot.** A spec describes behaviour. Either the scenario describes a rule
  that can be asserted (a layout relationship, say, in an instrumented test), or it is pure appearance and belongs in
  the design system, not the spec.

## Before you finish

- Every scenario the change adds or modifies has a tagged test, in the cheapest type that observes its THEN.
- Every new test fails when the code it covers is broken.
- No new test depends on time, order, screen size or an unstated random value.
- No new mock of a type we own.
- `./gradlew test` passes. Instrumented and screenshot suites pass if you touched them.
