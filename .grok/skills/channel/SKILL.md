---
name: channel
description: >
  Join an agent channel as a node: run the connector's --whatineedtoknow and
  follow it. Use when David runs /channel <node>, /channel <diag path> <node>,
  or /channel rebind.
when-to-use: "/channel <node> | /channel <diag path> <node> | /channel rebind"
---

# channel

From the repo root. Do not explore: do not search for binaries, inboxes, or other docs.

## /channel <node>

Run exactly:

`third_party/agent-coordination-tickets/artifact/channel-arm <node> --whatineedtoknow`

If David also named the plan (`/channel <diag> <node>`), run:

`third_party/agent-coordination-tickets/artifact/channel-arm <diag> <node> --whatineedtoknow`

Then do what its output says, in order, now; it is written for this agent tool and this node.

If the command does not run, prints an error, or its first line is not `how to act:`, reply only `STATUS: BLOCKED <the error, or: channel artifact missing/too old in third_party/agent-coordination-tickets/artifact>` and stop. Do not fetch, build, or work around it.


## Watching

Start the header's first step with the monitor tool, `persistent: true`, but run it as `./orch/channel-watch <the same channel-arm arguments>` in place of `third_party/agent-coordination-tickets/artifact/channel-arm`, with pattern `^FILE .*`. It keeps running after each `FILE` line (each one wakes you), so the header's restart after a FILE does not apply: do not start it again, and do not wait on it. Each wake's matched text is `FILE <path> :: <the message's header and body>`: act on that text. Read the file only when the text ends `...[cut]` or says `(unreadable)`.

## Sending and pinging

`channel-send` (a reply, or a PING's PONG) and `channel-ping --run` (a check-all PING) are each one foreground bash command; wait for that one call to exit. After a send, report that the message was sent (exit 0). Use a long timeout (up to 300000ms; default 120000ms is often too short on a one-in-flight arrow and for `channel-ping --run`, which waits up to 300s for PONGs). Do not poll `get_command_or_subagent_output`. If the command is still running at the foreground limit, one `get_command_or_subagent_output` with a long `timeout_ms` (clamped to 3600000ms) — not a loop, and do not end the turn to wait for a wakeup. If a later wakeup would be expensive, run that same blocking command in a subagent and wait once for the subagent.

## /channel rebind

David started a new conversation (`/new`) and the old watch is still running without this session. Run exactly:

`third_party/agent-coordination-tickets/artifact/channel-rebind`

Then:

- First line `how to act:` — follow it, in order, now (same as `/channel <node>`).
- First line `REBIND-CHOOSE` — show David each `pid=... plan=... node=...` line and wait; then run `third_party/agent-coordination-tickets/artifact/channel-rebind --pid <the pid he picked>` and follow that output the same way.
- First line `REBIND-NONE` — tell David nothing in this worktree was left to rebind, and stop.
- Anything else (error, missing binary) — `STATUS: BLOCKED <the error, or: channel artifact missing/too old in third_party/agent-coordination-tickets/artifact>` and stop.

Do not pass a diag or node. Do not start a watch until this command has printed `how to act:`.
