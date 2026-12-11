---
name: channel
description: >
  Join an agent channel as a node: start ./orch/channel-watch in the
  background. Use when David runs /channel <node>, /channel <diag path> <node>,
  or /channel rebind.
when-to-use: "/channel <node> | /channel <diag path> <node> | /channel rebind"
---

# channel

From the repo root. Do not explore: do not search for binaries, inboxes, or other docs.

## /channel <node>, /channel <diag> <node>

One procedure, from the repo root, in two steps.

- `<role>` is the node name David gave (`planner`).
- `<diag>` is the diag path David gave (`/channel <diag> <role>`; written `diag=<path>` it is the same path). If he gave none (`/channel <role>`), it is this branch's `sandbox/connect/<branch>/config.diag`.

**Step 1: learn the channel, only when needed.** If this is a new diag file for you, or your context was compacted, so that you do not have this channel's peers and message types in context, run this once in the foreground and read its output: who you can talk to (duties) and which message types to use.

`third_party/agent-coordination-tickets/artifact/channel-arm <diag> <role> --whatineedtoknow`

Pass the bare `<diag>` path: `channel-arm` rejects `diag=<path>`. It only prints; it does not arm or watch. Ignore its line `1. Run: channel-arm <role>`: step 2 replaces it. If it fails, prints an error, or its first line is not `how to act:`, reply `STATUS: BLOCKED <the error, or: channel artifact missing/too old in third_party/agent-coordination-tickets/artifact>` and stop. When you are re-arming the same diag and still have that information in context, skip step 1.

**Step 2: start the watch.** Start this command with the Shell tool as one background command, `block_until_ms: 0`, with `notify_on_output` set to `pattern: "^FILE "` and `reason: "planner inbox"`:

`./orch/channel-watch <diag> <role>`

If David gave no diag, `./orch/channel-watch <role>` is enough. Never pass `--whatineedtoknow` to `./orch/channel-watch`: it refuses it (exit 2). Do not run `channel-arm` to watch, do not read the background command's output file afterwards, and do not start a second watch. `./orch/channel-watch` arms the node itself, and when an earlier watch of this node is still running it stops that one and takes over, so joining and re-arming are the same command. A bad diag, role or inbox makes it exit at once with the error; the background command's exit notification shows it: reply `STATUS: BLOCKED <that error>` and stop. Do not load the `long-running-background-tasks` skill for this.

Then reply `channel <role>: watching` and the STATUS line, and stop.

Joining or re-arming is exempt from the planner state file and from memory files: do not read or update `<sandbox>/planner-state/`, and do not read memory notes, for this turn.

The watch keeps running after each `FILE` line, and each one wakes you; do not start it again and do not wait on it. Each wake's matched text is `FILE <path> :: <the message's header and body>`: act on that text. Read the file only when the text ends `...[cut]` or says `(unreadable)`. If such a wake comes after a compaction that blurred the channel's peers and message types, run step 1 once (foreground) before acting on it; the watch itself keeps running.

## Sending and pinging

`channel-send` (a reply, or a PING's PONG) and `channel-ping --run` (a check-all PING) are each one foreground bash command; wait for that one call to exit. After a send, report that the message was sent (exit 0). Use a long timeout (up to 300000ms; default 120000ms is often too short on a one-in-flight arrow and for `channel-ping --run`, which waits up to 300s for PONGs). Do not poll `get_command_or_subagent_output`. If the command is still running at the foreground limit, one `get_command_or_subagent_output` with a long `timeout_ms` (clamped to 3600000ms) — not a loop, and do not end the turn to wait for a wakeup. If a later wakeup would be expensive, run that same blocking command in a subagent and wait once for the subagent.

## /channel rebind

David started a new conversation (`/new`) and the old watch is still running without this session. Run exactly:

`third_party/agent-coordination-tickets/artifact/channel-rebind`

Then:

- First line `how to act:` — the old watch is stopped. Its step `1. Run: channel-arm <role>` does not apply: this output already lists the channel's peers and message types, so skip step 1 above and do step 2: start `./orch/channel-watch <diag> <role>` exactly as there (the `<diag>` and `<role>` of the rebound watch, `plan=` and `node=` in its `pid=... plan=... node=...` line when shown), and stop.
- First line `REBIND-CHOOSE` — show David each `pid=... plan=... node=...` line and wait; then run `third_party/agent-coordination-tickets/artifact/channel-rebind --pid <the pid he picked>` and treat that output the same way.
- First line `REBIND-NONE` — tell David nothing in this worktree was left to rebind, and stop.
- Anything else (error, missing binary) — `STATUS: BLOCKED <the error, or: channel artifact missing/too old in third_party/agent-coordination-tickets/artifact>` and stop.

Do not pass a diag or node to `channel-rebind`. Do not start a watch until it has printed `how to act:`. The `/channel` exemptions (planner state file, memory files) apply to this turn too.
