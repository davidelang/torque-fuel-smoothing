# Antigravity

Law: `AGENTS.md`. `GEMINI.md` is a symlink to it, and every Antigravity model loads it. Role: your launcher prompt (`roles/<role>.md`).

Tool names: `run_shell_command` is the shell. `write_to_file` writes a file. `replace_file_content` and `multi_replace_file_content` edit. `invoke_subagent` spawns a subagent.

Channel: every wait in the `--whatineedtoknow` header is one call that you wait for: `channel-send` (a reply, or a PING's PONG) and `channel-ping --run` (a check-all PING, up to 300s for PONGs). Run it with `run_shell_command` (`Blocking`: true, `IsDaemon`: false) and wait for that one call to exit; for a send, then report that the message was sent (exit 0). Do not poll, and do not set a short `WaitMsBeforeAsync` that backgrounds the command so you can end the turn. If the wait may be longer than that call will block (a one-in-flight `PENDING`, or `channel-ping --run`), run the same command in a subagent (`invoke_subagent`) and wait once for the subagent.
