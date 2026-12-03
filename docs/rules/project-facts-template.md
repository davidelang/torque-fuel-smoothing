# project-facts.md (trigger index)

This is shared knowledge for every agent working on the project: a map of what is where, and what exists to be found (spec and policy documents, helpers, conventions), so agents do not search for it. Never put the status of a branch, plan, or roadmap here. Keep it as small as that allows; leaving something out costs far more than the bytes (a large search, or an implementation that misses a spec). Detail lives in `docs/facts/*.md`, behind a trigger line here.

## Triggers
- Before touching <area/path>: read `docs/facts/<file>.md`.
- Before adding or changing user-visible wording, translations, or the user manual: read `docs/facts/translations.md`.
- Before building or testing: read the Testing section below.
- Before editing TODO.md, ENGINEERING_LOG.md, or this file: use `./orch/todo-append`, `./orch/todo-close`, `./orch/append-to-engineering-log`. To read them: `./orch/todo-open`, `./orch/englog-recent`; never read ENGINEERING_LOG.md whole.

## Build and commit
- **Build type:** android-gradle | ios-hybrid | makefile | command | none
- **Standard build:** debug
- **Test build:** qa | instrumentation:<variant> | none
- **Unit tests:** testDebugUnitTest (android-gradle, optional; when present, those tasks; else one default variant). build_app runs them only with `--unit-test`, once, not per ABI.
- Build: `./build_app --standard --unit-test` (add `--test` unless Test build is none; never `--play`). These are the flags; alone it commits nothing.
- Commit: `./build_app <the Build flags> "<message>"|@<msg_file> <every changed path>` commits exactly those paths, builds, and moves this branch's builds tag (`./orch/get-builds-tag.sh`). This is the only finish; `./orch/done-check` then prints DONE. Do not push.

## Testing
Project-wide capabilities: unit=<yes/no cmd> emulator=<yes/no> device=<yes/no> vehicle-only=<list>.
Changing this section needs David's OK (master-merge asks).

## Worktree: <name>
Testing override: device=<id or none> emulator=<yes/no>.

Coder children follow `roles/coder.md`. A plan line `Review: diff` adds one fresh reviewer child. Do not put a child sequence in this file.
