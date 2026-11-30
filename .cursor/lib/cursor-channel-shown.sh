#!/usr/bin/env bash
# cursor-channel-shown.sh : sourced by .cursor/lib/cursor-channel-watch and the stop hook in
# .cursor/lib/cursor-hooks.sh. One function, shared so both hand out the same FILE lines:
#
#   channel_next LOG SHOWN
#     LOG    the re-arm loop's log of channel-arm output (cursor-channel-watch).
#     SHOWN  this conversation's "already shown" file for that watch (PATH<TAB>TOKEN lines).
#   Prints the first FILE line of LOG this conversation has not been shown yet and whose file
#   is still in the inbox, records it in SHOWN, and returns 0. Returns 1 when there is none.
#   Any other status is an error, already reported on stderr.
#
# Why: channel-arm prints one FILE line per message, and every message still in the inbox
# again each time it starts (the loop restarts it after a signal: a REARM line; a new loop
# truncates the log and writes LOOP <pid>). Without this state a restarted watch would hand
# the agent a message it chose to leave, and the agent would loop on it.
# Each FILE line gets a TOKEN GEN:SEG:OCC: GEN is the loop pid from the LOOP line (0 before
# one), SEG counts REARM lines since it, OCC counts that path's FILE lines in this segment.
# Within one channel-arm run a path is printed a second time only as a reminder (deliver log
# again=1: the agent took a later message and left this one), so:
#   OCC 1   new to this arm: shown only if this conversation was never shown the path.
#   OCC 2+  a reminder: shown unless SHOWN already holds this line or a later one of this run.
# SHOWN keeps only paths still in the inbox (an rm'd message is never printed again; names
# are unique), so it does not grow. It is rewritten by one rename; two wrappers of one
# conversation racing can only show a line twice, never lose one (a FILE already gone is
# skipped). No locks.
channel_next() {
  local log="$1" shown="$2" cand path tok p t tmp
  [[ -f "$log" ]] || { echo "channel_next: no log $log" >&2; return 2; }
  [[ -f "$shown" ]] || : >"$shown" || { echo "channel_next: cannot create $shown" >&2; return 2; }
  cand="$(awk -F '\t' -v shownf="$shown" '
    FILENAME == shownf { if ($1 != "") prev[$1] = $2; next }
    /^LOOP / { gen = substr($0, 6); seg = 0; split("", occ); next }
    /^REARM / { seg++; split("", occ); next }
    /^FILE / {
      p = substr($0, 6); o = ++occ[p]; g = (gen == "" ? "0" : gen)
      tok = g ":" seg ":" o
      if (!(p in prev)) { print p "\t" tok; next }
      if (o < 2) next
      n = split(prev[p], q, ":")
      if (n != 3 || q[1] != g || q[2] != seg || q[3] + 0 < o) print p "\t" tok
    }' "$shown" "$log")" || { echo "channel_next: cannot read $log or $shown" >&2; return 2; }
  while IFS=$'\t' read -r path tok; do
    [[ -n "$path" && -f "$path" ]] || continue
    tmp="$shown.new.$$"
    {
      while IFS=$'\t' read -r p t; do
        [[ -n "$p" && "$p" != "$path" && -f "$p" ]] && printf '%s\t%s\n' "$p" "$t"
      done <"$shown"
      printf '%s\t%s\n' "$path" "$tok"
    } >"$tmp" || { echo "channel_next: cannot write $tmp" >&2; return 2; }
    mv -f -- "$tmp" "$shown" || { echo "channel_next: cannot rename $tmp to $shown" >&2; return 2; }
    printf 'FILE %s\n' "$path"
    return 0
  done <<<"$cand"
  return 1
}
