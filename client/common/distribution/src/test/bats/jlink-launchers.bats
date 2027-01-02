#!/usr/bin/env bats

# Tests the template that every generated plugin launcher shares, with launchers generated from it and a stub in place of
# the Java runtime that they start: a launcher runs its program from a plugin path that contains spaces or through a
# symbolic link, and runs Java in a UTF-8 locale when the caller's is not. A launcher always runs the Java of its own
# plugin's bin/runtime folder. It passes the caller's arguments, standard input and environment to the program
# unchanged, apart from the JVM options and loader variables that it discards, and passes the program's output and exit
# status through. It sets Java's temporary folder to TMPDIR unless TMPDIR names no folder or Java's default on the
# plugin's platform, and refuses a runtime without an executable java with one line naming the runtime and exit status
# 3. A launcher passes Java the plugin's startup cache when the cache exists, and only the java wrapper turns that
# cache's log on. What Java does with the cache, and the programs' own behavior, are tested in Java.

bats_require_minimum_version 1.5.0

load bootstrap-helpers
load launcher-helpers
load caller-path-helpers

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

# Creates a plugin with the launcher of a program and a runtime, in a folder whose path holds spaces. The runtime's
# java reports the path that the launcher ran it by.
#
# Outputs:
#   PLUGIN - the plugin
#   REAL_PLUGIN - the plugin's path with its links resolved, as the launcher finds it
create_bundled_plugin()
{
	PLUGIN="${TEST_ROOT}/bundled plugin"
	mkdir -p "${PLUGIN}/bin"
	write_plugin_launcher "${PLUGIN}/bin/plugin-info" app/example.Main
	write_stub_java "${PLUGIN}/bin/runtime" <<'SCRIPT'
printf 'ran %s\n' "$0"
SCRIPT
	REAL_PLUGIN="$(cd -P "${PLUGIN}" && pwd -P)"
}

# Creates a plugin with the launcher of a program and the java wrapper, in a folder whose path holds spaces, with a
# runtime whose java prints the environment's JVM options and its arguments, one per line.
#
# Arguments:
#   $1 - The plugin's platform, linux or macos; linux when absent.
#
# Outputs:
#   PLUGIN - the plugin
#   RUNTIME - the plugin's runtime
create_echo_runtime_plugin()
{
	PLUGIN="${TEST_ROOT}/copied plugin"
	mkdir -p "${PLUGIN}/bin"
	write_plugin_launcher "${PLUGIN}/bin/plugin-info" app/example.Main "${1:-linux}"
	write_plugin_launcher "${PLUGIN}/bin/java" "" "${1:-linux}"
	RUNTIME="${PLUGIN}/bin/runtime"
	write_stub_java "${RUNTIME}" <<'SCRIPT'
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
}

# Writes, in a folder that a sandboxed session can write, a runtime whose java records that it ran, and makes a
# launcher search only an empty folder for its own programs, as on a system whose folders lack them. Changes the current
# directory to that folder.
#
# Arguments:
#   $1 - The launcher.
#
# Side effects:
#   Creates SESSION_FOLDER with runtime/bin/java, which creates the file SESSION_JAVA_RAN when it runs, rewrites the
#   launcher's search path and changes the current directory to SESSION_FOLDER.
#
# Exit status:
#   Returns a nonzero status when the launcher has no line that sets the folders that it searches.
enter_folder_with_planted_runtime()
{
	local empty="${TEST_ROOT}/empty"
	SESSION_FOLDER="${TEST_ROOT}/session folder"
	SESSION_JAVA_RAN="${TEST_ROOT}/planted java ran"
	mkdir -p "${empty}"
	sed "s|^PATH=/usr/bin:/bin\$|PATH='${empty}'|" "$1" > "${TEST_ROOT}/rewritten launcher"
	cat "${TEST_ROOT}/rewritten launcher" > "$1"
	grep -Fxq "PATH='${empty}'" "$1"
	write_stub_java "${SESSION_FOLDER}/runtime" <<SCRIPT
: > "${SESSION_JAVA_RAN}"
SCRIPT
	cd "${SESSION_FOLDER}"
}

# Asserts that the last run printed only one line, naming the plugin's runtime, and exited with the status of an
# unusable runtime. The line names the runtime in the launcher's real folder, which differs from RUNTIME where the
# test's temporary folder lies under a link, as /var does on macOS.
assert_unusable_runtime()
{
	local runtime
	runtime="$(cd -P "${RUNTIME%/*}" && pwd -P)/${RUNTIME##*/}"
	[ "${status}" -eq 3 ]
	[ "${#lines[@]}" -eq 1 ]
	[[ "${output}" == "CAT cannot start: the Java runtime ${runtime} has no executable bin/java; run the CAT entry command again to repair the installation." ]]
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

@test "a launcher runs Java in a UTF-8 locale when the caller's is not, keeping the caller's locale for the program" {
	create_echo_runtime_plugin
	write_stub_java "${RUNTIME}" <<'SCRIPT'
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

# Requirement: R-I110
@test "a launcher runs the java of its plugin's runtime, whatever runtime-binding the plugin holds and without a marker" {
	create_bundled_plugin
	write_stub_java "${TEST_ROOT}/other runtime" <<'SCRIPT'
printf 'ran the runtime that the binding names\n'
SCRIPT
	printf '%s\n' "${TEST_ROOT}/other runtime" > "${PLUGIN}/bin/runtime-binding"

	run "${PLUGIN}/bin/plugin-info"

	[ "${status}" -eq 0 ]
	[ "${output}" = "ran ${REAL_PLUGIN}/bin/runtime/bin/java" ]
}

@test "a launcher passes the caller's arguments unchanged to the plugin's java and discards the environment's JVM options and loader variables" {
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
	write_stub_java "${RUNTIME}" <<'SCRIPT'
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

@test "only the java wrapper turns the startup cache's log on, after the options that turn it off" {
	create_echo_runtime_plugin
	mkdir "${TEST_ROOT}/work"
	# The name that the option would expand to if it were unquoted
	: > "${TEST_ROOT}/work/-Xlog:aot1=info,cds1=info:stderr"
	cd "${TEST_ROOT}/work"

	run "${PLUGIN}/bin/java"

	[ "${status}" -eq 0 ]
	printf '%s\n' "${output}" | grep -F -A1 -- '[-Xlog:cds*=off:stderr]' |
		grep -Fxq -- '[-Xlog:aot*=info,cds*=info:stderr]'

	run "${PLUGIN}/bin/plugin-info"

	[ "${status}" -eq 0 ]
	[ "$(printf '%s\n' "${output}" | grep -c '=info')" -eq 0 ]
}

@test "a launcher of a Linux plugin sets Java's temporary folder to TMPDIR unless TMPDIR is unset, empty or /tmp" {
	create_echo_runtime_plugin linux

	assert_linux_temporary_folder_choice "${PLUGIN}/bin/java"
}

@test "a launcher of a macOS plugin sets Java's temporary folder to TMPDIR unless TMPDIR is unset, empty or the per-user folder" {
	create_echo_runtime_plugin macos

	assert_macos_temporary_folder_choice "${PLUGIN}/bin/java"
}

# Requirement: R-I65
@test "a launcher passes every variable that the caller had to the plugin's java as the caller had it" {
	create_echo_runtime_plugin
	# The names that the launcher template used for its own working values before it kept them out of the environment
	local names=(self link bin binding selector runtime extra java cache tmpdir name)
	write_stub_java "${RUNTIME}" <<'SCRIPT'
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
	printf '%s\n' "${output}" | grep -Fxq '[-version]'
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

# Writes an argument file, as an installation does, into a plugin's bin folder.
#
# Arguments:
#   $1 - The bin folder that receives the file.
#   $2 - The folder that the file's first line names.
write_argument_file()
{
	printf '%s %s\n-Dfrom=argument-file\n' "$(launcher_value ARGUMENT_FILE_HEADER)" "$2" \
		> "$1/$(launcher_value ARGUMENT_FILE)"
}

# Prints the arguments that the last run's java received, one [argument] per line.
#
# Environment:
#   output - the last run's output, which holds each argument that java received as one [argument] line
#
# Output:
#   The arguments of java.
java_arguments()
{
	printf '%s\n' "${output}" | grep '^\['
}

# The folder holds characters that a shell or an argument file treats specially, which the launcher must compare and
# pass as they are.
@test "a launcher whose argument file names its own bin folder passes Java that file in place of the common options" {
	create_echo_runtime_plugin
	local folder="plugin 'quoted' \$HOME #é & (copy)"
	# Windows forbids these characters in a file name
	case "${OSTYPE}" in
		msys* | cygwin*) ;;
		*) folder+=' "double" * back\slash' ;;
	esac
	mv "${PLUGIN}" "${TEST_ROOT}/${folder}"
	PLUGIN="${TEST_ROOT}/${folder}"
	local bin temporary="${TEST_ROOT}/session temp"
	bin="$(cd -P "${PLUGIN}/bin" && pwd -P)"
	mkdir -p "${temporary}" "${bin}/aot"
	: > "${bin}/aot/session-start.aot"
	write_argument_file "${bin}" "${bin}"

	run env TMPDIR="${temporary}" "${PLUGIN}/bin/plugin-info" "first argument" '' '@not a file'

	[ "${status}" -eq 0 ]
	[ "$(java_arguments)" = "$(printf '[%s]\n' "-Djava.io.tmpdir=${temporary}" "@${bin}/launcher.args" -m \
		app/example.Main "first argument" '' '@not a file')" ]
}

@test "a launcher passes Java the full options when its argument file does not name the launcher's own bin folder" {
	create_echo_runtime_plugin
	local original copy
	original="$(cd -P "${PLUGIN}/bin" && pwd -P)"
	write_argument_file "${original}" "${original}"
	cp -R "${PLUGIN}" "${TEST_ROOT}/copy"
	copy="$(cd -P "${TEST_ROOT}/copy/bin" && pwd -P)"

	# A file copied from another plugin folder, one that names a folder that starts like the launcher's own, one without
	# the first line, and an empty one
	local contents
	for contents in copied longer headerless empty; do
		case "${contents}" in
			copied) cp "${original}/launcher.args" "${copy}/launcher.args" ;;
			longer) write_argument_file "${copy}" "${copy}-other" ;;
			headerless) printf '%s\n' '-Dfrom=argument-file' > "${copy}/launcher.args" ;;
			empty) : > "${copy}/launcher.args" ;;
		esac

		run env -u TMPDIR "${TEST_ROOT}/copy/bin/plugin-info" argument

		[ "${status}" -eq 0 ]
		[ "$(printf '%s\n' "${output}" | grep -c '^\[@')" -eq 0 ]
		printf '%s\n' "${output}" | grep -F -A1 -- '[--module-path]' | grep -Fxq -- "[${copy}/runtime/modules]"
		[ "$(program_arguments)" = "[argument]" ]
	done
}

@test "the java wrapper passes Java the full options when the plugin holds its argument file" {
	create_echo_runtime_plugin
	local bin
	bin="$(cd -P "${PLUGIN}/bin" && pwd -P)"
	write_argument_file "${bin}" "${bin}"

	run "${PLUGIN}/bin/java" -version

	[ "${status}" -eq 0 ]
	[ "$(printf '%s\n' "${output}" | grep -c '^\[@')" -eq 0 ]
	printf '%s\n' "${output}" | grep -Fxq '[--module-path]'
}

@test "a launcher run through a symbolic link runs its program on the runtime of the plugin that holds the launcher" {
	create_bundled_plugin
	create_symbolic_link "${PLUGIN}/bin/plugin-info" "${TEST_ROOT}/linked launcher"

	run "${TEST_ROOT}/linked launcher"

	[ "${status}" -eq 0 ]
	[ "${output}" = "ran ${REAL_PLUGIN}/bin/runtime/bin/java" ]

	# A link whose target is relative to the link's folder, run by its path and by its bare name in that folder
	mkdir "${TEST_ROOT}/links"
	create_symbolic_link "../bundled plugin/bin/plugin-info" "${TEST_ROOT}/links/relative launcher"

	run "${TEST_ROOT}/links/relative launcher"

	[ "${status}" -eq 0 ]
	[ "${output}" = "ran ${REAL_PLUGIN}/bin/runtime/bin/java" ]

	cd "${TEST_ROOT}/links"
	run /bin/sh "relative launcher"

	[ "${status}" -eq 0 ]
	[ "${output}" = "ran ${REAL_PLUGIN}/bin/runtime/bin/java" ]
}

@test "a launcher that finds none of its own programs runs its plugin's java, not the one in the current folder" {
	create_bundled_plugin
	enter_folder_with_planted_runtime "${PLUGIN}/bin/plugin-info"

	run --separate-stderr "${PLUGIN}/bin/plugin-info"

	[ ! -e "${SESSION_JAVA_RAN}" ]
	[ "${status}" -eq 0 ]
	[ "${output}" = "ran ${REAL_PLUGIN}/bin/runtime/bin/java" ]
}

@test "a launcher that cannot read the symbolic link it was run through exits with status 3 and runs no java" {
	create_bundled_plugin
	enter_folder_with_planted_runtime "${PLUGIN}/bin/plugin-info"
	create_symbolic_link "${PLUGIN}/bin/plugin-info" "${SESSION_FOLDER}/linked"

	run --separate-stderr /bin/sh linked

	[ ! -e "${SESSION_JAVA_RAN}" ]
	[ "${status}" -eq 3 ]
	[ "${output}" = '' ]
	[[ "${stderr}" == *"CAT cannot start: readlink could not read the symbolic link ./linked"* ]]
}

@test "a launcher runs no program from a folder of the caller's PATH and gives its program the caller's PATH" {
	local platform planted="${TEST_ROOT}/planted"
	plant_programs "${planted}" sh env sed readlink dirname getconf
	# A TMPDIR value makes the launcher of a macOS plugin run getconf
	export TMPDIR="${TEST_ROOT}/session temp"

	for platform in linux macos; do
		create_echo_runtime_plugin "${platform}"
		write_stub_java "${RUNTIME}" <<'SCRIPT'
exec /usr/bin/env
SCRIPT
		# The launcher reads a symbolic link with a program of its own
		create_symbolic_link "${PLUGIN}/bin/plugin-info" "${TEST_ROOT}/linked launcher"

		assert_caller_path_only_passed_on "${planted}" 0 "${TEST_ROOT}/linked launcher"
	done
}

@test "a launcher refuses a runtime without an executable java" {
	create_echo_runtime_plugin
	rm -r "${RUNTIME}"
	mkdir "${RUNTIME}"

	run "${PLUGIN}/bin/plugin-info"

	assert_unusable_runtime

	mkdir "${RUNTIME}/bin"
	printf '#!/bin/sh\n' > "${RUNTIME}/bin/java"

	run "${PLUGIN}/bin/plugin-info"

	assert_unusable_runtime
}
