# Helpers for the Bats files that test the launchers that the build writes into each plugin's bin folder. The build
# fills in launcher templates, which are text files in the distribution module's resources, and these helpers fill in the
# same templates, so that a test runs the launcher as generated without a build, against a stub in place of the Java
# runtime that the launcher starts.

# The folder of the launcher templates
LAUNCHER_TEMPLATES="${BATS_TEST_DIRNAME}/../../main/resources/com/holdmyspot/cat/distribution/bundle"
# The options of every plugin launcher's JVM, as the build writes them
LAUNCHER_VM_OPTIONS='-Xlog:all=off:stdout -Xlog:all=warning:stderr "-Xlog:aot*=off:stderr" "-Xlog:cds*=off:stderr"'
LAUNCHER_VM_OPTIONS+=' -XX:+PerfDisableSharedMem -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8'
LAUNCHER_VM_OPTIONS+=' -Djdk.http.auth.tunneling.disabledSchemes= --enable-native-access=com.holdmyspot.cat.common.cli'

# Writes a launcher template with each of its tokens replaced by its value.
#
# Arguments:
#   $1 - The template's file name.
#   $2... - NAME=VALUE, the value of the token @NAME@.
#
# Output:
#   Writes the filled-in template.
#
# Exit status:
#   Returns 1, naming the token, when a token of the template is left without a value.
fill_launcher_template()
{
	local text assignment
	# The marker keeps the substitution that reads the text from removing its last line ending
	text="$(cat -- "${LAUNCHER_TEMPLATES}/$1"; printf x)"
	text="${text%x}"
	shift
	for assignment in "$@"; do
		text="${text//"@${assignment%%=*}@"/"${assignment#*=}"}"
	done
	if printf '%s' "${text}" | grep -Eq '@[A-Z_]+@'; then
		printf 'The launcher template has the token %s without a value\n' \
			"$(printf '%s' "${text}" | grep -Eo '@[A-Z_]+@' | head -n 1)" >&2
		return 1
	fi
	printf '%s' "${text}"
}

# Writes the POSIX launcher that the build writes for a program of a plugin on Linux or macOS: the launcher that starts
# a program of the plugin, or the java wrapper that starts Java itself with the plugin's modules.
#
# Arguments:
#   $1 - The launcher to write.
#   $2 - The program that the launcher starts, a module and its main class as module/class; the java wrapper when
#     absent.
#
# Side effects:
#   Writes the executable launcher.
write_plugin_launcher()
{
	local program="${2:-}" arguments=""
	if [ -n "${program}" ]; then
		arguments="--add-modules org.slf4j.nop -m ${program} "
	else
		program="java with the plugin's modules"
	fi
	fill_launcher_template launcher.sh.template "PROGRAM=${program}" JAVA=java STATUS=3 "VM_OPTIONS=${LAUNCHER_VM_OPTIONS}" \
		"ARGUMENTS=${arguments}" CACHE=aot/session-start.aot MODULES=runtime/modules \
		"TMPDIR=$(cat -- "${LAUNCHER_TEMPLATES}/launcher-tmpdir.sh.fragment")" SELECTOR=bundled-runtime > "$1"
	chmod +x "$1"
}

# Writes the batch launcher that the build writes for a program of a plugin on Windows, with the line endings that
# cmd.exe requires.
#
# Arguments:
#   $1 - The launcher to write.
#   $2 - The program that the launcher starts, a module and its main class as module/class; the java wrapper when
#     absent.
#
# Side effects:
#   Writes the launcher.
write_batch_launcher()
{
	local program="${2:-}" arguments=""
	if [ -n "${program}" ]; then
		arguments="--add-modules org.slf4j.nop -m ${program} "
	else
		program="java with the plugin's modules"
	fi
	fill_launcher_template launcher.cmd.template "PROGRAM=${program}" "VM_OPTIONS=${LAUNCHER_VM_OPTIONS}" \
		"ARGUMENTS=${arguments}" STATUS=3 CACHE='aot\session-start.aot' MODULES='runtime\modules' \
		SELECTOR=bundled-runtime | awk '{ printf "%s\r\n", $0 }' > "$1"
}

# Writes the POSIX launcher of a plugin's installer that the build writes for a plugin on Linux or macOS.
#
# Arguments:
#   $1 - The launcher to write.
#
# Side effects:
#   Writes the executable launcher.
write_installer_launcher()
{
	fill_launcher_template installer.sh.template RUNTIME=runtime MODULES=runtime/modules \
		"TMPDIR=$(cat -- "${LAUNCHER_TEMPLATES}/installer-tmpdir.sh.fragment")" > "$1"
	chmod +x "$1"
}

# Writes the PowerShell launcher of a plugin's installer that the build writes for a plugin on Windows.
#
# Arguments:
#   $1 - The launcher to write.
#
# Side effects:
#   Writes the launcher.
write_powershell_installer_launcher()
{
	fill_launcher_template installer.ps1.template RUNTIME=runtime 'MODULES=runtime\modules' > "$1"
}
