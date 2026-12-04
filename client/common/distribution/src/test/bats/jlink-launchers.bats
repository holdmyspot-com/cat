#!/usr/bin/env bats

# Tests the template that every generated plugin launcher shares, with launchers generated from it and a stub in place of
# the Java runtime that they start: a launcher runs its program from a plugin path that contains spaces or through a
# symbolic link, without Bubblewrap even where it cannot create a namespace, and runs Java in a UTF-8 locale when the
# caller's is not. A launcher uses bundled Java or a legacy runtime binding. It passes the caller's arguments, standard
# input and environment to the program unchanged, apart from the JVM options and loader variables that it discards, and
# passes the program's output and exit status through. It sets Java's temporary folder to a set, non-empty TMPDIR, and
# refuses an unusable binding with one line naming it and exit status 3. A launcher passes Java the plugin's startup
# cache when the cache exists. What Java does with the cache, and the programs' own behavior, are tested in Java.

bats_require_minimum_version 1.5.0

load bootstrap-helpers
load launcher-helpers

# Writes a stub in place of a runtime's java, for a launcher to start.
#
# Arguments:
#   $1 - The runtime's directory.
#
# Input:
#   The body of the stub's shell script.
write_stub_java()
{
	mkdir -p "$1/bin"
	{
		printf '%s\n' '#!/bin/sh'
		cat
	} > "$1/bin/java"
	chmod +x "$1/bin/java"
}

# Creates a plugin with the launcher of a program, whose bundled runtime selector names its own runtime, in a folder whose
# path holds spaces. The runtime's java reports the path that the launcher ran it by.
#
# Outputs:
#   PLUGIN - the plugin
#   REAL_PLUGIN - the plugin's path with its links resolved, as the launcher finds it
create_bundled_plugin()
{
	PLUGIN="${TEST_ROOT}/bundled plugin"
	mkdir -p "${PLUGIN}/bin"
	write_plugin_launcher "${PLUGIN}/bin/plugin-info" app/example.Main
	: > "${PLUGIN}/bin/bundled-runtime"
	write_stub_java "${PLUGIN}/bin/runtime" <<'SCRIPT'
printf 'ran %s\n' "$0"
SCRIPT
	REAL_PLUGIN="$(cd -P "${PLUGIN}" && pwd -P)"
}

# Creates a plugin with the launcher of a program and the java wrapper, in a folder whose path holds spaces, and binds
# it, through a link whose path also holds spaces, to a runtime whose java prints the environment's JVM options and its
# arguments, one per line.
#
# Outputs:
#   PLUGIN - the plugin
#   BINDING - the plugin's runtime binding
create_echo_runtime_plugin()
{
	PLUGIN="${TEST_ROOT}/copied plugin"
	mkdir -p "${PLUGIN}/bin"
	write_plugin_launcher "${PLUGIN}/bin/plugin-info" app/example.Main
	write_plugin_launcher "${PLUGIN}/bin/java"
	BINDING="${PLUGIN}/bin/runtime-binding"
	local runtime="${TEST_ROOT}/echo runtime"
	write_stub_java "${runtime}" <<'SCRIPT'
for name in LD_PRELOAD LD_LIBRARY_PATH LD_AUDIT BASH_ENV ENV DYLD_INSERT_LIBRARIES DYLD_LIBRARY_PATH; do
	eval "printf '%s=%s\\n' \"\${name}\" \"\${${name}-unset}\""
done
printf 'JAVA_TOOL_OPTIONS=%s\n' "${JAVA_TOOL_OPTIONS-unset}"
printf 'JDK_JAVA_OPTIONS=%s\n' "${JDK_JAVA_OPTIONS-unset}"
printf 'CLASSPATH=%s\n' "${CLASSPATH-unset}"
for argument in "$@"; do
	printf '[%s]\n' "${argument}"
done
SCRIPT
	ln -s "${runtime}" "${TEST_ROOT}/linked runtime"
	printf '%s\n' "${TEST_ROOT}/linked runtime" > "${BINDING}"
}

# Asserts that the last run printed only one line, naming the binding, and exited with the status of an unusable
# binding. The line names the binding in the launcher's real folder, which differs from BINDING where the test's
# temporary folder lies under a link, as /var does on macOS.
#
# Arguments:
#   $1 - the text that the line holds after the binding's path
assert_unusable_binding()
{
	local binding
	binding="$(cd -P "${BINDING%/*}" && pwd -P)/${BINDING##*/}"
	[ "${status}" -eq 3 ]
	[ "${#lines[@]}" -eq 1 ]
	[[ "${output}" == "CAT cannot start: ${binding} $1; run the CAT entry command again to repair the installation." ]]
}

# Prints the arguments that the last run's java received after the main class that -m names, one [argument] per line.
#
# Environment:
#   output - the last run's output, which holds each argument that java received as one [argument] line
#
# Output:
#   The arguments that java passes to the program.
program_arguments()
{
	printf '%s\n' "${output}" | awk 'found == 2 { print; next } found == 1 { found = 2; next } $0 == "[-m]" { found = 1 }'
}

@test "a launcher runs its program from a path with spaces where bwrap fails" {
	create_echo_runtime_plugin
	create_failing_bwrap

	run env PATH="${FAKE_BIN}:${PATH}" "${PLUGIN}/bin/plugin-info" "an argument"

	[ "${status}" -eq 0 ]
	[ "$(program_arguments)" = "[an argument]" ]
}

@test "a launcher runs Java in a UTF-8 locale when the caller's is not, keeping the caller's locale for the program" {
	create_echo_runtime_plugin
	write_stub_java "${TEST_ROOT}/echo runtime" <<'SCRIPT'
for probe in LC_ALL LC_CTYPE LANG CAT_CALLER_LC_ALL CAT_CALLER_LC_CTYPE; do
	eval "printf '%s=%s\\n' \"\${probe}\" \"\${${probe}-unset}\""
done
SCRIPT

	# A caller's locale that is not UTF-8 is replaced for Java and kept, with its set or unset state, for the program
	run env -u LC_CTYPE LC_ALL=C LANG=C "${PLUGIN}/bin/plugin-info"

	[ "${status}" -eq 0 ]
	[ "${output}" = "LC_ALL=unset
LC_CTYPE=C.UTF-8
LANG=C
CAT_CALLER_LC_ALL=+C
CAT_CALLER_LC_CTYPE=-" ]

	run env -u LC_ALL LC_CTYPE=POSIX LANG=en_US.UTF-8 "${PLUGIN}/bin/plugin-info"

	[ "${status}" -eq 0 ]
	[ "${output}" = "LC_ALL=unset
LC_CTYPE=C.UTF-8
LANG=en_US.UTF-8
CAT_CALLER_LC_ALL=-
CAT_CALLER_LC_CTYPE=+POSIX" ]

	# A UTF-8 locale is left as it is
	run env -u CAT_CALLER_LC_ALL LC_ALL=en_US.UTF-8 LC_CTYPE=C LANG=C "${PLUGIN}/bin/plugin-info"

	[ "${status}" -eq 0 ]
	[ "${output}" = "LC_ALL=en_US.UTF-8
LC_CTYPE=C
LANG=C
CAT_CALLER_LC_ALL=unset
CAT_CALLER_LC_CTYPE=unset" ]
}

@test "a launcher with a bundled runtime selector runs Java from its relocated plugin copy" {
	create_bundled_plugin
	printf '%s\n' "${TEST_ROOT}/removed runtime" > "${PLUGIN}/bin/runtime-binding"

	run "${PLUGIN}/bin/plugin-info"

	[ "${status}" -eq 0 ]
	[ "${output}" = "ran ${REAL_PLUGIN}/bin/runtime/bin/java" ]
}

@test "a launcher refuses a bundled runtime selector that is not a regular file" {
	create_echo_runtime_plugin
	BINDING="${PLUGIN}/bin/bundled-runtime"
	mkdir "${BINDING}"

	run "${PLUGIN}/bin/plugin-info"

	assert_unusable_binding 'is not a regular file'

	rmdir "${BINDING}"
	ln -s "${PLUGIN}/bin/runtime-binding" "${BINDING}"

	run "${PLUGIN}/bin/plugin-info"

	assert_unusable_binding 'is not a regular file'
}

@test "a launcher passes the caller's arguments unchanged to the bound java and discards the environment's JVM options and loader variables" {
	create_echo_runtime_plugin

	# The loader variables are empty or name no file, so that the commands that run before the launcher removes them
	# load nothing
	run env -u TMPDIR JAVA_TOOL_OPTIONS=-Dinjected=1 JDK_JAVA_OPTIONS=-Dinjected=2 CLASSPATH=/injected LC_ALL=C.UTF-8 \
		LD_PRELOAD= LD_LIBRARY_PATH="${TEST_ROOT}/no libraries" LD_AUDIT= BASH_ENV="${TEST_ROOT}/no script" \
		ENV="${TEST_ROOT}/no script" DYLD_INSERT_LIBRARIES= DYLD_LIBRARY_PATH="${TEST_ROOT}/no libraries" \
		"${PLUGIN}/bin/plugin-info" "first argument" '' 'quote " and $dollar'

	[ "${status}" -eq 0 ]
	variables="LD_PRELOAD=unset
LD_LIBRARY_PATH=unset
LD_AUDIT=unset
BASH_ENV=unset
ENV=unset
DYLD_INSERT_LIBRARIES=unset
DYLD_LIBRARY_PATH=unset
JAVA_TOOL_OPTIONS=unset
JDK_JAVA_OPTIONS=unset
CLASSPATH=unset"
	[[ "${output}" == "${variables}"$'\n'* ]]
	[ "$(program_arguments)" = "$(printf '[%s]\n' "first argument" '' 'quote " and $dollar')" ]
}

@test "a launcher gives its program the standard input and passes the program's output, standard error and exit status through" {
	create_echo_runtime_plugin
	write_stub_java "${TEST_ROOT}/echo runtime" <<'SCRIPT'
cat
printf 'diagnostic\n' >&2
exit 7
SCRIPT

	run --separate-stderr sh -c 'printf "input line\n" | "$1" status' sh "${PLUGIN}/bin/plugin-info"

	[ "${status}" -eq 7 ]
	[ "${output}" = "input line" ]
	[ "${stderr}" = "diagnostic" ]
}

@test "a launcher passes JVM options that hold a pattern to the program's Java without letting the shell expand them" {
	create_echo_runtime_plugin
	mkdir "${TEST_ROOT}/work"
	# The names that the unquoted options would expand to
	: > "${TEST_ROOT}/work/-Xlog:aot1=off:stderr"
	: > "${TEST_ROOT}/work/-Xlog:cds1=off:stderr"
	cd "${TEST_ROOT}/work"

	run "${PLUGIN}/bin/plugin-info"

	[ "${status}" -eq 0 ]
	printf '%s\n' "${output}" | grep -Fxq '[-Xlog:aot*=off:stderr]'
	printf '%s\n' "${output}" | grep -Fxq '[-Xlog:cds*=off:stderr]'
	[ "$(printf '%s\n' "${output}" | grep -c 'aot1\|cds1')" -eq 0 ]
}

@test "a launcher sets Java's temporary folder to a set, non-empty TMPDIR and leaves Java's own for an empty one" {
	create_echo_runtime_plugin
	temporary="${TEST_ROOT}/session temp"
	mkdir -p "${temporary}"

	run env TMPDIR="${temporary}" "${PLUGIN}/bin/java"

	[ "${status}" -eq 0 ]
	[ "$(printf '%s\n' "${output}" | grep -c 'java\.io\.tmpdir')" -eq 1 ]
	printf '%s\n' "${output}" | grep -Fxq "[-Djava.io.tmpdir=${temporary}]"

	run env TMPDIR= "${PLUGIN}/bin/java"

	[ "${status}" -eq 0 ]
	[[ "${output}" != *java.io.tmpdir* ]]

	run env -u TMPDIR "${PLUGIN}/bin/java"

	[ "${status}" -eq 0 ]
	[[ "${output}" != *java.io.tmpdir* ]]
}

# Requirement: R-I65
@test "a launcher passes every variable that the caller had to the bound java as the caller had it" {
	create_echo_runtime_plugin
	# The names that the launcher template used for its own working values before it kept them out of the environment
	local names=(self link bin binding selector runtime extra java cache tmpdir name)
	write_stub_java "${TEST_ROOT}/echo runtime" <<'SCRIPT'
for probe in self link bin binding selector runtime extra java cache tmpdir name; do
	eval "printf '%s=%s\\n' \"\${probe}\" \"\${${probe}-unset}\""
done
SCRIPT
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

		run env -u TMPDIR "${arguments[@]}" "${PLUGIN}/bin/plugin-info"

		[ "${status}" -eq 0 ]
		[ "${output}" = "${expected%$'\n'}" ]
	done
}

@test "the java wrapper passes the plugin's startup cache to Java when the plugin holds one and passes none before" {
	create_echo_runtime_plugin

	run "${PLUGIN}/bin/java" -version

	[ "${status}" -eq 0 ]
	[[ "${output}" != *"AOTCache"* ]]

	# The launcher passes a cache by its presence, and leaves its use to Java
	mkdir "${PLUGIN}/bin/aot"
	: > "${PLUGIN}/bin/aot/session-start.aot"
	bin="$(cd -P "${PLUGIN}/bin" && pwd -P)"

	run "${PLUGIN}/bin/java" -version

	[ "${status}" -eq 0 ]
	printf '%s\n' "${output}" | grep -Fxq "[-XX:AOTCache=${bin}/aot/session-start.aot]"
	[ "$(printf '%s\n' "${output}" | grep -c 'AOTCache')" -eq 1 ]
}

@test "a launcher run through a symbolic link runs its program on the runtime of the plugin that holds the launcher" {
	create_bundled_plugin
	ln -s "${PLUGIN}/bin/plugin-info" "${TEST_ROOT}/linked launcher"

	run "${TEST_ROOT}/linked launcher"

	[ "${status}" -eq 0 ]
	[ "${output}" = "ran ${REAL_PLUGIN}/bin/runtime/bin/java" ]
}

@test "a launcher refuses a missing binding" {
	create_echo_runtime_plugin
	rm "${BINDING}"

	run "${PLUGIN}/bin/plugin-info"

	assert_unusable_binding 'is missing'
}

@test "a launcher refuses a binding that names a relative path" {
	create_echo_runtime_plugin
	printf 'linked runtime\n' > "${BINDING}"

	run "${PLUGIN}/bin/plugin-info"

	assert_unusable_binding 'names a relative path'
}

@test "a launcher refuses a binding that holds more than one line or lacks its line ending" {
	create_echo_runtime_plugin
	runtime="$(cat "${BINDING}")"
	printf '%s\n%s\n' "${runtime}" "${runtime}" > "${BINDING}"

	run "${PLUGIN}/bin/plugin-info"

	assert_unusable_binding 'must hold exactly one line, the absolute path of a Java runtime'

	printf '%s' "${runtime}" > "${BINDING}"

	run "${PLUGIN}/bin/plugin-info"

	assert_unusable_binding 'must hold exactly one line, the absolute path of a Java runtime'

	: > "${BINDING}"

	run "${PLUGIN}/bin/plugin-info"

	assert_unusable_binding 'must hold exactly one line, the absolute path of a Java runtime'
}

@test "a launcher refuses a binding that names a path that is not normalized" {
	create_echo_runtime_plugin
	for runtime in "${TEST_ROOT}/linked runtime/" "${TEST_ROOT}//linked runtime" "${TEST_ROOT}/./linked runtime" \
		"${TEST_ROOT}/../${TEST_ROOT##*/}/linked runtime" "${TEST_ROOT}/linked runtime/."; do
		printf '%s\n' "${runtime}" > "${BINDING}"

		run "${PLUGIN}/bin/plugin-info"

		assert_unusable_binding 'names a path that is not normalized'
	done
}

@test "a launcher refuses a binding that names a runtime without an executable java" {
	create_echo_runtime_plugin
	mkdir "${TEST_ROOT}/empty runtime"
	printf '%s\n' "${TEST_ROOT}/empty runtime" > "${BINDING}"

	run "${PLUGIN}/bin/plugin-info"

	assert_unusable_binding 'names a runtime without an executable bin/java'

	mkdir "${TEST_ROOT}/empty runtime/bin"
	printf '#!/bin/sh\n' > "${TEST_ROOT}/empty runtime/bin/java"

	run "${PLUGIN}/bin/plugin-info"

	assert_unusable_binding 'names a runtime without an executable bin/java'
}
