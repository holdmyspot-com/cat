#!/usr/bin/env bats

# Tests how the release's entry script codex-installer.sh runs the installer's install for Codex, from installing for
# Codex in any shell to choosing Codex's home as the harness home, how it refuses Windows, where PowerShell installs
# Codex, and the PowerShell command that it prints for that, that the generated Codex hook launchers give their programs
# the event that Codex runs them with on this platform and pass the response through, that each command of the hooks'
# manifest starts its hook, that the PostToolUse command passes on only the events of run-part and read-part, that each
# POSIX hook launcher gives its program the caller's environment, and that the run-part command of the read-file rule
# reaches the plugin's run-part. The programs' own behavior is tested in Java.

bats_require_minimum_version 1.5.0

load bootstrap-helpers
load windows-helpers

# Runs a generated Codex hook the way that Codex runs it on this platform: on Windows, PowerShell starts the hook's .cmd
# launcher with the call operator, as the hook's commandWindows does, because the Windows plugin has no POSIX launchers;
# elsewhere, the shell starts the hook's .sh launcher, as its command does.
#
# Arguments:
#   $1 - The hook's name, such as session-start.
#   $2 - The event, which the hook reads from its standard input.
#   $3 - The plugin's root directory; the generated Codex plugin when absent.
#
# Environment:
#   GENERATED_RUNTIME_DIRECTORY - The directory of the plugins that the build generated.
#   FAKE_BIN - The directory of the fake programs, which PATH searches first.
#   HOME - The user's home directory, which Codex gives a Windows hook as USERPROFILE instead.
#
# Output:
#   Writes the hook's standard output and standard error.
#
# Exit status:
#   Returns the hook's exit status.
codex_hook()
{
	local runtime="${3:-${GENERATED_RUNTIME_DIRECTORY}/codex}"
	case "$(current_platform)" in
		windows-*)
			printf '%s\n' "$2" | powershell_command "& \"\$env:PLUGIN_ROOT\\hooks\\$1.cmd\"" \
				"PATH=${FAKE_BIN}:${PATH}" "PLUGIN_ROOT=$(cygpath -w "${runtime}")" "USERPROFILE=$(cygpath -w "${HOME}")"
			;;
		*)
			printf '%s\n' "$2" | env PATH="${FAKE_BIN}:${PATH}" PLUGIN_ROOT="${runtime}" "${runtime}/hooks/$1.sh"
			;;
	esac
}

# The script's harness is fixed, so a shell that names Claude Code, or both harnesses, does not change it
# Requirement: R-I72
@test "entry script installs CAT for Codex whichever harness the shell belongs to" {
	simulate_posix_platform
	export PATH="${FAKE_BIN}:${PATH}"
	create_fake_release

	for environment in "CODEX_THREAD_ID=019a0000-0000-7000-8000-000000000000" "CLAUDECODE=1" \
		"CLAUDECODE=1 CODEX_THREAD_ID=019a0000-0000-7000-8000-000000000000"; do
		# shellcheck disable=SC2086
		run env ${environment} sh -c 'curl -fsSL "$1" | sh' sh "$(entry_url codex)"

		[ "${status}" -eq 0 ]
		expect_install_ran_for codex "${CODEX_HOME}"
	done
}

@test "entry script gives install the default Codex home when CODEX_HOME is unset" {
	simulate_posix_platform
	export PATH="${FAKE_BIN}:${PATH}"
	create_fake_release
	unset CODEX_HOME

	run single_command codex

	[ "${status}" -eq 0 ]
	expect_install_ran_for codex "${HOME}/.codex"
}

# The Windows Codex plugin has only PowerShell launchers, so under Git Bash codex-installer.sh could not run its installer
# Requirement: R-I72
@test "entry script refuses Codex on Windows before downloading and gives the PowerShell command that installs it" {
	create_fake_release
	export PATH="${FAKE_BIN}:${PATH}"
	create_fake_uname MINGW64_NT-10.0-26100 x86_64

	run single_command codex

	[ "${status}" -eq 1 ]
	[[ "${output}" == *"  \$env:CODEX_HOME='${CODEX_HOME}'; irm ${RELEASE_DOWNLOAD_URL}/codex-installer.ps1 | iex"* ]]
	[ "$(cat "${URL_LOG}")" = "$(entry_url codex)" ]
	[ ! -e "${INSTALL_ARGUMENTS}" ]
	[ -z "$(ls -A "${TMPDIR}")" ]
}

# The commands that the entry script prints are for a terminal that may have another environment than this process
# These tests refuse Codex on Windows, where the script prints a command, and read the command from the refusal
refuse_codex_on_windows()
{
	create_fake_release
	export PATH="${FAKE_BIN}:${PATH}"
	create_fake_uname MINGW64_NT-10.0-26100 x86_64

	run single_command codex

	[ "${status}" -eq 1 ]
}

# Requirement: R-I72
@test "entry script's PowerShell command for Codex on Windows omits the default Codex home" {
	export CODEX_HOME="${HOME}/.codex"

	refuse_codex_on_windows

	[[ "${output}" == *"  irm ${RELEASE_DOWNLOAD_URL}/codex-installer.ps1 | iex"* ]]
	[[ "${output}" != *'$env:'* ]]
}

@test "entry script's PowerShell command for Codex on Windows prints the plain command when no Codex home is set" {
	export HOME
	HOME="$(eval "printf '%s' ~$(id -un)")"
	unset CODEX_HOME

	refuse_codex_on_windows

	[[ "${output}" == *"  irm ${RELEASE_DOWNLOAD_URL}/codex-installer.ps1 | iex"* ]]
	[[ "${output}" != *'$env:'* ]]
}

@test "entry script's PowerShell command for Codex on Windows omits a default Codex home that ends in a slash" {
	export HOME
	HOME="$(eval "printf '%s' ~$(id -un)")"
	export CODEX_HOME="${HOME}/.codex/"

	refuse_codex_on_windows

	[[ "${output}" == *"  irm ${RELEASE_DOWNLOAD_URL}/codex-installer.ps1 | iex"* ]]
	[[ "${output}" != *'$env:'* ]]
}

# Requirement: R-I72
@test "entry script's PowerShell command for Codex on Windows sets only a Codex home that is not the default one" {
	export HOME
	HOME="$(eval "printf '%s' ~$(id -un)")"
	export CODEX_HOME="${TEST_ROOT}/elsewhere"
	export CLAUDE_CONFIG_DIR="${TEST_ROOT}/claude elsewhere"

	refuse_codex_on_windows

	[[ "${output}" == *"  \$env:CODEX_HOME='${CODEX_HOME}'; irm ${RELEASE_DOWNLOAD_URL}/codex-installer.ps1 | iex"* ]]
	[[ "${output}" != *"CLAUDE_CONFIG_DIR"* ]]
	[[ "${output}" != *"\$env:HOME"* ]]
}

@test "entry script quotes a Codex home with an apostrophe in the PowerShell command so that PowerShell reads it unchanged" {
	export CODEX_HOME="${TEST_ROOT}/it's home"

	refuse_codex_on_windows

	# PowerShell writes an apostrophe inside a single-quoted string as two apostrophes
	[[ "${output}" == *"  \$env:CODEX_HOME='${TEST_ROOT}/it''s home'; irm ${RELEASE_DOWNLOAD_URL}/codex-installer.ps1 | iex"* ]]
}

@test "generated Codex SessionStart launcher gives its program the event from standard input and passes the response through" {
	project="${TEST_ROOT}/generated session project"
	mkdir -p "${project}/.cat/rules/common"
	printf 'project session rule\n' > "${project}/.cat/rules/common/session.md"
	write_codex_rollout 123e4567-e89b-12d3-a456-426614174000 "${project}"

	run codex_hook session-start \
		"{\"cwd\":\"$(json_path "${project}")\",\"session_id\":\"123e4567-e89b-12d3-a456-426614174000\"}"

	[ "${status}" -eq 0 ]
	[[ "${output}" == *'"hookSpecificOutput"'* ]]
	# The rules hold the rule of the project that the event's session names only when the event reached the program
	context_file=$(printf '%s\n' "${output}" | sed -n 's/.*rules for this session are in `\([^`]*\)`.*/\1/p')
	grep -F "project session rule" "${context_file}"
}

@test "generated Codex SubagentStart launcher gives its program the event from standard input and passes the response through" {
	project="${TEST_ROOT}/generated subagent project"
	mkdir -p "${project}/.cat/rules/codex"
	printf '%s\n' '---' 'agents: ["cat:reviewer"]' '---' 'reviewer rule' > "${project}/.cat/rules/codex/reviewer.md"
	write_codex_rollout 123e4567-e89b-12d3-a456-426614174000 "${project}"

	session='"session_id":"123e4567-e89b-12d3-a456-426614174000"'
	run codex_hook subagent-start "{\"cwd\":\"$(json_path "${project}")\",\"agent_type\":\"cat:reviewer\",${session}}"

	[ "${status}" -eq 0 ]
	[[ "${output}" == *'"hookEventName":"SubagentStart"'* ]]
	# The response holds the project's rule for the agent type that the event names only when the event reached the
	# program
	[[ "${output}" == *"reviewer rule"* ]]
}

# An event of a shell command that runs run-part, with text that is not ASCII
PART_EVENT='{"tool_input":{"command":"run-part café —"}}'
# The byte-order mark that Windows PowerShell 5.1 can put before the text that it pipes to a program, which run-part and
# the hooks' reader of the event ignore at the start of their input
PIPED_MARK=$'\xEF\xBB\xBF'

# Runs a command of a Codex plugin's hooks manifest the way that Codex runs it on this platform: Codex writes the
# plugin's root directory in place of ${PLUGIN_ROOT}, sets the environment variable PLUGIN_ROOT to it, and runs the
# hook's commandWindows in PowerShell on Windows, and its command in a POSIX shell elsewhere.
#
# Arguments:
#   $1 - The plugin's root directory, which holds hooks/hooks.json.
#   $2 - The hook's event, such as SessionStart.
#   $3 - The position of the hook among the event's hooks, from 0.
#   $4 - The event, which the command reads from its standard input.
#
# Output:
#   Writes the command's standard output and standard error.
#
# Exit status:
#   Returns the command's exit status.
codex_manifest_command()
{
	local field=command root="$1"
	case "$(current_platform)" in
		windows-*)
			field=commandWindows
			root=$(cygpath -w "$1")
			;;
	esac
	local command
	# jq reads the manifest from its standard input: Git Bash converts a path argument of a Windows program such as jq
	# to the path's Windows form, but not a path that holds a quote, which the program then cannot open
	command=$(jq -r --arg event "$2" --argjson index "$3" --arg field "${field}" \
		'[.hooks[$event][].hooks[]][$index][$field]' < "$1/hooks/hooks.json" | tr -d '\r')
	# shellcheck disable=SC2016 # The placeholder that Codex replaces, not an expansion
	local placeholder='${PLUGIN_ROOT}'
	command="${command//"${placeholder}"/"${root}"}"
	case "$(current_platform)" in
		windows-*) printf '%s\n' "$4" | powershell_command "${command}" "PLUGIN_ROOT=${root}" ;;
		*) printf '%s\n' "$4" | env PLUGIN_ROOT="${root}" sh -c "${command}" ;;
	esac
}

# Replaces a program of a Codex plugin's bin folder, in the form that the plugin's hooks start on this platform, with
# one that prints a line and then copies its standard input to its standard output.
#
# Arguments:
#   $1 - The plugin's root directory.
#   $2 - The program's name, such as session-start.
#   $3 - The line that the program prints first.
#
# Side effects:
#   Writes $1/bin/$2.cmd on Windows and $1/bin/$2 elsewhere.
replace_codex_program()
{
	case "$(current_platform)" in
		windows-*)
			printf '@echo off\r\necho %s\r\nfindstr "^"\r\nexit /b 0\r\n' "$3" > "$1/bin/$2.cmd"
			;;
		*)
			printf '#!/bin/sh\necho %s\ncat\n' "$3" > "$1/bin/$2"
			chmod +x "$1/bin/$2"
			;;
	esac
}

@test "each generated Codex hook command starts its hook from a path with a space, a quote and a dollar sign" {
	plugin="${TEST_ROOT}/cat plugin's \$HOME hooks"
	mkdir -p "${plugin}/bin"
	cp -R "${GENERATED_RUNTIME_DIRECTORY}/codex/hooks" "${plugin}/hooks"
	commands=0
	for event in $(jq -r '.hooks | keys_unsorted[]' < "${plugin}/hooks/hooks.json" | tr -d '\r'); do
		case "${event}" in
			SessionStart) program="session-start" ;;
			SubagentStart) program="subagent-start" ;;
			# The next test runs this hook, whose command starts Java only for some events
			PostToolUse) continue ;;
			*)
				printf 'The manifest names an unknown event: %s\n' "${event}"
				false
				;;
		esac
		replace_codex_program "${plugin}" "${program}" "started ${program}"
		hooks=$(jq --arg event "${event}" '[.hooks[$event][].hooks[]] | length' < "${plugin}/hooks/hooks.json" |
			tr -d '\r')
		for ((index = 0; index < hooks; ++index)); do
			run --separate-stderr codex_manifest_command "${plugin}" "${event}" "${index}" "${PART_EVENT}"

			[ "${status}" -eq 0 ]
			[ "${output//$'\r'/}" = "started ${program}"$'\n'"${PART_EVENT}" ]
			commands=$((commands + 1))
		done
	done
	[ "${commands}" -eq 2 ]
}

@test "the generated Codex PostToolUse hook passes only a run-part or read-part event to the plugin's program" {
	plugin="${TEST_ROOT}/cat plugin's \$HOME hooks"
	mkdir -p "${plugin}/bin"
	cp -R "${GENERATED_RUNTIME_DIRECTORY}/codex/hooks" "${plugin}/hooks"
	replace_codex_program "${plugin}" post-tool-use started
	read_part_event="${PART_EVENT/run-part/read-part}"

	run --separate-stderr codex_manifest_command "${plugin}" PostToolUse 0 "${PART_EVENT}"

	[ "${status}" -eq 0 ]
	output="${output//$'\r'/}"
	[ "${output}" = "started"$'\n'"${PART_EVENT}" ] || [ "${output}" = "started"$'\n'"${PIPED_MARK}${PART_EVENT}" ]

	run --separate-stderr codex_manifest_command "${plugin}" PostToolUse 0 "${read_part_event}"

	[ "${status}" -eq 0 ]
	output="${output//$'\r'/}"
	[ "${output}" = "started"$'\n'"${read_part_event}" ] ||
		[ "${output}" = "started"$'\n'"${PIPED_MARK}${read_part_event}" ]

	run --separate-stderr codex_manifest_command "${plugin}" PostToolUse 0 '{"tool_input":{"command":"ls"}}'

	[ "${status}" -eq 0 ]
	[ -z "${output}" ]
}

@test "the generated Codex read-file rule's run-part command reaches run-part from a path with a quote" {
	plugin="${TEST_ROOT}/cat-o'brien plugin"
	cp -R "${GENERATED_RUNTIME_DIRECTORY}/codex" "${plugin}"
	project="${TEST_ROOT}/read-file project"
	mkdir -p "${project}"
	write_codex_rollout 123e4567-e89b-12d3-a456-426614174000 "${project}"

	run --separate-stderr codex_hook session-start \
		"{\"cwd\":\"$(json_path "${project}")\",\"session_id\":\"123e4567-e89b-12d3-a456-426614174000\"}" "${plugin}"

	[ "${status}" -eq 0 ]
	# The agent writes its command in place of <command> in the rule's first code block, which runs run-part
	block=$(printf '%s\n' "${output}" | jq -r '.hookSpecificOutput.additionalContext' | tr -d '\r' |
		awk '/^```/ { if (inside) exit; inside = 1; next } inside')
	block="${block//<command>/Get-Content notes.md}"
	case "$(current_platform)" in
		windows-*)
			printf '@findstr "^"\r\n' > "${plugin}/bin/run-part.cmd"
			run --separate-stderr powershell_command "${block}" < /dev/null
			;;
		*)
			printf '#!/bin/sh\ncat\n' > "${plugin}/bin/run-part"
			run --separate-stderr sh -c "${block}" < /dev/null
			;;
	esac

	[ "${status}" -eq 0 ]
	output="${output//$'\r'/}"
	[ "${output#"${PIPED_MARK}"}" = "Get-Content notes.md" ]
}

# The caller's variables include the names that the launchers once used for their own working values, and a
# variable that the caller has not set must not reach the program either
# Requirement: R-I65
@test "each generated Codex POSIX hook launcher gives its program the caller's environment unchanged" {
	case "$(current_platform)" in
		windows-*) skip "the Windows Codex plugin has only batch hook launchers" ;;
	esac
	plugin="${TEST_ROOT}/cat plugin hooks"
	mkdir -p "${plugin}/bin"
	cp -R "${GENERATED_RUNTIME_DIRECTORY}/codex/hooks" "${plugin}/hooks"
	local names=(plugin_dir event)
	local program caller_state arguments expected variable
	for program in session-start subagent-start post-tool-use; do
		# The program reads its event and writes the environment that it received
		printf '#!/bin/sh\ncat > /dev/null\nexec env\n' > "${plugin}/bin/${program}"
		chmod +x "${plugin}/bin/${program}"
		for caller_state in set empty unset; do
			arguments=()
			for variable in "${names[@]}"; do
				case "${caller_state}" in
					set) arguments+=("${variable}=the caller's ${variable}") ;;
					empty) arguments+=("${variable}=") ;;
					unset) arguments+=(-u "${variable}") ;;
				esac
			done
			# The environment that the program receives when the caller starts it without the launcher
			expected=$(env "${arguments[@]}" "${plugin}/bin/${program}" <<<"${PART_EVENT}" | comparable_environment)

			# The PostToolUse launcher passes only an event that names run-part or read-part to its program
			run env "${arguments[@]}" "${plugin}/hooks/${program}.sh" <<<"${PART_EVENT}"

			[ "${status}" -eq 0 ]
			[ "$(printf '%s\n' "${output}" | comparable_environment)" = "${expected}" ]
		done
	done
}
