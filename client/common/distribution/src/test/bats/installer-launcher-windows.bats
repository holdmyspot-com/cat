#!/usr/bin/env bats
# Tests the PowerShell installer launcher that the build writes into each Windows plugin, generated from its template,
# as Windows PowerShell runs it through -File from Git Bash, with a fake java.exe in place of the plugin's Java runtime:
# its argument forwarding, its removal of environment-supplied JVM options, the caller's PATH and working directory that
# the installer receives, its start of the plugin's own java.exe and its exit-status and output pass-through. Only the
# Windows build runs this file; the POSIX launchers' tests are in installer-launcher.bats.

bats_require_minimum_version 1.5.0

load windows-helpers
load launcher-helpers

# Builds the fake java.exe that every test's runtimes copy.
# Side effects: Exports FAKE_JAVA, the fake's path.
setup_file()
{
	export FAKE_JAVA="${BATS_FILE_TMPDIR}/java.exe"
	build_fake_java "${FAKE_JAVA}"
}

# Creates a test-owned directory beneath the module's target folder, whose path Windows PowerShell and the fake java.exe
# report as given, without the short names that a temporary folder's path can hold.
# Side effects: Creates TEST_ROOT, which teardown removes.
setup()
{
	mkdir -p "${BATS_TEST_DIRNAME}/../../../target"
	TEST_ROOT="$(mktemp -d "${BATS_TEST_DIRNAME}/../../../target/installer-launcher-windows.XXXXXX")"
	TEST_ROOT="$(cd -P "${TEST_ROOT}" && pwd -P)"
}

# Removes only the directory created for this test, including after failed setup or assertions.
teardown()
{
	if [ -n "${TEST_ROOT:-}" ]; then
		rm -rf -- "${TEST_ROOT}"
	fi
}

# Writes a Java runtime whose java.exe is the fake, as a plugin holds it.
# Arguments: the absolute path of the runtime directory, its marker text, and the status of its java -version.
# Side effects: Creates the directory with bin\java.exe, version-status and a marker file that names the runtime.
write_runtime()
{
	mkdir -p "$1/bin"
	cp "${FAKE_JAVA}" "$1/bin/java.exe"
	printf '%s\n' "$2" > "$1/marker"
	printf '%s\n' "$3" > "$1/version-status"
}

# Prints the arguments that the fake java.exe of a folder's runtime last received, one [argument] per line.
# Arguments: the folder that holds the fake's java-invocation.txt.
# Output: the arguments.
java_arguments()
{
	sed -n '/^\[/p' "$1/java-invocation.txt"
}

# Prints the value of an environment variable that the fake java.exe of a folder's runtime last received.
# Arguments: the folder that holds the fake's java-invocation.txt, and the variable's name in upper case.
# Output: the value, or nothing when the variable was not set.
java_variable()
{
	sed -n "s/^env:$2=//p" "$1/java-invocation.txt"
}

# Prints the arguments that the fake java.exe of a folder's runtime last received after the main class that -m names,
# one [argument] per line.
# Arguments: the folder that holds the fake's java-invocation.txt.
# Output: the arguments that java.exe passes to the installer.
installer_arguments()
{
	java_arguments "$1" | awk 'found == 2 { print; next } found == 1 { found = 2; next } $0 == "[-m]" { found = 1 }'
}

# Writes the PowerShell installer launcher that the build generates into a plugin directory whose path holds spaces,
# beside a Java runtime whose java.exe is the fake. The fake's folder of files is the plugin's bin
# folder.
# Outputs:
#   PLUGIN - the plugin directory, holding bin\installer.ps1 and bin\runtime\bin\java.exe
create_plugin_installer()
{
	PLUGIN="${TEST_ROOT}/plugin with spaces"
	mkdir -p "${PLUGIN}/bin/runtime/modules"
	write_powershell_installer_launcher "${PLUGIN}/bin/installer.ps1"
	write_runtime "${PLUGIN}/bin/runtime" plugin 0
}

@test "the plugin's PowerShell installer launcher grants native access to the common module and passes no --illegal-native-access" {
	create_plugin_installer

	run powershell_file "${PLUGIN}/bin/installer.ps1" status

	[ "${status}" -eq 0 ]
	java_arguments "${PLUGIN}/bin" | grep -Fqx '[--enable-native-access=com.holdmyspot.cat.common.cli]'
	[ "$(java_arguments "${PLUGIN}/bin" | grep -c -- '--illegal-native-access')" -eq 0 ]
}

# Windows PowerShell parses the command line that Git Bash builds for -File itself, so an argument that holds a space,
# a quotation mark or nothing reaches the launcher only if that parsing keeps it, and reaches java.exe only if the
# launcher quotes it again for the Microsoft C runtime's rules.
@test "the plugin's PowerShell installer launcher runs java.exe of the plugin's own runtime with spaces, quotation marks and an empty argument intact" {
	create_plugin_installer

	run powershell_file "${PLUGIN}/bin/installer.ps1" status 'first argument' '' 'quote " here' 'back\slash\' \
		'percent %PATH% and $dollar'

	[ "${status}" -eq 0 ]
	expected="$(printf '[%s]\n' status 'first argument' '' 'quote " here' 'back\slash\' 'percent %PATH% and $dollar')"
	[ "$(installer_arguments "${PLUGIN}/bin")" = "${expected}" ]
}

@test "the plugin's PowerShell installer launcher gives java.exe the caller's PATH and directory and no injected JVM options" {
	create_plugin_installer
	mkdir "${TEST_ROOT}/work" "${TEST_ROOT}/caller bin"
	export PATH="${TEST_ROOT}/caller bin:${PATH}"
	export JAVA_TOOL_OPTIONS=hostile JDK_JAVA_OPTIONS=hostile _JAVA_OPTIONS=hostile CLASSPATH=hostile \
		JLINK_VM_OPTIONS=hostile
	cd "${TEST_ROOT}/work"

	run powershell_file "${PLUGIN}/bin/installer.ps1" status

	[ "${status}" -eq 0 ]
	[ "$(sed -n 's/^cwd=//p' "${PLUGIN}/bin/java-invocation.txt")" = "$(cygpath -w "${TEST_ROOT}/work")" ]
	[[ ";$(java_variable "${PLUGIN}/bin" PATH);" == *";$(cygpath -w "${TEST_ROOT}/caller bin");"* ]]
	run ! grep -E '^env:(JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS|_JAVA_OPTIONS|CLASSPATH|JLINK_VM_OPTIONS)=' \
		"${PLUGIN}/bin/java-invocation.txt"
}

@test "the plugin's PowerShell installer launcher passes each installer status and its output through unchanged" {
	local code
	create_plugin_installer
	for code in 0 1 2 3 4 5 6 75; do
		printf '%s\n' "{\"result\":\"status ${code}\"}" > "${PLUGIN}/bin/java-output"
		printf '%s\n' "${code}" > "${PLUGIN}/bin/java-status"

		run --separate-stderr powershell_file "${PLUGIN}/bin/installer.ps1" install --harness claude

		[ "${status}" -eq "${code}" ]
		[ "${output}" = "{\"result\":\"status ${code}\"}" ]
		[ -z "${stderr}" ]
	done
}

@test "the plugin's PowerShell installer launcher reports a missing plugin runtime with one diagnostic and status 3" {
	create_plugin_installer
	rm -rf -- "${PLUGIN}/bin/runtime"

	run --separate-stderr powershell_file "${PLUGIN}/bin/installer.ps1" status

	[ "${status}" -eq 3 ]
	[ -z "${output}" ]
	java="$(cygpath -w "${PLUGIN}/bin/runtime/bin/java.exe")"
	[ "${stderr}" = "CAT installer runtime is missing: ${java} is not a file; reinstall CAT." ]
}
