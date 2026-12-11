# Dispatcher wrappers

`run-script-grok-coder`, `run-script-grok-reviewer` and `run-script-grok-tester` replace a long-lived coder session with canon's headless dispatcher (`orch/dispatch/dispatch`; `orch/dispatch/dispatch --help` is its reference). It is policy built on the pinned channel's modes (`channel-claim`, `-claimed`, `-parse`, `-allow`, `-wait`, `-drop`, `-answer-ping`, and `channel-send --field`/`--fields`); the tickets pin carries no dispatcher since dc9459e. Its end-to-end test is `tests/dispatch/test-dispatch` (real processes, channel, git, launch hook, Landlock and done check; only the agent is scripted). The dispatcher serves one channel node and starts **one fresh agent per job**. The wrappers add only what is local to this project: which plan file, which user, which Landlock profile, which Grok config home.

| Wrapper | Dispatcher role | Landlock profile | roles.config row |
|--|--|--|--|
| `run-script-grok-coder` | executor | `executor_landlock`, else `coder` | `executor` |
| `run-script-grok-reviewer` | reviewer (read-only) | `reviewer_landlock`, else `planner` | `reviewer` |
| `run-script-grok-tester` | tester (report-only) | `tester_landlock`, else `coder` | `tester` |

`run-script-composer-coder`, `-reviewer` and `-tester` are the same three wrappers on Cursor's Composer 2.5 (`WRAPPER_BACKEND=composer`): the grok-build backend and `grok_bin_default`, plus `-m 'composer-2.5[fast=false]'`, overridden by `COMPOSER_CODER_MODEL` / `COMPOSER_REVIEWER_MODEL` / `COMPOSER_TESTER_MODEL`. `[fast=false]` is the standard tier: a plain `composer-2.5` gets the model's default variant, `fast=true`, which uses more quota (models_cache; checked live with grok 2.0.13 on 2026-12-11). Composer has a fixed 200k context and no effort levels: the `roles.config` effort the hook adds is ignored by grok with one warning line in `agent.err` (`Composer 2.5 has no effort levels; ignoring --effort/--reasoning-effort medium`), and the `roles.config` `context=` row still applies to grok-4.7 only.

**Antigravity (argv checked live once, 2026-11-21: agy accepts the command line; a full job not yet run).** `run-script-antigravity-coder`, `-reviewer` and `-tester` are the same wrappers (same roles, Landlock, user switch, options) with `-b antigravity` and `-m <model>`. The model is a default in each wrapper, `Gemini 4 Carbon (High)`: a display name from `agy models`, the most capable model in agy's "Gemini Models" quota group (`agy usage` lists the groups; the Claude and GPT models have their own), checked live 2026-12-11 to charge the Gemini group. The old `Gemini 3.8 Flash (High)` is no longer listed, and agy silently uses its default model for a name it does not know. The interactive `run-antigravity-*` use the same model unless `ANTIGRAVITY_<ROLE>_MODEL`, `roles.config antigravity_model=` or `ANTIGRAVITY_REASONING_EFFORT` says otherwise. The wrappers' model is overridden by `ANTIGRAVITY_CODER_MODEL` / `ANTIGRAVITY_REVIEWER_MODEL` / `ANTIGRAVITY_TESTER_MODEL`. The dispatcher runs `agy --dangerously-skip-permissions --output-format json [--effort E] [--model M] --print="<role card>\n\n<prompt>"` (the reply is the JSON's `.response`) (agy has no rules flag); `--print` takes a value, so the backend attaches the prompt with `=` and puts it last; all other flags are before it. The hook replaces `agy` with project.config `antigravity_bin` and inserts after the program name `--add-dir <sandbox_dir>`. agy model names carry the effort (`... (Low)`, `(High)`) and agy refuses `--effort` beside `--model`, so with a model (the wrappers always give one) no `--effort` is passed, and `--retry-effort` does not change an agy retry; without a model the hook passes the role's `roles.config` effort mapped to low|medium|high|max (`xhigh` -> `max`). agy has no turn cap (`-T` timeout still applies), no cost report and no context-window setting; it loads `AGENTS.md` as `GEMINI.md` itself. agy keeps its file secret store in `~/.config/antigravity`; `orch/agent-landlock` makes that directory (0700, as the agent's user, before Landlock) when the program is `agy`, and grants it, so a first run as `coder_user` no longer fails with `mkdir /home/ai-coder/.config/antigravity: permission denied`.

**One user, Landlock per role.** Every role runs as project.config `coder_user`. Each wrapper switches to it once, at start, with run-grok-coder's own mechanism: it sources `.grok/lib/grok-launch-common.sh` as the coder role and starts itself again through its `start_role_process` + `sudo -u <coder_user> -- env ... bash -c "$(role_exec_bash 002)"` line. The dispatcher and every agent it starts then run as that user, so there is at most one sudo password prompt per script start (none with NOPASSWD or a cached sudo timestamp) and no sudo per job. Roles are kept apart only by Landlock: `coder` for the executor and tester (builds write build directories), `planner` for the reviewer, including the blocking review the executor runs inside each job. The `*_landlock` keys are optional. `-U/--as-me` skips the switch (tests). Inboxes, logs, `costs.tsv` and job directories must be writable by `coder_user`: keep the sandbox's `connect/` tree group `ai-sandbox`, setgid, group-writable (2775), as `channel-setup` makes it.

## Usage report (stderr)

After every agent session the dispatcher writes one line to stderr (never stdout, which is unchanged), read from the agent's own result file (`agent.out`) with no network call and no quota:

```
2026-12-11 16:10:00 USAGE executor model=composer-2.5 calls=14 turns=14 in=78147 cached=350592 out=12703 reasoning=10883 total=441442 time=183s
2026-12-11 16:10:00 USAGE reviewer conversation=84ae... status=SUCCESS turns=1 in=9166 cached=0 out=24 reasoning=22 total=9190 time=3s
```

grok and composer (`--output-format json`): `modelUsage` (model, `modelCalls`), `num_turns`, `usage` (`input_tokens`, `cache_read_input_tokens`, `output_tokens`, `reasoning_tokens`, `total_tokens`) and `duration_ms`. agy (`--output-format json`): `conversation_id`, `status`, `num_turns`, `usage` (`input_tokens`, `cache_read_tokens`, `output_tokens`, `thinking_tokens`, `total_tokens`) and `duration_seconds`; agy reports no model-call count. The line is also kept as the session's `usage.txt`; a session whose output has no usage (it never started, or was killed) gets `USAGE <role> none: ...`. When the dispatcher exits (including a Ctrl-C of the wrapper), it writes `USAGE TOTAL sessions=N in=... cached=... out=... total=...` over every session it started. Account-wide quota is not queried (`grok usage` / `agy usage` need the network; run them yourself when wanted).

## Running

```sh
./run-script-grok-coder 2>&1 | tee "$T/coder.log"            # asks before using <sandbox_dir>/connect/<branch>/config.diag
./run-script-grok-coder -y                                    # use it without asking
./run-script-grok-coder -d sandbox/connect/feature-x/config.diag -1   # oldest message only
./run-script-grok-coder -d DIAG -p sandbox/plans/x-plan.md     # one plan, no channel
./run-script-grok-reviewer -d DIAG -p PLAN -R A..B             # one review, no channel
./run-script-grok-coder -d DIAG -n                             # dry run: settings and agent command lines
./run-script-grok-coder -y -k                                 # after a closed terminal: redo what the cut-off run left claimed
```

**Restarting after a closed terminal (`-k/--redo-claimed`).** A message stays in `<inbox>/claimed/` until its reply is sent, so a wrapper whose terminal was closed (or that was killed) mid-job leaves it there. A plain restart only lists it (`... not redone (pass -k/--redo-claimed to redo them)`) and goes on with new messages. Restarted with `-k`, the dispatcher redoes each claimed message, oldest first, as soon as the watch is READY (no other wrapper serves the node) and before new messages: a reviewer or tester reviews again and replies with the request's `REF`; the coder runs one session told to finish the plan, and its reviews cover everything since the HEAD the cut-off job recorded, so the partial commits are reviewed too. With no record of the cut-off job the coder replies BLOCKED instead of guessing. `-k` is for watch mode only (not with `-p` or `-1`). It is the same for every `run-script-grok-*`, `run-script-composer-*` and `run-script-antigravity-*`. Details: the pinned `docs/dispatch.md`, Restart.

Options are GNU `getopt` (short and long). The wrapper's own: `-d/--diag`, `-y/--yes`, `-U/--as-me` (stay the current user: no switch to `coder_user`, no sudo; for tests), `-h/--help`. Every dispatcher option passes through (`-t/--max-turns`, `-N/--node`, `--review-timeout`, `-v`, ...); `-h` prints both. The wrapper adds `-N <role node> -l orch/dispatch-launch-hook -c <pin>/artifact/channel -C <worktree>` and, for the coder, `--retry-effort <roles.config> --failure-log-dir <sandbox>/implementation-failure-logs` (see Where things are set); giving one again overrides it.

**The coder's done check.** A job is done when `./orch/done-check` says so: no tracked change is left uncommitted, and this branch's builds tag (`./orch/get-builds-tag.sh --name`: `builds` on master, `<branch>/builds` elsewhere) is on HEAD, or only NO BUILD commits follow it (build_app committed docs or rules without running Gradle and left the tag on the last build). A checkout without `build_app` or `commit-build` has no builds tag; a clean tree is enough there. The dispatcher runs `<worktree>/orch/done-check` itself (from the worktree, with `DISPATCH_JOB_BASE` set to the job's base commit) after every executor session that replied `STATUS: SUCCESS` and added a commit, so the branch is read per job. Exit 1 is not done (line 1 is the reason; the job goes to the planner, no retry); any other exit is an error and the job ends BLOCKED with the check's message. It refuses to start the executor role without an executable `orch/done-check`. There is no `--done-tag` or `--done-cmd`.

**Plan file.** Without `-d`, the wrapper offers the standard plan of the channel tools, `<sandbox_dir>/connect/<git-branch>/config.diag`, where `<sandbox_dir>` is project.config `sandbox_dir` resolved the way `grok-launch-common.sh` does (relative to the worktree, or absolute). On a terminal it asks `Use ...? [y/N]` (before the user switch; the re-run gets the answer as `-d`); `-y` accepts without asking; with no terminal and no `-y` it exits 2. The dispatcher itself never prompts. With `-n` the wrapper prints the switch command it would run and does the dry run as the current user.

## The launch hook

`orch/dispatch-launch-hook` implements the dispatcher's hook contract

```
dispatch-launch-hook --role ROLE --access read-write|read-only --job-dir DIR --worktree DIR -- AGENT-ARGV...
```

It runs as the user it is called as (already `coder_user`; no sudo). It maps ROLE to the Landlock profile above, replaces the program name (`grok`, `agy`) with `grok_bin_default` / `antigravity_bin` (it refuses `cursor-agent`: Cursor support was removed), adds `--model` and `--reasoning-effort` from the role's `roles.config` row when the dispatcher passed none (this also covers the reviews an executor runs) and, for `grok`, `--no-plan` plus `GROK_DISABLE_AUTOUPDATER=1`, `GROK_CURSOR_HOOKS_ENABLED=0` and `GROK_CURSOR_SKILLS_ENABLED=0`; for `agy` it inserts `--add-dir <sandbox>` and the mapped `--effort` instead, and, in the worktree with umask 002, execs

```
env GIT_HOME=... ROLE_KEY=PROFILE DISPATCH_ROLE=... DISPATCH_ACCESS=... [GROK_HOME=...] \
  orch/agent-landlock --role PROFILE --worktree WT -- AGENT-ARGV...
```

Its notes go to stderr (the dispatcher keeps them in the run's `agent.err`); stdout is the agent's.

## Context window

`roles.config` `context=` is applied for headless runs. `256k` is Grok's default and needs nothing. For any other value (`500k`) the hook runs `orch/grok-context-home` (as the current user, i.e. `coder_user`), which makes or refreshes

```
<sandbox_dir>/grok-home/<user>/ctx-500000/
  config.toml        the user's ~/.grok/config.toml plus  [model."grok-4.7"] context_window = 500000
  everything else    symlinks to ~/.grok/... (sign-in, sessions, settings stay there)
```

and starts grok with `GROK_HOME` set to it. This is the only route that works headless: grok has no CLI flag, `/context-window` is just prompt text in `--single` mode, and the `GROK_CONFIG` overlay ignores `context_window`. It was verified with grok 1.0.92 (the session recorded `contextWindowTokens: 500000`; one without it recorded 256000). Sessions still land in the user's `~/.grok/sessions`.

To give the executor 500K, change its row: `executor ... context=500k`.

## Where things are set

No file holds a path or a setting for the dispatcher. Everything is found at run time from the worktree the wrapper lives in, the way the standard diag is:

- **Run parameters** are the wrapper's options to the dispatcher: `-N coder|reviewer|tester`, `-C <worktree>`, the hook and channel from this worktree and its pin; for the coder `--retry-effort` from the `roles.config` `executor` row (ignored now: no retry session), `--failure-log-dir <sandbox>/implementation-failure-logs` (sandbox from `project.config`). Turn caps, timeouts and the review wait are the dispatcher's defaults (200 executor, 40 for a `Doc-only: yes` plan, 80 reviewer and tester; no timeout; 3600 s); give `-t`, `-T`, `--review-timeout` to change one run.
- **Rules for the agent** come the way `run-grok-*` gets them: grok loads `AGENTS.md` from the worktree root it runs in, and the role card `roles/<role>.md` at that root goes in as `--rules` (`run-grok-coder`: `roles/coder.md`; the dispatcher: `roles/executor.md`, `roles/reviewer.md` also for an in-process review, `roles/tester.md`). Nothing passes a card path.
- **Messages** are the diag's: nodes, a `verb coder reviewer REVIEW` line (the coder then sends its reviews there and waits), and the reply verbs `COMPLETE`, `FAILURE`, `BLOCKED`, `STOPPED` (coder to planner) and `REVIEW-PASS`, `REVIEW-FAIL`, `REVIEW-ERROR` (reviewer to coder), each with a message block.

Every message goes through the pinned channel's modes; the dispatcher never parses the diag or writes an inbox itself. The canon diag is `orch/diag/config.diag.template`; `orch/refresh-diag` regenerates a project's `config.diag` from it (dry run by default; David runs `--apply`).

## Not covered here

- `sudo -u <coder_user>` must work for the person running the wrappers (as it does for `run-grok-coder`); it may ask for a password once per start.
- `coder_user` must have signed in to grok once, so `~/.grok` exists for the config home.

## Reviews and retries

The coder's dispatcher sends each blocking review straight to the reviewer node (the diag's `coder >-> reviewer` arrow and REVIEW / REVIEW-PASS / REVIEW-FAIL / REVIEW-ERROR verbs carrying `REF` and `ROUND`) and waits for the verdict itself, so reviews never wake the planner. Each job gets at most 2 reviews: after a FAIL one fresh coder session fixes from the full review (`review-1.md`), then the range is reviewed again. A second FAIL sends FAILURE `COMMITTED <range>, review FAIL n` with all findings and `review-history.md` (its `REVIEW-HISTORY:` field, copied to `<sandbox>/implementation-failure-logs`) to the planner, which writes a new plan for only those findings; the plan is never resumed or re-sent. A session that ends not done or hits the turn cap is not retried: FAILURE to the planner with its last reply and `git status`; its uncommitted work stays (`--retry-effort` is accepted and ignored). Each review prompt carries the dispatcher's build result (`orch/done-check` line 1, which covers the tests the Build line runs) and the Build line; the reviewer runs no builds or tests.

**Job start, without a model.** Before the first session of a job the dispatcher refuses to start when the tree has changed tracked files or untracked files (`ENGINEERING_LOG.md`, `TODO.md`, `project-facts.md` excepted) unless the plan has a `Leftovers:` line: FAILURE `LEFTOVERS ...` with both lists and the last job, for the planner's recovery plan; nothing is reverted or deleted. It then runs `orch/exec-preflight PLAN` (a failure is BLOCKED, not started), appends the start line to `ENGINEERING_LOG.md` (not for a `Pin bump:` plan or a `-k` redo), and adds `PREFLIGHT OK` and the project-facts Build/Commit/Testing lines to the prompt. A plan with `Doc-only: yes` runs at 40 turns, effort medium, unless `-t`/`-e` were given. The dispatcher never resets the tree, and `roles/executor.md` forbids resets past this branch's builds tag; build slips (the 3-strikes rule in `AGENTS.md`) stay inside the coder's own session. BLOCKED is only for something outside the code that prevents progress (permissions, contradictory instructions, missing access, a done check that errs, an agent that never started); a BLOCKED or FAILURE reason never prescribes the next step. When the agent's stderr (`agent.err`) has a tool refusal (a `permission required`, `cannot ask for approval` or `auto-review` line), the first one is added to the reason as `tool refusal: <line>`. Each agent gets only a one-line job prompt (`Your role card is loaded. Read the plan and standard-plan-compliance-block.md, and in AGENTS.md only the sections ... Implement PLAN.`, `... Fix the issues in REVIEW-FILE ...`, `... Review A..B against PLAN.`; `common.sh` `say_prompt` names the AGENTS.md sections per role, since AGENTS.md is not otherwise in a headless session); every other rule it follows is in its `roles/<role>.md`, passed as its rules. A review prompt also gets the build result, the sandbox path, the diff stat and the changed files. Before a job starts, `orch/orphan-check` blocks it when a build is already running in the worktree. The role (diag node and dispatcher role) is fixed by each wrapper, as `run-grok-coder` fixes `ROLE_KEY`; the dispatcher keeps the per-role defaults (access, turn caps) in its own code, with no settings file. Details: `orch/dispatch/dispatch --help`. Per-job logs stay where they were: `<diag dir>/dispatch/<node>/<date>-<action>/` (`message.txt`, `job.txt`, `rN-executor/{prompt.txt,argv.txt,agent.out,agent.err,result.txt,done-check.out,done-check.err}`, `review-N.md`, `review-history.md`, `reply.txt`) and `costs.tsv`.

**Paths across the user switch.** project.config values written with `$HOME` (`grok_bin_default`, `antigravity_bin`, ...) mean the invoking user's home, as for `run-grok-*` / `run-antigravity-*`, which expand them before their sudo. The wrapper exports `DISPATCH_INVOKER_HOME` (its own `$HOME`) before switching, passes it through the `sudo -u` env, and `dc_cfg` (wrapper and hook) expands `$HOME` / `~` with it, so as coder_user the hook still runs `/home/<invoker>/git/...`. The wrapper also checks, as the invoker, that its backend's program is executable before switching.

**Launch refusals.** Every refusal of `orch/dispatch-launch-hook` happens before the agent starts (missing program, Landlock not usable: it test-runs `agent-landlock ... true` first) and exits 127 with the reason on stderr; the dispatcher then replies BLOCKED with that reason and does not retry.

