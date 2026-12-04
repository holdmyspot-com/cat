#!/usr/bin/env bats

# Tests how the release's entry script claude-installer.sh runs the installer's install for Claude Code, from installing
# for Claude Code in any shell to choosing Claude Code's configuration directory as the harness home, that the plugin's
# hook launchers reach their own programs with the caller's standard input and environment and pass the programs'
# output and exit status through, and that each command of the hooks' manifest starts its hook. A stub stands in for
# each program that a hook launcher starts, whose own behavior is tested in Java.

load bootstrap-helpers

# The script's harness is fixed, so a shell that names Codex, or both harnesses, does not change it
# Requirement: R-I72
@test "entry script installs CAT for Claude Code whichever harness the shell belongs to" {
	create_fake_release
	export PATH="${FAKE_BIN}:${PATH}"

	for environment in "CLAUDECODE=1" "CODEX_THREAD_ID=019a0000-0000-7000-8000-000000000000" \
		"CLAUDECODE=1 CODEX_THREAD_ID=019a0000-0000-7000-8000-000000000000"; do
		# shellcheck disable=SC2086
		run env ${environment} sh -c 'curl -fsSL "$1" | sh' sh "$(entry_url claude)"

		[ "${status}" -eq 0 ]
		expect_install_ran_for claude "${CLAUDE_CONFIG_DIR}"
	done
}

@test "entry script gives install the default Claude Code home when CLAUDE_CONFIG_DIR is unset" {
	create_fake_release
	export PATH="${FAKE_BIN}:${PATH}"
	unset CLAUDE_CONFIG_DIR

	run single_command claude

	[ "${status}" -eq 0 ]
	expect_install_ran_for claude "${HOME}/.claude"
}

# The event that Claude Code gives a hook on its standard input
HOOK_EVENT='{"cwd":"/work/project","session_id":"123e4567-e89b-12d3-a456-426614174000"}'

@test "each Claude hook launcher gives its program the event from standard input and the plugin's folder and passes its output and exit status through" {
	plugin="${TEST_ROOT}/cat plugin's hooks"
	install_plugin_hooks claude "${plugin}"
	local program
	for program in session-start subagent-start session-end; do
		# The program reports the folder that it was told about, copies the event to its output and fails
		cat > "${plugin}/bin/${program}" <<'SCRIPT'
#!/bin/sh
printf 'install=%s\n' "${CAT_INSTALL_DIR}"
cat
exit 7
SCRIPT
		chmod +x "${plugin}/bin/${program}"

		run sh -c 'printf "%s\n" "$1" | "$2"' sh "${HOOK_EVENT}" "${plugin}/hooks/${program}.sh"

		[ "${status}" -eq 7 ]
		[ "${output}" = "install=${plugin}"$'\n'"${HOOK_EVENT}" ]
	done
}

@test "each Claude hook command starts its hook from a path with a space and a quote" {
	plugin="${TEST_ROOT}/cat plugin's hooks"
	install_plugin_hooks claude "${plugin}"
	# Claude Code names the plugin's root directory with / separators on every platform
	root="${plugin}"
	if command -v cygpath >/dev/null 2>&1; then
		root=$(cygpath -m "${plugin}")
	fi
	# jq reads the manifest from its standard input: Git Bash converts a path argument of a Windows program such as jq
	# to the path's Windows form, but not a path that holds a quote, which the program then cannot open
	hooks="${plugin}/hooks/hooks.json"
	commands=0
	for event in $(jq -r '.hooks | keys_unsorted[]' < "${hooks}" | tr -d '\r'); do
		case "${event}" in
			SessionStart) program="session-start" ;;
			SubagentStart) program="subagent-start" ;;
			SessionEnd) program="session-end" ;;
			*)
				printf 'The manifest names an unknown event: %s\n' "${event}"
				false
				;;
		esac
		printf '#!/bin/sh\necho started %s\n' "${program}" > "${plugin}/bin/${program}"
		chmod +x "${plugin}/bin/${program}"
		count=$(jq --arg event "${event}" '[.hooks[$event][].hooks[]] | length' < "${hooks}" | tr -d '\r')
		for ((index = 0; index < count; ++index)); do
			command=$(jq -r --arg event "${event}" --argjson index "${index}" \
				'[.hooks[$event][].hooks[]][$index].command' < "${hooks}" | tr -d '\r')

			# Claude Code runs the command in a POSIX shell, Git Bash on Windows, which expands ${CLAUDE_PLUGIN_ROOT}
			run env CLAUDE_PLUGIN_ROOT="${root}" sh -c "${command}" < /dev/null

			[ "${status}" -eq 0 ]
			[ "${output}" = "started ${program}" ]
			commands=$((commands + 1))
		done
	done
	[ "${commands}" -eq 3 ]
}

# The caller's variables include the names that the launchers once used for their own working values, and a
# variable that the caller has not set must not reach the program either
# Requirement: R-I65
@test "each Claude hook launcher gives its program the caller's environment unchanged" {
	plugin="${TEST_ROOT}/cat plugin hooks"
	install_plugin_hooks claude "${plugin}"
	local names=(plugin_dir event)
	local program caller_state arguments expected variable
	for program in session-start subagent-start session-end; do
		# The program writes the environment that it received
		printf '#!/bin/sh\nexec env\n' > "${plugin}/bin/${program}"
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
			expected=$(env "${arguments[@]}" "${plugin}/bin/${program}" < /dev/null | comparable_environment)

			run env "${arguments[@]}" "${plugin}/hooks/${program}.sh" < /dev/null

			[ "${status}" -eq 0 ]
			[ "$(printf '%s\n' "${output}" | comparable_environment)" = "${expected}" ]
		done
	done
}
