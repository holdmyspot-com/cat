# CAT Environment

## Design Goals

- Let an ordinary Codex agent use a file shipped in CAT's installed plugin, such as a launcher, rule, or skill, from the
	plugin directory that its session context states, because Codex tool shells define no variable that names that
	directory.
- After an install changes the active CAT plugin, resume development only after Codex delivers session rules from the
	installed release.
- Before an update that the agent ran ends its work, have the project's saved paths into the replaced CAT version folder
	repointed.
- When an update of CAT that the agent did not run has deleted this session's plugin directory, leave the project's
	scripts to the resumed session, which has the new directory, instead of rewriting them without CAT's rules.
- Let the agent name the project directory and its session's temporary directory inside the project from the paths
	that its session context states, not from its working directory, which can change during the session, because
	Codex tool shells define no variable that names them, and create, remove, and move temporary files there with
	standard commands.
- Let the agent find a file that a user rule names from the user rule directory that its session context states, which
	can differ from the directory below the home directory of its tool shells.
- Let a rule or skill describe a command once for every platform, by stating here how the shell that Codex runs
	commands in reads environment variables, runs launchers, and passes lines to a command's standard input.
- Keep every file the agent writes inside the project directory unless the user names another location, so its scratch
	files, probe inputs, and saved command output stay where the user expects them and can remove them.

## Guidance

In this session, CAT's installed plugin directory is `<!-- cat:plugin-root -->`. Codex tool shells do not define
`CAT_PLUGIN_ROOT`. Wherever a rule or skill writes `${CAT_PLUGIN_ROOT}`, including a rule path to lazy load, write that
directory in its place in the shell command or file path you use; never expand `${CAT_PLUGIN_ROOT}` from the
environment.

When an update of CAT that you neither ran nor gave the user the command for has deleted the plugin directory named
above, change no file that names a path into it and write no substitute for a missing program, such as a waiting loop.
Ask the user to quit Codex and resume this conversation, and to approve CAT's hooks if Codex asks, and say that you
repair a failed script then.

When CAT's installer reports `updated` for the Codex installation used by this conversation with a `version` other than
its `previous_version`, first run `bin/repoint-cat-paths` in the folder beside the plugin directory named above whose
name is the installed `version`, with one argument, `${CAT_PROJECT_ROOT}`, directly and not through `run-part`, which
lies in the old folder. This is part of the update, not development. Edit no such path yourself, and tell the user what
the command changed and left. When it is missing or fails, report that and continue with the handoff below.

When CAT's installer reports `installed` or `updated` for the Codex installation used by this conversation, give the
user the installed `version` and stop development. If a goal is active, pause it when the user has authorized that
change and the harness exposes the operation. Otherwise ask the user to pause it. End the turn by asking the user to
quit Codex, resume this conversation, and approve CAT's hooks if Codex asks. Until the user has done so, do not continue
development, even on automatic goal continuation.

The install may have deleted the plugin directory named above, so after that result run and read nothing in it. If the
user asks for another installer operation before they resume, run the installer launcher in the folder beside that
directory whose name is the installed `version`.

A status check or an `up_to_date` result does not trigger this handoff.

`CAT_PROJECT_ROOT` is `<!-- cat:project-root -->`, this session's project directory. Wherever a rule or skill writes
`${CAT_PROJECT_ROOT}`, write that directory in its place; never expand `${CAT_PROJECT_ROOT}` from the environment.

`CAT_USER_RULES` is `<!-- cat:user-rules -->`, this session's user rule directory. Wherever a rule writes
`${CAT_USER_RULES}`, write that directory in its place; never expand `${CAT_USER_RULES}` from the environment.

<!-- cat:include platform/{platform}/cat-env/shell.md -->

<!-- cat:include platform/{platform}/cat-env/temporary-directory.md -->

<!-- cat:include platform/{platform}/cat-env/project-files.md -->
