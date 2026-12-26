# Update CAT

## Design Goals

- Install another CAT release only when it differs from the active one, so that an install of the active release
	replaces no installed release and only repairs CAT's permission entries and finishes its pending data migrations.
- Install, update and inspect CAT only through CAT's trusted installer, which accepts only signed releases that the
	user's policy approves.
- Treat CAT's Java runtime, installer and plugin as one bundle that moves between releases together.
- Leave setting up the trusted installer to the user, because that operation changes what the installer trusts.
- Obtain the harness's required authorization before running an install. Give control to the user when that
	authorization is unavailable.
- Give the user the exact command that a blocked change needs, so that they can apply it without asking for it.
- Give the user an entry command that installs into this session's harness home, and rely on its effect only once
	the session has confirmed it there.
- Change the harness's settings, as the installer asks, only after the user answers yes to that change, by running the
	installer's own consent command as printed.
- Tell the user what the installer did using only what it reported: which release is active or replaced, when it takes
	effect, and what the user must do next.
- Preserve the installer's returned latest-update invocation so the harness can apply its installer-specific permission.
- Leave the choice of which environment a harness home serves to the user: report both fixes that the installer gives
	and run the one that replaces the recorded environment only when the user asks.
- Leave no file of the project pointing into a CAT plugin folder that an update replaced.

## Guidance

Before step 1, lazy load `./cat-update/harness.md`, which names this harness's identifier; `<h>` below stands for it.

1. Find the trusted installer's launcher, and write its absolute path in place of `<launcher>` below.
	- On Linux and macOS, it is `${CAT_PLUGIN_ROOT}/bin/installer`. `<launcher>` stands for that path.
	- On Windows, in PowerShell or Git Bash, it is `${CAT_PLUGIN_ROOT}\bin\installer.ps1`. `<launcher>` stands for the
		command `powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File` followed by that path in double
		quotes.

	Write the launcher's absolute path literally in every command that runs it, because the user's permission entries
	match that exact text. Except for a complete command
	returned by the installer, write each such command as the
	launcher followed by its arguments only: no variable, `cd`, environment assignment, redirection, pipe or chain of
	commands. End each such command with `--json`, after the operation and its arguments, never before the operation:
	the launcher prints a report for a person unless the command asks for JSON, and the permission entries match
	only the commands that start with the operation.
2. When the launcher does not exist, CAT's trusted installer is not installed for this harness: the plugin's version
	folder is incomplete. The other harness's installation does not count. End your turn with a reply that says so and
	gives the user, in its own code block, the one command that installs CAT for this harness. The user runs it in a
	terminal outside the sandbox. The command downloads the release's entry script for this harness,
	`<h>-installer.sh`, with `curl -fsSL` and pipes it to `sh`. In PowerShell on Windows, the user instead downloads
	`<h>-installer.ps1` from the same address with `irm` and pipes it to `iex`. The script takes no argument.

	The entry script's address is `https://github.com/holdmyspot-com/cat/releases/download/<tag>/<h>-installer.sh` for a
	release that the user names, with its tag such as `v1.1`, and otherwise
	`https://github.com/holdmyspot-com/cat/releases/latest/download/<h>-installer.sh`. Say that the command installs the
	installer, a Java runtime for it, CAT and the permissions that let you install and update CAT afterwards,
	so that the user runs it only this once for this harness, and that they ask you again once it is done. Do not run
	another installer or the entry script yourself instead.

	Reply at once with the command: do not download, read or run the release's files first. The entry script installs
	into the harness home that the variable `CLAUDE_CONFIG_DIR` (for `claude`) or `CODEX_HOME` (for `codex`) names,
	and otherwise into the folder `.claude` or `.codex` under `HOME`. The user's terminal can hold other values than
	this session, so the command carries a value only when it differs from what the account gives a terminal. Before you
	write the command, print this session's `HOME` and that variable in your shell; an unset variable is a value. Write
	the command with no variable assignments except the following.
	- Write `HOME=<session HOME>` after the pipe, directly before `sh`, because only `sh` reads it, only when this
		session's `HOME` is not the account's home folder in the account database, or you cannot determine that folder.
		Print the account's home folder and compare it with the session's `HOME`, ignoring a trailing slash. For the
		account name, run `id -un`. On Linux, the account's home folder is the sixth field of the line that `getent passwd`
		prints for that name. On macOS, it is the value that follows `NFSHomeDirectory:` in what `dscl . -read` prints for
		the path `/Users/` followed by that name. On Windows, write no `HOME`: the entry scripts take the user's home from
		the user profile.
	- Add the harness-home variable the same way, with its session value, only when the session sets it to a value
		other than the default folder under this session's `HOME`. When the session leaves it unset, say in one sentence
		beside the command that the user should unset it first if their terminal exports it.
	- In PowerShell, which reads no `HOME`, the user instead sets the harness-home variable, to the session's harness
		home, in a statement before the `irm` command, only when the session sets it to a value other than the default
		folder under the user profile.

	After the user says the command is done, and before you rely on it, check that a version folder of CAT's plugin
	under the session's harness home now holds the launcher. When none does, the command acted on another harness
	home: ask the user for the command's printed output instead of continuing.
3. Run the launcher. Before a direct install command, apply any authorization instructions in
	`./cat-update/harness.md`.
	- When the user asks to install or update CAT to a release they name, run
		`<launcher> install --harness <h> <tag> --json`, with the release's tag such as `v1.1`. An install of another
		release moves the Java runtime, the installer and the plugin together.
	- When the user asks to go back to an earlier release, run `<launcher> install --harness <h> <tag> --json` with
		the tag of the release they name, such as `v1.1`. When they do not name one, ask the user which release to go back
		to. An install without a release never goes back to an earlier one.
	- When the user asks only whether a newer release exists, or which release is active, run
		`<launcher> status --harness <h> --json`, report what it prints, and stop. Its `version` names the active
		release; it does not look for a newer one, so when the user asked about a newer release, say so and offer to run the
		install below, which installs the latest approved release when it is newer. When its `installed` field is
		false, CAT's plugin is absent: say so, and offer to install it.
	- Otherwise, including when the user asks to install or update CAT without naming a release, or when CAT's plugin
		was removed by other means, first run `<launcher> status --harness <h> --json`. When its successful installed
		status supplies `update_command`, execute that complete shell text character for character, without adding
		another output wrapper, arguments or commands. It installs the latest approved release or repairs the active one.
		When installed status omits `update_command`, report its `message` and give the user the entry command from
		step 2 to run in their terminal, then ask them to restart the harness after repair. Do not construct an update
		command from a launcher path in that case.
		When status reports `installed` as false, use the direct command `<launcher> install --harness <h> --json`.
		Handle a failed status as step 4 directs.
4. Because the command ends with `--json`, the launcher prints one line of JSON. Act on its `result` field:
	- `installed`: tell the user that the release that `version` names is installed and registered.
	- `updated`: tell the user that the release that `version` names replaced the one that `previous_version` names.
		When `previous_version` equals `version`, no other release was installed: tell the user that the install repaired
		the active release by adding the settings entries that the harness's configuration lacked.
	- After `installed` or `updated`, in Codex follow the post-install handoff in the session's CAT Environment
		guidance. In Codex, the install may have deleted the CAT plugin folder that this session started with, so run and read
		nothing in it. In Claude Code, tell the user that the release takes effect once they restart or resume the session.
	- After `updated` with a `previous_version` that differs from `version`, and before your reply that ends the
		update, search the project's files, untracked and ignored files included, for paths into a version folder of
		CAT's plugin, written with `/` or `\`, such as a path that ends in `cat/1.0+b1a2b3c4d5e6/bin/wait-until`. In
		Claude Code's `plugins/cache`, the folder's name has `-` in place of `+`, such as `cat/1.0-b1a2b3c4d5e6`. A path
		is stale when it does not name `version` and either no longer exists, or lies under this harness's home and
		names `previous_version`. In a script, a configuration file or instructions that are still run or read, replace
		only the version folder's name in a stale path, keeping its `+` or `-` form and the rest of the path, after you
		check that the resulting path exists. Leave records of past runs, such as logs and reports, as they are, and
		change nothing in another session's directory or in another checkout nested in the project. Tell the user which
		files you changed, and which old paths you left and why.
	- When the user says that an install or update command that you gave them has finished, take `version` from
		`status` and repoint stale paths the same way.
	- `up_to_date`: tell the user that the active CAT release, which `version` names, is already the release they asked
		for, so no other release was installed.
	- `refused` with a `consent_command` field: the operation needs a change to the harness's settings that only the
		user can allow, and it changed nothing. End your turn with a reply that explains its `message` to the user in
		plain words and asks whether they allow the change. Only when the user answers yes, run the command that
		`consent_command` holds, character for character as printed. The harness asks the user to approve that command
		before it runs, because it gives the user's permission; in Codex, ask to run it outside the sandbox. When they
		answer no, or decline the harness's approval, do not run it again, and tell them what the message says does not
		work without the change.
	- `refused` with a recorded and a current home folder in its `message`: another environment than the one that
		installed this harness home ran the command, and it changed nothing. Report the `message` with both commands that it
		gives, character for character, each in its own code block: the command that keeps the recorded environment, which
		the user runs from that environment, and the command that holds `--switch-environment`, which makes the current
		environment the only one that uses this harness home. Run neither command yourself unless the user asks to make
		this environment the one that uses the harness home. When they ask, run the command that holds
		`--switch-environment`, character for character, with `--json` added at its end. The harness asks the user to
		approve it before it runs, because it changes which sessions the harness home protects. When they do not ask,
		say that sessions started with the recorded values keep their protection only while the recorded environment
		installs.
	- `refused`: CAT's release policy or its data structures rejected the operation, and the active installation is
		unchanged. Report its `message`, and do not try to install the release in any other way. When the message tells
		the user to run the entry command again, give the user that command as step 2 describes. When the message says
		that the latest release is older than the active one, run `<launcher> install --harness <h> <tag> --json` for an older
		release only when the user asked for that release. When the message says that CAT's data structures changed
		between the releases and are not backward compatible, the earlier release would lose the user's data: report the
		message to the user as it is, and do not retry the install or go back in any other way.
	- `download_failed`: report its `message`.
	- `failed`: an unexpected error stopped the operation after it may have changed the installation. Report its
		`message` and the selected `version`, when present. Retry only when the user asks, starting at step 1 so that a
		removed launcher uses the entry-command recovery in step 2. When the result has a `next_command` field, give
		the user that command, character for character, as the command that completes the installation.
	- `locked`: report that another operation on CAT is running, and that the user can ask again once it finishes.
	- `usage`: report its `message` as a defect in CAT.

	Any result may carry `notices`, which are sentences about what CAT changed or left as it was, and `warnings`, which
	are sentences about something that did not go as intended. Report every sentence of `notices`, then every one of
	`warnings`, in the user's language and without dropping any, and start each warning with a warning sign so that the
	user does not take it for the result's own message. Do this for every result.

	Any result may carry an `aot_cache` field, which says whether CAT prepared a start-up cache for the plugin. A false
	value is never a failure. Do not mention `aot_cache` to the user unless they ask about it; if they do, say that
	true means the cache was prepared and false means sessions start a little slower.

	When the launcher prints anything else, report its output.

When the user or the harness denies an approval request, report the denial and end the update attempt. Do not offer
another path to run the denied command.

When the tool cannot request required approval, the harness reports a sandbox write restriction, or the launcher
exits with status 77 or returns `not_writable`, prepare the entry command from step 2 with the exact release tag if the
user named one. Then end your turn with a reply that names that path if the result names one in `paths`, explains
what prevented the update, and shows that entry command in its own code block. Ask the user to run the command in a
terminal outside the sandbox or, in Claude Code only, at the prompt prefixed with `! `. Ask them to restart the harness
after repair. Do no other work in that turn. Do not run it again with other permissions or through a different tool.
