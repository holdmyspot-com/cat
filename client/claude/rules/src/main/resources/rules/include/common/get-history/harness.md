# Get Session History: Claude Code

## Design Goals

- Select the Claude Code transcript that the user or the task names: a session's main transcript, or one subagent's
	transcript within that session.

## Guidance

Pass the session ID whose history you need as the launcher's first argument. Without `--agent`, the launcher selects
that session's main transcript. With `--agent <agent-id>`, it selects that subagent's transcript within the requested
session.

For example:

```bash
"${CAT_PLUGIN_ROOT}/bin/get-history" "$CLAUDE_CODE_SESSION_ID" analyze
"${CAT_PLUGIN_ROOT}/bin/get-history" "$CLAUDE_CODE_SESSION_ID" summary --since "2026-08-18T10:00:00Z" --type "message" --limit 50
"${CAT_PLUGIN_ROOT}/bin/get-history" "$CLAUDE_CODE_SESSION_ID" --agent "agent-123" search "keyword" --context 2
"${CAT_PLUGIN_ROOT}/bin/get-history" "$CLAUDE_CODE_SESSION_ID" errors
"${CAT_PLUGIN_ROOT}/bin/get-history" "$CLAUDE_CODE_SESSION_ID" file-history "config.json"
```
