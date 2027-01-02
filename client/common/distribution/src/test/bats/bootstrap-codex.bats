#!/usr/bin/env bats

# Tests how the release's entry script codex-installer.sh runs the installer's install for Codex, from installing for
# Codex in any shell to choosing Codex's home as the harness home, how it refuses Windows, where PowerShell installs
# Codex, and the PowerShell command that it prints for that, that each command of the plugin's hooks manifest starts its
# hook, that the PostToolUse command passes on only the events of run-part and read-part and
# those of cut results, and that the Codex plugin's
# own POSIX hook launcher gives its program the caller's environment and passes its exit status through, and that the
# session-start hook launcher gives the user Codex's entry command when its program fails. A stub stands in for each
# program that a hook launcher starts, whose own behavior is tested in Java.

bats_require_minimum_version 1.5.0

load bootstrap-helpers
load windows-helpers
load caller-path-helpers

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

# Requirement: R-I198
@test "entry script refuses Codex on Windows ARM64 as on x64, before downloading, and gives the PowerShell command" {
	create_fake_release
	export PATH="${FAKE_BIN}:${PATH}"
	create_fake_uname MINGW64_NT-10.0-26100 aarch64

	run single_command codex

	[ "${status}" -eq 1 ]
	[[ "${output}" == *"On Windows, CAT installs Codex from PowerShell"* ]]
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
	command=$(manifest_commands "$1/hooks/hooks.json" "$2" "${field}" | sed -n "$(($3 + 1))p")
	# shellcheck disable=SC2016 # The placeholder that Codex replaces, not an expansion
	local placeholder='${PLUGIN_ROOT}'
	# The assignment is not in double quotes, because bash 3.2, which macOS ships, leaves the quotes around the
	# replacement in the text when the whole substitution is in double quotes
	command=${command//"${placeholder}"/"${root}"}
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

@test "each Codex hook command starts its hook from a path with a space, a quote and a dollar sign" {
	plugin="${TEST_ROOT}/cat plugin's \$HOME hooks"
	install_plugin_hooks codex "${plugin}"
	commands=0
	for event in $(manifest_events "${plugin}/hooks/hooks.json"); do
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
		hooks=$(manifest_commands "${plugin}/hooks/hooks.json" "${event}" command | wc -l)
		for ((index = 0; index < hooks; ++index)); do
			run --separate-stderr codex_manifest_command "${plugin}" "${event}" "${index}" "${PART_EVENT}"

			[ "${status}" -eq 0 ]
			[ "${output//$'\r'/}" = "started ${program}"$'\n'"${PART_EVENT}" ]
			commands=$((commands + 1))
		done
	done
	[ "${commands}" -eq 2 ]
}

@test "the Codex PostToolUse hook passes only a run-part, read-part or cut-result event to the plugin's program" {
	plugin="${TEST_ROOT}/cat plugin's \$HOME hooks"
	install_plugin_hooks codex "${plugin}"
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

	# A result of any command that holds one of Codex's two markers of a cut result
	for cut_event in \
		'{"tool_input":{"command":"ls"},"tool_response":"Warning: truncated output (original token count: 20000)"}' \
		'{"tool_input":{"command":"ls"},"tool_response":"a…120 tokens truncated…b"}'; do
		run --separate-stderr codex_manifest_command "${plugin}" PostToolUse 0 "${cut_event}"

		[ "${status}" -eq 0 ]
		output="${output//$'\r'/}"
		# Windows PowerShell 5.1 passes on the text that it decoded as UTF-8, so the event arrives unchanged
		[ "${output}" = "started"$'\n'"${cut_event}" ] || [ "${output}" = "started"$'\n'"${PIPED_MARK}${cut_event}" ]
	done

	# Other events, including ones that hold only part of a marker, do not start the program
	for other_event in '{"tool_input":{"command":"ls"}}' \
		'{"tool_input":{"command":"ls"},"tool_response":"Warning: 3 files; tokens truncated by the parser"}'; do
		run --separate-stderr codex_manifest_command "${plugin}" PostToolUse 0 "${other_event}"

		[ "${status}" -eq 0 ]
		[ -z "${output}" ]
	done
}

# The caller's variables include the names that the launchers once used for their own working values, and a
# variable that the caller has not set must not reach the program either. session-start.sh and subagent-start.sh are
# the hook launchers that every plugin shares, which the Claude tests run, so only the Codex plugin's own launcher is
# run here.
# Requirement: R-I65
@test "the Codex POSIX post-tool-use hook launcher gives its program the caller's environment unchanged" {
	case "$(current_platform)" in
		windows-*) skip "the Windows Codex plugin has only batch hook launchers" ;;
	esac
	plugin="${TEST_ROOT}/cat plugin hooks"
	install_plugin_hooks codex "${plugin}"
	local names=(plugin_dir event)
	local caller_state arguments expected variable
	# The program reads its event and writes the environment that it received
	printf '#!/bin/sh\ncat > /dev/null\nexec env\n' > "${plugin}/bin/post-tool-use"
	chmod +x "${plugin}/bin/post-tool-use"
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
		expected=$(env "${arguments[@]}" "${plugin}/bin/post-tool-use" <<<"${PART_EVENT}" | comparable_environment)

		# The launcher passes only an event that names run-part or read-part to its program
		run env "${arguments[@]}" "${plugin}/hooks/post-tool-use.sh" <<<"${PART_EVENT}"

		[ "${status}" -eq 0 ]
		[ "$(printf '%s\n' "${output}" | comparable_environment)" = "${expected}" ]
	done
}

@test "the Codex POSIX post-tool-use hook launcher passes its program's exit status through" {
	case "$(current_platform)" in
		windows-*) skip "the Windows Codex plugin has only batch hook launchers" ;;
	esac
	plugin="${TEST_ROOT}/cat plugin hooks"
	install_plugin_hooks codex "${plugin}"
	# The program reads its event and fails
	printf '#!/bin/sh\ncat > /dev/null\nexit 7\n' > "${plugin}/bin/post-tool-use"
	chmod +x "${plugin}/bin/post-tool-use"

	run "${plugin}/hooks/post-tool-use.sh" <<<"${PART_EVENT}"

	[ "${status}" -eq 7 ]
}

# A broken installation cannot load CAT's rules, so the user needs the command that repairs it without asking an agent
# Requirement: R-I215
@test "the session-start hook launcher gives the user Codex's entry command only when its program fails" {
	case "$(current_platform)" in
		windows-*) skip "the Windows Codex plugin starts its hooks through batch launchers" ;;
	esac
	plugin="${TEST_ROOT}/cat plugin hooks"
	install_plugin_hooks codex "${plugin}"
	printf '#!/bin/sh\necho started\nexit 3\n' > "${plugin}/bin/session-start"
	chmod +x "${plugin}/bin/session-start"

	run --separate-stderr "${plugin}/hooks/session-start.sh" < /dev/null

	[ "${status}" -eq 3 ]
	[ "${output}" = "started" ]
	printf '%s\n' "${stderr}" | grep -Fxq \
		"curl -fsSL https://github.com/holdmyspot-com/cat/releases/latest/download/codex-installer.sh | sh"

	printf '#!/bin/sh\necho started\n' > "${plugin}/bin/session-start"

	run --separate-stderr "${plugin}/hooks/session-start.sh" < /dev/null

	[ "${status}" -eq 0 ]
	[ "${output}" = "started" ]
	[ -z "${stderr}" ]
}

@test "the Codex PostToolUse hook launcher runs no program from a folder of the caller's PATH and gives its program the caller's PATH" {
	case "$(current_platform)" in
		windows-*) skip "the Windows Codex plugin has only batch hook launchers" ;;
	esac
	plugin="${TEST_ROOT}/cat plugin hooks"
	install_plugin_hooks codex "${plugin}"
	local planted="${TEST_ROOT}/planted"
	plant_programs "${planted}" sh env dirname cat
	# The program reads its event and writes the environment that it received
	printf '#!/bin/sh\n/bin/cat > /dev/null\nexec /usr/bin/env\n' > "${plugin}/bin/post-tool-use"
	chmod +x "${plugin}/bin/post-tool-use"
	# The launcher starts its program only for an event that names run-part or read-part
	CALLER_INPUT="${PART_EVENT}"

	assert_caller_path_only_passed_on "${planted}" 0 "${plugin}/hooks/post-tool-use.sh"
}

@test "the Codex PostToolUse hook launcher run by its bare name in its folder starts its plugin's program" {
	case "$(current_platform)" in
		windows-*) skip "the Windows Codex plugin has only batch hook launchers" ;;
	esac
	plugin="${TEST_ROOT}/cat plugin hooks"
	install_plugin_hooks codex "${plugin}"
	replace_codex_program "${plugin}" post-tool-use started
	cd "${plugin}/hooks"

	run /bin/sh post-tool-use.sh <<< "${PART_EVENT}"

	[ "${status}" -eq 0 ]
	[ "${output}" = "started"$'\n'"${PART_EVENT}" ]
}

# Some shells build no printf in, so that printf is a program that PATH finds. Bash with its printf disabled stands for
# such a shell.
@test "the Codex PostToolUse hook launcher takes no printf from the caller's PATH in a shell without a builtin one" {
	case "$(current_platform)" in
		windows-*) skip "the Windows Codex plugin has only batch hook launchers" ;;
	esac
	plugin="${TEST_ROOT}/cat plugin hooks"
	install_plugin_hooks codex "${plugin}"
	printf '#!/bin/sh\necho started\nexec /bin/cat\n' > "${plugin}/bin/post-tool-use"
	chmod +x "${plugin}/bin/post-tool-use"
	local planted="${TEST_ROOT}/planted"
	plant_programs "${planted}" printf

	run env -u BASH_ENV PATH="${planted}" "${BASH}" -c 'enable -n printf; . "$0"' "${plugin}/hooks/post-tool-use.sh" \
		<<< "${PART_EVENT}"

	[ ! -e "${planted}/ran" ]
	[ "${status}" -eq 0 ]
	[ "${output}" = "started"$'\n'"${PART_EVENT}" ]
}
