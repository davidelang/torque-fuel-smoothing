# shellcheck shell=bash
# Backend: Grok Build headless. Flags checked against grok 2.0.7 --help
# (unified-alpha); run live with grok 1.0.92. --no-plan: plans stay in the
# sandbox, so the agent may not enter native plan mode.
# --always-approve without --permission-mode auto: in grok 2.0.13 auto overrides
# --always-approve, and with the bash deny rules in .grok/config.toml a headless
# auto session refuses a command it cannot check against them (one with $(...),
# a heredoc or control flow) and ends cancelled with no STATUS line (2026-12-11).
# In:  B_PROMPT_FILE B_RULES_FILE B_WORKTREE B_MODEL B_EFFORT B_MAX_TURNS
#      B_ACCESS B_AGENT_BIN B_JOB_DIR B_ROLE
# Out: BACKEND_ARGV
# A fresh session every run (never --resume). The context window has no CLI
# flag: the launch hook sets it (for example GROK_HOME pointing at a
# directory whose config.toml has [model."grok-4.7"] context_window = 500000).
backend_argv() {
  BACKEND_ARGV=(
    "${B_AGENT_BIN:-grok}"
    --prompt-file "$B_PROMPT_FILE"
    --rules "$(cat "$B_RULES_FILE")"
    --output-format json
    --cwd "$B_WORKTREE"
    --always-approve
    --no-subagents
    --no-alt-screen
    --no-plan
    --max-turns "${B_MAX_TURNS:-80}"
  )
  [[ -n "${B_MODEL:-}" ]] && BACKEND_ARGV+=(--model "$B_MODEL")
  [[ -n "${B_EFFORT:-}" ]] && BACKEND_ARGV+=(--reasoning-effort "$B_EFFORT")
  return 0
}

# final assistant text from the --output-format json result
backend_text() { jq -er '.text // empty' "$1"; }
backend_cost() { jq -er '.total_cost_usd // empty' "$1"; }
# backend_usage FILE: one line of token counts from the run's own --output-format json result
# (its usage, modelUsage, num_turns and duration_ms fields), read locally: no network, no quota.
backend_usage() {
  jq -er '
    def n: . // 0;
    select(.usage != null) |
    (.modelUsage // {}) as $m
    | "model=\(($m | keys | join(",")) | if . == "" then "?" else . end)"
      + " calls=\([$m[] | .modelCalls | n] | add | n) turns=\(.num_turns | n)"
      + " in=\(.usage.input_tokens | n) cached=\(.usage.cache_read_input_tokens | n)"
      + " out=\(.usage.output_tokens | n) reasoning=\(.usage.reasoning_tokens | n)"
      + " total=\(.usage.total_tokens | n) time=\((.duration_ms | n) / 1000 | floor)s"
  ' "$1"
}
