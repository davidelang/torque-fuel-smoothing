# shellcheck shell=bash
# Leftover check for orch/dispatch/dispatch. Sourced, not run (needs WORKTREE, die from common.sh).
#
# A leftover is something a plan left in the tree: a changed tracked path or an untracked path that is
# not one of the things below. Nothing here deletes, resets or ignores anything on disk; paths that
# are not a plan's leftovers are only left out of the list. Not leftovers:
#   - ENGINEERING_LOG.md, TODO.md, project-facts.md (agent-written logs; also under work-history/);
#   - build output the PROJECT'S OWN BUILD declares generated. For Build type android-gradle that is
#     the GENERATED_TOP_DIRS / GENERATED_ANY_DEPTH_DIRS / GENERATED_MODULE_DIR lines of the worktree's
#     build_app (one definition, the one build_app itself never commits; read from that file, so no
#     second list can drift; a missing definition is an error), plus local.properties (the machine's
#     SDK path; no plan writes it). A '<generated dir>.dlang-owned' directory (a root-owned copy of one
#     that was moved aside by hand) counts as that generated dir. Other build types declare nothing:
#     their build output is leftovers until the project's .gitignore lists it;
#   - a directory that git itself lists as another worktree of this repository ('git worktree list');
#   - __pycache__ directories (Python bytecode) and .gemini/plans/ (Gemini/Antigravity plan-mode output; .gemini/ itself
#     when plans/ is all it holds);
#   - an untracked symlink to a path that git ignores (the 'sandbox' link to the project's sandbox).
# A new source file, doc, patch or any other untracked path outside those is a leftover, also inside a
# generated dir's parent (build/ is generated; src/build/ or a file named build is not).

LEFT_BUILD_TYPE=""; LEFT_TOP=(); LEFT_ANY=(); LEFT_MODULE=""; LEFT_FILES=(); LEFT_WORKTREES=""

# left_facts_value KEY: the value of the worktree's committed '- **KEY:** value' project-facts line ('' when none)
left_facts_value() {
  local f="$WORKTREE/project-facts.md"
  [[ -f "$f" ]] || return 0
  sed -n -E "s/^- \*\*$1:\*\*[[:space:]]*([^[:space:]]*).*$/\1/p" "$f" | head -n 1
}

# left_build_array NAME: the words of build_app's 'NAME=(a b c)' line; an error when build_app has none
left_build_array() {
  local line
  line=$(sed -n -E "s/^$1=\((.*)\)[[:space:]]*\$/\1/p" "$WORKTREE/build_app" | head -n 1)
  [[ -n "$line" ]] || die "LEFTOVERS: $WORKTREE/build_app has no '$1=(...)' line (its generated-path definition, which the leftover check reads for Build type android-gradle)"
  printf '%s\n' "$line"
}

# left_load: read once per leftover check: the build type, build_app's generated paths, the worktrees git lists
left_load() {
  local wts line raw
  LEFT_BUILD_TYPE=$(left_facts_value "Build type")
  LEFT_TOP=(); LEFT_ANY=(); LEFT_MODULE=""; LEFT_FILES=()
  if [[ "$LEFT_BUILD_TYPE" == android-gradle ]]; then
    [[ -f "$WORKTREE/build_app" ]] || die "LEFTOVERS: $WORKTREE/build_app is missing (Build type is android-gradle)"
    raw=$(left_build_array GENERATED_TOP_DIRS) || exit 2
    read -r -a LEFT_TOP <<<"$raw"
    raw=$(left_build_array GENERATED_ANY_DEPTH_DIRS) || exit 2
    read -r -a LEFT_ANY <<<"$raw"
    line=$(sed -n -E 's/^GENERATED_MODULE_DIR=(.*)$/\1/p' "$WORKTREE/build_app" | head -n 1)
    [[ -n "$line" ]] || die "LEFTOVERS: $WORKTREE/build_app has no 'GENERATED_MODULE_DIR=' line"
    LEFT_MODULE="$line"
    LEFT_FILES=(local.properties)
  fi
  wts=$(git -C "$WORKTREE" worktree list --porcelain) || die "git worktree list in $WORKTREE failed (git's message is above)"
  LEFT_WORKTREES=$(printf '%s\n' "$wts" | sed -n 's/^worktree //p')
}

# left_generated PATH/: 0 when the directory path lies under a directory the build declares generated
left_generated() {
  local rest="$1" pre="" seg base t
  [[ ${#LEFT_TOP[@]} -gt 0 || ${#LEFT_ANY[@]} -gt 0 ]] || return 1
  while [[ "$rest" == */* ]]; do
    seg="${rest%%/*}"; rest="${rest#*/}"; base="${seg%.dlang-owned}"
    if [[ -z "$pre" ]]; then
      for t in "${LEFT_TOP[@]}"; do [[ "$base" == "$t" ]] && return 0; done
    fi
    for t in "${LEFT_ANY[@]}"; do [[ "$base" == "$t" ]] && return 0; done
    if [[ "$base" == "$LEFT_MODULE" && ( -f "$WORKTREE/${pre}build.gradle" || -f "$WORKTREE/${pre}build.gradle.kts" ) ]]; then return 0; fi
    pre="$pre$seg/"
  done
  return 1
}

# left_not_leftover PATH: 0 when an untracked path (as 'git status --porcelain' shows it) is not a plan's leftover
left_not_leftover() {
  local p="$1" bare dir="" t rel
  bare="${p%/}"
  [[ "$p" == */ ]] && dir=1
  # a worktree of this repository
  if grep -qxF -- "$WORKTREE/$bare" <<<"$LEFT_WORKTREES"; then return 0; fi
  # tool output
  if [[ "$p/" == ".gemini/plans/"* ]]; then return 0; fi
  if [[ "$p" == .gemini/ && -d "$WORKTREE/.gemini" ]]; then   # git collapses .gemini/ when nothing else there is tracked
    t=$(find "$WORKTREE/.gemini" -mindepth 1 -maxdepth 1 -not -name plans -print -quit) || die "find in $WORKTREE/.gemini failed"
    [[ -z "$t" ]] && return 0
  fi
  if [[ -n "$dir" && ( "$p" == __pycache__/ || "$p" == */__pycache__/ ) ]]; then return 0; fi
  # the build's machine file and generated directories
  for t in "${LEFT_FILES[@]}"; do [[ "$bare" == "$t" ]] && return 0; done
  if [[ -n "$dir" ]] && left_generated "$p"; then return 0; fi
  # an untracked symlink whose target git ignores (inside this worktree)
  if [[ -z "$dir" && -L "$WORKTREE/$bare" ]]; then
    t=$(readlink -- "$WORKTREE/$bare")
    [[ "$t" == /* ]] || t="$(dirname -- "$WORKTREE/$bare")/$t"
    rel=$(realpath -m -s --relative-to="$WORKTREE" -- "$t") || die "realpath failed for $WORKTREE/$bare"
    if [[ "$rel" != ..* && "$rel" != . ]] && git -C "$WORKTREE" check-ignore -q -- "$rel"; then return 0; fi
  fi
  return 1
}

# leftovers: changed tracked paths and untracked paths ('?? path'), one per line (git status --porcelain),
# without the agent logs and the paths listed at the top of this file.
leftovers() {
  local out line
  out=$(git -C "$WORKTREE" status --porcelain) || die "git status in $WORKTREE failed (git's message is above)"
  [[ -n "$out" ]] || return 0
  left_load
  while IFS= read -r line; do
    if [[ "$line" =~ ^..\ (work-history/)?(ENGINEERING_LOG\.md|TODO\.md|project-facts\.md)$ ]]; then continue; fi
    if [[ "$line" == '?? '* ]] && left_not_leftover "${line:3}"; then continue; fi
    printf '%s\n' "$line"
  done <<<"$out"
}
