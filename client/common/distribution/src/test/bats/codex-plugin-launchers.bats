#!/usr/bin/env bats

# Tests the Codex plugin's rg override, which run-part puts first on the PATH of the command that it runs: rg in a
# command that run-part runs keeps the output that run-part saves short while receiving the caller's variables as the
# caller had them. A stub stands in for ripgrep, and the tests run the override in the environment that run-part gives a
# command, which run-part's own tests in Java check.

load bootstrap-helpers

# Creates a fake rg after the plugin's rg on PATH. It records its arguments in the command log, prints FAKE_RG_LINES
# lines, and exits with FAKE_RG_STATUS. Like rg, which exits with 2 when a searched path cannot be read, it then also
# writes a line about the unreadable path to standard error.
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
if [ "${FAKE_RG_STATUS:-0}" -eq 2 ]; then
	echo 'rg: unreadable: No such file or directory (os error 2)' >&2
fi
exit "${FAKE_RG_STATUS:-0}"
SCRIPT
	chmod +x "${FAKE_BIN}/rg"
}

# Runs a command in bash the way run-part runs it: the plugin's run-part-overrides folder is first on PATH, and the
# command's standard output and standard error go to the file that run-part saves, whose path is in
# CAT_RUN_PART_OUTPUT.
#
# Arguments:
#   $1 - the command
#   $2... - NAME=VALUE assignments that the caller's environment adds
#
# Environment:
#   CLIENT_DIRECTORY - the folder that holds the sources of the client's modules, which hold the override
#   TEST_ROOT - the folder that receives the copied override and the saved output
#   FAKE_BIN - the folder that holds the fake rg
#
# Output: none; Bats' run sets status from the command's exit status, and printed holds the saved output
run_part()
{
	local overrides="${TEST_ROOT}/installed plugin/bin/run-part-overrides"
	saved="${TEST_ROOT}/saved output"
	mkdir -p "${overrides}"
	cp "${CLIENT_DIRECTORY}/codex/plugin/src/main/resources/bin/run-part-overrides/rg" "${overrides}/rg"
	chmod +x "${overrides}/rg"
	: > "${saved}"
	run env PATH="${overrides}:${FAKE_BIN}:${PATH}" CAT_RUN_PART_OUTPUT="${saved}" "${@:2}" LC_ALL=C LANG=C \
		bash -c 'bash -c "$1" > "${CAT_RUN_PART_OUTPUT}" 2>&1' bash "$1"
	printed="$(cat "${saved}")"
}

@test "rg in a run-part command shortens long lines" {
	export FAKE_RG_LINES=3 FAKE_RG_STATUS=0
	create_fake_rg

	run_part 'rg -n needle src'

	[ "${status}" -eq 0 ]
	[ "${printed}" = $'match 1\nmatch 2\nmatch 3' ]
	[ "$(cat "${COMMAND_LOG}")" = "rg --max-columns=500 --max-columns-preview -n needle src" ]
}

# ripgrep exits with 2, after printing the matches that it found, when a file among the searched paths cannot be read
@test "rg in a run-part command keeps rg's nonzero exit status and the output that rg printed" {
	export FAKE_RG_LINES=3 FAKE_RG_STATUS=2
	create_fake_rg

	run_part 'rg -n needle src unreadable'

	[ "${status}" -eq 2 ]
	[ "$(grep -c '^match [123]$' "${saved}")" -eq 3 ]
	grep -Fxq 'rg: unreadable: No such file or directory (os error 2)' "${saved}"
	[ "$(wc -l < "${saved}")" -eq 4 ]
}

@test "rg in a run-part command prints none of its output and fails when the output passes 250 lines" {
	export FAKE_RG_LINES=251
	create_fake_rg

	run_part 'rg needle'

	[ "${status}" -eq 2 ]
	[[ "${printed}" != *"match 1"* ]]
	[[ "${printed}" == "rg: "*"more than 250 lines"* ]]
}

@test "rg in a run-part command prints every line when CAT_RG_LINE_LIMIT is 0" {
	export FAKE_RG_LINES=251
	create_fake_rg

	run_part 'CAT_RG_LINE_LIMIT=0 rg needle'

	[ "${status}" -eq 0 ]
	[ "$(sed -n '251p' "${saved}")" = "match 251" ]
}

@test "rg in a run-part command that writes into a pipe runs unchanged" {
	export FAKE_RG_LINES=300
	create_fake_rg

	run_part 'rg needle | wc -l'

	[ "${status}" -eq 0 ]
	[ "$(printf '%s' "${printed}" | tr -d ' ')" = "300" ]
	[ "$(cat "${COMMAND_LOG}")" = "rg needle" ]
}

@test "rg --help in a run-part command prints all of its help" {
	export FAKE_RG_LINES=300
	create_fake_rg

	run_part 'rg --help'

	[ "${status}" -eq 0 ]
	[ "$(sed -n '300p' "${saved}")" = "match 300" ]
	[ "$(cat "${COMMAND_LOG}")" = "rg --help" ]
}

# Variables whose names the plugin's rg override once used for its own working values
PROBED_VARIABLES=(overrides ripgrep folders folder argument limit statuses LINE_WIDTH DEFAULT_LINE_LIMIT HOLD_LINES)

# Runs rg through run_part in each way that the rg override handles separately: into a pipe, into the output that
# run-part saves with the default line limit and with none, and for help. The fake rg prints the value of each probed
# variable, and the test fails unless every run of rg receives the probed variables as the caller's environment had
# them.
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
