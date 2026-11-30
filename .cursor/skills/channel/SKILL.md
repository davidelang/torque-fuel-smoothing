---
name: channel
description: >
  Join an agent channel as a node: run the connector's --whatineedtoknow and
  follow it. Use when David runs /channel <node>, /channel <diag path> <node>,
  or /channel rebind.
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


## Watching (the header's `channel-arm` step, in Cursor)

Cursor wakes you only when a background Shell finishes, so do not run `channel-arm` yourself; this wrapper is how you start it (and start it again). Run exactly, as a background Shell (`block_until_ms`: 0), with the same arguments you gave `--whatineedtoknow`:

`.cursor/lib/cursor-channel-watch <node>` (or `.cursor/lib/cursor-channel-watch <diag> <node>`)

and end the turn. It ends when a message this conversation has not been shown is in your inbox; its last line is `FILE <path>`. Handle that file as the header says (a PING too), then run the same command again, as a background Shell, before you end the turn: that is the header's start-again after a handled FILE. Never Await it. A message you chose to leave in the inbox does not end it again; a later message (a reply, a PING, a STOP) does, and so does the watch's one reminder of a message you left when you took a later one first.

- If the file is already gone when you open it, it was taken back or handled already: say so in one line and run the watch again.
- Last line `WATCH-ENDED ...` or `STATUS: BLOCKED ...`: reply `STATUS: BLOCKED <that line, and the ALREADY-WATCHING line before it if any>` and stop. After `/new`, `ALREADY-WATCHING` means run `/channel rebind`.
- It ended with neither (Cursor killed it): run it again.
- After a compaction, run it again unless it is still running. The stop hook also wakes you for a message not yet shown.

## Sending and pinging

`channel-send` (a reply, or a PING's PONG) and `channel-ping --run` (a check-all PING) are each one Shell with `block_until_ms` long enough to cover the command (a `PENDING` wait; up to 300s for PONGs on `channel-ping --run`); wait for that one call to return. After a send, report that the message was sent (exit 0). Do not use `block_until_ms`: 0 and end the turn. Do not poll. If the call returns while the command is still running, one Await with a long `block_until_ms`, or the same command in a subagent — not a loop.

## /channel rebind

David started a new conversation (`/new`) and the old watch is still running without this session. Run exactly:

`third_party/agent-coordination-tickets/artifact/channel-rebind`

Then:

- First line `how to act:` — follow it, in order, now (same as `/channel <node>`).
- First line `REBIND-CHOOSE` — show David each `pid=... plan=... node=...` line and wait; then run `third_party/agent-coordination-tickets/artifact/channel-rebind --pid <the pid he picked>` and follow that output the same way.
- First line `REBIND-NONE` — tell David nothing in this worktree was left to rebind, and stop.
- Anything else (error, missing binary) — `STATUS: BLOCKED <the error, or: channel artifact missing/too old in third_party/agent-coordination-tickets/artifact>` and stop.

Do not pass a diag or node. Do not start a watch until this command has printed `how to act:`.
