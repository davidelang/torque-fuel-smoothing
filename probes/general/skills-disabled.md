Feature: `[skills] disabled` (user config only: a project .grok/config.toml contributes only [mcp_servers], [plugins], [permission]; orch/agent-user-config copies the list from .grok/config.toml into each agent user's ~/.grok/config.toml) and `disable-model-invocation` in SKILL.md.
Rule it supports: Disabled skills section of AGENTS.md; maintainer-only skills.
How to check: grok docs/changelog grep "disable-model-invocation" and "skills.disabled"; as an agent user, `orch/agent-user-config --role <role> --dry-run` reports "already up to date" and `grok inspect --json` lists none of the disabled skills.
Expected: both honored.
