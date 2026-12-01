---
name: prepare-local-pr
description: >
  Prepare a local multi-agent PR for this project (not GitHub). Pre-submit code
  review vs approved plan, history rewrite into a logical progression (original
  tip kept as tag backup-<branch>), generate_pr.sh to
  $sandbox_dir/PRs/. Use when asked to prepare PR, generate PR, cleanup
  history for merge, or /prepare-local-pr. Never use gh pr create, Graphite, or pr-babysit.
  Same skill on VehicleExpenses and first-party library hosts.
when-to-use: "prepare PR, generate PR, cleanup history, local PR, /prepare-local-pr"
---

# prepare-local-pr (Grok, Coder)

Read `docs/rules/prepare-local-pr.md` and follow it exactly; it is the whole procedure. Helpers: `./orch/prepare-pr-rewrite`, the project-facts.md Build and Commit path, `./generate_pr.sh`, `./orch/append-to-engineering-log`.

- F-Droid recipe (`fdroid/*.yml`): the rewrite replaces the commit it names. `./orch/prepare-pr-rewrite --fdroid` (step e2) points it at the rewritten commit and commits that; a recipe that is stale or points off the branch is a non-blocking note (the next `./build_app --play` regenerates it), never a reason to call the branch unmergeable.
- TODO.md: review items the branch touched or made stale and update them (tick done with a note, reword, or remove). A stale or open TODO is never by itself a reason to refuse or block a merge. Only something that makes the merged result wrong blocks a merge; a fixable item is fixed in place rather than reported as a blocker.
- Master launcher: `./run-grok-master`.
- Permissions (`.grok/config.toml`): the helpers are allowed; `git add`, `git commit`, `git reset`, `git tag`, `git rebase`, `git push` are denied. Use the helpers, never raw git writes.
