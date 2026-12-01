#!/usr/bin/env bats

# Tests the run-part and read-part launchers in the Codex plugin's bin folder and the plugin's rg override: the
# launchers start CAT's programs from an installed plugin path that contains spaces, run-part saves a command's
# output in the temporary folder of the Codex thread's CAT session directory in the project, the line that ends a part
# names the plugin's read-part, and rg in a command that run-part runs keeps the output that run-part saves short while
# receiving the caller's variables as the caller had them.

load bootstrap-helpers

# The command runs in a folder below the CAT project, and run-part saves the output in the project that the thread's
# rollout names as the folder that Codex started in, not in the command's folder. In a Codex thread whose configuration
# sets no limit, a part holds about 40,000 bytes, so the command's output takes several parts; the second is printed by
# running the command the first names.
# The project is not in a Git work tree; Git's search for one stops at the test's folder, so a test folder inside
# another work tree does not make run-part treat the project as part of it.
@test "the plugin's run-part saves output in the project and the next part's command runs the plugin's read-part" {
	export GIT_CEILING_DIRECTORIES="${TEST_ROOT}"
	runtime="${TEST_ROOT}/installed plugin"
	cp -R "${GENERATED_RUNTIME_DIRECTORY}/codex" "${runtime}"
	project="${TEST_ROOT}/project"
	thread=0b6f3c2e-6d1a-4c8e-9f3b-2a7d5e1c4b90
	codex_home="${TEST_ROOT}/codex home"
	mkdir -p "${project}/.cat" "${project}/src" "${codex_home}"
	CODEX_HOME="${codex_home}" write_codex_rollout "${thread}" "${project}"
	cd "${project}/src"

	run env CODEX_THREAD_ID="${thread}" CODEX_HOME="${codex_home}" LC_ALL=C LANG=C "${runtime}/bin/run-part" <<'EOF'
seq 1 20000
EOF

	[ "${status}" -eq 0 ]
	[ "${lines[0]}" = "1" ]
	last="${lines[${#lines[@]}-2]}"
	closing="${lines[${#lines[@]}-1]}"
	[[ "${closing}" == "[More output follows: "*" To read the next part, run: '${runtime}/bin/read-part' "* ]]
	[[ "${closing}" == *" '${project}/.cat/sessions/${thread}/temp/run-part-"*"/output.txt' "* ]]
	command="${closing#*run: }"
	command="${command%]}"

	run env CODEX_THREAD_ID="${thread}" CODEX_HOME="${codex_home}" LC_ALL=C LANG=C bash -c "${command}"

	[ "${status}" -eq 0 ]
	[ "${lines[0]}" = "$((last + 1))" ]
}

# Creates a fake rg after the plugin's rg on PATH. It records its arguments in the command log, prints FAKE_RG_LINES
# lines, and exits with FAKE_RG_STATUS.
#
# Environment:
#   FAKE_BIN - the folder that receives the fake rg
create_fake_rg()
{
	cat > "${FAKE_BIN}/rg" <<'SCRIPT'
#!/usr/bin/env bash
printf 'rg %s\n' "$*" >> "${COMMAND_LOG}"
for ((line = 1; line <= ${FAKE_RG_LINES:-0}; ++line)); do
	printf 'match %d\n' "${line}"
done
exit "${FAKE_RG_STATUS:-0}"
SCRIPT
	chmod +x "${FAKE_BIN}/rg"
}

# Runs a command through the installed plugin's run-part in a project, with the fake rg in FAKE_BIN on PATH.
#
# Arguments:
#   $1 - the command that run-part reads from its standard input
#   $2... - NAME=VALUE assignments that the caller's environment adds
# Environment:
#   GENERATED_RUNTIME_DIRECTORY - the built runtime, whose Codex plugin is copied to a path that contains a space
#   TEST_ROOT - the folder that receives the copied plugin and the project
#   FAKE_BIN - the folder that holds the fake rg
# Output: none; Bats' run sets status, output and lines from run-part's exit status and standard output, and printed
#   holds that output without the closing line that run-part adds after the command's output
run_part()
{
	runtime="${TEST_ROOT}/installed plugin"
	cp -R "${GENERATED_RUNTIME_DIRECTORY}/codex" "${runtime}"
	project="${TEST_ROOT}/project"
	mkdir -p "${project}/.cat"
	cd "${project}"
	run env PATH="${FAKE_BIN}:${PATH}" "${@:2}" LC_ALL=C LANG=C "${runtime}/bin/run-part" <<<"$1"
	printed="${output%$'\n'\[End of *}"
}

@test "rg in a run-part command shortens long lines and keeps rg's exit status" {
	export FAKE_RG_LINES=3 FAKE_RG_STATUS=1
	create_fake_rg

	run_part 'rg -n needle src'

	[ "${status}" -eq 1 ]
	[ "${printed}" = $'match 1\nmatch 2\nmatch 3' ]
	[ "$(cat "${COMMAND_LOG}")" = "rg --max-columns=500 --max-columns-preview -n needle src" ]
}

@test "rg in a run-part command prints none of its output and fails when the output passes 250 lines" {
	export FAKE_RG_LINES=251
	create_fake_rg

	run_part 'rg needle'

	[ "${status}" -eq 2 ]
	[[ "${output}" != *"match 1"* ]]
	[[ "${lines[0]}" == "rg: "*"more than 250 lines"* ]]
}

@test "rg in a run-part command prints every line when CAT_RG_LINE_LIMIT is 0" {
	export FAKE_RG_LINES=251
	create_fake_rg

	run_part 'CAT_RG_LINE_LIMIT=0 rg needle'

	[ "${status}" -eq 0 ]
	[ "${lines[250]}" = "match 251" ]
}

@test "rg in a run-part command that writes into a pipe runs unchanged" {
	export FAKE_RG_LINES=300
	create_fake_rg

	run_part 'rg needle | wc -l'

	[ "${status}" -eq 0 ]
	[ "$(printf '%s' "${lines[0]}" | tr -d ' ')" = "300" ]
	[ "$(cat "${COMMAND_LOG}")" = "rg needle" ]
}

@test "rg --help in a run-part command prints all of its help" {
	export FAKE_RG_LINES=300
	create_fake_rg

	run_part 'rg --help'

	[ "${status}" -eq 0 ]
	[ "${lines[299]}" = "match 300" ]
	[ "$(cat "${COMMAND_LOG}")" = "rg --help" ]
}

# Variables whose names the plugin's rg override once used for its own working values
PROBED_VARIABLES=(overrides ripgrep folders folder argument limit statuses LINE_WIDTH DEFAULT_LINE_LIMIT HOLD_LINES)

# Runs rg through the installed plugin's run-part in each way that the rg override handles separately: into a pipe,
# into the output that run-part saves with the default line limit and with none, and for help. The fake rg prints the
# value of each probed variable, and the test fails unless every run of rg receives the probed variables as the
# caller's environment had them.
#
# Arguments:
#   $1 - how the caller's environment has each probed variable: set, empty or unset
# Environment:
#   FAKE_BIN - the folder that receives the fake rg
expect_rg_receives_caller_variables()
{
	local caller_state="$1"
	local variable
	local -a assignments=()
	local expected=
	cat > "${FAKE_BIN}/rg" <<SCRIPT
#!/bin/sh
for probe in ${PROBED_VARIABLES[*]}; do
	eval "printf '%s=%s\\\\n' \"\\\${probe}\" \"\\\${\${probe}-unset}\""
done
SCRIPT
	chmod +x "${FAKE_BIN}/rg"
	for variable in "${PROBED_VARIABLES[@]}"; do
		case "${caller_state}" in
			set)
				assignments+=("${variable}=the caller's ${variable}")
				expected+="${variable}=the caller's ${variable}"$'\n'
				;;
			empty)
				assignments+=("${variable}=")
				expected+="${variable}="$'\n'
				;;
			unset) expected+="${variable}=unset"$'\n' ;;
		esac
	done

	run_part $'rg needle | cat\nrg needle\nCAT_RG_LINE_LIMIT=0 rg needle\nrg --help' "${assignments[@]}"

	[ "${status}" -eq 0 ]
	[ "${printed}" = "${expected}${expected}${expected}${expected%$'\n'}" ]
}

# Requirement: R-I65
@test "rg in a run-part command receives the variables that the caller set as the caller had them" {
	expect_rg_receives_caller_variables set
}

# Requirement: R-I65
@test "rg in a run-part command receives the variables that the caller set empty as empty" {
	expect_rg_receives_caller_variables empty
}

# Requirement: R-I65
@test "rg in a run-part command receives no value for a variable that the caller did not set" {
	expect_rg_receives_caller_variables unset
}
