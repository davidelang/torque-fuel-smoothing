Feature: grok launch env GROK_DISABLE_AUTOUPDATER=1, GROK_CURSOR_HOOKS_ENABLED=0, GROK_CURSOR_SKILLS_ENABLED=0 and the flag --no-plan (all in the 2.x docs, and in grok 1.0.98).
Rule it supports: the binary changes only through tools/grok-install; leftover .cursor hooks/skills are never loaded; native plan mode stays off (.grok/lib/grok-launch-common.sh, orch/dispatch-launch-hook).
How to check: `tools/upgrade-probe` runs `grok inspect --json` with that env: externalCompat cursor skills and hooks must be enabled=false source=env. `grok --help | grep -- --no-plan`. Grep the 2.x environment-variable table for the three names.
Expected: all present; inspect shows cursor skills/hooks disabled by env.
