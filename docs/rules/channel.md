# Channel (file inbox between agents)

Use it only when David names the node (or the plan and node), or runs `/channel rebind`; never look for inbox or channel files on your own.

To join, David runs `/channel <node>` (or `/channel <diag path> <node>`). The skill runs, from the repo root:

`third_party/agent-coordination-tickets/artifact/channel-arm <node> --whatineedtoknow`

and you follow its output. It is the whole instruction set, the same for every agent tool: the watch, the send, the PING answer, never polling, and your duties on each arrow of the diag. How a watch is started for your tool, and the named blocking call for a send or `channel-ping --run`, is in the `/channel` skill (and `GROK.md` / `ANTIGRAVITY.md`), not a choice the header asks you to make. Run the header again after a compaction.

After `/new`, David runs `/channel rebind`. The skill runs `artifact/channel-rebind` (no path or node). One leftover watch: it kills it and prints the same header; follow that. Several: it prints `REBIND-CHOOSE` and you ask David which `pid` to take, then `channel-rebind --pid N`. None: tell him `REBIND-NONE`.

If it does not run, or its first line is not `how to act:` (except `REBIND-CHOOSE` / `REBIND-NONE` on rebind), reply `STATUS: BLOCKED <its error>` and stop. Never fetch, build, or check out the library for this; the binaries are the committed pin artifacts in `third_party/agent-coordination-tickets/artifact/`.

Reference for humans: the connector's `README.md` and `bin/README.md` in the pinned library (`channel-setup`, `-arm`, `-send`, `-ping`, `-status`, `-rebind`); events go to syslog tag `agent-channel`.
