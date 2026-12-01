Feature: grok 2.x cloud send (`&` on an empty prompt, `grok cloud send`) pushes a temporary branch to origin and hands the session, file contents included, to a cloud agent.
Rule it supports: agents never push (AGENTS.md); work and code stay on this machine.
How to check: as each agent user, `grok cloud list --format text` (its reply names the setting when cloud agents are off); in a session, `&` on an empty prompt must type a plain `&`. Grep the 2.x docs (/build/features/cloud-send) for a local off switch (none documented on 2026-12-01: the setting is account/team side).
Expected: cloud agents off for every agent account. If a local switch appears (env or config key), add it to the launcher and to the agent setup config.
