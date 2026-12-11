# shellcheck shell=bash
# Backend: Antigravity agy (flags from agy --help).
#   agy --dangerously-skip-permissions --output-format json [--model M | --effort E] --print=<card + prompt>
# --print takes the prompt as its value (agy reads `--print X` as prompt X), so it is the
# last argument and attached with '=': a prompt that starts with '-' or a newline cannot be
# read as a flag, and nothing after it is taken for the prompt. All other flags come first;
# a launch hook that adds flags (e.g. --add-dir for a sandbox outside the worktree) inserts
# them after argv[0]. agy has no rules flag, so the role card is put in front of the prompt.
# No turn cap (the dispatcher's --timeout still applies). --dangerously-skip-permissions:
# a headless run cannot answer permission prompts. --effort takes low|medium|high|max
# and only applies without --model. --output-format json: one object
# {conversation_id, status, response, duration_seconds, num_turns, usage{input_tokens,
# output_tokens, thinking_tokens, cache_read_tokens, total_tokens}} (agy, checked live
# 2026-12-11); the reply is .response and the token counts come from it at no cost.
backend_argv() {
  local prompt
  prompt="$(cat "$B_RULES_FILE")"$'\n\n'"$(cat "$B_PROMPT_FILE")"
  BACKEND_ARGV=("${B_AGENT_BIN:-agy}" --dangerously-skip-permissions --output-format json)
  # agy models carry their effort in the name ("Gemini 4 Carbon (High)") and agy refuses
  # --effort next to one ("--effort is not supported for model ..."), so with a model the
  # effort (including a retry effort) is not passed.
  if [[ -n "${B_MODEL:-}" ]]; then BACKEND_ARGV+=(--model "$B_MODEL")
  elif [[ -n "${B_EFFORT:-}" ]]; then BACKEND_ARGV+=(--effort "$B_EFFORT"); fi
  BACKEND_ARGV+=("--print=$prompt")
  return 0
}
backend_text() { jq -er '.response // empty' "$1"; }
backend_cost() { echo "agy reports no cost (token counts: backend_usage)" >&2; return 1; }
# backend_usage FILE: one line of token counts from agy's json result (local, no quota).
backend_usage() {
  jq -er '
    def n: . // 0;
    select(.usage != null) |
    "conversation=\(.conversation_id // "?") status=\(.status // "?") turns=\(.num_turns | n)"
      + " in=\(.usage.input_tokens | n) cached=\(.usage.cache_read_tokens | n)"
      + " out=\(.usage.output_tokens | n) reasoning=\(.usage.thinking_tokens | n)"
      + " total=\(.usage.total_tokens | n) time=\(.duration_seconds | n | floor)s"
  ' "$1"
}
