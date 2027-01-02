#!/usr/bin/env bats

# Tests how the release's entry script claude-installer.sh runs the installer's install for Claude Code, from installing
# for Claude Code in any shell to choosing Claude Code's configuration directory as the harness home, that the plugin's
# hook launchers reach their own programs with the caller's standard input and environment and pass the programs'
# output and exit status through, that the session-start hook launcher gives the user the entry command that repairs CAT
# when its program fails, and that each command of the hooks' manifest starts its hook. A stub stands in for each
# program that a hook launcher starts, whose own behavior is tested in Java.

bats_require_minimum_version 1.5.0

load bootstrap-helpers
load caller-path-helpers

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

		run --separate-stderr sh -c 'printf "%s\n" "$1" | "$2"' sh "${HOOK_EVENT}" "${plugin}/hooks/${program}.sh"

		[ "${status}" -eq 7 ]
		[ "${output}" = "install=${plugin}"$'\n'"${HOOK_EVENT}" ]
	done
}

# A broken installation cannot load CAT's rules, so the user needs the command that repairs it without asking an agent
# Requirement: R-I215
@test "the session-start hook launcher gives the user Claude Code's entry command only when its program fails" {
	plugin="${TEST_ROOT}/cat plugin's hooks"
	install_plugin_hooks claude "${plugin}"
	printf '#!/bin/sh\necho started\nexit 3\n' > "${plugin}/bin/session-start"
	chmod +x "${plugin}/bin/session-start"

	run --separate-stderr "${plugin}/hooks/session-start.sh" < /dev/null

	[ "${status}" -eq 3 ]
	[ "${output}" = "started" ]
	printf '%s\n' "${stderr}" | grep -Fxq \
		"curl -fsSL https://github.com/holdmyspot-com/cat/releases/latest/download/claude-installer.sh | sh"

	printf '#!/bin/sh\necho started\n' > "${plugin}/bin/session-start"

	run --separate-stderr "${plugin}/hooks/session-start.sh" < /dev/null

	[ "${status}" -eq 0 ]
	[ "${output}" = "started" ]
	[ -z "${stderr}" ]
}

@test "each Claude hook command starts its hook from a path with a space and a quote" {
	plugin="${TEST_ROOT}/cat plugin's hooks"
	install_plugin_hooks claude "${plugin}"
	# Claude Code names the plugin's root directory with / separators on every platform
	root="${plugin}"
	if command -v cygpath >/dev/null 2>&1; then
		root=$(cygpath -m "${plugin}")
	fi
	hooks="${plugin}/hooks/hooks.json"
	commands=0
	for event in $(manifest_events "${hooks}"); do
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
		while IFS= read -r command <&3; do
			# Claude Code runs the command in a POSIX shell, Git Bash on Windows, which expands ${CLAUDE_PLUGIN_ROOT}
			run env CLAUDE_PLUGIN_ROOT="${root}" sh -c "${command}" < /dev/null

			[ "${status}" -eq 0 ]
			[ "${output}" = "started ${program}" ]
			commands=$((commands + 1))
		done 3< <(manifest_commands "${hooks}" "${event}" command)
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

@test "each Claude hook launcher runs no program from a folder of the caller's PATH and gives its program the caller's PATH" {
	plugin="${TEST_ROOT}/cat plugin hooks"
	install_plugin_hooks claude "${plugin}"
	local program planted="${TEST_ROOT}/planted"
	plant_programs "${planted}" sh env dirname cat
	for program in session-start subagent-start session-end; do
		printf '#!/bin/sh\nexec /usr/bin/env\n' > "${plugin}/bin/${program}"
		chmod +x "${plugin}/bin/${program}"

		assert_caller_path_only_passed_on "${planted}" 0 "${plugin}/hooks/${program}.sh"

		# A shell that is given the script's name alone, without a folder, finds the plugin from the current directory
		run sh -c 'cd "$1" && exec /bin/sh "$2.sh"' sh "${plugin}/hooks" "${program}" < /dev/null

		[ "${status}" -eq 0 ]
		printf '%s\n' "${output}" | grep -Fxq "CAT_INSTALL_DIR=${plugin}"
	done

	# When its program fails, the session-start hook launcher reads the entry command to give it to the user
	printf '#!/bin/sh\n/usr/bin/env\nexit 3\n' > "${plugin}/bin/session-start"

	assert_caller_path_only_passed_on "${planted}" 3 "${plugin}/hooks/session-start.sh"
	[[ "${output}" == *"claude-installer.sh | sh"* ]]
}
