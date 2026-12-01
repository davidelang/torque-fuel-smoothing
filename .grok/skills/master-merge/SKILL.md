---
name: master-merge
description: >
  Review and merge a feature branch into master: local PR review, plan
  adherence, special-file merge (ENGINEERING_LOG, TODO, project-facts), post-merge
  gate, and build gate. Same process on every host. Use for review PR, merge branch,
  or /master-merge.
when-to-use: "review PR, merge branch, master merge, integrate branch, /master-merge"
disable-model-invocation: true
---

# master-merge

`$SANDBOX` is `project.config` `sandbox_dir`; unset or missing: stop and report it.

## Review
1. Read `$SANDBOX/PRs/PR-<branch>.md`. It holds the plans and the backup tag.
2. Check that `git log master..<branch>` is clean and has compiling commits. Compare `git diff master..<branch>` against the plans.
3. Reject anything the plan or the PR doc's approved **Deviations** list did not name: silent improvements, refactors, or "best practice" changes. Ask the branch's coder to revert them.
4. F-Droid recipe (only when `fdroid/*.yml` is tracked): `./android-build-info fdroid check <branch>`. A recipe naming a commit off the branch (a history rewrite replaced it) or a versionName that commit does not build is a non-blocking note, never a reason to refuse or block the merge: the next `./build_app --play` regenerates the recipe. Record the note in the merge report; the branch's coder may run `./orch/prepare-pr-rewrite --fdroid` (prepare-local-pr step e2) when that is cheap.
5. TODO.md: a stale or open TODO is never by itself a reason to refuse or block a merge. Review items the branch touched or made stale, and update them in the merge step (tick done with a note, reword, or remove). Only something that makes the merged result wrong blocks a merge; a fixable item is fixed in place rather than reported as a blocker.

## Merge
0. Stacked wrappers: `build_app`, `deploy` and similar wrappers (e.g. `ve-resolve-orch`) on master carry several independent layered fixes. Merge them hunk by hunk; never wholesale-restore one from a single SHA or take one side whole.
1. Run `python3 $SANDBOX/audit_merge.py <branch>` if it exists.
2. Run `./orch/install-merge-drivers.sh`, then `./orch/merge-branch-into-master.sh <branch>` from the master worktree. If either fails, stop: `STATUS: BLOCKED <command>: <error> (<path>)`. Never edit, copy, patch, or sed them, and never run a modified version.
3. `ENGINEERING_LOG.md`: the ve-englog driver appends the branch tail via `./orch/append-to-engineering-log`. Never take the branch file. The log is a normal file; do not mark it append-only.
4. `TODO.md` and `project-facts.md`: master's version stays (ve-special-ours). Then apply the branch delta with `./orch/todo-close` / `./orch/todo-append` and by editing facts by hand. Review TODO items the branch touched or made stale, and update them here: tick the item done with a note, reword it, or remove it (or a direct edit when closing is not the right change). A stale or open TODO is never by itself a reason to refuse or block a merge. Only something that makes the merged result wrong blocks a merge; a fixable item is fixed in place rather than reported as a blocker.
   **Before changing any Testing section (project-wide or `## Worktree:`) of `project-facts.md`, ask David and wait.**
5. Post-merge gate: `git diff --cached --name-only` must list the feature paths, not just `ENGINEERING_LOG.md`. Otherwise the merge FAILED; do not build.
6. Build gate: the project-facts.md Build path (Android: `./build_app --standard --test --unit-test @msg.txt files...`; never `--play`, which needs David at a terminal). If it has none, stop: `STATUS: BLOCKED no build/commit path in project-facts.md`.
7. Never set or move `works`. Tell David he can run `./remove_worktree.sh <branch>`. Fixes to merge scripts land on the orchestration checkout first and are then published.

End with the STATUS line.
