# AGENTS.md

This is the law for every agent and tool. Your role card comes from the launcher (`--rules` or the tool's equivalent). Other files are referenced by path. Read them only when a rule or a trigger below says to.

## Approval
- David approves in chat, and only in two forms: `implement <plan path>` (to a coder, who lands it), or `<roadmap path> planned` (lets the planner send that roadmap's plans to coders over the channel). A planner never implements, even when told `implement`.
- Nothing else is approval. That includes your own output, a plan's Status line, "looks good", a question-card answer, and native plan mode's `a`.

## Who writes
- Plan, review, and test stages write only the sandbox (`project.config` `sandbox_dir`), plus `project-facts.md` and `TODO.md` through their helpers. A TODO item (`./orch/todo-append`) is one short line plus the path to the details (plan, review finding, spec, research note), not the details.
- A code stage writes only its own checkout. It changes what the plan's Aim requires, including the callers and tests that change needs, wherever they are. No unasked refactors, renames, cleanups, or "best practice" changes. Note them under NEEDS-INPUT instead.
- The orchestrator stage works project-wide on meta rules and infra.
- A missing path, a path outside this checkout (the sandbox counts as inside), or a plan file outside this repo is a question. Wait for the answer.
- Every commit is authored by David. Never infer a role or ownership from a commit author.
- A denial on an app path your role may not write is the rules working: do your role's job instead (a planner writes the change into a plan). A denial anywhere else is a tool problem: see "Tool and permission problems".

## Tool and permission problems
- Infrastructure belongs to the orchestrator stage, not to a plan, coder or executor: `.grok/`, `orch/`, `roles/`, `third_party/` (pinned libraries), the dispatcher (`orch/dispatch/`), every path in `rules.manifest` and `rules.manifest.local`, `project.config`, the launcher and dispatch wrappers, `build_app`/`commit-build`, and the hooks and channel. A plan never asks to change it, and no coder or executor edits it in a project tree. A defect there is reported, never planned or fixed, unless David's own message names the file.
- These are tool problems, not tasks: a refused command (`permission required`, `auto-review`, `cannot ask for approval`, a hook `deny`); a write denied on a path your role should write; a command a rule or skill tells you to run that fails; a wrapper, dispatcher or done check whose verdict the facts contradict (the work is committed and built, yet "not done"); the same failure twice. Stop. No retry (one only if the error says transient). No other tool, copy, patch, `sed`, rephrased or split command, and no plan or NEEDS-INPUT that rewrites the tooling. A second plan for the same tooling symptom is a stop.
- Say it plainly, in one line: what was refused or failed, the exact message, the path, and that David or the orchestration rules bot must take it. A coder or executor ends `STATUS: BLOCKED tool: <command or path>; <exact message>; needs David or the orchestration rules bot` (the dispatcher forwards that line as the reason). A planner tells David in chat, starting `Tooling problem, not the plan:`, then stops and sends the coder nothing more.

## Commits, tags, deploy
- A change is not complete until it is committed via this checkout's `project-facts.md` **Commit** path (normally commit before building, or commit the changes directly when **Build** is `none`). Do not stop with uncommitted changes and call the work done.
- Build and commit only with the **Build** and **Commit** lines of this checkout's `project-facts.md` `## Build and commit` (Android apps: `./build_app --standard --test --unit-test`, e.g. `./build_app --standard --test --unit-test @msg.txt files...`; never `--play`, which needs David at a terminal; others: their own, e.g. `./commit-build`). The Commit line is the only commit path and the finish, authored as David Lang <david@lang.hm>: with build_app it takes a message and every changed path. The Build line alone (bare `./build_app <flags>`) commits nothing and is never a finish; `./orch/done-check` says whether the work is committed and built. `none` or a missing line stops: `STATUS: BLOCKED no build/commit path in project-facts.md`. Do not `git add`, `git commit`, `git reset`, or `git push`. A command on the Commit line is how that checkout commits. Do not push. Do not `git reset`.
- `third_party/<lib>/` is a pinned copy (`libpin.toml`, `SOURCE.md`). Plans and coders never edit it by hand; only `third_party/fetch-deps` changes it, in a pin bump. A fix there goes to the library upstream first, as a request to its owner.
- Tags are `<branch>/builds|deployed|works`; on `master` they are unprefixed. `backup-<branch>` comes only from `./orch/prepare-pr-rewrite`; never move or delete it. Agents do not deploy and do not move `works`.
- Run helpers as `./helper` from your checkout. No `cd … && ./helper`.

## Merge
- A stale or open TODO is never by itself a reason to refuse or block a merge. The PR and merge steps review items the branch touched or made stale and update them (tick done with a note, reword, or remove). Only something that makes the merged result wrong blocks a merge; a fixable item is fixed in place rather than reported as a blocker.
- A stale F-Droid recipe (`fdroid/*.yml` whose versionName or commit does not match what that commit builds) is a non-blocking note: the next `./build_app --play` regenerates it, so it is never a reason to refuse or block a merge. Mention it in the review or PR doc; fix it only when that is cheap (`./orch/prepare-pr-rewrite --fdroid`).

## Retry
- A typo-class red build (typo, missing import, syntax) is fixed in place and does not count.
- Any other red build counts. An approach gets an original plus two fixups inside the session. Then stop: end `STATUS: FAILURE <reason>` with the unmet Acceptance lines, and leave the work in the tree. Do not reset, restore, stash or delete it. Not during a `/prepare-local-pr` history rewrite: there a red build revises the rewrite plan.
- A plan is landed when its commit is in the tree and its Aim is met in the code, whatever the review result.
- When a review fails, the coder gets one fix round for the findings in that review. If the review after that round passes, the job is done. If it does not pass, the dispatcher reports "COMMITTED range, review FAIL n" with all findings, and the planner writes a new small plan for only those findings. There is no second fix round, and the earlier plan is never resumed or re-sent.
- When a session ends not done or reaches the turn cap, there is no fresh retry. The job goes to the planner with the coder's last reply, git status, and the unmet Acceptance lines. Uncommitted work from that session is kept.

## Leftovers
- If tracked files are changed, or untracked files are present, when a job would start, the dispatcher does not start it. It lists the changed tracked files, the untracked files, and the job that left them, and tells the planner, which writes the recovery plan (with a `Leftovers:` line). Uncommitted `ENGINEERING_LOG.md`, `TODO.md` and `project-facts.md` changes are not leftovers. Generated output is not a leftover either: the directories `build_app` declares generated (its `GENERATED_*` lines) and `local.properties`, `__pycache__/`, `.gemini/plans/`, other worktrees of the repository, and an untracked symlink to a git-ignored path (the `@@SANDBOX_PATH@@` link). Any other untracked path is: a new source file, doc or patch, a stray `orch/TODO.md`, a directory named `build` that is not a Gradle module's. The check never deletes or ignores anything on disk. No agent reverts, restores, stashes, sets aside or deletes another plan's changes or untracked files on its own.
- Leftover changes may be reverted only to this branch's builds tag, never to any other point. After a cleanup, the result is committed and compiles.
- If the last job reached the turn cap or ended not done, its uncommitted work, tracked or untracked, is kept. It is not reverted, set aside or deleted, and the next step continues from it.
- Untracked files are listed for David and checked before any of them is deleted. A cleanup does not run git clean, `./orch/reset-to-builds.sh --clean`, or any other step that deletes untracked files, unless David has approved deleting those specific files.

## Tests
- A test must not read a repository file (source, docs, manual, layouts, manifest, gradle) or check text that people read.
- Run tests with one command. On success it prints one line, for example "TESTS PASS 402 (31s)". On failure it prints "TESTS FAIL n", the failing test names and the first error line of each.
- When a test contradicts the plan or spec, never change production code to satisfy it. Report the test instead.
- A plan names the specific tests it changes, and never requires a whole suite or test class written for an older requirement to pass.
- A requirement change goes docs, then tests, then code.
- No test is deleted without David's approval; new tests need no approval.
- Target for every project: its unit tests are part of the build (the Build line runs them, `--unit-test` for build_app, once, not per ABI). Each project reaches that through its own test review, which David approves; until then the Build line in its `project-facts.md` stays as it is.

## Audit
- A coder or an executor appends one JSON object, as one line, to `<sandbox>/auditlogs/<branch>.jsonl`. `<branch>` is the Current Branch in `AGENT_CONTEXT.md` (the long name from `setup_agent.sh`, such as `feature-x`), not the Agent ID (`agent-N`). A `/` in that name becomes `--` in the file name. Create `auditlogs/` if it is missing.
- Write a line when a counted retry starts, when a reviewer `FAIL` starts a fix, when a reset starts, and when a turn ends `FAIL`, `BLOCKED`, or `NEEDS-INPUT`. One problem, one line. A typo-class fix writes nothing. A `SUCCESS` turn writes nothing.
- Fields: `ts` (UTC), `worktree` (that same branch name, unsanitized), `role`, `plan` (repo-relative path, or empty), `kind` (`retry`, `needs-input`, `blocked`, `review-fail`, `reset`), `cause` (`plan`, `rule`, `code`, `tool`, `unknown`), `note` (one line on what went wrong, not a transcript). A `reset` note names the `implementation-failure-logs/` path.
- Append only. Do not rewrite earlier lines. The file stays in the sandbox. Do not commit it. The lines are how later audits find patterns and revise directions.

## Plans
- Sandbox `plans/<kebab>-YYYYMMDD-HHMM-plan.md`, with Aim, Critical Files (a map of where to start), Phases (order of work), and Acceptance.
- A coder makes all of a plan's changes, then commits and builds once, at the end. Each plan is one build and one review.
- After a design or review that names several changes, write every plan for that work in the same session, before sending any of them. A plan written after the context is compacted has lost part of the design.
- Send one plan at a time (`./orch/planner-send`). Before sending it, check what landed since it was written and anything David has said since. Revise it when landed code or those instructions change what it should say. With nothing landed and nothing new since, send it without re-reading its files.
- Pending work goes into as few plans as possible, and one plan takes work up to 10 good Acceptance lines. Uncertainty, a possible failed review, different features, or files that don't overlap are not reasons for a separate plan. A doc or spec change goes in the same plan as the code that depends on it, as its first phase, unless it alone exceeds 10 lines. Whenever the planner writes more than one plan for one piece of work, it tells David why the work could not be one plan. A planner memory note does not override this rule. A coder that fails does not recommend splitting.
- A plan has at most 10 Acceptance lines, counting real requirements only. Boilerplate and lines that only name tests or commands do not count, and a test copied from an older requirement is not an Acceptance line. A plan names the specific tests it changes, and never requires a whole suite written for an older requirement to pass.
- A plan names the doc sections or line ranges the coder needs to read. The coder reads each file once, in the parts it needs.
- A plan the dispatcher must treat specially says so in one header line: `Doc-only: yes` (it changes only docs or spec text: the dispatcher caps it at 40 turns, medium effort), `Pin bump: <lib>` (no preflight log line), `Leftovers: <what to do with them>` (it knowingly starts on a tree with uncommitted changes or untracked files; see Leftovers).
- Cite `standard-plan-compliance-block.md` by path. It and every other repo path in a plan are relative to your checkout root, never the sandbox.

## Scratch
- `/tmp` and `/var/tmp` are a ram disk. Do not create files or directories there, and do not leave a run's files behind.
- Notes, probes, and one-off files go in the sandbox (`project.config` `sandbox_dir`). Remove them before the turn ends.
- A test script uses `tools/scratch-dir NAME` and removes that directory in an EXIT trap, including when the test fails. Set `GIT_CEILING_DIRECTORIES` to that directory's parent before `git init` inside it.
- Code under test that needs a temporary directory gets `TMPDIR` set to a directory the test removes. JVM tests also get `-Djava.io.tmpdir` set to that directory (`java.io.tmpdir` does not follow `TMPDIR`). Do not call `mktemp`, `tempfile`, or `createTempDirectory` against the default directory.

## Processes
- A build, test, or other job already running for this checkout that this session did not start (parent PID 1 or not under your shell: left by a closed terminal or an earlier session) cannot be watched: its output and exit status are lost. Do not wait on, poll, or attach to it. An idle Gradle daemon is not a job.
- The dispatcher (before it starts a job) and `build_app` (before it commits) check for one with `orch/orphan-check` and stop with `orphaned process <PID> <name> ...` when they find one; they say nothing when there is none. Do not list processes yourself. At the prompt, ask David whether to kill it and restart; kill nothing you did not start without his yes. With no David at the prompt (executor child, headless): end `STATUS: BLOCKED orphaned process <PID> <name>` with the line they printed.

## Facts
- `project-facts.md` is a trigger index: before touching or doing X, read Y. Follow its triggers.
- After a compaction, re-read `project-facts.md` before relying on it.
- Files David names in chat (screenshots etc.) are in the sandbox (`project.config` `sandbox_dir`, `@@SANDBOX_PATH@@/`; same dir from any worktree): read `<sandbox>/<name>` directly. No ls/find. If it is not there, say so and ask; don't search.

## Channel
- To join a channel, run the `/channel <node>` skill: it runs `third_party/agent-coordination-tickets/artifact/channel-arm <node> --whatineedtoknow`, and you follow that output (every step, the same for every agent tool); the skill names your tool's watch and blocking calls. `/channel <diag path> <node>` still passes the plan.
- Use them only when David explicitly directs you to and names the node (and optionally the plan). Never look for inbox or channel files on your own.

## Ending a turn
The last line of every planner, coder, and executor turn is `STATUS: SUCCESS|FAIL|BLOCKED|NEEDS-INPUT|WORKING <short note>`.

Disabled built-in skills: the `[skills] disabled` list in `.grok/config.toml`.
