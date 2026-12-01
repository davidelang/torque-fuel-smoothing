---
name: check-upgrade
description: Maintainer-only. After a grok upgrade, detect drift between grok capabilities and the rules.
disable-model-invocation: true
---
# check-upgrade

Intent: the rules rely on specific grok behaviors (see `probes/`). After an upgrade,
find which ones changed and propose rule edits. Read-only; output a short report.

1. `tools/upgrade-scan`: version vs last reviewed, changelog hits mapped to probes.
2. `tools/upgrade-probe`: list probes; it fails if a protected probe was removed (stop and tell David).
3. Run each hit probe's "How to check"; mark PASS / CHANGED / UNKNOWN.
4. Also scan the changelog for new features that could cut tokens or enforce a rule
   (hooks, roles, caching, context); list them as proposals.
5. Report: CHANGED first, then proposals. On approval, edit canon
   (`~/git/orchestration-example`), bump `reviewed` in `tools/upgrade-map.tsv`, publish
   with `./deploy-orchestration`. Add a `probes/protected/` probe for any incident.
## Grok 2.x checks
- `tools/upgrade-scan` fails when the changelog does not cover reviewed..installed: save the
  missing release notes (https://x.ai/changelog/build) under the sandbox and pass `--changelog FILE`.
- `tools/upgrade-probe` also runs `grok inspect --json` with the launcher env: Cursor skills and
  hooks must be off by env. Run it as an agent user to see the project hooks (trusted tree).
- 2.x probes: Stop blocking (`general/stop-hook-block.md`), agent messaging off
  (`general/agent-messaging-off.md`), cloud send off (`general/cloud-send-off.md`), launch env
  and `--no-plan` (`general/launch-env.md`).
- Install a new build with `tools/grok-install` (maintainer-only, not published); it activates
  only with `--activate`.

End with `STATUS: <state> - <one line>`.
