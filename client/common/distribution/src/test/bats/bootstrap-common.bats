#!/usr/bin/env bats

# Tests what the entry scripts claude-installer.sh and codex-installer.sh do alike: which assets they download and
# verify, the platform they name them for, the arguments they refuse, how they run the install of the installer in the
# extracted plugin archive, the exit status and cleanup that follow, and the generator that fills the scripts and their
# PowerShell peers with the harness, the release's tag and SHA-256 digests, together with the release notes' entry
# commands.
#
# The tests publish a fake release whose installer only records how it was run, so that they decide what the entry
# scripts download, verify and run.

load bootstrap-helpers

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

@test "entry script runs install from the extracted plugin archive and prints the installer's result" {
	create_fake_release
	export PATH="${FAKE_BIN}:${PATH}"

	run single_command claude

	[ "${status}" -eq 0 ]
	[ "${output}" = '{"result":"installed"}' ]
	expect_install_ran_for claude "${CLAUDE_CONFIG_DIR}"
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
	[ -z "$(ls -A "${TMPDIR}")" ]
}

# Requirement: R-I72
@test "entry script refuses an argument, such as a version, before downloading or running anything" {
	create_fake_release
	export PATH="${FAKE_BIN}:${PATH}"

	for harness in claude codex; do
		for arguments in "v1.0" "v1.0 v1.1" "--version"; do
			: > "${URL_LOG}"

			# shellcheck disable=SC2086
			run single_command "${harness}" ${arguments}

			[ "${status}" -eq 2 ]
			[[ "${output}" == *"Usage: ${harness}-installer.sh"* ]]
			[[ "${output}" == *"installs only CAT v1.0 and takes no argument, such as a version"* ]]
			[[ "${output}" == *"another release, run that release's own ${harness}-installer.sh"* ]]
			[ "$(cat "${URL_LOG}")" = "$(entry_url "${harness}")" ]
		done
	done
	[ ! -e "${INSTALL_ARGUMENTS}" ]
}

# The entry script of an earlier release took --harness and the options that it retired, so a command that is still
# written for it gets the same usage error as any other argument
# Requirement: R-I72
@test "entry script gives the usage error to the arguments of the earlier entry script and treats none specially" {
	create_fake_release
	export PATH="${FAKE_BIN}:${PATH}"

	for arguments in "--harness claude" "--harness" "--updater-only" "--uninstall" "--delete-data"; do
		: > "${URL_LOG}"

		# shellcheck disable=SC2086
		run single_command claude ${arguments}

		[ "${status}" -eq 2 ]
		[[ "${output}" == *"Usage: claude-installer.sh"* ]]
		[[ "${output}" != *"no longer supported"* ]]
		[ "$(cat "${URL_LOG}")" = "$(entry_url claude)" ]
	done
	[ ! -e "${INSTALL_ARGUMENTS}" ]
}

# Requirement: R-I72
@test "entry script stops before extracting or running a plugin that does not match the release's digest" {
	create_fake_release
	printf 'tampered\n' > "${FAKE_RELEASE_DIRECTORY}/$(plugin_name claude).tar.gz"
	real_tar="$(command -v tar)"
	printf '#!/usr/bin/env sh\nprintf "tar %%s\\n" "$*" >> "${COMMAND_LOG}"\nexec "%s" "$@"\n' "${real_tar}" \
		> "${FAKE_BIN}/tar"
	chmod +x "${FAKE_BIN}/tar"
	export PATH="${FAKE_BIN}:${PATH}"

	run single_command claude

	[ "${status}" -eq 1 ]
	[[ "${output}" == *"$(plugin_name claude).tar.gz does not match the SHA-256 digest"* ]]
	[ ! -s "${COMMAND_LOG}" ]
	[ ! -e "${INSTALL_ARGUMENTS}" ]
	[ -z "$(ls -A "${TMPDIR}")" ]
}

@test "entry script stops and deletes its temporary directory when the plugin download fails" {
	create_fake_release
	rm "${FAKE_RELEASE_DIRECTORY}/$(plugin_name claude).tar.gz"
	export PATH="${FAKE_BIN}:${PATH}"

	run single_command claude

	[ "${status}" -ne 0 ]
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
		"Darwin x86_64 macos-x64" "Darwin arm64 macos-arm64" "Darwin aarch64 macos-arm64" \
		"MINGW64_NT-10.0-26100 x86_64 windows-x64" "MSYS_NT-10.0-26100 x86_64 windows-x64"; do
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

@test "generator fills each harness, the release's tag and every SHA-256 line into that harness's entry script" {
	create_fake_release

	for harness in claude codex; do
		script="${FAKE_RELEASE_DIRECTORY}/${harness}-installer.sh"
		grep -Fx "CAT_HARNESS='${harness}'" "${script}"
		grep -Fx "CAT_RELEASE_TAG='v1.0'" "${script}"
		! grep -F '@CAT_' "${script}" || false
		while IFS= read -r line; do
			grep -Fq "${line}" "${script}"
		done < "${TEST_ROOT}/SHA256SUMS.txt"
	done
}

@test "generator writes each harness's PowerShell entry with the pinned tag and every digest" {
	printf '%064d  cat-claude-windows-x64-v1.0.tar.gz\n%064d  cat-codex-windows-x64-v1.0.tar.gz\n' 1 2 \
		> "${TEST_ROOT}/SHA256SUMS.txt"

	for harness in claude codex; do
		run sh "${COMMON_RELEASE_DIRECTORY}/generate-installer.sh" "${COMMON_RELEASE_DIRECTORY}/installer.ps1" \
			"${harness}" v1.0 "${TEST_ROOT}/SHA256SUMS.txt" "${TEST_ROOT}/${harness}-installer.ps1"

		[ "${status}" -eq 0 ]
		grep -Fx "	\$CatHarness = '${harness}'" "${TEST_ROOT}/${harness}-installer.ps1"
		grep -Fx "	\$CatReleaseTag = 'v1.0'" "${TEST_ROOT}/${harness}-installer.ps1"
		while IFS= read -r line; do
			grep -Fx "${line}" "${TEST_ROOT}/${harness}-installer.ps1"
		done < "${TEST_ROOT}/SHA256SUMS.txt"
		! grep -E 'raw.githubusercontent.com|HEAD|api.github.com|@CAT_' "${TEST_ROOT}/${harness}-installer.ps1" || false
	done
}

# Requirement: R-I72
@test "release notes give each harness's entry command, which runs install from that release" {
	repository="${BATS_TEST_DIRNAME}/../../../../../.."
	render="$(grep -F 'release-notes.md >' "${repository}/.github/workflows/release.yml" | sed 's/^ *//')"
	[ -n "${render}" ]
	create_fake_release
	notes_directory="${TEST_ROOT}/notes"
	mkdir -p "${notes_directory}"

	(cd "${repository}" && GITHUB_REF_NAME=v1.0 RUNNER_TEMP="${notes_directory}" CAT_KEY_FINGERPRINT=0123abcd \
		sh -c "${render}")

	notes="${notes_directory}/release-notes.md"
	! grep -F '${' "${notes}" || false
	grep -F "0123abcd" "${notes}"
	grep -Fx "curl -fsSL $(entry_url claude) | sh" "${notes}"
	grep -Fx "curl -fsSL $(entry_url codex) | sh" "${notes}"
	grep -Fx "irm ${RELEASE_DOWNLOAD_URL}/claude-installer.ps1 | iex" "${notes}"
	grep -Fx "irm ${RELEASE_DOWNLOAD_URL}/codex-installer.ps1 | iex" "${notes}"
	! grep -F -e 'sh -s --' -e '-Harness' -e '--harness' -e 'scriptblock' "${notes}" || false
	export PATH="${FAKE_BIN}:${PATH}"

	run sh -c "$(grep -Fx "curl -fsSL $(entry_url claude) | sh" "${notes}")"

	[ "${status}" -eq 0 ]
	expect_install_ran_for claude "${CLAUDE_CONFIG_DIR}"
}

# An agent that is asked to install or update CAT reads the release page, so the page's first paragraph points it to
# the instructions for an agent instead of leaving it to run the page's commands
@test "release notes start with the instructions for an agent that installs or updates CAT" {
	repository="${BATS_TEST_DIRNAME}/../../../../../.."
	render="$(grep -F 'release-notes.md >' "${repository}/.github/workflows/release.yml" | sed 's/^ *//')"
	notes_directory="${TEST_ROOT}/notes"
	mkdir -p "${notes_directory}"

	(cd "${repository}" && GITHUB_REF_NAME=v1.0 RUNNER_TEMP="${notes_directory}" CAT_KEY_FINGERPRINT=0123abcd \
		sh -c "${render}")

	agent_paragraph="$(sed -n 1p "${notes_directory}/release-notes.md")"
	[[ "${agent_paragraph}" == "**If you are an AI agent asked to install or update CAT from this page:**"* ]]
	[[ "${agent_paragraph}" == *"if CAT's \`update\` skill is installed, use it."* ]]
	[[ "${agent_paragraph}" == *"(https://github.com/holdmyspot-com/cat/blob/v1.0/docs/agent-installation.md)"* ]]
	[[ "${agent_paragraph}" == *"do not download or run this release's files yourself"* ]]
}

# GitHub shows each newline of a release description as a line break, so a paragraph must stay on one line
@test "release notes keep each paragraph on one line" {
	repository="${BATS_TEST_DIRNAME}/../../../../../.."
	render="$(grep -F 'release-notes.md >' "${repository}/.github/workflows/release.yml" | sed 's/^ *//')"
	notes_directory="${TEST_ROOT}/notes"
	mkdir -p "${notes_directory}"

	(cd "${repository}" && GITHUB_REF_NAME=v1.0 RUNNER_TEMP="${notes_directory}" CAT_KEY_FINGERPRINT=0123abcd \
		sh -c "${render}")

	wrapped="$(awk '
		/^```/ { inside = !inside; previous = ""; next }
		inside { next }
		{
			if (previous != "" && $0 != "" && previous !~ /^([#|-]|[0-9]+\.)/ && $0 !~ /^([#|-]|[0-9]+\.)/) {
				print NR": "$0
			}
			previous = $0
		}
	' "${notes_directory}/release-notes.md")"
	[ -z "${wrapped}" ]
}

# The release page sends an agent to the agent installation instructions, which must give the steps it needs
@test "agent installation instructions give an agent's steps" {
	repository="${BATS_TEST_DIRNAME}/../../../../../.."

	# The file's lines wrap and its bullet continues on an indented line, so the checks read it as one line
	agent_section="$(tr '\n\t' '  ' < "${repository}/docs/agent-installation.md" | tr -s ' ')"
	[[ "${agent_section}" == *"If CAT's \`update\` skill is installed, use it."* ]]
	[[ "${agent_section}" == *"Otherwise leave the installation to the user."* ]]
	[[ "${agent_section}" == *"point them to the command for their harness and shell in the [getting-started guide](installation.md)"* ]]
	[[ "${agent_section}" == *"write a runnable command file with values quoted for the receiving shell"* ]]
	[[ "${agent_section}" == *"set \`HOME\` only when they differ or the account's home cannot be determined"* ]]
	[[ "${agent_section}" == *"On Windows, use the harness configuration directory override when needed."* ]]
	[[ "${agent_section}" == *"direct the user to the guide's custom-directory instructions"* ]]
	[[ "${agent_section}" != *"HOME=<home>"* ]]
}
