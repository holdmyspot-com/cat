#!/usr/bin/env bats

# Tests how the release's entry script claude-installer.sh runs the installer's install for Claude Code, from installing
# for Claude Code in any shell to choosing Claude Code's configuration directory as the harness home, that the generated
# Claude plugin launchers and hook launchers reach their own programs with the caller's arguments, standard input and
# environment and pass the programs' output and exit status through, and that each command of the hooks' manifest starts
# its hook. The programs' own behavior is tested in Java.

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

@test "generated Claude plugin-info launcher runs Claude's plugin-info program and passes its output through" {
	run "${GENERATED_RUNTIME_DIRECTORY}/claude/bin/plugin-info"

	[ "${status}" -eq 0 ]
	[[ "${output}" == "harness=claude"$'\n'* ]]
}

@test "generated Claude claude-credential launcher gives its program the arguments and standard input and passes its result and exit status through" {
	# A home whose path holds a space shows that the launcher keeps the argument whole
	home="${TEST_ROOT}/credential home"
	mkdir -p "${home}"

	# The command refuses to run in a nested session, so the session that runs the tests must not make it one
	run env -u CAT_NESTED_SESSION -u CAT_SESSION_REQUESTS \
		"${GENERATED_RUNTIME_DIRECTORY}/claude/bin/claude-credential" status --home "${home}" --json < /dev/null

	# The program reports a home without a credential with status 2
	[ "${status}" -eq 2 ]
	[[ "${output}" == '{"result":"absent",'* ]]

	run env -u CAT_NESTED_SESSION -u CAT_SESSION_REQUESTS sh -c 'printf "%s\n" "$1" | "$2" set --home "$3" --json' \
		sh "sk-ant-oat01-fixture" "${GENERATED_RUNTIME_DIRECTORY}/claude/bin/claude-credential" "${home}"

	# The program saves only a token that it read from its standard input
	[ "${status}" -eq 0 ]
	[[ "${output}" == '{"result":"saved",'* ]]
	[ -f "${home}/.cat/claude/.credentials.json" ]
}

@test "generated Claude SessionStart launcher gives its program the event from standard input and passes the response through" {
	project="${TEST_ROOT}/generated session project"
	mkdir -p "${project}/.cat/rules/common"
	printf 'project session rule\n' > "${project}/.cat/rules/common/session.md"
	write_claude_transcript 123e4567-e89b-12d3-a456-426614174000 "${project}"
	runtime="${GENERATED_RUNTIME_DIRECTORY}/claude"

	run env PATH="${FAKE_BIN}:${PATH}" CLAUDE_PLUGIN_ROOT="${runtime}" sh -c 'printf "%s\\n" "$1" | "$2"' sh \
		"{\"cwd\":\"$(json_path "${project}")\",\"session_id\":\"123e4567-e89b-12d3-a456-426614174000\"}" "${runtime}/hooks/session-start.sh"

	[ "${status}" -eq 0 ]
	[[ "${output}" == *'"hookEventName":"SessionStart"'* ]]
	# The rules hold the rule of the project that the event names only when the event reached the program
	context_file=$(printf '%s\n' "${output}" | sed -n 's/.*Read the whole file `\([^`]*\)`.*/\1/p')
	grep -F "project session rule" "${context_file}"
}

@test "generated Claude SubagentStart launcher gives its program the event from standard input and passes the response through" {
	project="${TEST_ROOT}/generated subagent project"
	mkdir -p "${project}/.cat/rules/claude"
	printf '%s\n' '---' 'agents: ["cat:reviewer"]' '---' 'reviewer rule' > "${project}/.cat/rules/claude/reviewer.md"
	write_claude_transcript 123e4567-e89b-12d3-a456-426614174001 "${project}"
	runtime="${GENERATED_RUNTIME_DIRECTORY}/claude"

	run env PATH="${FAKE_BIN}:${PATH}" CLAUDE_PLUGIN_ROOT="${runtime}" sh -c 'printf "%s\\n" "$1" | "$2"' sh \
		"{\"cwd\":\"$(json_path "${project}")\",\"agent_type\":\"cat:reviewer\",\"session_id\":\"123e4567-e89b-12d3-a456-426614174001\",\"agent_id\":\"reviewer-test\"}" "${runtime}/hooks/subagent-start.sh"

	[ "${status}" -eq 0 ]
	[[ "${output}" == *'"hookEventName":"SubagentStart"'* ]]
	# The rules hold the project's rule for the agent type that the event names only when the event reached the program
	context_file=$(printf '%s\n' "${output}" | sed -n 's/.*Read the whole file `\([^`]*\)`.*/\1/p')
	grep -F "reviewer rule" "${context_file}"
}

@test "each generated Claude hook command starts its hook from a path with a space and a quote" {
	plugin="${TEST_ROOT}/cat plugin's hooks"
	mkdir -p "${plugin}/bin"
	cp -R "${GENERATED_RUNTIME_DIRECTORY}/claude/hooks" "${plugin}/hooks"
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
@test "each generated Claude hook launcher gives its program the caller's environment unchanged" {
	plugin="${TEST_ROOT}/cat plugin hooks"
	mkdir -p "${plugin}/bin"
	cp -R "${GENERATED_RUNTIME_DIRECTORY}/claude/hooks" "${plugin}/hooks"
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
