# shellcheck shell=bash
# Helpers for orch/dispatch/dispatch. Sourced, not run. Everything about messages (inboxes,
# claims, parsing, which verbs an arrow allows, waiting for a reply, PING answers) is the
# pinned channel's: these helpers only call its modes. What to do with a message is here.

die()  { printf '%s: %s\n' "$PROG" "$*" >&2; exit 2; }
say()  { printf '%s %s\n' "$(date '+%F %T')" "$*"; }
vlog() { if [[ "${VERBOSE:-0}" == 1 ]]; then say "$@"; fi; }
# err TEXT: a loud line on stderr (an ERROR is never only in the log on stdout)
err() { say "$@" >&2; }

# ---------------------------------------------------------------- config
# A run's settings: the command line (this process's own role only), else the role's
# built-in default below. The role is fixed by the run-script-* wrapper that starts the
# dispatcher (-r); project values are the wrapper's options; agent rules are the
# worktree's roles/<role>.md; verbs are the diag's.
declare -A CFG_CLI=()

# role_default ROLE KEY: the built-in value ('' when the role has none)
role_default() {
  case "$1:$2" in
    executor:access) echo read-write ;;
    reviewer:access|tester:access) echo read-only ;;
    # Live wifi-mapper runs (GB-1, Nov 20): landing one plan took 80 (cap hit) + 100 + 7
    # executor turns, fix sessions 34 and 13; reviews 20 and 60 turns.
    executor:max_turns) echo 200 ;;
    reviewer:max_turns) echo 80 ;;
    tester:max_turns) echo 80 ;;
    *:timeout) echo 0 ;;
    # A STATUS: SUCCESS with HEAD unchanged is not done.
    executor:require_commit) echo yes ;;
    *) echo "" ;;
  esac
}

# cfg ROLE KEY DEFAULT [REVIEW]
cfg() {
  local role="$1" key="$2" def="$3" review="${4:-}" v
  if [[ -z "$review" && "$role" == "$ROLE" && -n "${CFG_CLI[$key]+x}" ]]; then
    printf '%s\n' "${CFG_CLI[$key]}"; return
  fi
  v=$(role_default "$role" "$key")
  printf '%s\n' "${v:-$def}"
}

# The executor's blocking reviews: one, 'conformance', run by the reviewer role (over the
# channel when the diag has 'verb <this node> <reviewer node> REVIEW', else in-process).
review_names() { echo conformance; }

# ---------------------------------------------------------------- channel
# node_inbox NODE: NODE's inbox path, from channel --status ('' when the plan has no such node).
node_inbox() {
  local out
  out=$("$CHAN" --status "$DIAG") || die "$CHAN --status $DIAG failed (the channel's message is above)"
  awk -v n="$1" '$1 == "node" && $2 == n { print $3; exit }' <<<"$out"
}

# allowed DEST VERB: 0 when the diag lets this node send VERB to DEST (channel --allow).
allowed() {
  local out
  out=$("$CHAN" --allow "$DIAG" "$NODE" "$1" --verb "$2") || die "$CHAN --allow $DIAG $NODE $1 --verb $2 failed (the channel's message is above)"
  [[ -n "$out" ]]
}

# verb_dest VERB: the first node this node may send VERB to ('' = none).
verb_dest() {
  local out
  out=$("$CHAN" --allow "$DIAG" "$NODE" --verb "$1") || die "$CHAN --allow $DIAG $NODE --verb $1 failed (the channel's message is above)"
  out="${out%%$'\n'*}"
  printf '%s\n' "${out%% *}"
}

# parse_message FILE: channel --parse into M_FROM/M_VERB/M_SEQ and MF[KEY] (a value of several
# lines keeps them, joined with newlines). Returns 1 (the channel's ERROR on stderr) for a file
# that is not a channel message.
declare -A MF=() F=()
parse_message() {
  local out line k="" body=0
  M_FROM=""; M_VERB=""; M_SEQ=""; MF=()
  out=$("$CHAN" --parse "$1") || return 1
  while IFS= read -r line; do
    if [[ $body == 0 ]]; then
      case "$line" in
        ---) body=1 ;;
        FROM:\ *) M_FROM="${line#FROM: }" ;;
        VERB:\ *) M_VERB="${line#VERB: }" ;;
        SEQ:\ *) M_SEQ="${line#SEQ: }" ;;
      esac
    elif [[ "$line" == "  "* && -n "$k" ]]; then
      MF[$k]+=$'\n'"${line#  }"
    elif [[ "$line" =~ ^([A-Za-z0-9_-]+):\ ?(.*)$ ]]; then
      k="${BASH_REMATCH[1]}"; MF[$k]="${BASH_REMATCH[2]}"
    fi
  done <<<"$out"
  return 0
}

# write_fields OUT: the fields in F as a channel-send --fields file. A value of several lines is
# its first line, then the others indented by two spaces (blank lines left out).
write_fields() {
  local out="$1" k v l
  : >"$out"
  for k in "${!F[@]}"; do
    v="${F[$k]}"
    printf '%s: %s\n' "$k" "${v%%$'\n'*}" >>"$out"
    if [[ "$v" == *$'\n'* ]]; then
      while IFS= read -r l; do [[ -z "$l" ]] || printf '  %s\n' "$l" >>"$out"; done <<<"${v#*$'\n'}"
    fi
  done
}

# ------------------------------------------------------------ agent output
# last 'STATUS: WORD rest' line of a text file -> "WORD<TAB>rest"
last_status() {
  [[ -f "$1" ]] || return 1
  sed -e 's/\*\*//g' -e 's/`//g' "$1" \
    | awk '{ l=$0; sub(/^[ \t>*-]+/, "", l)
             if (l ~ /^STATUS:[ \t]*[A-Za-z]/) { sub(/^STATUS:[ \t]*/, "", l); s=l } }
           END { if (s == "") exit 1
                 w=s; sub(/[ \t].*$/, "", w); r=s; sub(/^[^ \t]*[ \t]*/, "", r)
                 printf "%s\t%s\n", toupper(w), r }'
}

# headless_refusal DIR: 0 and the line when DIR/agent.err has grok's headless permission refusal
# ("permission required: ... was not run, as a headless run cannot ask for approval"), trimmed to
# 300 characters; 1 when there is none.
headless_refusal() {
  local f="$1/agent.err" line rc=0
  [[ -f "$f" ]] || return 1
  line=$(grep -i -m 1 -E 'permission required:.*cannot ask for approval' "$f") || rc=$?
  case "$rc" in
    0) line="${line#"${line%%[![:space:]]*}"}"; printf '%s\n' "${line:0:300}" ;;
    1) return 1 ;;
    *) die "grep of $f failed (status $rc; its message is above)" ;;
  esac
}

# tool_refusal DIR: the first line of DIR/agent.err where the agent's tool refused an action
# (a permission prompt a headless run cannot answer, or an auto-review block), trimmed to 300
# characters; nothing when there is none.
tool_refusal() {
  local f="$1/agent.err" line rc=0
  [[ -f "$f" ]] || return 0
  line=$(grep -i -m 1 -E 'permission[ _-]required|cannot ask for approval|auto[ -]review' "$f") || rc=$?
  case "$rc" in
    0) line="${line#"${line%%[![:space:]]*}"}"; printf '%s\n' "${line:0:300}" ;;
    1) ;;
    *) die "grep of $f failed (status $rc; its message is above)" ;;
  esac
}

# with_refusal DIR REASON: REASON, plus '; tool refusal: LINE' when DIR/agent.err has one.
with_refusal() {
  local r; r=$(tool_refusal "$1")
  if [[ -n "$r" ]]; then printf '%s; tool refusal: %s\n' "$2" "$r"; else printf '%s\n' "$2"; fi
}

# ------------------------------------------------------------- prompts
# say_prompt OUT TEXT [ROLE]: the session's prompt file: the files and AGENTS.md sections ROLE
# (default executor) reads, then the job, in one line. The role card (--rules) holds the
# contract and is already in the session; AGENTS.md is not, so the sections a headless role
# needs are named (executor: who writes, tool problems, commits, retry, tests, audit, scratch,
# processes; reviewer and tester: who writes, tool problems, merge notes, tests). Approval,
# Leftovers, Plans, Facts and Channel are planner, David or dispatcher business, or already in
# the role card or the prompt.
say_prompt() {
  local read
  case "${3:-executor}" in
    reviewer|tester) read="Your role card is loaded. Read the plan, and in AGENTS.md only the sections Who writes, Tool and permission problems, Merge and Tests." ;;
    *) read="Your role card is loaded. Read the plan and standard-plan-compliance-block.md, and in AGENTS.md only the sections Who writes, Tool and permission problems, Commits, tags, deploy, Retry, Tests, Audit, Scratch and Processes." ;;
  esac
  printf '%s %s\n' "$read" "$2" >"$1"
}

# ------------------------------------------------------------------- git
# git_head: the HEAD commit, or 'none' for a repository with no commit yet. With -q, rev-parse exits 1 and
# prints nothing for that; any other failure (not a repository, a broken one) is an error, its message shown.
git_head() {
  local h rc=0
  h=$(git -C "$WORKTREE" rev-parse -q --verify HEAD) || rc=$?
  if [[ $rc == 0 ]]; then printf '%s\n' "$h"
  elif [[ $rc == 1 ]]; then printf 'none\n'
  else return "$rc"; fi
}
git_dirty() { git -C "$WORKTREE" status --porcelain | sha256sum | cut -c1-16; }
