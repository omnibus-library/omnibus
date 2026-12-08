# Contributing

## Spec First
* Specs in `openspec/specs/` define what the app does. A spec is the source of truth for its behavior, and code is measured against it. Where a spec applies, it wins over iOS and over any ticket.
* A contribution that changes what the app does starts as an OpenSpec change in `openspec/changes/`, not as code. Propose the change, get it agreed, then build it.
* Don't write code for behavior no spec describes. If the app already does something that no spec covers, propose a spec for it before changing it.

## Code Changes
* A code change that alters behavior implements a spec change that was agreed first. The PR names the change it implements.
* The one exception is correcting an implementation that doesn't follow an existing spec. Name the requirement it breaks in the PR description. If the spec is what's wrong, that is a spec change, not a fix.
* Work that changes nothing a spec describes (a refactor, a dependency bump, `build`, `ci`, `test` or docs-only work) needs no spec change. If it alters anything a spec describes, it is a behavior change.

## Order of Work
* Open the spec change as its own PR and leave it active in `openspec/changes/` while its behavior is unbuilt. When feedback changes the plan, revise the change in place rather than adding a second one.
* Build it in the PRs that follow, sliced as [Pull Requests](pull-requests.md) describes.
* Archive the change in the last of those PRs, once the code matches. Archiving merges the change into `openspec/specs/`, which must only describe what the app does now.

## Related
* [Commits](commits.md): branching and commit messages.
* [Pull Requests](pull-requests.md): how to slice a change into PRs.
