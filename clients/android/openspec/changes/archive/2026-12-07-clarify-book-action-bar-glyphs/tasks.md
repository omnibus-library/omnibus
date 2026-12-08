# Tasks

One PR. Gradle commands run from the repository root with `ANDROID_HOME` set. Write tests as `docs/engineering/testing.md` says. Run instrumented tests only with `ANDROID_SERIAL` set to an emulator.

## 1. PR 1: the Listen and Read along glyphs

- [x] 1.1 Shoot the bar, in light and dark, while the main button reads and while it listens, with its round buttons as they are today. Verify with `./gradlew updateDebugScreenshotTestDefaultTestSuite` then `./gradlew testDebugScreenshotTestDefaultTestSuite`.
- [x] 1.2 Show the headphones on Listen and on a listening main button, and drop the pulse. Verify with the screenshot test failing against the baseline and then passing on re-recorded references, and with the round button instrumented tests (Read, Listen offline, Read along) on an emulator, after deleting the two that hooked the pulse.
- [x] 1.3 Draw Read along as the book with a headphones badge, and call it "Read along". Verify with an instrumented test that a screen reader hears the literal "Read along", failing before the string changes, and with the screenshot test failing against the baseline and then passing on re-recorded references.
- [x] 1.4 Run `./gradlew test lint assembleDebug`, the screenshot tests and the action bar instrumented tests, and confirm they pass.

## Workflow follow-up

- [x] 1.5 Archive the change in this PR once it is ready to merge. Follow the archive guidance in `openspec/config.yaml`.
