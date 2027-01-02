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
	local plugin="${TEST_ROOT}/release staging/$(plugin_name claude)"
	plant_programs "${planted}" sh env uname mktemp mkdir curl awk sha256sum shasum tar gzip ls rm basename sed cygpath
	# The installer writes the environment that it received
	printf '#!/bin/sh\nexec /usr/bin/env\n' > "${plugin}/bin/installer"
	pack_archive "${plugin}" "${FAKE_RELEASE_DIRECTORY}/$(plugin_name claude).tar.gz"
	sha256_line "${FAKE_RELEASE_DIRECTORY}/$(plugin_name claude).tar.gz" > "${TEST_ROOT}/SHA256SUMS.txt"
	publish_entry_scripts

	assert_caller_path_only_passed_on "${planted}" 0 /bin/sh "${FAKE_RELEASE_DIRECTORY}/claude-installer.sh"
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
#!/usr/bin/env sh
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
