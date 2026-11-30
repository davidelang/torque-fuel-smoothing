# Grok

Law: `AGENTS.md`. Role: the launcher passes `roles/<role>.md` with `--rules`.

Channel, Grok's calls for the `--whatineedtoknow` header: start `channel-arm` (its first step) with the monitor tool, `persistent: true`; it keeps running after each `FILE` line (each one wakes you), so the header's restart after a FILE does not apply: do not start it again, and do not wait on it.

Every other wait in the header is one call that you wait for: `channel-send` (a reply, or a PING's PONG) and `channel-ping --run` (a check-all PING). Run it as a foreground bash command and wait for that one call to exit; for a send, then report that the message was sent (exit 0). The default bash timeout is 120000ms and the max is 300000ms; use the max for `channel-ping --run` (it waits up to 300s for PONGs) and on a one-in-flight arrow, where `channel-send` itself may wait (`PENDING`). Do not poll `get_command_or_subagent_output`. If the command is still running at the foreground limit, you get a task id: make one `get_command_or_subagent_output` call with a long `timeout_ms` (clamped to 3600000ms) and wait for it to finish — not a loop, and do not end the turn to wait for a wakeup. If a later wakeup would be expensive, run that same blocking command in a subagent and wait once for the subagent.
