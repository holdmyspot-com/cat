#!/usr/bin/env bats

# Tests the batch launchers that the build writes into a Windows plugin, which has no POSIX launchers, generated from
# their template, with a fake java.exe in place of the plugin's Java runtime: PowerShell, in which Codex runs commands on
# Windows, runs each launcher by the absolute path without an extension that CAT's rules name, such as
# <plugin>\bin\plugin-info. The launchers preserve the caller's environment while dropping JVM options in the Java
# child, a program's launcher passes Java the argument file that names its own folder, and the plugin's java.cmd wrapper
# passes the plugin's startup cache when the cache exists. What Java does with the argument file and the cache, and the
# programs' own behavior, are tested in Java.

bats_require_minimum_version 1.5.0

load bootstrap-helpers
load launcher-helpers
load windows-helpers

# Builds the fake java.exe that every test's runtimes copy.
# Side effects: Exports FAKE_JAVA, the fake's path.
setup_file()
{
	export FAKE_JAVA="${BATS_FILE_TMPDIR}/java.exe"
	build_fake_java "${FAKE_JAVA}"
}

# Creates a plugin with the batch launcher of a program, whose runtime's java.exe is the fake. The fake's folder of
# files is the plugin's bin folder.
#
# Arguments:
#   $1 - The plugin's directory.
#
# Outputs:
#   PLUGIN - the plugin's directory
create_bundled_plugin()
{
	PLUGIN="$1"
	mkdir -p "${PLUGIN}/bin/runtime/bin"
	write_batch_launcher "${PLUGIN}/bin/plugin-info.cmd" app/example.Main
	cp "${FAKE_JAVA}" "${PLUGIN}/bin/runtime/bin/java.exe"
}

# Requirement: R-I110
@test "a Windows launcher runs the java.exe of its plugin's runtime, whatever runtime-binding the plugin holds" {
	create_bundled_plugin "${TEST_ROOT}/relocated plugin"
	printf '%s\n' "$(cygpath -w "${TEST_ROOT}/removed runtime")" > "${PLUGIN}/bin/runtime-binding"
	printf 'fake java output\n' > "${PLUGIN}/bin/java-output"

	run --separate-stderr powershell_command '& $env:LAUNCHER' "LAUNCHER=$(cygpath -w "${PLUGIN}/bin/plugin-info.cmd")" \
		< /dev/null

	[ "${status}" -eq 0 ]
	[ "${output//$'\r'/}" = "fake java output" ]
	grep -Fx -- '[-m]' "${PLUGIN}/bin/java-invocation.txt"
}

@test "a batch file that calls a Windows launcher keeps its own JVM option variables after the launcher returns" {
	create_bundled_plugin "${TEST_ROOT}/called plugin"
	plugin="${PLUGIN}"
	caller="${TEST_ROOT}/caller.cmd"
	printf '%s\r\n' '@echo off' 'set "JAVA_TOOL_OPTIONS=-Dcaller.tool=1"' 'set "JDK_JAVA_OPTIONS=-Dcaller.jdk=1"' \
		'set "_JAVA_OPTIONS=-Dcaller.legacy=1"' 'set "CLASSPATH=caller-classpath"' 'set "JLINK_VM_OPTIONS=-Dcaller.jlink=1"' \
		'set "BIN=caller-bin"' 'set "JAVA=caller-java"' 'set "CACHE=caller-cache"' \
		'call "%LAUNCHER%" > nul 2>&1' 'echo launcher=%ERRORLEVEL%' 'echo JAVA_TOOL_OPTIONS=%JAVA_TOOL_OPTIONS%' \
		'echo JDK_JAVA_OPTIONS=%JDK_JAVA_OPTIONS%' 'echo _JAVA_OPTIONS=%_JAVA_OPTIONS%' 'echo CLASSPATH=%CLASSPATH%' \
		'echo JLINK_VM_OPTIONS=%JLINK_VM_OPTIONS%' 'echo BIN=%BIN%' 'echo JAVA=%JAVA%' 'echo CACHE=%CACHE%' > "${caller}"

	run --separate-stderr powershell_command '& cmd.exe /c $env:CALLER' "CALLER=$(cygpath -w "${caller}")" \
		"LAUNCHER=$(cygpath -w "${plugin}/bin/plugin-info.cmd")" < /dev/null

	[ "${status}" -eq 0 ]
	# An empty launcher also returns 0 and leaves every variable alone, so the fake must have run
	grep -Fx -- '[-m]' "${plugin}/bin/java-invocation.txt"
	expected=$'launcher=0\nJAVA_TOOL_OPTIONS=-Dcaller.tool=1\nJDK_JAVA_OPTIONS=-Dcaller.jdk=1\n'
	expected+=$'_JAVA_OPTIONS=-Dcaller.legacy=1\nCLASSPATH=caller-classpath\nJLINK_VM_OPTIONS=-Dcaller.jlink=1\n'
	expected+=$'BIN=caller-bin\nJAVA=caller-java\nCACHE=caller-cache'
	[ "${output//$'\r'/}" == "${expected}" ]
}

# Requirement: R-I65
@test "a Windows batch launcher passes the caller's variables to Java without its own variables or JVM options" {
	bin="${TEST_ROOT}/own plugin/bin"
	mkdir -p "${bin}/runtime/bin"
	write_batch_launcher "${bin}/plugin-info.cmd" app/example.Main
	cp "${FAKE_JAVA}" "${bin}/runtime/bin/java.exe"

	launcher_variables=(BIN RUNTIME JAVA CACHE)
	jvm_options=(JAVA_TOOL_OPTIONS JDK_JAVA_OPTIONS _JAVA_OPTIONS CLASSPATH JLINK_VM_OPTIONS)
	for caller_state in set unset; do
		caller="${TEST_ROOT}/${caller_state}-caller.cmd"
		{
			printf '%s\r\n' '@echo off'
			for name in "${launcher_variables[@]}"; do
				value=
				if [ "${caller_state}" = set ]; then
					value="caller-${name}"
				fi
				printf 'set "%s=%s"\r\n' "${name}" "${value}"
			done
			for name in "${jvm_options[@]}"; do
				printf 'set "%s=injected-option"\r\n' "${name}"
			done
			printf '%s\r\n' 'call "%LAUNCHER%"' 'exit /b %ERRORLEVEL%'
		} > "${caller}"
		report="${bin}/java-invocation.txt"
		rm -f -- "${report}"

		run --separate-stderr powershell_command '& cmd.exe /c $env:CALLER; exit $LASTEXITCODE' \
			"CALLER=$(cygpath -w "${caller}")" "LAUNCHER=$(cygpath -w "${bin}/plugin-info.cmd")" < /dev/null

		[ "${status}" -eq 0 ]
		# The report exists only when the fake ran, and the checks of unset variables pass on a missing report
		grep -Fx -- '[-m]' "${report}"
		for name in "${launcher_variables[@]}"; do
			if [ "${caller_state}" = set ]; then
				grep -Fx -- "env:${name}=caller-${name}" "${report}"
			else
				[ -z "$(grep "^env:${name}=" "${report}")" ]
			fi
		done
		for name in "${jvm_options[@]}"; do
			[ -z "$(grep "^env:${name}=" "${report}")" ]
		done
	done
}

@test "a Windows launcher passes Java its argument file when the file names the launcher's own bin folder, and the full options otherwise" {
	create_bundled_plugin "${TEST_ROOT}/argument # plugin"
	bin="${PLUGIN}/bin"
	argument_file="${bin}/$(launcher_value ARGUMENT_FILE)"
	report="${bin}/java-invocation.txt"
	printf '%s %s\r\n-Dfrom=argument-file\r\n' "$(launcher_value ARGUMENT_FILE_HEADER)" "$(cygpath -m "${bin}")" \
		> "${argument_file}"

	run --separate-stderr powershell_command '& $env:LAUNCHER "two words"' \
		"LAUNCHER=$(cygpath -w "${bin}/plugin-info.cmd")" < /dev/null

	[ "${status}" -eq 0 ]
	grep -Fx -- "[@$(cygpath -w "${argument_file}")]" "${report}"
	grep -Fx -- '[app/example.Main]' "${report}"
	grep -Fx -- '[two words]' "${report}"
	[ -z "$(grep -Fx -- '[--module-path]' "${report}")" ]

	printf '%s %s\r\n' "$(launcher_value ARGUMENT_FILE_HEADER)" "$(cygpath -m "${TEST_ROOT}/other/bin")" \
		> "${argument_file}"
	rm -f -- "${report}"

	run --separate-stderr powershell_command '& $env:LAUNCHER "two words"' \
		"LAUNCHER=$(cygpath -w "${bin}/plugin-info.cmd")" < /dev/null

	[ "${status}" -eq 0 ]
	grep -Fx -- '[--module-path]' "${report}"
	grep -Fx -- '[two words]' "${report}"
	[ -z "$(grep -F -- '[@' "${report}")" ]
}

# Requirement: R-I110
@test "a Windows launcher whose plugin runtime has no java.exe prints one line naming the runtime and exits with status 3" {
	bin="${TEST_ROOT}/broken plugin/bin"
	mkdir -p "${bin}/runtime/bin"
	write_batch_launcher "${bin}/plugin-info.cmd" app/example.Main

	run --separate-stderr powershell_command '& $env:LAUNCHER; exit $LASTEXITCODE' \
		"LAUNCHER=$(cygpath -w "${bin}/plugin-info.cmd")" < /dev/null

	[ "${status}" -eq 3 ]
	[ -z "${output}" ]
	[ "${#stderr_lines[@]}" -eq 1 ]
	expected="CAT cannot start: the Java runtime $(cygpath -w "${bin}/runtime") has no bin\\java.exe; run the CAT entry command again to repair the installation."
	[ "${stderr//$'\r'/}" = "${expected}" ]
}

@test "PowerShell runs each launcher of a Windows plugin by its path without an extension" {
	bin="${TEST_ROOT}/windows plugin/bin"
	mkdir -p "${bin}/runtime/bin"
	write_batch_launcher "${bin}/java.cmd"
	for name in plugin-info read-part run-part; do
		write_batch_launcher "${bin}/${name}.cmd" app/example.Main
	done
	cp "${FAKE_JAVA}" "${bin}/runtime/bin/java.exe"
	printf 'fake java output\n' > "${bin}/java-output"
	script='foreach ($launcher in Get-ChildItem -LiteralPath $env:BIN -Filter *.cmd) {
	$path = Join-Path $env:BIN $launcher.BaseName
	$output = (& $path 2>&1 | ForEach-Object { "$_" }) -join " "
	$launcher.BaseName + ": " + $output
}'

	run --separate-stderr powershell_command "${script}" "BIN=$(cygpath -w "${bin}")" < /dev/null

	output="${output//$'\r'/}"
	for name in java plugin-info read-part run-part; do
		printf '%s\n' "${output}" | grep -Fx "${name}: fake java output"
	done
}

@test "PowerShell passes the project that run-part.cmd names after --project to Java unchanged, whether its path holds a space or a single quote" {
	bin="${TEST_ROOT}/project plugin/bin"
	mkdir -p "${bin}/runtime/bin"
	write_batch_launcher "${bin}/run-part.cmd" app/example.Main
	cp "${FAKE_JAVA}" "${bin}/runtime/bin/java.exe"
	# The projects as the Codex rule tells the agent to write them in PowerShell: in single quotes, each single quote
	# doubled; and the path that Java receives for each
	written=("'C:\\work\\project'" "'C:\\work\\my project'" "'C:\\work\\it''s here'")
	received=('C:\work\project' 'C:\work\my project' "C:\\work\\it's here")

	for index in "${!written[@]}"; do
		script=$'$OutputEncoding = [Text.UTF8Encoding]::new()\n@\'\nls\n\'@ | & $env:LAUNCHER --project '"${written[index]}"

		run --separate-stderr powershell_command "${script}" "LAUNCHER=$(cygpath -w "${bin}/run-part.cmd")" < /dev/null

		[ "${status}" -eq 0 ]
		grep -Fx -- '[--project]' "${bin}/java-invocation.txt"
		grep -Fx -- "[${received[index]}]" "${bin}/java-invocation.txt"
	done
}

@test "the Windows java.cmd wrapper passes the plugin's startup cache to Java when the plugin holds one and passes none before" {
	bin="${TEST_ROOT}/cached plugin/bin"
	mkdir -p "${bin}/runtime/bin"
	write_batch_launcher "${bin}/java.cmd"
	cp "${FAKE_JAVA}" "${bin}/runtime/bin/java.exe"

	run --separate-stderr powershell_command '& $env:LAUNCHER --version' "LAUNCHER=$(cygpath -w "${bin}/java.cmd")" \
		< /dev/null

	[ "${status}" -eq 0 ]
	grep -Fx -- '[--version]' "${bin}/java-invocation.txt"
	[ -z "$(grep 'AOTCache' "${bin}/java-invocation.txt")" ]
	# The wrapper turns the startup cache's log on
	grep -Fx -- '[-Xlog:aot*=info,cds*=info:stderr]' "${bin}/java-invocation.txt"

	# The launcher passes a cache by its presence, and leaves its use to Java
	mkdir "${bin}/aot"
	: > "${bin}/aot/session-start.aot"

	run --separate-stderr powershell_command '& $env:LAUNCHER --version' "LAUNCHER=$(cygpath -w "${bin}/java.cmd")" \
		< /dev/null

	[ "${status}" -eq 0 ]
	grep -Fx -- "[-XX:AOTCache=$(cygpath -w "${bin}/aot/session-start.aot")]" "${bin}/java-invocation.txt"
}
