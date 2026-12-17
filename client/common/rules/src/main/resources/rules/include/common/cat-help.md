# CAT Help

## Design Goals

- Help users locate the installed CAT artifact and choose the next relevant CAT workflow.

## Guidance

Run `${CAT_PLUGIN_ROOT}/bin/plugin-info` by its absolute path. Report the launcher's output and the plugin directory
you ran it from. Then help the user choose the next CAT workflow: list each procedure that
`./rule-routing/cat-procedures.md` routes to, each with its purpose from the request that its route names, and ask
which one fits the user's task. Say also that the user starts CAT's installation and Git procedures by asking for
them in plain words, such as "update CAT", "uninstall CAT" or "squash these commits".
