Feature: grok 2.x agent messaging (agents in one session message each other); off with GROK_ACTIVE_AGENT_MESSAGES=0 or [features] active_agent_messages=false.
Rule it supports: .grok/lib/grok-launch-common.sh sets GROK_ACTIVE_AGENT_MESSAGES=0 for planner and orchestrator (coder, master, primary keep the default); work moves through tickets, not in-session messages.
How to check: `./run-grok-planner` banner prints GROK_ACTIVE_AGENT_MESSAGES=0; grep the 2.x docs (/build/features/agent-messaging, "Turn it off or on") for the variable and key names.
Expected: names unchanged; a planner/orchestrator session has no message-agent tool (ask it to message a subagent: it says it cannot).
