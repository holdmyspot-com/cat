#!/usr/bin/env bats
# Tests the installer launcher that the build writes into each plugin's bin folder, generated from its template, with a
# stub in place of the plugin's Java runtime: its start of the plugin's own runtime, also through a symbolic link, with
# the caller's arguments, its removal of environment-supplied JVM options, the temporary folder that it gives Java, the
# caller's environment, PATH and working directory that the installer receives, its report of a missing runtime, and
# its exit-status and output pass-through.

bats_require_minimum_version 1.5.0

load launcher-helpers
load caller-path-helpers

# Creates a test-owned directory for a plugin.
# Side effects: Creates TEST_ROOT, which Bats removes with the test's temporary folder, and its home directory.
setup()
{
	TEST_ROOT="$(cd -P "${BATS_TEST_TMPDIR}" && pwd -P)/root"
	export HOME="${TEST_ROOT}/home"
	mkdir -p "${HOME}"
}

# Writes the installer launcher that the build generates into a plugin directory whose path holds spaces, beside a fake
# Java runtime in its bin/runtime folder.
# Arguments:
#   $1 - The body of the fake java script.
#   $2 - The plugin's platform, linux or macos; linux when absent.
# Outputs:
#   PLUGIN - the plugin directory, holding bin/installer and bin/runtime/bin/java
create_plugin_installer()
{
	PLUGIN="${TEST_ROOT}/plugin with spaces"
	mkdir -p "${PLUGIN}/bin/runtime/bin" "${PLUGIN}/bin/runtime/modules"
	write_installer_launcher "${PLUGIN}/bin/installer" "${2:-linux}"
	printf '%s\n' '#!/bin/sh' "$1" > "${PLUGIN}/bin/runtime/bin/java"
	chmod +x "${PLUGIN}/bin/runtime/bin/java"
}

# Prints the arguments that the fake java of the last run received after the main class that -m names, one [argument]
# per line.
#
# Environment:
#   output - the last run's output, which holds each argument that java received as one [argument] line
#
# Output:
#   The arguments that java passes to the installer.
installer_arguments()
{
	printf '%s\n' "${output}" | awk 'found == 2 { print; next } found == 1 { found = 2; next } $0 == "[-m]" { found = 1 }'
}

# Prints the Java options that the fake java of the last run received before -m, one [option] per line.
#
# Environment:
#   output - the last run's output, which holds each argument that java received as one [argument] line
#
# Output:
#   The Java options.
java_options()
{
	printf '%s\n' "${output}" | awk '$0 == "[-m]" { exit } { print }'
}

@test "the plugin's installer launcher runs the plugin's own runtime with the caller's arguments and without the environment's JVM options" {
	create_plugin_installer '
if [ "${JAVA_TOOL_OPTIONS+x}${JDK_JAVA_OPTIONS+x}${_JAVA_OPTIONS+x}${CLASSPATH+x}${JLINK_VM_OPTIONS+x}" != "" ]; then
	exit 99
fi
printf "[%s]\n" "$@"'

	run env -u TMPDIR JAVA_TOOL_OPTIONS=hostile JDK_JAVA_OPTIONS=hostile _JAVA_OPTIONS=hostile CLASSPATH=hostile \
		JLINK_VM_OPTIONS=hostile "${PLUGIN}/bin/installer" status 'argument with spaces' ''

	[ "${status}" -eq 0 ]
	[ "$(installer_arguments)" = "$(printf '[%s]\n' status 'argument with spaces' '')" ]
}

@test "the plugin's installer launcher grants native access to the common module and passes no --illegal-native-access" {
	create_plugin_installer 'printf "[%s]\n" "$@"'

	run "${PLUGIN}/bin/installer" status

	[ "${status}" -eq 0 ]
	java_options | grep -Fqx '[--enable-native-access=com.holdmyspot.cat.common.cli]'
	[ "$(java_options | grep -c -- '--illegal-native-access')" -eq 0 ]
}

@test "a Linux plugin's installer launcher sets Java's temporary folder to TMPDIR unless TMPDIR is unset, empty or /tmp" {
	create_plugin_installer 'printf "[%s]\n" "$@"' linux

	assert_linux_temporary_folder_choice "${PLUGIN}/bin/installer" status
}

@test "a macOS plugin's installer launcher sets Java's temporary folder to TMPDIR unless TMPDIR is unset, empty or the per-user folder" {
	create_plugin_installer 'printf "[%s]\n" "$@"' macos

	assert_macos_temporary_folder_choice "${PLUGIN}/bin/installer" status
}

@test "the plugin's installer launcher started through a symbolic link runs the runtime of its real plugin" {
	create_plugin_installer 'printf "[%s]\n" "$@"'
	mkdir "${TEST_ROOT}/links"
	create_symbolic_link "${PLUGIN}/bin/installer" "${TEST_ROOT}/links/installer"

	run env -u TMPDIR "${TEST_ROOT}/links/installer" status

	[ "${status}" -eq 0 ]
	[ "$(installer_arguments)" = "[status]" ]
}

@test "the plugin's installer launcher reports a missing plugin runtime with one diagnostic and status 3" {
	create_plugin_installer 'printf ran'
	rm "${PLUGIN}/bin/runtime/bin/java"

	run --separate-stderr "${PLUGIN}/bin/installer" status

	[ "${status}" -eq 3 ]
	[ "${output}" = '' ]
	[ "${#stderr_lines[@]}" -eq 1 ]
	[ "${stderr}" = "CAT installer runtime is missing: ${PLUGIN}/bin/runtime/bin/java is not an executable file; reinstall CAT." ]
}

@test "the plugin's installer launcher gives the installer the caller's PATH and working directory" {
	create_plugin_installer 'printf "<%s><%s>" "${PATH}" "$(pwd -P)"'
	mkdir "${TEST_ROOT}/caller bin"

	run sh -c 'cd "$1" && PATH="$2:/usr/bin:/bin" "$3" status' sh "${HOME}" "${TEST_ROOT}/caller bin" \
		"${PLUGIN}/bin/installer"

	[ "${status}" -eq 0 ]
	[ "${output}" = "<${TEST_ROOT}/caller bin:/usr/bin:/bin><${HOME}>" ]
}

@test "the plugin's installer launcher runs no program from a folder of the caller's PATH" {
	local platform planted="${TEST_ROOT}/planted"
	plant_programs "${planted}" sh env readlink dirname getconf
	# A TMPDIR value makes the installer launcher of a macOS plugin run getconf
	export TMPDIR="${TEST_ROOT}/session temp"
	mkdir "${TEST_ROOT}/links"

	for platform in linux macos; do
		create_plugin_installer 'exec /usr/bin/env' "${platform}"
		create_symbolic_link "${PLUGIN}/bin/installer" "${TEST_ROOT}/links/installer"

		assert_caller_path_only_passed_on "${planted}" 0 "${TEST_ROOT}/links/installer" status
	done
}

# Some shells build no printf in, so that printf is a program that PATH finds. Bash with its printf disabled stands for
# such a shell.
@test "the plugin's installer launcher takes no printf from the caller's PATH in a shell without a builtin one" {
	create_plugin_installer 'printf ran'
	rm "${PLUGIN}/bin/runtime/bin/java"
	local planted="${TEST_ROOT}/planted"
	plant_programs "${planted}" printf

	run --separate-stderr env -u BASH_ENV PATH="${planted}" "${BASH}" -c 'enable -n printf; . "$0"' "${PLUGIN}/bin/installer"

	[ ! -e "${planted}/ran" ]
	[ "${status}" -eq 3 ]
	[ "${stderr}" = "CAT installer runtime is missing: ${PLUGIN}/bin/runtime/bin/java is not an executable file; reinstall CAT." ]
}

# Requirement: R-I65
@test "the plugin's installer launcher passes every variable that the caller had to the installer as the caller had it" {
	# The names that the launcher template used for its own working values before it kept them out of the environment
	local names=(caller_path launcher target bin runtime java tmpdir)
	create_plugin_installer 'for probe in caller_path launcher target bin runtime java tmpdir; do
	eval "printf \"%s=%s\\n\" \"\${probe}\" \"\${${probe}-unset}\""
done'
	local caller_state caller_value arguments expected variable
	for caller_state in set empty unset; do
		arguments=()
		expected=
		for variable in "${names[@]}"; do
			case "${caller_state}" in
				set) caller_value="the caller's ${variable}" ;;
				empty) caller_value= ;;
			esac
			if [ "${caller_state}" = unset ]; then
				expected+="${variable}=unset"$'\n'
			else
				arguments+=("${variable}=${caller_value}")
				expected+="${variable}=${caller_value}"$'\n'
			fi
		done

		run env -u TMPDIR "${arguments[@]}" "${PLUGIN}/bin/installer" status

		[ "${status}" -eq 0 ]
		[ "${output}" = "${expected%$'\n'}" ]
	done
}

@test "the plugin's installer launcher passes each installer status and its output through unchanged" {
	local code
	for code in 0 1 2 3 4 5 6 75; do
		create_plugin_installer "printf '%s\n' '{\"result\":\"status ${code}\"}'
printf '%s\n' 'diagnostic ${code}' >&2
exit ${code}"

		run --separate-stderr "${PLUGIN}/bin/installer" install --harness claude

		[ "${status}" -eq "${code}" ]
		[ "${output}" = "{\"result\":\"status ${code}\"}" ]
		[ "${stderr}" = "diagnostic ${code}" ]
	done
}
