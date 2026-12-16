#!/usr/bin/env bats

# Tests how the release's PowerShell entry scripts claude-installer.ps1 and codex-installer.ps1 install CAT on Windows
# when Windows PowerShell runs them through Invoke-Expression, as the installation instructions do: which plugin archive
# each downloads, how it checks the archive's digest, which install of the plugin's installer it runs and from where,
# how the installer's output and exit status reach the caller, that it deletes its temporary folder, and that it leaves
# nothing of its own in the caller's session. It also checks that direct invocation rejects arguments before download,
# while Invoke-Expression does not treat its caller's argument as an installer argument. The fake release's installer
# records its invocation. Only the Windows build runs this file; bootstrap-common.bats, bootstrap-claude.bats and
# bootstrap-codex.bats test the POSIX entry scripts.

bats_require_minimum_version 1.5.0

load bootstrap-helpers
load windows-helpers

# Publishes a fake CAT release v1.0 for Windows: one plugin archive for each harness and the release's
# claude-installer.ps1 and codex-installer.ps1, which the release's generator fills with the archives' SHA-256 digests.
#
# Each plugin archive holds the plugin folder, whose bin\installer.ps1 stands for the plugin's installer and whose
# bin\runtime holds a marker for the plugin's Java runtime. That installer writes each argument it receives on its own
# line to INSTALL_ARGUMENTS, writes the path it ran from and the content of the runtime marker in its bin folder to
# INSTALL_LOCATION, prints an install result and exits with FAKE_INSTALL_STATUS, or zero when that is unset. It writes
# its files without the byte order mark that Set-Content writes in Windows PowerShell.
#
# Arguments:
#   $1 - "tampered" to replace each archive, after its digest is pinned, with one from pack_escaping_archive, whose
#     entries point outside the folder it would be extracted into and whose download matches no digest; absent
#     otherwise.
#
# Environment:
#   TEST_ROOT - The test's own folder, which holds the archives' staging folder and digest list.
#   FAKE_RELEASE_DIRECTORY - The folder to publish the release into.
#   COMMON_RELEASE_DIRECTORY - The folder of the release's entry script templates and their generator.
#
# Side effects:
#   Creates FAKE_RELEASE_DIRECTORY with the plugin archives and the entry scripts.
create_windows_release()
{
	local staging="${TEST_ROOT}/release staging"
	local harness plugin_directory
	mkdir -p "${FAKE_RELEASE_DIRECTORY}"
	: > "${TEST_ROOT}/SHA256SUMS.txt"
	for harness in claude codex; do
		plugin_directory="$(plugin_name "${harness}")"
		mkdir -p "${staging}/${plugin_directory}/bin/runtime"
		printf 'release runtime\n' > "${staging}/${plugin_directory}/bin/runtime/marker"
		cat > "${staging}/${plugin_directory}/bin/installer.ps1" <<'SCRIPT'
[IO.File]::WriteAllLines($env:INSTALL_ARGUMENTS, [string[]] $args)
$runtime = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'runtime\marker')
[IO.File]::WriteAllLines($env:INSTALL_LOCATION, [string[]] @($PSCommandPath, $runtime))
Write-Output '{"result":"installed"}'
exit [int] $env:FAKE_INSTALL_STATUS
SCRIPT
		pack_archive "${staging}/${plugin_directory}" "${FAKE_RELEASE_DIRECTORY}/${plugin_directory}.tar.gz"
		sha256_line "${FAKE_RELEASE_DIRECTORY}/${plugin_directory}.tar.gz" >> "${TEST_ROOT}/SHA256SUMS.txt"
	done
	for harness in claude codex; do
		sh "${COMMON_RELEASE_DIRECTORY}/generate-installer.sh" "${COMMON_RELEASE_DIRECTORY}/installer.ps1" "${harness}" v1.0 \
			"${TEST_ROOT}/SHA256SUMS.txt" "${FAKE_RELEASE_DIRECTORY}/${harness}-installer.ps1"
	done
	if [ "${1:-}" = tampered ]; then
		for harness in claude codex; do
			pack_escaping_archive "${staging}/$(plugin_name "${harness}")" \
				"${FAKE_RELEASE_DIRECTORY}/$(plugin_name "${harness}").tar.gz"
		done
	fi
}

# Runs the fake release's entry script of a harness as the installation instructions do, by passing its text to
# Invoke-Expression in Windows PowerShell, with a function in place of the cmdlet that downloads release assets: it
# appends each URL to URL_LOG and copies the asset of that name from FAKE_RELEASE_DIRECTORY. An error that the script
# throws is printed after "error: ", and ends PowerShell with $LASTEXITCODE when a program set a nonzero one, and with
# status 1 otherwise. PowerShell prints "session: " and the caller's progress preference, error preference,
# strict mode, and the number of the caller's functions that the script added, removed or redefined, after either a
# successful or failed invocation.
#
# Arguments:
#   $1 - The harness, claude or codex.
#   $2... - NAME=VALUE assignments of the environment that the agent's shell adds.
#
# Environment:
#   CALLER_SENTINEL - When passed in the environment assignments, invokes the entry script through Invoke-Expression
#     inside a caller that has this positional argument.
#   FAKE_RELEASE_DIRECTORY - The fake release, from create_windows_release.
#   CLAUDE_CONFIG_DIR, CODEX_HOME - The harness homes.
#   TMPDIR - The folder that the script receives as TEMP, for its temporary folder.
#   INSTALL_ARGUMENTS, INSTALL_LOCATION - The files that the fake installer writes.
#   URL_LOG - The file that the fake download appends each URL to.
#
# Output:
#   Writes what PowerShell writes; standard input is empty.
#
# Exit status:
#   Returns PowerShell's exit status.
run_entry()
{
	local harness="$1"
	shift
	: > "${URL_LOG}"
	# The processor that Windows PowerShell reports is the host's, whichever shell runs the test, so a test that names no
	# processor gets the one of the platform that the host's plugin archives are for
	local architecture=AMD64
	[ "$(current_platform)" != windows-arm64 ] || architecture=ARM64
	local script='$ErrorActionPreference = "Continue"
$ProgressPreference = "Continue"
Set-StrictMode -Off
function Invoke-WebRequest
{
	param([string] $Uri, [string] $OutFile, [switch] $UseBasicParsing)
	[IO.File]::AppendAllText($env:URL_LOG, "$Uri`n")
	$name = $Uri.Substring($Uri.LastIndexOf("/") + 1)
	Copy-Item -LiteralPath (Join-Path $env:FAKE_RELEASE_DIRECTORY $name) -Destination $OutFile -ErrorAction Stop
}
# Git Bash does not pass an override of the processor variables to PowerShell, so the test names the processor in
# its own variables and the script sets the ones that the entry script reads
$env:PROCESSOR_ARCHITECTURE = $env:TEST_PROCESSOR_ARCHITECTURE
if ($env:TEST_PROCESSOR_ARCHITEW6432 -eq "-") { Remove-Item Env:PROCESSOR_ARCHITEW6432 -ErrorAction SilentlyContinue }
else { $env:PROCESSOR_ARCHITEW6432 = $env:TEST_PROCESSOR_ARCHITEW6432 }
$global:LASTEXITCODE = 0
$functionsBefore = @{}
# Functions that PowerShell imports when the script first uses a command of a module belong to that module, not to the
# caller or the script
Get-ChildItem -Path Function:\ | Where-Object { -not $_.ModuleName } |
	ForEach-Object { $functionsBefore[$_.Name] = $_.Definition }
try
{
	$entryScript = [IO.File]::ReadAllText((Join-Path $env:FAKE_RELEASE_DIRECTORY "'"${harness}"'-installer.ps1"))
	if ($env:CALLER_SENTINEL)
	{
		& {
			Invoke-Expression $entryScript
			[Console]::Out.WriteLine("caller: " + $args[0])
		} $env:CALLER_SENTINEL
	}
	else
	{
		Invoke-Expression $entryScript
	}
}
catch
{
	[Console]::Out.WriteLine("error: " + $_.Exception.Message)
	if ($LASTEXITCODE) { exit $LASTEXITCODE }
	exit 1
}
finally
{
	$strictMode = "off"
	try { $null = $unsetBootstrapCallerProbe }
	catch { $strictMode = "on" }
	$functionsAfter = @{}
	Get-ChildItem -Path Function:\ | Where-Object { -not $_.ModuleName } |
		ForEach-Object { $functionsAfter[$_.Name] = $_.Definition }
	$changedFunctions = @(@($functionsBefore.Keys) + @($functionsAfter.Keys) | Sort-Object -Unique |
		Where-Object { $functionsBefore[$_] -cne $functionsAfter[$_] }).Count
	[Console]::Out.WriteLine("session: $ProgressPreference $ErrorActionPreference $strictMode $changedFunctions")
}'
	(
		# PowerShell 7's module paths, which Git Bash may inherit, make Windows PowerShell load incompatible utility
		# modules that hide Get-FileHash, so Windows PowerShell builds its own default module path
		unset PSModulePath
		powershell_command "${script}" \
			"FAKE_RELEASE_DIRECTORY=$(cygpath -w "${FAKE_RELEASE_DIRECTORY}")" \
			"CLAUDE_CONFIG_DIR=$(cygpath -w "${CLAUDE_CONFIG_DIR}")" \
			"CODEX_HOME=$(cygpath -w "${CODEX_HOME}")" \
			"TEMP=$(cygpath -w "${TMPDIR}")" \
			"INSTALL_ARGUMENTS=$(cygpath -w "${INSTALL_ARGUMENTS}")" \
			"INSTALL_LOCATION=$(cygpath -w "${INSTALL_LOCATION}")" \
			"URL_LOG=$(cygpath -w "${URL_LOG}")" \
			"TEST_PROCESSOR_ARCHITECTURE=${architecture}" TEST_PROCESSOR_ARCHITEW6432=- \
			"$@" < /dev/null
	)
}

# Runs a generated PowerShell entry script by direct invocation with one argument, with a function in place of the
# downloader so an unexpected download is recorded locally instead of reaching the network.
#
# Arguments:
#   $1 - The harness, claude or codex.
#
# Environment:
#   FAKE_RELEASE_DIRECTORY - The fake release from create_windows_release.
#   TEMP - The test's temporary folder for the installer.
#   URL_LOG - The file that records attempted downloads.
#
# Output:
#   Writes PowerShell's output; standard input is empty.
#
# Exit status:
#   Returns PowerShell's exit status.
run_direct_entry()
{
	local harness="$1"
	local script='$ErrorActionPreference = "Stop"
function Invoke-WebRequest
{
	param([string] $Uri, [string] $OutFile, [switch] $UseBasicParsing)
	[IO.File]::AppendAllText($env:URL_LOG, "$Uri`n")
	$name = $Uri.Substring($Uri.LastIndexOf("/") + 1)
	Copy-Item -LiteralPath (Join-Path $env:FAKE_RELEASE_DIRECTORY $name) -Destination $OutFile
}
try
{
	& $env:ENTRY_SCRIPT $env:ENTRY_ARGUMENT
	[Console]::Out.WriteLine("unexpected success")
}
catch
{
	[Console]::Out.WriteLine("error: " + $_.Exception.Message)
	exit 1
}'
	: > "${URL_LOG}"
	(
		unset PSModulePath
		powershell_command "${script}" \
			"FAKE_RELEASE_DIRECTORY=$(cygpath -w "${FAKE_RELEASE_DIRECTORY}")" \
			"TEMP=$(cygpath -w "${TMPDIR}")" \
			"URL_LOG=$(cygpath -w "${URL_LOG}")" \
			"ENTRY_SCRIPT=$(cygpath -w "${FAKE_RELEASE_DIRECTORY}/${harness}-installer.ps1")" \
			ENTRY_ARGUMENT=unexpected < /dev/null
	)
}

# Checks that the last run of an entry script ran the install of the installer in its extracted plugin archive for a
# harness, beside that plugin's runtime, with exactly the arguments that install accepts.
#
# Arguments:
#   $1 - The harness, claude or codex.
#   $2 - The harness home that install must receive.
#
# Environment:
#   INSTALL_ARGUMENTS, INSTALL_LOCATION - What the fake installer recorded.
#   TMPDIR - The folder that the script received as TEMP.
expect_windows_install_ran_for()
{
	[ "$(tr -d '\r' < "${INSTALL_ARGUMENTS}")" = "--home
$(cygpath -w "$2")
install
--harness
$1" ]
	local launcher
	launcher="$(sed -n '1p' "${INSTALL_LOCATION}" | tr -d '\r')"
	# Windows PowerShell gives the installer its path with each short 8.3 folder name, such as RUNNER~1, in its long
	# form
	[[ "${launcher}" == "$(cygpath -w -l "${TMPDIR}")\\"*"\\$(plugin_name "$1")\\bin\\installer.ps1" ]]
	[ "$(sed -n '2p' "${INSTALL_LOCATION}" | tr -d '\r')" = "release runtime" ]
}

# A script chooses its harness itself, so the harness variable of the other harness in the shell makes no difference
# Requirement: R-I72
@test "each PowerShell entry script downloads only its harness's plugin and runs its installer's install from the extracted plugin, whichever harness the shell belongs to" {
	create_windows_release

	for harness in claude codex; do
		# The shell of the other harness
		if [ "${harness}" = claude ]; then
			other_harness_variable=CODEX_THREAD_ID=thread
		else
			other_harness_variable=CLAUDECODE=1
		fi

		run --separate-stderr run_entry "${harness}" "${other_harness_variable}"

		[ "${status}" -eq 0 ]
		[[ "${output}" == *'{"result":"installed"}'* ]]
		[ "$(tr -d '\r' < "${URL_LOG}")" = "${RELEASE_DOWNLOAD_URL}/$(plugin_name "${harness}").tar.gz" ]
		if [ "${harness}" = claude ]; then
			expect_windows_install_ran_for claude "${CLAUDE_CONFIG_DIR}"
		else
			expect_windows_install_ran_for codex "${CODEX_HOME}"
		fi
		[ -z "$(ls -A "${TMPDIR}")" ]
	done
}

# Requirement: R-I72
@test "a PowerShell entry script leaves the caller's session as it found it" {
	create_windows_release

	run --separate-stderr run_entry claude

	[ "${status}" -eq 0 ]
	[[ "${output}" == *"session: Continue Continue off 0"* ]]
}

# Requirement: R-I72
@test "direct invocation of a PowerShell entry rejects arguments before downloading or installing" {
	create_windows_release

	for harness in claude codex; do
		run --separate-stderr run_direct_entry "${harness}"

		[ "${status}" -eq 1 ]
		output="$(printf '%s' "${output}" | tr -d '\r')"
		[[ "${output}" == "error: Unsupported argument: unexpected."$'\n'"Usage: ${harness}-installer.ps1. This script installs only CAT v1.0 and takes no argument."* ]]
		[[ "${output}" == *"To install another release, run that release's own ${harness}-installer.ps1."* ]]
		[ ! -s "${URL_LOG}" ]
		[ ! -e "${INSTALL_ARGUMENTS}" ]
		[ -z "$(ls -A "${TMPDIR}")" ]
	done
}

@test "Invoke-Expression ignores the caller's positional argument when installing" {
	create_windows_release

	run --separate-stderr run_entry claude CALLER_SENTINEL=caller-sentinel

	[ "${status}" -eq 0 ]
	[[ "$(printf '%s' "${output}" | tr -d '\r')" == *"caller: caller-sentinel"* ]]
	expect_windows_install_ran_for claude "${CLAUDE_CONFIG_DIR}"
}

# Requirement: R-I72
@test "a PowerShell entry script passes the installer's nonzero exit status to its caller and still deletes its temporary folder" {
	create_windows_release

	run --separate-stderr run_entry codex FAKE_INSTALL_STATUS=5

	[ "${status}" -eq 5 ]
	[[ "${output}" == *"error: CAT's installer install exited with status 5."* ]]
	expect_windows_install_ran_for codex "${CODEX_HOME}"
	[ -z "$(ls -A "${TMPDIR}")" ]
}

# The tampered archive holds entries that point outside the folder it would be extracted into, so a script that
# extracted it before checking its digest could write anywhere the user may write
# Requirement: R-I72, R-I75
@test "a PowerShell entry script refuses a tampered plugin archive before extracting any of it or running its installer" {
	create_windows_release tampered

	run --separate-stderr run_entry codex

	[ "${status}" -eq 1 ]
	[[ "${output}" == *"does not match the SHA-256 digest"* ]]
	[ ! -e "${TEST_ROOT}/outside-marker" ]
	[ ! -e "${TEST_ROOT}/absolute-marker" ]
	[ ! -e "${INSTALL_ARGUMENTS}" ]
	[ -z "$(ls -A "${TMPDIR}")" ]
}

# Windows reports the processor of the machine in PROCESSOR_ARCHITEW6432 to a process that runs under WOW64 or under
# emulation, and the processor of the process itself in PROCESSOR_ARCHITECTURE. A Windows ARM64 machine gets the
# native plugin whichever process runs the script, and an x64 machine gets the x64 plugin as before.
# Requirement: R-I198
@test "a PowerShell entry script downloads the plugin of the machine's processor, and the native one on Windows ARM64 whether or not its PowerShell is emulated" {
	local case_name architecture machine platform harness
	for case in "native-arm64 ARM64 - windows-arm64" "emulated-x64-on-arm64 AMD64 ARM64 windows-arm64" \
		"x86-on-arm64 x86 ARM64 windows-arm64" "native-x64 AMD64 - windows-x64" "x86-on-x64 x86 AMD64 windows-x64"; do
		read -r case_name architecture machine platform <<< "${case}"
				rm -rf -- "${FAKE_RELEASE_DIRECTORY}" "${TEST_ROOT}/release staging"
		export PLUGIN_PLATFORM="${platform}"
		create_windows_release

		for harness in claude codex; do
			run --separate-stderr run_entry "${harness}" "TEST_PROCESSOR_ARCHITECTURE=${architecture}" \
				"TEST_PROCESSOR_ARCHITEW6432=${machine}"

			[ "${status}" -eq 0 ] || { echo "${case_name}: ${harness} exited with ${status}: ${output}" >&2; false; }
			[ "$(tr -d '\r' < "${URL_LOG}")" = "${RELEASE_DOWNLOAD_URL}/cat-${harness}-${platform}-v1.0.tar.gz" ] ||
				{ echo "${case_name}: ${harness} downloaded $(cat "${URL_LOG}")" >&2; false; }
		done
	done
}

# Requirement: R-I198
@test "a PowerShell entry script refuses a processor that CAT publishes no plugin for, naming it, before downloading anything" {
	create_windows_release

	run --separate-stderr run_entry claude TEST_PROCESSOR_ARCHITECTURE=x86 TEST_PROCESSOR_ARCHITEW6432=-

	[ "${status}" -eq 1 ]
	[[ "${output}" == *"error: Unsupported platform: Windows x86."* ]]
	[ ! -s "${URL_LOG}" ]
	[ ! -e "${INSTALL_ARGUMENTS}" ]
	[ -z "$(ls -A "${TMPDIR}")" ]
}
