#!/usr/bin/env bash
# cursor-hooks.sh <event> : cursor-agent hooks (.cursor/hooks.json) -> rules-hooks.sh.
# Translates Cursor hook JSON (snake_case) to the grok field names rules-hooks.sh reads,
# and its answers back to Cursor's output schema.
#   session  (sessionStart)       additional_context = roles/$ROLE_KEY.md (the role card)
#   pretool  (preToolUse)         role write limits -> {"permission":...}; names this
#                                 conversation in channel-KEY.cid before cursor-channel-watch runs
#   posttool (postToolUse)        project-facts.md when changed -> additional_context;
#                                 records this conversation's own channel watch (channel-armed-<cid>)
#   response (afterAgentResponse) remember the last assistant text for 'stop'
#   stop     (stop)               final STATUS line, then channel inbox backstop -> followup_message
# No-op for David's own sessions (ROLE_KEY unset/primary) except the channel backstop.
# Missing jq, GROK_PROMPT_ROOT, conversation_id or role card is an ERROR answered on the event
# (pretool deny, session/posttool context, stop followup); never a shared fallback state.
# All session state under $st is keyed by conversation id: a new session (no /channel run in it)
# never reads another session's state.
# TODO-VERIFY (live): ROLE_KEY reaches hook processes; sessionStart context is applied.
set -uo pipefail
ev="${1:-}"
in="$(cat)"
role="${ROLE_KEY:-}"
hook_error() {
  local m="cursor-hooks: ERROR: $1"
  echo "$m" >&2
  m="${m//\\/\\\\}"; m="${m//\"/\\\"}"
  case "$ev" in
  pretool) printf '{"permission":"deny","user_message":"%s","agent_message":"%s"}\n' "$m" "$m" ;;
  session|posttool) printf '{"additional_context":"%s"}\n' "$m" ;;
  stop) printf '{"followup_message":"%s"}\n' "$m" ;;
  *) echo '{}' ;;
  esac
  exit 0
}
command -v jq >/dev/null 2>&1 || hook_error "jq not installed"
j() { printf '%s' "$in" | jq -r "$1" 2>/dev/null; }
root="${GROK_PROMPT_ROOT:-}"
[[ -n "$root" && -d "$root" ]] || hook_error "GROK_PROMPT_ROOT unset (start cursor-agent with the run-cursor* launchers)"
rh="$root/.grok/hooks/rules-hooks.sh"
cid="$(j '.conversation_id // empty')"
[[ -n "$cid" ]] || hook_error "hook input has no conversation_id"
ws="$(j '.workspace_roots[0] // empty')"
[[ -n "$ws" ]] || hook_error "hook input has no workspace_roots"
# Hook state lives in this project's sandbox_dir (project.config), per user; never /tmp.
# cursor-channel-watch uses the same directory.
[[ -f "$root/project.config" ]] || hook_error "$root/project.config missing (sandbox_dir holds hook state)"
sbd="$(sed -n 's/^sandbox_dir=//p' "$root/project.config" | tail -1)"
[[ -n "$sbd" && "$sbd" != @@* ]] || hook_error "sandbox_dir has no value in $root/project.config"
[[ "$sbd" = /* ]] || sbd="$root/$sbd"
st="$sbd/.cursor-rules-$(id -u)"
mkdir -p "$st" && chmod 700 "$st" || hook_error "cannot create hook state dir $st"
grok() {  # grok <mode> <json> -> rules-hooks output
  printf '%s' "$2" | ROLE_KEY="$role" bash "$rh" "$1"
}
# channel_watch_of CMD: sets cplan cnode cact (and ckey) when a command word of CMD is
# cursor-channel-watch; returns 1 when there is none. An unreadable command is a hook ERROR
# answered on this event. cmd-words.py prints PLAN<TAB>NODE<TAB>stop|arm; PLAN may be empty.
channel_watch_of() {
  local cw="$root/.grok/hooks/cmd-words.py" w rest top
  # Only a command word counts (cmd-words.py), never the wrapper's path inside message text.
  w="$(python3 "$cw" channel-watch "$1" 2>&1)" || hook_error "CHANNEL-ARM-NOT-RECORDED: cannot read the shell command: $w"
  w="$(printf '%s\n' "$w" | sed -n '$p')"
  [[ -n "$w" ]] || return 1
  cplan="${w%%$'\t'*}"; rest="${w#*$'\t'}"; cnode="${rest%%$'\t'*}"; cact="${rest#*$'\t'}"
  top="$(git -C "$ws" rev-parse --show-toplevel 2>&1)" || hook_error "CHANNEL-ARM-NOT-RECORDED: workspace is not a git checkout: $top"
  # The same key cursor-channel-watch computes for its log, pid and shown files.
  ckey="$(printf '%s %s %s' "$top" "$cplan" "$cnode" | sha256sum | cut -c1-12)"
}
case "$ev" in
session)
  if [[ -z "$role" || "$role" == primary ]]; then echo '{}'; exit 0; fi
  card="$root/roles/$role.md"
  [[ -f "$card" ]] || hook_error "role card $card missing"
  jq -cn --rawfile c "$card" '{additional_context:($c+"\nLaw: AGENTS.md (auto-loaded).")}' ;;
prompt)  # no longer registered; kept answering for stale hooks.json copies
  echo '{"continue":true}' ;;
pretool)
  # Channel watch: name this conversation before the wrapper runs (its shown-once state).
  if [[ "$(j '.tool_name // empty')" == Shell ]] && channel_watch_of "$(j '.tool_input.command // empty')" && [[ "$cact" == arm ]]; then
    tmp="$st/channel-$ckey.cid.new.$$"
    printf '%s\n' "${cid//\//_}" >"$tmp" && mv -f -- "$tmp" "$st/channel-$ckey.cid" || hook_error "cannot write $st/channel-$ckey.cid"
  fi
  g="$(jq -cn --argjson i "$in" --arg w "$ws" --arg s "$cid" \
     '{toolName:($i.tool_name//""),toolInput:($i.tool_input//{}),workspaceRoot:$w,sessionId:$s}' 2>/dev/null)"
  out="$(RULES_NO_FACTS=1 grok pretool "$g")"
  if [[ "$(printf '%s' "$out" | jq -r '.decision // empty' 2>/dev/null)" == deny ]]; then
    printf '%s' "$out" | jq -c '{permission:"deny",user_message:.reason,agent_message:.reason}'
  else echo '{"permission":"allow"}'; fi ;;
posttool)
  # Channel arming: only this conversation's own run of the wrapper (or its --stop) counts.
  if [[ "$(j '.tool_name // empty')" == Shell ]]; then
    armf="$st/channel-armed-${cid//\//_}"
    if channel_watch_of "$(j '.tool_input.command // empty')"; then
      if [[ "$cact" == stop ]]; then
        rm -f -- "$armf"
      else
        jq -cn --arg l "$st/channel-$ckey.log" --arg p "$cplan" --arg n "$cnode" --arg w "$ws" \
          '{log:$l,plan:$p,node:$n,ws:$w}' >"$armf"
      fi
    fi
  fi
  out="$(grok facts "$(jq -cn --arg w "$ws" --arg s "$cid" '{workspaceRoot:$w,sessionId:$s}')")"
  ctx="$(printf '%s' "$out" | jq -r '.hookSpecificOutput.additionalContext // empty' 2>/dev/null)"
  if [[ -n "$ctx" ]]; then jq -cn --arg c "$ctx" '{additional_context:$c}'; else echo '{}'; fi ;;
response)
  printf '%s' "$(j '.text // empty')" >"$st/last-${cid//\//_}" 2>/dev/null
  echo '{}' ;;
stop)
  [[ "$(j '.status // "completed"')" == completed ]] || { echo '{}'; exit 0; }
  last="$(cat "$st/last-${cid//\//_}" 2>/dev/null)"
  active=false; [[ "$(j '.loop_count // 0')" != 0 ]] && active=true
  out=""
  if [[ -n "$role" && "$role" != primary ]]; then
    out="$(grok stop "$(jq -cn --arg m "$last" --argjson a "$active" --arg s "$cid" '{lastAssistantMessage:$m,stopHookActive:$a,sessionId:$s}')")"
  fi
  if [[ "$(printf '%s' "$out" | jq -r '.decision // empty' 2>/dev/null)" == block ]]; then
    printf '%s' "$out" | jq -c '{followup_message:.reason}'; exit 0
  fi
  # Channel backstop: only for a watch this conversation armed, in this workspace. It hands
  # out the next FILE this conversation was not shown, from the same state the wrapper uses.
  armf="$st/channel-armed-${cid//\//_}"
  if [[ -f "$armf" && "$(jq -r .ws "$armf")" == "$ws" ]]; then
    log="$(jq -r .log "$armf")"
    if [[ -f "$log" ]]; then
      lib="$root/.cursor/lib/cursor-channel-shown.sh"
      [[ -f "$lib" ]] || hook_error "$lib missing (channel backstop)"
      # shellcheck source=cursor-channel-shown.sh
      source "$lib"
      if f="$(channel_next "$log" "${log%.log}.shown-${cid//\//_}")"; then
        jq -cn --arg f "$f" --arg p "$(jq -r .plan "$armf")" --arg n "$(jq -r .node "$armf")" \
          '{followup_message:("Channel (armed in this session: "+$p+" "+$n+"): "+$f+" (not yet shown in this conversation). Handle it as the --whatineedtoknow header says.")}'
        exit 0
      else
        rc=$?; [[ $rc -eq 1 ]] || hook_error "channel backstop: cannot track shown messages for $log (status $rc)"
      fi
    fi
  fi
  echo '{}' ;;
*) echo '{}' ;;
esac
exit 0
