# Plan Style Guide

Reference for planners. Full rules: `AGENT_MANDATES.md`.

## Filename

```text
<descriptive-kebab>-YYYYMMDD-HHMM-plan.md
```

- **Minutes** required when stamping (`YYYYMMDD-HHMM`).
- **Not** day-only. Seconds not required.
- New contract (cleanup / replan) → **new file** + new minutes.

## Status header

| Status | Who |
|--------|-----|
| DRAFT | Planner while drafting |
| APPROVED | Coder at execute start |
| CODE LANDED | Coder at successful handoff |
| BLOCKED — needs replan | Coder if completeness cannot finish |
| DONE / SUPERSEDED | Optional after intent satisfied |
| Validated | `/validate-plans` then `mv` to `historical-plans/` |

Stay in `plans/` until David runs `/validate-plans` (including CODE LANDED). Do not archive at land.

Track progress with what already exists: `./orch/plans-scope` (plans, Status, commits since), `plans/` versus `historical-plans/`, `./orch/todo-open [filter]` (open TODO items), `./orch/englog-recent` (log headers; `--show '<header>'` for one entry), and `git log`. Never read `ENGINEERING_LOG.md` or `TODO.md` whole. The one tracking file is the planner's state file per topic (`roles/planner.md`); create no other status or tracking files.

Required header on **new** plans:

- `Host:` git toplevel
- `Worktree:` `AGENT_CONTEXT` Agent ID
- `Aim:` 2–5 lines of intent (not Critical Files)

Do not nag humans about stale DRAFT after they ordered execute — hygiene-fix or ignore when eng-log/git show execution.

## Scope of one plan

- After a design or review that names several changes, write every plan for that work in the same session, before sending any of them. Each extra plan costs a full build, about 4 to 6M tokens of coder work plus about 2M for review. A plan written after the context is compacted has lost part of the design.
- Pending work goes into as few plans as possible, and one plan takes work up to 10 good Acceptance lines. Uncertainty, a possible failed review, different features, or files that don't overlap are not reasons for a separate plan. A doc or spec change goes in the same plan as the code that depends on it, as its first phase, unless it alone exceeds 10 lines. Whenever the planner writes more than one plan for one piece of work, it tells David why the work could not be one plan. A planner memory note does not override this rule. A coder that fails does not recommend splitting.
- A plan has at most 10 Acceptance lines, counting real requirements only. Boilerplate and lines that only name tests or commands do not count, and a test copied from an older requirement is not an Acceptance line. A plan names the specific tests it changes, and never requires a whole suite written for an older requirement to pass.
- Header lines the dispatcher reads: `Doc-only: yes`, `Pin bump: <lib>`, `Leftovers: <what to do with them>` (`AGENTS.md` Plans and Leftovers).
- Name the doc sections or line ranges the coder must read, not whole long documents.
- Send one plan at a time. Before sending it, re-read the current tree and anything David has said since the plan was written. Revise the plan when landed code or those instructions change what it should say. Plans from one session may touch the same files. The check before send is what updates a later plan after an earlier one lands.

## Structure

Context · Recommended Approach · Critical Files (map) · Existing utilities · **Phases** (order of work) · **Acceptance** (the single checklist).

**Compliance:** one line citing `standard-plan-compliance-block.md` — **do not paste**.

## Do

- State each change once, in Acceptance. Acceptance is the one checklist the coder and reviewer use; Aim and Phases do not repeat it.
- One line `Review: diff` when Acceptance is behavior a diff can hide (state, migration, merge, persistence). A deletion, a doc edit, or a pin bump omits it.
- Describe the problem and the fix: the predicate ("encoder writes every key; a missing tlsMode stays None"). A short code fragment is fine where it states the problem or the fix more clearly than English. The coder designs and writes the change. A plan that hands the coder text to paste in is overspecified.
- Long forensics → `sandbox/research/<slug>.md` + link (or chat).
- **Finish greps in planning.** Never leave `unless` / `grep X` / “if that path walks…” in a plan about to be approved. Write the answer (`Kotlin: no edits.` or the exact `fun`).
- **Critical Files is a map**, not a fence. It says where to start, as path + function or symbol. For a large file, add the line range when you have it from the current branch tip; never copy line numbers from an older note or plan. List known callers and tests when you already found them, to save the coder a search. The Aim, not this list, sets what may change.
- **Named functions**, not “energy path.” Copy the skip/guard predicate once.
- **Fewest phases.** Phases order the work; they are not commit or build points. One file → usually one phase. A doc or spec change the code depends on is the first phase. Do not add phases so you hit ~3–8.
- **Self-contained.** Executor re-reads this file + role pack only. Do not require memory of the last CODE LANDED plan. One sentence of prior-cycle context is enough. Behavior that must stay true lives in the project's spec and policy docs and tests (project-facts.md points to them); cite those by path instead of restating them.

## Finish

Every plan ends the STANDARD BLOCK way: one finish with the project-facts.md Commit line, `./build_app <flags> "<message>" <every path the change touched>`, which commits those paths and then builds, and `./orch/done-check` prints DONE. Do not restate it. Never tell the coder to run the bare Build line or `./build_app` without a message and paths: that commits nothing, and with a dirty tree it is not a finish.

## Shared values

For each value the plan writes, list every other path that writes or reads it. Include drafts, an open editor, and a load that started before the write. For each path, state the end result. The reviewer checks this list on the first pass.

## Callers and tests

Callers, routes, `NavHost` arguments, and tests of a changed name are part of the change, whether or not the plan lists them; the coder updates them. When you already know them, list them under Critical Files so the coder does not repeat the search.

## Engineering log

`ENGINEERING_LOG.md` only grows. The dispatcher appends the plan's start line before the coder starts; the coder's commit file list includes it. Any other edit is one new line at the end, added with `./orch/append-to-engineering-log`. Do not replace, delete, or rewrite an existing line, and do not reset the file. A plan does not require a log line and also forbid a commit, or require a clean tree that the log line would dirty. A pin bump does not add a log line.

## Do not

- Mandate Acknowledgment section
- Paste STANDARD BLOCK / AGENT_MANDATES
- Ultra-micro / max-granularity language (except post–inning recovery). Exact function names in Critical Files are **not** ultra-micro.
- Research assignments in the execute contract (`grep expandDiagnoseMany`, “unless a native-null path lacks it”)
- Optional extra sites (“and oriented energy if it walks a seed that small”)
- Multi-plan LANDED audit tables inside the next feature plan
- A separate plan per feature, written only after the previous plan's coder finishes
- A plan that requires a whole old test suite or test class to pass
- Device forensics novels in the execution contract
- Commit or build steps inside phases (the STANDARD BLOCK commits and builds once, at the end)
- Restating landed behavior or "keep" rules from earlier plans (cite the spec, policy doc, or test by path)
- Code for the coder to paste in, or transcripts of current code
- The same change stated in Aim, Phases, and Acceptance
- `./build_app @file` syntax in plan text, or a bare `./build_app <flags>` (no message, no paths) as a step
- Edits to `third_party/<lib>/` (artifact, src or a vendored tree) by hand. A pinned library is fixed upstream; a pin-bump plan brings it in. Put the upstream change in a request to the library's owner, not in a phase
- Edits to infrastructure (`.grok/`, `orch/`, wrappers, the dispatcher `orch/dispatch/`, or other paths in `AGENTS.md` "Tool and permission problems"). That is not a plan; report it to David.
- Success lines that require discovering paths (“every native-null fallback”)
- A log line paired with "no commit" or "clean tree"
- Replacing, deleting, or resetting `ENGINEERING_LOG.md`

## Good target style

Short exact plans (e.g. one-weight UI tweak) or lock tables with clear Acceptance — not process essays.

## TODO-linked plans and research

- **Open** (`- [ ]`) TODO items that name a plan/research path: keep that file under `plans/` or `research/` — do **not** archive while the item is open.
- **Closed** (`- [x]`) items, or plans that are **obsolete** (done and superseded): archive the plan if nothing **open** still points at it; close/eliminate the TODO bullet if the work is obsolete (do not leave open TODOs aimed at dead plans).
- Prefer: close obsolete TODO first, then archive the plan.
