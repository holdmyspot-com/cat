# Uninstall CAT

## Design Goals

- Remove this harness's whole CAT installation with the trusted installer that is installed with it, so that removal
	downloads nothing, leaves the other harness's installation untouched, and leaves nothing behind that the user did
	not choose to keep.
- Remove CAT only from a terminal outside the harness, after every session of the harness has ended, because a session
	that is running while its plugin is removed keeps using the removed files and fails on them.
- Keep CAT's plugin data unless the user asks to delete it, so that a later installation can migrate it, and ask the
	user before giving the command that deletes it.
- Leave every file that CAT does not own, including the user's rules in `.cat/rules`, untouched, by removing CAT only
	through the installer's one uninstall command.
- Give the user the exact command, so that they can run it without asking for it.

## Guidance

1. Find the trusted installer's launcher, and write its absolute path in place of `<launcher>` below. The launcher is
	in the version folder of CAT's plugin that holds this skill: the folder that holds the `skills` folder in which this
	skill's folder lies.
	- On Linux and macOS, it is `bin/installer` in that version folder. `<launcher>` stands for that path.
	- On Windows, it is `bin\installer.ps1` in that version folder. `<launcher>` stands for the command
		`powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File` followed by that path in double quotes.

	Resolve the version folder to its absolute path first, then write the launcher's absolute path literally in the
	command. Write the command as the launcher followed by its arguments only: no variable, `cd`, environment
	assignment, redirection, pipe or chain of commands, so that it runs the same in any terminal. Add no other
	argument: the launcher then prints its report for a person, which the user reads.

	When the launcher does not exist, there is no trusted installer to remove CAT with for this harness; the other
	harness's installation does not count. End your turn with a reply that says so, and that the user can install CAT's
	installer again with the entry command from the `update` skill and then ask you to uninstall. Run nothing else.
2. Before you give a command, ask the user whether to also delete CAT's plugin data, and state that the default is to
	keep it. Say that the plugin data holds CAT's installation settings and its downloaded releases, which a later
	installation reuses. End your turn with the question, and continue only when the user answers. Skip the question
	when the user's request already says whether to delete the data. Treat any answer other than an explicit yes to
	deleting the data, including no answer to that part, as keeping it.
3. Run nothing: CAT is removed only from a terminal outside the harness. End your turn with one reply that:
	- tells the user to end every session of this harness, this one included, before running the command, because a
		session that is running while its plugin is removed keeps using the removed files and fails on them;
	- gives one command in its own code block, character for character: `<launcher> uninstall --harness <h>` to keep
		CAT's plugin data, or `<launcher> uninstall --harness <h> --delete-data` only when the user asked to delete it
		with an explicit yes;
	- says to run the command in a terminal outside the harness, not at this session's prompt;
	- says that the command removes this harness's CAT plugin files, attempts to remove its registration and installer
		permission entries, and removes any harness-specific CAT credential file from the user's home; that its report
		explains any manual cleanup; and that it affects neither the other harness's CAT installation nor the user's
		other files or rules;
	- says that installing CAT again afterwards is a new installation, which needs the one manual entry command again.

	Do not run the command, in this session or in any other way, even when the user asks you to; give the command
	again instead. Do not suggest typing it at this session's prompt prefixed with `! `, because it then runs inside
	the harness.
