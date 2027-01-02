#!/usr/bin/env bats

# Tests what the entry scripts claude-installer.sh and codex-installer.sh do alike: which assets they download and
# verify, the platform they name them for, the arguments they refuse, how they run the install of the installer in the
# extracted plugin archive, and the exit status and cleanup that follow; the release tags, harnesses and digest lists
# that the generator of the scripts refuses; and the release workflow's rendering of the release notes, which holds the
# entry command. The wording of the release notes and of the agent installation instructions is tested by
# InstallationDocumentsTest.
#
# The tests publish a fake release whose installer only records how it was run, so that they decide what the entry
# scripts download, verify and run.

load bootstrap-helpers
load caller-path-helpers

# Replaces the installer in the Claude plugin archive of the release from create_fake_release, and publishes the entry
# scripts again with the new archive's digest. The release then lists no other archive.
#
# Arguments:
#   $1 - The body of the installer's shell script.
#
# Side effects:
#   Rewrites the archive and the entry scripts in FAKE_RELEASE_DIRECTORY.
replace_claude_installer()
{
	local plugin="${TEST_ROOT}/release staging/$(plugin_name claude)"
	local archive="${FAKE_RELEASE_DIRECTORY}/$(plugin_name claude).tar.gz"
	printf '#!/bin/sh\n%s\n' "$1" > "${plugin}/bin/installer"
	pack_archive "${plugin}" "${archive}"
	sha256_line "${archive}" > "${TEST_ROOT}/SHA256SUMS.txt"
	publish_entry_scripts
}

# Makes the published claude-installer.sh search, after FAKE_BIN, only a folder that holds the utilities that it uses
# and has no sha256sum, as on a system that has only shasum.
#
# Side effects:
#   Creates the folder, exports its path as SYSTEM_TOOLS and rewrites the script's search path.
#
# Exit status:
#   Returns a nonzero status when the script has no line that sets the folders that it searches.
hide_sha256sum()
{
	local script="${FAKE_RELEASE_DIRECTORY}/claude-installer.sh" tool
	export SYSTEM_TOOLS="${TEST_ROOT}/system tools"
	mkdir -p "${SYSTEM_TOOLS}"
	for tool in sh uname awk mktemp mkdir tar ls rm cp cat; do
		printf '#!/bin/sh\nPATH=/usr/bin:/bin\nexec %s "$@"\n' "${tool}" > "${SYSTEM_TOOLS}/${tool}"
		chmod +x "${SYSTEM_TOOLS}/${tool}"
	done
	sed 's|^PATH="${FAKE_BIN}:/usr/bin:/bin"$|PATH="${FAKE_BIN}:${SYSTEM_TOOLS}"|' "${script}" > "${script}.tests"
	mv "${script}.tests" "${script}"
	grep -Fxq 'PATH="${FAKE_BIN}:${SYSTEM_TOOLS}"' "${script}"
}

# Requirement: R-I72
@test "entry script downloads only its harness's plugin archive from the release's download URL" {
	simulate_posix_platform
	export PATH="${FAKE_BIN}:${PATH}"
	create_fake_release

	for harness in claude codex; do
		: > "${URL_LOG}"

		run single_command "${harness}"

		[ "${status}" -eq 0 ]
		[ "$(cat "${URL_LOG}")" = "$(entry_url "${harness}")
${RELEASE_DOWNLOAD_URL}/$(plugin_name "${harness}").tar.gz" ]
	done
}

@test "entry script runs no program from a folder of the caller's PATH and gives the installer the caller's PATH" {
	create_fake_release
	local planted="${TEST_ROOT}/planted"
	plant_programs "${planted}" sh env uname mktemp mkdir curl awk sha256sum shasum tar gzip ls rm basename sed cygpath
	# The installer writes the environment that it received
	replace_claude_installer 'exec /usr/bin/env'

	assert_caller_path_only_passed_on "${planted}" 0 /bin/sh "${FAKE_RELEASE_DIRECTORY}/claude-installer.sh"
}

@test "entry script on Windows runs no cygpath from a folder of the caller's PATH to convert the harness home" {
	create_fake_uname MINGW64_NT-10.0-26100 aarch64
	cat > "${FAKE_BIN}/cygpath" <<'SCRIPT'
#!/bin/sh
printf 'C:\\converted%s\n' "$2"
SCRIPT
	chmod +x "${FAKE_BIN}/cygpath"
	# The fake uname must be found first when the release is created, so that the release's archives name Windows ARM64
	export PATH="${FAKE_BIN}:${PATH}"
	create_fake_release
	local planted="${TEST_ROOT}/planted"
	plant_programs "${planted}" cygpath
	replace_claude_installer 'exec /usr/bin/env'

	assert_caller_path_only_passed_on "${planted}" 0 /bin/sh "${FAKE_RELEASE_DIRECTORY}/claude-installer.sh"
}

# Git Bash's tar, without a PATH, searches the current folder for gzip and not /usr/bin. Linux's default search finds
# gzip in /usr/bin, which is why the test reads the PATH that tar received
@test "entry script gives tar a PATH of its own folders, on which tar finds gzip, when the caller has no PATH" {
	# Under Git Bash, the script would otherwise add Git's folders of native programs to the PATH
	simulate_posix_platform
	export PATH="${FAKE_BIN}:${PATH}"
	create_fake_release
	# Stands for tar, which starts gzip by name to read a compressed archive: records the PATH that it received and runs
	# tar
	cat > "${FAKE_BIN}/tar" <<'SCRIPT'
#!/bin/sh
/usr/bin/env | /usr/bin/grep '^PATH=' >> "${TEST_ROOT}/tar-paths" || echo 'no PATH' >> "${TEST_ROOT}/tar-paths"
exec /usr/bin/tar "$@"
SCRIPT
	chmod +x "${FAKE_BIN}/tar"

	run env -u PATH /bin/sh "${FAKE_RELEASE_DIRECTORY}/claude-installer.sh"

	[ "${status}" -eq 0 ]
	sort -u "${TEST_ROOT}/tar-paths"
	[ "$(sort -u "${TEST_ROOT}/tar-paths")" = "PATH=${FAKE_BIN}:/usr/bin:/bin" ]
}

# shasum is a Perl script, so PERL5LIB, PERL5OPT and PERLLIB would make it load code from the folders that they name,
# which a sandboxed session may be able to write
@test "entry script verifies a download with shasum without Perl's variables, which the installer still receives" {
	simulate_posix_platform
	export PATH="${FAKE_BIN}:${PATH}"
	create_fake_release
	replace_claude_installer 'printf "%s %s %s\n" "${PERL5LIB-unset}" "${PERL5OPT-unset}" "${PERLLIB-unset}"'
	hide_sha256sum
	# Stands for shasum -a 256 with the file on standard input, which writes the digest as sha256sum does; records
	# that it ran and which of Perl's variables it received
	cat > "${FAKE_BIN}/shasum" <<'SCRIPT'
#!/bin/sh
printf 'ran\n' >> "${TEST_ROOT}/shasum.log"
for name in PERL5LIB PERL5OPT PERLLIB; do
	eval "[ -z \"\${${name}+set}\" ]" || printf '%s\n' "${name}" >> "${TEST_ROOT}/shasum.log"
done
if [ -x /usr/bin/sha256sum ]; then
	exec /usr/bin/sha256sum
fi
exec /usr/bin/shasum -a 256
SCRIPT
	chmod +x "${FAKE_BIN}/shasum"

	run env PERL5LIB=/planted/lib PERL5OPT=-Mplanted PERLLIB=/planted/perllib \
		/bin/sh "${FAKE_RELEASE_DIRECTORY}/claude-installer.sh"

	[ "$(cat "${TEST_ROOT}/shasum.log")" = "ran" ]
	[ "${status}" -eq 0 ]
	[ "${output}" = "/planted/lib -Mplanted /planted/perllib" ]
}

# curl reads a curlrc file, such as ~/.curlrc, whose options can change what it downloads and where it writes, unless
# its first argument is -q (curl's manual, -q, --disable)
@test "entry script keeps curl from reading a curlrc file" {
	simulate_posix_platform
	export PATH="${FAKE_BIN}:${PATH}"
	create_fake_release
	mv "${FAKE_BIN}/curl" "${FAKE_BIN}/release-curl"
	cat > "${FAKE_BIN}/curl" <<'SCRIPT'
#!/bin/sh
printf '%s\n' "$1" >> "${TEST_ROOT}/curl-first-arguments"
exec "${FAKE_BIN}/release-curl" "$@"
SCRIPT
	chmod +x "${FAKE_BIN}/curl"

	run /bin/sh "${FAKE_RELEASE_DIRECTORY}/claude-installer.sh"

	[ "${status}" -eq 0 ]
	[ "$(cat "${TEST_ROOT}/curl-first-arguments")" = "-q" ]
}

# Requirement: R-I72
@test "entry script exits with the installer's exit status and still deletes its temporary directory" {
	create_fake_release
	export PATH="${FAKE_BIN}:${PATH}" FAKE_INSTALL_STATUS=5

	# Claude Code, because codex-installer.sh refuses Windows and gives the PowerShell command instead
	run single_command claude

	[ "${status}" -eq 5 ]
	[ "${output}" = '{"result":"installed"}' ]
	expect_install_ran_for claude "${CLAUDE_CONFIG_DIR}"
}

# Requirement: R-I72
@test "entry script refuses an argument, such as a version, before downloading or running anything" {
	create_fake_release
	export PATH="${FAKE_BIN}:${PATH}"

	for harness in claude codex; do
		for arguments in "v1.0" "v1.0 v1.1" "--version"; do
			first="${arguments%% *}"
			: > "${URL_LOG}"

			# shellcheck disable=SC2086
			run single_command "${harness}" ${arguments}

			[ "${status}" -eq 2 ]
			[[ "${output}" == "Unsupported argument: ${first}."$'\n'"Usage: ${harness}-installer.sh"* ]]
			[[ "${output}" == *"installs only CAT v1.0 and takes no argument, such as a version"* ]]
			[[ "${output}" == *"another release, run that release's own ${harness}-installer.sh"* ]]
			[ "$(cat "${URL_LOG}")" = "$(entry_url "${harness}")" ]
		done
	done
	[ ! -e "${INSTALL_ARGUMENTS}" ]
}

# The tampered archive holds entries that point outside the folder it would be extracted into, so a script that
# extracted it before checking its digest could write anywhere the user may write
# Requirement: R-I72, R-I75
@test "entry script refuses a tampered plugin archive before extracting any of it or running its installer" {
	create_fake_release
	pack_escaping_archive "${TEST_ROOT}/release staging/$(plugin_name claude)" \
		"${FAKE_RELEASE_DIRECTORY}/$(plugin_name claude).tar.gz"
	export PATH="${FAKE_BIN}:${PATH}"

	run single_command claude

	[ "${status}" -eq 1 ]
	[[ "${output}" == *"$(plugin_name claude).tar.gz does not match the SHA-256 digest"* ]]
	[ ! -e "${TEST_ROOT}/outside-marker" ]
	[ ! -e "${TEST_ROOT}/absolute-marker" ]
	[ ! -e "${INSTALL_ARGUMENTS}" ]
	[ -z "$(ls -A "${TMPDIR}")" ]
}

@test "entry script stops and deletes its temporary directory when the plugin download fails" {
	create_fake_release
	rm "${FAKE_RELEASE_DIRECTORY}/$(plugin_name claude).tar.gz"
	export PATH="${FAKE_BIN}:${PATH}"

	run single_command claude

	[ "${status}" -ne 0 ]
	# The script reached the plugin download and curl reported the missing asset
	grep -Fxq "${RELEASE_DOWNLOAD_URL}/$(plugin_name claude).tar.gz" "${URL_LOG}"
	[[ "${output}" == *"curl: (22) The requested URL returned error: 404"* ]]
	[ ! -e "${INSTALL_ARGUMENTS}" ]
	[ -z "$(ls -A "${TMPDIR}")" ]
}

@test "entry script refuses a plugin archive that holds anything beside its one top directory" {
	create_fake_release
	archive_root="${TEST_ROOT}/extra"
	mkdir -p "${archive_root}/$(plugin_name claude)" "${archive_root}/other"
	tar -czf - -C "${archive_root}" "$(plugin_name claude)" other \
		> "${FAKE_RELEASE_DIRECTORY}/$(plugin_name claude).tar.gz"
	sha256_line "${FAKE_RELEASE_DIRECTORY}/$(plugin_name claude).tar.gz" > "${TEST_ROOT}/SHA256SUMS.txt"
	publish_entry_scripts
	export PATH="${FAKE_BIN}:${PATH}"

	run single_command claude

	[ "${status}" -eq 1 ]
	[[ "${output}" == *"does not hold exactly the directory $(plugin_name claude)"* ]]
	[ ! -e "${INSTALL_ARGUMENTS}" ]
	[ -z "$(ls -A "${TMPDIR}")" ]
}

@test "entry script names the plugin asset of each supported operating system and processor" {
	create_fake_release
	# Read before the first case replaces uname with a fake, which would then name the previous case's platform
	host_platform="$(current_platform)"
	export PATH="${FAKE_BIN}:${PATH}"
	for case in "Linux x86_64 linux-x64" "Linux amd64 linux-x64" "Linux aarch64 linux-arm64" "Linux arm64 linux-arm64" \
		"MINGW64_NT-10.0-26100 x86_64 windows-x64" "MSYS_NT-10.0-26100 x86_64 windows-x64" \
		"MINGW64_NT-10.0-26100 aarch64 windows-arm64" "MINGW64_NT-10.0-26100 arm64 windows-arm64" \
		"MSYS_NT-10.0-26100 aarch64 windows-arm64" "CLANGARM64_NT-10.0-26100 aarch64 windows-arm64"; do
		read -r system processor platform <<< "${case}"
		[ "${platform}" != "${host_platform}" ] || continue
		create_fake_uname "${system}" "${processor}"

		run single_command claude

		# The fake release publishes only the current platform's assets, so the script stops at the asset it looks up
		[ "${status}" -eq 1 ]
		[[ "${output}" == *"publishes no asset named cat-claude-${platform}-v1.0.tar.gz"* ]]
	done
	[ -z "$(ls -A "${TMPDIR}")" ]
}

# Git Bash on a Windows ARM64 machine reports the processor as aarch64, and its programs read Windows paths, so the
# installer of the plugin receives the harness home in its Windows form, as on x64
# Requirement: R-I198
@test "entry script on Windows ARM64 installs the windows-arm64 plugin and gives its installer the Windows form of the harness home" {
	create_fake_uname MINGW64_NT-10.0-26100 aarch64
	cat > "${FAKE_BIN}/cygpath" <<'SCRIPT'
#!/bin/sh
printf 'C:\\converted%s\n' "$2"
SCRIPT
	chmod +x "${FAKE_BIN}/cygpath"
	# The fake uname must be found first when the release is created, so that the release's archives name Windows ARM64
	export PATH="${FAKE_BIN}:${PATH}"
	create_fake_release

	run single_command claude

	[ "${status}" -eq 0 ]
	[ "${output}" = '{"result":"installed"}' ]
	grep -Fxq "${RELEASE_DOWNLOAD_URL}/cat-claude-windows-arm64-v1.0.tar.gz" "${URL_LOG}"
	[ "$(cat "${INSTALL_ARGUMENTS}")" = "--home
C:\\converted${CLAUDE_CONFIG_DIR}
install
--harness
claude" ]
	[ -z "$(ls -A "${TMPDIR}")" ]
}

# Requirement: R-I189
@test "entry script on macOS says that the release publishes no macOS package, without downloading anything" {
	create_fake_release
	export PATH="${FAKE_BIN}:${PATH}"
	expected="No CAT package is published for macOS in this release; macOS builds are temporarily disabled"
	for harness in claude codex; do
		for case in "Darwin x86_64" "Darwin amd64" "Darwin arm64" "Darwin aarch64"; do
			read -r system processor <<< "${case}"
			create_fake_uname "${system}" "${processor}"
			: > "${URL_LOG}"

			run single_command "${harness}"

			[ "${status}" -eq 1 ]
			[[ "${output}" == *"${expected}"* ]]
			[[ "${output}" != *"publishes no asset named"* ]]
			[ "$(cat "${URL_LOG}")" = "$(entry_url "${harness}")" ]
			[ ! -e "${INSTALL_ARGUMENTS}" ]
		done
	done
	[ -z "$(ls -A "${TMPDIR}")" ]
}

# Requirement: R-I189
@test "entry script on macOS installs from a release that does publish a macOS package" {
	create_fake_uname Darwin arm64
	# The fake uname must be found first when the release is created, so that the release's archives name macOS
	export PATH="${FAKE_BIN}:${PATH}"
	create_fake_release

	run single_command claude

	[ "${status}" -eq 0 ]
	[ "${output}" = '{"result":"installed"}' ]
	grep -Fxq "${RELEASE_DOWNLOAD_URL}/cat-claude-macos-arm64-v1.0.tar.gz" "${URL_LOG}"
	expect_install_ran_for claude "${CLAUDE_CONFIG_DIR}"
}

@test "entry script refuses an unsupported operating system or processor before downloading the plugin" {
	create_fake_release
	export PATH="${FAKE_BIN}:${PATH}"
	for case in "FreeBSD x86_64" "Linux riscv64" "MINGW32_NT-10.0 i686"; do
		read -r system processor <<< "${case}"
		create_fake_uname "${system}" "${processor}"
		: > "${URL_LOG}"

		run single_command claude

		[ "${status}" -eq 1 ]
		[[ "${output}" == *"Unsupported platform: ${system} ${processor}"* ]]
		[ "$(cat "${URL_LOG}")" = "$(entry_url claude)" ]
	done
}

@test "generator refuses a release tag that is not v and two or three numbers, without writing the script" {
	printf '%064d  cat-harness-a-v1.0-linux-x64.tar.gz\n' 0 > "${TEST_ROOT}/SHA256SUMS.txt"

	for tag in v1 1.0 v1.0-rc1 v1.0.0.1 'v1.0/../HEAD' V1.0 "v1.0
v2.0" ''; do
		run sh "${COMMON_RELEASE_DIRECTORY}/generate-installer.sh" "${COMMON_RELEASE_DIRECTORY}/installer.sh" claude \
			"${tag}" "${TEST_ROOT}/SHA256SUMS.txt" "${TEST_ROOT}/claude-installer.sh"

		[ "${status}" -eq 1 ]
		[[ "${output}" == *"release tag must look like v1.0 or v1.0.1"* ]]
		[ ! -e "${TEST_ROOT}/claude-installer.sh" ]
	done
}

@test "generator refuses a harness other than claude and codex, without writing the script" {
	printf '%064d  cat-harness-a-v1.0-linux-x64.tar.gz\n' 0 > "${TEST_ROOT}/SHA256SUMS.txt"

	for harness in cursor Claude 'claude codex' ''; do
		run sh "${COMMON_RELEASE_DIRECTORY}/generate-installer.sh" "${COMMON_RELEASE_DIRECTORY}/installer.sh" \
			"${harness}" v1.0 "${TEST_ROOT}/SHA256SUMS.txt" "${TEST_ROOT}/claude-installer.sh"

		[ "${status}" -eq 1 ]
		[[ "${output}" == *"The harness must be claude or codex"* ]]
		[ ! -e "${TEST_ROOT}/claude-installer.sh" ]
	done
}

@test "generator refuses a malformed SHA-256 line, without writing the script" {
	for line in "$(printf '%063d' 0)  cat.tar.gz" "$(printf '%064d' 0) cat.tar.gz" "$(printf 'A%063d' 0)  cat.tar.gz" \
		"$(printf '%064d' 0)  cat'.tar.gz" "$(printf '%064d' 0)  *cat.tar.gz" "$(printf '%064d' 0)  ../cat.tar.gz" \
		"$(printf '%064d' 0)  "; do
		printf '%064d  cat-harness-a-v1.0-linux-x64.tar.gz\n%s\n' 0 "${line}" > "${TEST_ROOT}/SHA256SUMS.txt"

		run sh "${COMMON_RELEASE_DIRECTORY}/generate-installer.sh" "${COMMON_RELEASE_DIRECTORY}/installer.sh" claude \
			v1.0 "${TEST_ROOT}/SHA256SUMS.txt" "${TEST_ROOT}/claude-installer.sh"

		[ "${status}" -eq 1 ]
		[[ "${output}" == *"malformed line"* ]]
		[ ! -e "${TEST_ROOT}/claude-installer.sh" ]
	done
}

# The notes' wording is tested by InstallationDocumentsTest; this test runs the workflow's render step and checks that
# the rendered notes give the entry command of the claude script, whose run the other tests cover
# Requirement: R-I72
@test "the release workflow's render step fills the notes' placeholders, and the notes give the claude entry command" {
	repository="${BATS_TEST_DIRNAME}/../../../../../.."
	render="$(grep -F 'release-notes.md >' "${repository}/.github/workflows/release.yml" | sed 's/^ *//')"
	[ -n "${render}" ]
	notes_directory="${TEST_ROOT}/notes"
	mkdir -p "${notes_directory}"

	(cd "${repository}" && GITHUB_REF_NAME=v1.0 RUNNER_TEMP="${notes_directory}" CAT_KEY_FINGERPRINT=0123abcd \
		sh -c "${render}")

	notes="${notes_directory}/release-notes.md"
	[ -s "${notes}" ]
	! grep -F '${' "${notes}" || false
	grep -F "0123abcd" "${notes}"
	grep -Fxq "curl -fsSL $(entry_url claude) | sh" "${notes}"
}
