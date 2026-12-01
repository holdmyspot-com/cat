# Commands for the User to Run

## Design Goals

- A command that the user runs in a shell other than this session's tool shell acts on the same harness home, project
	and user directories as this session, and sets only the environment values it needs to do so.
- The user can tell which parts of the command are required and which are a precaution.
- Session values carried into the command reach the user's shell without transcription.
- The session relies on the command's effect only after confirming it at the session's own paths.

## Guidance

Apply this when you tell the user to run a command in their own terminal or in any shell outside this session's tool
shell, whether the command appears in a reply, a document, a skill, or a rule. The user's terminal can have a different
`HOME` and different harness variables than this session. Without them the command acts on the account's global
harness home (for example `~/.claude`) instead of this session's.

1. Trace what the command reads. Read the command and every script it runs (for a downloaded installer, read the
	script's source). List each environment variable that chooses a path, account, harness or other target, with the
	line that reads it and the default it falls back to. For the CAT release installers `claude-installer.sh` and
	`codex-installer.sh`, the harness folder comes from `CLAUDE_CONFIG_DIR`, else `$HOME/.claude`, for Claude Code, and
	from `CODEX_HOME`, else `$HOME/.codex`, for Codex.
2. Read the session's value of each listed variable from the session, for example with `printenv NAME` in the tool
	shell; "unset" is a value. Do not use a remembered or assumed value.
3. Determine which variables the command needs:
	- Set `HOME`, with the session's value, only when the session's `HOME` is not the account's home folder in the
	  account database, or that folder cannot be determined: a terminal that the account opens has the account's home
	  folder as its `HOME`, so only then would the command act elsewhere. Print the session's `HOME` and the account's
	  home folder and compare them, ignoring a trailing slash. On Linux, the account's home folder is
	  `getent passwd "$(id -un)" | cut -d: -f6`. On macOS, it is the value that
	  `dscl . -read "/Users/$(id -un)" NFSHomeDirectory` prints after `NFSHomeDirectory:`. On Windows, a command that
	  reads the user profile needs no `HOME`.
	- Set another variable that the command reads, with the session's value, only when the session's value is not the
	  default that the script derives from the session's `HOME`, which the terminal then has. Omit it when the
	  session's value equals that default, including when the session leaves it unset and the script's default gives
	  the session's path.
	- Put the assignments on the command that runs the script (`curl … | HOME=… sh`), not on an earlier stage of
	  a pipeline that never reads them.
	- When the user's terminal could plausibly hold an overriding value for an omitted variable, such as an exported
	  `CLAUDE_CONFIG_DIR`, say so in one sentence beside the command ("if your terminal exports `CLAUDE_CONFIG_DIR`,
	  unset it first"). Do not add the variable to the command: that presents a precaution as a requirement.
	- A command whose every target is named by an explicit path or argument, and that reads no variable to choose a
	  target, needs no assignments.
4. When the handoff needs values from this session, use code to read them, quote them for the receiving shell, and
	write the complete command to a file that shell can read. Give the user the path and the shell to run it in.
	Verify that the file is readable from that shell. If a shared path is unavailable, deliver the generated file
	through a store the user can reach. If neither is available, report which setting must reach the user's shell
	before the operation can proceed.
5. After the user reports that the command finished, and before relying on its effect, check the effect at the
	session's paths: inspect the artifact the command was to create or change under the session's harness home or project
	directory (for an installer, the installed plugin and its version). If it is absent or unchanged, the command acted on
	another environment: ask the user for the command's printed output instead of continuing as if it had succeeded.

For example, suppose a session runs with `HOME=/srv/agent/home`, which differs from the account's home folder
`/home/alice` in the account database, `CLAUDE_CONFIG_DIR` unset and `CODEX_HOME=/srv/agent/home/.codex` (read the
current values first). Then `HOME=/srv/agent/home` alone is the right setup command for both harnesses:
`curl -fsSL <claude-installer.sh URL> | HOME=/srv/agent/home sh`, and the same with the `codex-installer.sh` URL.
`CODEX_HOME` and `CLAUDE_CONFIG_DIR` are omitted because the entry scripts derive them from `HOME` and the session's
values equal what they derive. These paths illustrate the form; use the values that the session prints.
