---
description: Use when the user asks to install or update CAT from the local build of this repository, or to test a local build in a harness.
allowed-tools: [Bash]
---
<!--
Copyright (c) 2026 Gili Tzabari. All rights reserved.
Licensed under the CAT Commercial License.
See LICENSE.md in the project root for license terms.
-->

# Update CAT from the local repository

This skill is CAT's update rule, `client/common/rules/src/main/resources/rules/include/common/cat-update.md`, with one
change: the source. The update rule installs a published release with the installer that the active plugin holds. This
skill builds the checkout, then installs the tree it built with that tree's own installer. Everything else is the same
as the update rule: the way the launcher is called, the result handling, the refusals and the approvals. Keep the two
in step. When the update rule changes, change this skill the same way.

Wherever these instructions write `<h>`, write the harness the user names, `claude` or `codex`. When the user names
none, use the harness of this session. When the user asks for both, build once, because one build writes both trees, and run steps 2 to 4 once for each.

## Guidance

1. Build the checkout, then find the tree's installer. Run the commands from the repository root. Resolve it to an
	absolute path first.
	- Build with the repository's supported entry point, `client/mvnw -q -f client/pom.xml verify`, without skipping
		tests or linters. The build writes each harness's plugin tree to
		`client/common/distribution/target/runtime/<h>/`. When the build fails, report which test or check failed and end
		the attempt: an install never uses a tree from a failed build, or one from an earlier build that the user did
		not ask for.
	- The trusted installer's launcher is `bin/installer` in that tree, on Linux and macOS, and `bin\installer.ps1` on
		Windows, in PowerShell or Git Bash. `<launcher>` stands for its absolute path; on Windows it stands for the
		command `powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File` followed by that path in double
		quotes.
	- Write the launcher's absolute path literally in every command that runs it, because the user's permission
		entries match that exact text. Except for a complete command returned by the installer, write each such command
		as the launcher followed by its arguments only: no variable, `cd`, environment assignment, redirection, pipe or
		chain of commands. End each such command with
		`--json`, after the operation and its arguments, never before the operation. The permission entries for an
		installed launcher do not cover the launcher of this tree, so the harness asks the user to approve the first
		command that runs it.
	- The tree's version is `1.0+b` followed by the first 12 hexadecimal digits of the checkout's `HEAD`, and it does not
		change when the checkout has uncommitted changes. Say so when `git status` shows any, because the installed tree
		then holds changes that no version names.
2. When the launcher does not exist after a successful build, the build did not produce this harness's tree. End your
	turn with a reply that says so and names the folder that you looked in. There is no entry command for a local tree:
	do not download or run any release's installer or entry script instead.
3. Run the launcher. The harness home is the folder that the variable `CLAUDE_CONFIG_DIR` (for `claude`) or `CODEX_HOME`
	(for `codex`) names, and otherwise the folder `.claude` or `.codex` under `HOME`. Before you write the command, print
	this session's `HOME` and that variable in your shell; an unset variable is a value. Write the command with the
	harness home as an absolute path after `--home`, which comes before the operation:
	`<launcher> --home <harness home> install --harness <h> --json`
	- The command takes no release tag: the installer installs the tree that holds it. It replaces the files of the
		version folder, also when the folder already holds this version, so an install of a build of the same commit
		still replaces them. Before you repeat an install, check that no session uses that version folder, or that every
		such session works from its own copy of the files, and when one does not, ask the user to end it first. An
		install also replaces the runtime that a running request server uses, so the user restarts the harness after it.
	- Run it in a terminal outside the agent's sandbox, or through a route that the user has authorized for this exact
		launcher path, arguments and harness home. A writable plugin directory is no evidence that the install can run in
		this session, because a sandbox may allow file writes and still refuse the directory rename that an install
		makes. Do not use an install attempt to find out where it can run.
	- The install registers the tree through the harness's own program, `claude` or `codex`, which must be on `PATH`.
		When it is not, say so before you start the install.
	- Do not run `status` from the launcher of this tree: it derives its installation from where the launcher lies, and
		this tree is not in a harness, so it manages no installation. To report which version is active, before or
		after an install, find the installed version folder of CAT's plugin under the harness home and run `bin/installer`
		in it, as the update rule does: `<installed launcher> status --harness <h> --json`. It takes no `--home`. When no
		version folder holds a launcher, CAT's plugin is not installed for this harness, and the install in this step
		is what installs it.
	- Do not run the installed launcher's release-update command: it installs a published release and replaces this
		tree. Use this skill only for the local tree.
4. Because the command ends with `--json`, the launcher prints one line of JSON. Act on its `result` field:
	- `installed`: tell the user that the tree that `version` names is installed and registered.
	- `updated`: tell the user that the tree that `version` names replaced the one that `previous_version` names. When
		`previous_version` equals `version`, no other version was installed: tell the user that the install replaced the
		files of the active version, and, when the result says so, repaired it by adding the settings entries that the
		harness's configuration lacked.
	- After `installed` or `updated`, before you report success, run the installed launcher's
		`status --harness <h> --json` as step 3 describes, and check that its `version` is the one the install
		reported and that `consistent` is true. A partial failure can leave the marketplace updated while the active
		cache is unchanged. When the check fails, report both results, keep any pending-permissions marker, and finish
		through the outside route that step 3 names: restarting alone, or clearing a marker, does not repair that state.
	- After `installed` or `updated`, in Codex follow the post-install handoff in the session's CAT Environment
		guidance. In Claude Code, tell the user that the tree takes effect once they restart or resume the session.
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
	- `up_to_date`: tell the user that the active version, which `version` names, is already the one that was asked for,
		and that the install changed nothing. A local install replaces the files of a version folder that already holds
		its version, so this result is not expected; say that it is unexpected.
	- `refused` with a `consent_command` field: the operation needs a change to the harness's settings that only the
		user can allow, and it changed nothing. End your turn with a reply that explains its `message` to the user in
		plain words and asks whether they allow the change. Only when the user answers yes, run the command that
		`consent_command` holds, character for character as printed. The harness asks the user to approve that command
		before it runs, because it gives the user's permission; in Codex, ask to run it outside the sandbox. When they
		answer no, or decline the harness's approval, do not run it again, and tell them what the message says does not
		work without the change.
	- `refused` with a recorded and a current home folder in its `message`: another environment than the one that
		installed this harness home ran the command, and it changed nothing. Report the `message` with both commands that
		it gives, character for character, each in its own code block: the command that keeps the recorded environment,
		which the user runs from that environment, and the command that holds `--switch-environment`, which makes the
		current environment the only one that uses this harness home. Run neither command yourself unless the user asks
		to make this environment the one that uses the harness home. When they ask, run the command that holds
		`--switch-environment`, character for character, with `--json` added at its end. The harness asks the user to
		approve it before it runs, because it changes which sessions the harness home protects. When they do not ask,
		say that sessions started with the recorded values keep their protection only while the recorded environment
		installs.
	- `refused`: CAT's release policy or its data structures rejected the operation, and the active installation is
		unchanged. Report its `message`, and do not try to install the tree in any other way. When the message tells
		the user to run an entry command again, say that a local tree has none, and report the message as it is. When the
		message says that CAT's data structures changed between the versions and are not backward compatible, the
		earlier tree would lose the user's data: report the message to the user as it is, and do not retry the install
		or go back in any other way. When it says that this tree is older than the active version, report that, and
		install it only when the user asked for an older checkout.
	- `download_failed`: report its `message`. A local install downloads nothing, so also say that this is unexpected.
	- `failed`: an unexpected error stopped the operation after it may have changed the installation. Report its
		`message` and the selected `version`, when present. Retry only when the user asks, starting at step 1. When the
		result has a `next_command` field, give the user that command, character for character, as the command that
		completes the installation.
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

When the user or the harness denies an approval request, report the denial and end the install attempt. Do not offer
another path to run the denied command.

When the tool cannot request required approval, the harness reports a sandbox write restriction, or the launcher exits
with status 77 or returns `not_writable`, end your turn with a reply that names the path if the result names one in
`paths`, explains what prevented the install, and shows the exact command of step 3 in its own code block. Ask the user
to run it in a terminal outside the sandbox or, in Claude Code only, at the prompt prefixed with `! `, and to restart
the harness afterwards. Do no other work in that turn. Do not run it again with other permissions or through a
different tool.
