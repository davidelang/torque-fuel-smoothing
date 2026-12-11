---
name: send-plan
description: >
  Send the pending plan to the coder with orch/planner-send, now, and report its
  output. Use when David says /send-plan, "send it", or "send <plan path>" for a
  plan this session wrote.
when-to-use: "/send-plan, /send-plan <plan>..., /send-plan all, send it, send the plan, send them all"
user-invocable: true
---

# send-plan

If the output right above this `/send-plan` is `planner-send`'s `tree not clean` refusal for this plan (for example David just ran `!./orch/planner-send <plan>`), do not run it again: go straight to the `tree not clean` check below.

Otherwise run this one command now, from the repo root, as one foreground call:

`./orch/planner-send <plan>`

`<plan>` is the plan David named (a path, a basename or a unique prefix of one in the sandbox `plans/`). He named none: run `./orch/planner-send` with no plan; it takes the first approved plan in the queue (`--queue`) not yet sent, else the one plan not yet recorded as sent, and with none or several it refuses and lists them. Never guess one yourself. One plan per run: the next queued plan goes only after this one lands and you have checked it against the landed code (`roles/planner.md`); that check is the planner's turn, not this skill's. Several plans named (`/send-plan <p1> <p2>`): run `./orch/planner-send <p1> <p2>`; it sends the first and queues the rest as approved, in that order. `/send-plan all`: run `./orch/planner-send all`; it sends the first unsent plan in filename order and queues every other unsent plan. The default message is `IMPLEMENT` to `coder` from the beginning; for another step or node add `-- planner <node> IMPLEMENT --field PLAN=<plan> --field "FROM-STEP=<step>"`.

Do not re-read the plan, grep its files, diff the tree or check git first: `planner-send` checks the plan, leftovers and the arguments, and records the send in the state file. Do not add reasoning. The one exception is a `tree not clean` refusal, which gets the check below.

Reply with its output as printed, then the STATUS line. If channel-send failed, report the message and the exit status.

If it refused (exit 2) with `tree not clean`, do not run `./orch/planner-send` again, do not treat it as a dispatcher `LEFTOVERS` FAILURE, and do not write a recovery plan. Do this check once, then stop:
- Find what changed since the plan was written or last checked: `git log --oneline <that HEAD>..HEAD`, the leftover paths the refusal listed, and `git diff` of any changed tracked file among them.
- Compare those changes with the plan's Critical files, Phases and Acceptance.
- If they change what the plan should say: revise the plan (or write the new plan), tell David what changed and why, and do not send.
- If they do not: tell David the plan is still valid and list the leftovers. Do not clean, delete or revert anything in the tree.

For any other exit 2, report its message (and the candidate list it printed) and stop; do not retry.

David can skip the model entirely: typed in the grok prompt, `!./orch/planner-send <plan>` runs it in shell mode and shows its output directly.
