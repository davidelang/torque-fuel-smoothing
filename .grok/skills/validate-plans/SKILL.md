---
name: validate-plans
description: >
  Compare each sandbox plan's Aim to the code. Intent in the code means the
  plan is completed: archive it to historical-plans whatever Status says.
  Intent absent and the plan will not be implemented: archive it to
  historical-plans/not-implemented. Live work stays in plans/. Use when the
  user says validate-plans, /validate-plans, archive validated plans, or
  check whether my plans were implemented.
when-to-use: "validate-plans, /validate-plans, archive validated plans, did my plans land, plan intent review"
user-invocable: true
---

# validate-plans

Review sandbox plans still in `$SANDBOX/plans/` for this repo.
Planning-only (sandbox writes). Do **not** implement app source. Do **not** spawn.

Law: `AGENTS.md`. Role: `roles/planner.md`.

## Roles

- **Planner** and **orchestrator:** may run this skill.
- **Coder** and **master:** **refuse** unless the human explicitly says to run
  `/validate-plans` anyway.

## Identity

Plans in this checkout’s sandbox are in scope. `Host:` and `Worktree:` stamps are not a filter. A `Repo:` line that is not this repo’s `git remote get-url origin` is listed in chat and skipped.

Ignore `$SANDBOX/historical-plans/`, including `not-implemented/`.
Ignore basenames listed in `$SANDBOX/validate-plans-ignore/`. One basename per line. Do not stamp a skip onto the plan file.

## State first

Read the planner's state file for the topic (`$SANDBOX/planner-state/<topic>.md`, `roles/planner.md`) first, then run `./orch/plans-scope` once: every plan with Status, IGNORED / REPO-MISMATCH flags, and the commits since the plan that touch its named files. Judge intent from that; do not gather it by hand.

## No cap

Process every matching file still in `plans/`.

## Intent first

David runs this, usually in the planner session that wrote the plans. Use that session's memory of what David asked for and why, not only the plan text. Ask: does the result do what David meant? A plan can be followed to the letter and still miss the intent. Report any mismatch in chat as `INTENT-GAP: <what David wanted> vs <what landed>`. The coder and reviewer check code against the plan; this skill checks it against intent.

## Completion

Compare the plan's **Aim** (intent) to the current code. The Critical Files table is a map of where to look. It is not the pass condition. The Status line is not the completion test.

1. Intent is in the code → the plan is completed. Stamp `Validated: YYYY-MM-DD Worktree=…` and `mv` to `$SANDBOX/historical-plans/`. Do this when Status says `DRAFT`, `APPROVED`, `BLOCKED`, `CODE LANDED`, or nothing. Implemented intent wins over a will-not-implement status.
1a. A plan whose commit is in the tree and whose Aim is met is landed, whatever its review said (`AGENTS.md` Retry).
2. Intent is missing or only partly in the current code. Before a gap plan or a pending report, check whether a later plan's implementation changed that code after this plan was implemented. Read later plans still in `$SANDBOX/plans/` and the git history of the code the Aim names. Do not read `$SANDBOX/historical-plans/`. That git history is only for this later-plan check. It is not the completion test in step 1.
   - A later change accounts for the difference → this is not a gap and it is not still-pending work. Do not write a gap plan that would undo the later plan. Stamp `Validated: YYYY-MM-DD Worktree=…` and `mv` to `$SANDBOX/historical-plans/`. Name the later plan or commit in chat.
   - You cannot tell "never implemented" from "implemented, then changed" → report that. Do not write a gap plan.
3. Intent is not in the code, no later plan explains that, and the Status line or a header sentence says this plan will not be implemented → stamp `Validated: YYYY-MM-DD Worktree=… not-implemented` and `mv` to `$SANDBOX/historical-plans/not-implemented/` (`mkdir -p` on first use). Do not ask. Status words: `SUPERSEDED`, `CANCELED`, `CANCELLED`, `ABANDONED`, `WITHDRAWN`, `REJECTED`, `OBSOLETE`, `DROPPED`. A body mention of obsolete docs does not use this step.
4. Intent is only partly in the code, and no later plan explains the missing part → report the gap and write a new DRAFT gap plan in this sandbox. One plan for the whole delta (`AGENTS.md` Plans: up to 10 good Acceptance lines; how badly the land went is not a reason for more plans). The gap plan must not undo a later plan. Leave the source in `plans/` until the human accepts the gap plan or says archive anyway.
5. Intent is absent, no later plan explains that, and the plan is still live (`DRAFT`, `APPROVED`, `BLOCKED — needs replan`, or no will-not-implement status) → report **pending**. Leave the file.

Do **not** move plans to `historical-plans/` at CODE LANDED time. This skill archives after the intent-vs-code check.

## Forbidden

- App / tracked non-sandbox edits
- Guessing another Host or Worktree
- Treating recaps, compact summaries, build logs, `ENGINEERING_LOG.md`, or a `builds` tag as the completion test
- Treating the Status line as the completion test
- `resume_from` of execute children

## Output (chat)

Pending list; implemented archive list (`historical-plans/`); not-implemented archive list (`historical-plans/not-implemented/`); ignore-list additions; gap plan path(s).

End with the STATUS line.
