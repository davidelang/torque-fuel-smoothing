# shellcheck shell=bash
# Leftover check for orch/dispatch/dispatch. Sourced, not run (needs WORKTREE, die from common.sh).
#
# A leftover is something a plan left in the tree: a changed tracked path or an untracked path that is
# not one of the things below. Nothing here deletes, resets or ignores anything on disk; paths that
# are not a plan's leftovers are only left out of the list. Not leftovers:
#   - ENGINEERING_LOG.md, TODO.md, project-facts.md (agent-written logs; also under work-history/);
#   - build output the PROJECT'S OWN BUILD declares generated: the GENERATED_TOP_DIRS /
#     GENERATED_ANY_DEPTH_DIRS / GENERATED_MODULE_DIR lines of the worktree's build_app (the android-gradle
#     build_app: one definition, the one build_app itself never commits; read from that file, so no second
#     list can drift), plus local.properties (the machine's SDK path; no plan writes it). A
#     '<generated dir>.dlang-owned' directory (a copy of one that was moved aside by hand) counts as that
#     generated dir. The project's build type is not asked: master and agent branches do not all carry the
#     '- **Build type:**' facts line, build_app is what they build with. No build_app, or one with none of
#     the three lines (another build type), declares nothing: its build output is leftovers until the
#     project's .gitignore lists it. Some of the three lines but not all is an error (job BLOCKED);
#   - a directory that git itself lists as another worktree of this repository ('git worktree list');
#   - __pycache__ directories (Python bytecode) and .gemini/plans/ (Gemini/Antigravity plan-mode output; .gemini/ itself
#     when plans/ is all it holds);
#   - an untracked symlink to a path that git ignores (the 'sandbox' link to the project's sandbox).
# A new source file, doc, patch or any other untracked path outside those is a leftover, also inside a
# generated dir's parent (build/ is generated; src/build/ or a file named build is not).

LEFT_TOP=(); LEFT_ANY=(); LEFT_MODULE=""; LEFT_FILES=(); LEFT_WORKTREES=""; LEFT_EXCL=()

# left_build_array NAME: the words of build_app's 'NAME=(a b c)' line; an error when build_app has none
left_build_array() {
  local line
  line=$(sed -n -E "s/^$1=\((.*)\)[[:space:]]*\$/\1/p" "$WORKTREE/build_app" | head -n 1)
  [[ -n "$line" ]] || die "LEFTOVERS: $WORKTREE/build_app has no '$1=(...)' line (its generated-path definition has three lines; the leftover check reads them)"
  printf '%s\n' "$line"
}

# left_load: read once per leftover check: build_app's generated paths, the worktrees git lists
left_load() {
  local wts raw ba="$WORKTREE/build_app"
  LEFT_TOP=(); LEFT_ANY=(); LEFT_MODULE=""; LEFT_FILES=()
  if [[ -f "$ba" ]] && grep -q -E '^GENERATED_(TOP_DIRS|ANY_DEPTH_DIRS|MODULE_DIR)=' "$ba"; then
    raw=$(left_build_array GENERATED_TOP_DIRS) || exit 2
    read -r -a LEFT_TOP <<<"$raw"
    raw=$(left_build_array GENERATED_ANY_DEPTH_DIRS) || exit 2
    read -r -a LEFT_ANY <<<"$raw"
    LEFT_MODULE=$(sed -n -E 's/^GENERATED_MODULE_DIR=(.*)$/\1/p' "$ba" | head -n 1)
    [[ -n "$LEFT_MODULE" ]] || die "LEFTOVERS: $ba has no 'GENERATED_MODULE_DIR=' line (its generated-path definition has three lines; the leftover check reads them)"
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

# left_status_excludes: LEFT_EXCL = git pathspecs that keep the build's generated directories out of
# 'git status', so git never walks them (an unreadable .gradle-home/ would otherwise print
# "warning: could not open directory ... Permission denied" and, being untracked, count as a leftover).
# A directory that holds a tracked file is not excluded: a change to it must still show. Needs left_load.
left_status_excludes() {
  local t
  LEFT_EXCL=()
  for t in "${LEFT_TOP[@]}"; do
    [[ -z "$(git -C "$WORKTREE" ls-files -- ":(top)$t" | head -n 1)" ]] && LEFT_EXCL+=(":(exclude,top)$t")
    [[ -z "$(git -C "$WORKTREE" ls-files -- ":(top)$t.dlang-owned" | head -n 1)" ]] && LEFT_EXCL+=(":(exclude,top)$t.dlang-owned")
  done
  for t in "${LEFT_ANY[@]}"; do
    [[ -z "$(git -C "$WORKTREE" ls-files -- ":(glob)**/$t/**" | head -n 1)" ]] && LEFT_EXCL+=(":(exclude,glob)**/$t/**")
  done
  return 0
}

# leftovers: changed tracked paths and untracked paths ('?? path'), one per line (git status --porcelain),
# without the agent logs and the paths listed at the top of this file.
leftovers() {
  local out line
  left_load
  left_status_excludes
  out=$(git -C "$WORKTREE" status --porcelain -- . "${LEFT_EXCL[@]}") || die "git status in $WORKTREE failed (git's message is above)"
  [[ -n "$out" ]] || return 0
  while IFS= read -r line; do
    if [[ "$line" =~ ^..\ (work-history/)?(ENGINEERING_LOG\.md|TODO\.md|project-facts\.md)$ ]]; then continue; fi
    if [[ "$line" == '?? '* ]] && left_not_leftover "${line:3}"; then continue; fi
    printf '%s\n' "$line"
  done <<<"$out"
}
