# Sets up one isolated filesystem, harness homes and temporary directory for a test file.
setup()
{
	export TEST_ROOT="${BATS_TEST_TMPDIR}/root with spaces"
	export FAKE_BIN="${TEST_ROOT}/bin"
	export COMMAND_LOG="${TEST_ROOT}/commands.log"
	export URL_LOG="${TEST_ROOT}/urls.log"
	# The fake installer writes the arguments that it received here, one per line
	export INSTALL_ARGUMENTS="${TEST_ROOT}/install-arguments"
	# The fake installer writes the path that it ran from, and what it found in its plugin's Java runtime, here
	export INSTALL_LOCATION="${TEST_ROOT}/install-location"
	export HOME="${TEST_ROOT}/home"
	export CODEX_HOME="${HOME}/codex home"
	export CLAUDE_CONFIG_DIR="${HOME}/claude home"
	export TMPDIR="${TEST_ROOT}/tmp"
	export COMMON_RELEASE_DIRECTORY="${BATS_TEST_DIRNAME}/../../../../lifecycle/src/main/release"
	export GENERATED_RUNTIME_DIRECTORY="${BATS_TEST_DIRNAME}/../../../target/runtime"
	export FAKE_RELEASE_DIRECTORY="${TEST_ROOT}/release"
	# Every asset of the release under test, the entry scripts included, is downloaded from below this URL
	export RELEASE_DOWNLOAD_URL="https://github.com/holdmyspot-com/cat/releases/download/v1.0"
	# The harness that runs the tests, and the user's own overrides, must not decide what the single command does
	unset CLAUDECODE CODEX_THREAD_ID FAKE_INSTALL_STATUS
	# Output capture belongs to the parent command, not the generated hook's isolated harness environment.
	unset CAT_RUN_PART_OUTPUT
	mkdir -p "${FAKE_BIN}" "${HOME}" "${TMPDIR}"
	: > "${COMMAND_LOG}"
	: > "${URL_LOG}"
}

# Writes the address of a harness's POSIX entry script in the release under test, which the fake curl serves from
# FAKE_RELEASE_DIRECTORY.
#
# Arguments:
#   $1 - The harness, claude or codex.
entry_url()
{
	printf '%s\n' "${RELEASE_DOWNLOAD_URL}/$1-installer.sh"
}

# Runs the single command as a user pastes it into a shell: curl downloads the harness's entry script from the release
# and pipes it to sh. Arguments after the harness are for sh -s --, which the user's command never has; a test passes
# them to check that the script refuses them.
#
# Arguments:
#   $1 - The harness, claude or codex.
#   $2... - The arguments that the test passes to the script.
#
# Environment:
#   PATH must find the fake curl from create_fake_release first.
#
# Exit status:
#   Returns the exit status of the entry script.
single_command()
{
	local harness="$1"
	shift
	if [ "$#" -eq 0 ]; then
		curl -fsSL "$(entry_url "${harness}")" | sh
	else
		curl -fsSL "$(entry_url "${harness}")" | sh -s -- "$@"
	fi
}

# Creates a uname replacement that reports an operating system and a processor.
#
# Arguments:
#   $1 - The operating system's name, as uname -s reports it.
#   $2 - The processor's name, as uname -m reports it; x86_64 when absent.
create_fake_uname()
{
	cat > "${FAKE_BIN}/uname" <<SCRIPT
#!/usr/bin/env sh
case "\$1" in
	-s) printf '%s\\n' '$1' ;;
	-m) printf '%s\\n' '${2:-x86_64}' ;;
esac
SCRIPT
	chmod +x "${FAKE_BIN}/uname"
}

# Creates a bubblewrap replacement that fails as bubblewrap does inside a sandbox that cannot create another namespace.
create_failing_bwrap()
{
	cat > "${FAKE_BIN}/bwrap" <<'SCRIPT'
#!/usr/bin/env sh
printf '%s\n' 'bwrap: No permissions to create new namespace' >&2
exit 1
SCRIPT
	chmod +x "${FAKE_BIN}/bwrap"
}

# Writes a path as a JSON string's content in the form that harnesses give hooks: a Windows path under Git Bash, whose
# own form names a folder that Windows programs cannot find, and the path unchanged elsewhere.
#
# Arguments:
#   $1 - The path.
json_path()
{
	if command -v cygpath >/dev/null 2>&1; then
		cygpath -w "$1" | sed 's/\\/\\\\/g'
	else
		printf '%s\n' "$1"
	fi
}

# Writes the transcript that Claude Code keeps of a session, in the layout of Claude Code 2.1.332: the file
# projects/<project folder's name with every character outside letters and digits replaced by a hyphen>/<session>.jsonl
# in Claude Code's configuration directory. Its first record, the permission mode, names no folder; the next record that
# names one names the folder that Claude Code started in, and CAT takes the session's project from it.
#
# Arguments:
#   $1 - The session's ID.
#   $2 - The folder that Claude Code started in, which must exist.
#
# Environment:
#   CLAUDE_CONFIG_DIR - Claude Code's configuration directory, which receives the transcript.
#
# Side effects:
#   Writes the transcript below CLAUDE_CONFIG_DIR.
write_claude_transcript()
{
	local folder
	folder="${CLAUDE_CONFIG_DIR}/projects/$(printf '%s' "$2" | sed 's/[^A-Za-z0-9]/-/g')"
	mkdir -p "${folder}"
	printf '%s\n' \
		"{\"type\":\"permission-mode\",\"permissionMode\":\"default\",\"sessionId\":\"$1\"}" \
		"{\"parentUuid\":null,\"isSidechain\":false,\"type\":\"attachment\",\"attachment\":{\"type\":\"hook_success\",\"hookName\":\"SessionStart:startup\"},\"uuid\":\"0f7e4c1a-0000-4000-8000-000000000002\",\"timestamp\":\"2026-11-28T12:00:00.000Z\",\"cwd\":\"$(json_path "$2")\",\"sessionId\":\"$1\",\"version\":\"2.1.332\"}" \
		> "${folder}/$1.jsonl"
}

# Writes the rollout that Codex keeps of a thread, in the layout of Codex 0.172: the file
# sessions/<year>/<month>/<day>/rollout-<time>-<thread>.jsonl in Codex's home. Its first record, session_meta, names the
# folder that Codex started in, and CAT takes the session's project from it.
#
# Arguments:
#   $1 - The thread's ID, which is the ID of the session that the hook's event names.
#   $2 - The folder that Codex started in, which must exist.
#
# Environment:
#   CODEX_HOME - Codex's home directory, which receives the rollout.
#
# Side effects:
#   Writes the rollout below CODEX_HOME.
write_codex_rollout()
{
	local folder="${CODEX_HOME}/sessions/2026/11/28"
	mkdir -p "${folder}"
	printf '%s\n' \
		"{\"timestamp\":\"2026-11-28T12:00:00.000Z\",\"type\":\"session_meta\",\"payload\":{\"session_id\":\"$1\",\"id\":\"$1\",\"timestamp\":\"2026-11-28T12:00:00.000Z\",\"cwd\":\"$(json_path "$2")\",\"originator\":\"codex_exec\",\"cli_version\":\"0.172.0\",\"source\":\"exec\"}}" \
		> "${folder}/rollout-2026-11-28T12-00-00-$1.jsonl"
}

# Writes the CAT platform identifier of the current operating system and architecture.
current_platform()
{
	case "$(uname -s):$(uname -m)" in
		Linux:x86_64|Linux:amd64) printf '%s\n' linux-x64 ;;
		Linux:aarch64|Linux:arm64) printf '%s\n' linux-arm64 ;;
		Darwin:x86_64|Darwin:amd64) printf '%s\n' macos-x64 ;;
		Darwin:aarch64|Darwin:arm64) printf '%s\n' macos-arm64 ;;
		MINGW64_NT*:x86_64|MINGW64_NT*:amd64|MSYS_NT*:x86_64|MSYS_NT*:amd64) printf '%s\n' windows-x64 ;;
		*) return 1 ;;
	esac
}

# Writes the SHA-256 digest line of a file in the form that sha256sum writes, naming the file by its base name.
#
# Arguments:
#   $1 - The file.
#
# Output:
#   Writes the digest, two spaces and the file's base name to standard output.
sha256_line()
{
	if command -v sha256sum >/dev/null 2>&1; then
		digest="$(sha256sum < "$1" | awk '{ print $1 }')"
	else
		digest="$(shasum -a 256 < "$1" | awk '{ print $1 }')"
	fi
	printf '%s  %s\n' "${digest}" "$(basename -- "$1")"
}

# Packs a directory into a release archive that holds it as its one top directory.
#
# Arguments:
#   $1 - The directory, whose name becomes the archive's top directory.
#   $2 - The archive to write.
pack_archive()
{
	# Reading and writing through redirections keeps GNU tar from taking a Windows drive, such as C:, for a host
	tar -czf - -C "$(dirname -- "$1")" "$(basename -- "$1")" > "$2"
}

# Writes the archive that an attacker puts in place of a plugin archive: it holds the plugin directory, the entry
# ../../../outside-marker, which an entry script that extracted it into the folder "extracted" of its temporary
# directory would write into TEST_ROOT, and the entry TEST_ROOT/absolute-marker, an absolute path in the form of this
# shell. Both markers hold the text "tampered". The archive's digest differs from that of every archive the release
# publishes.
#
# Arguments:
#   $1 - The plugin directory, whose name becomes the archive's top directory.
#   $2 - The archive to write.
#
# Environment:
#   TEST_ROOT - The test's own folder, where the entries outside the archive's directory point, and whose absence of
#     outside-marker and absolute-marker shows that nothing extracted them.
#
# Side effects:
#   Creates TEST_ROOT/archive escape, which holds the source of the entry ../../../outside-marker; leaves no
#   TEST_ROOT/outside-marker or TEST_ROOT/absolute-marker.
pack_escaping_archive()
{
	local escape="${TEST_ROOT}/archive escape"
	mkdir -p "${escape}/a/b/c"
	printf 'tampered\n' > "${escape}/outside-marker"
	printf 'tampered\n' > "${TEST_ROOT}/absolute-marker"
	# -P keeps each name as given, so the archive holds the leading ../ and / that tar strips by default
	tar -czPf - -C "$(dirname -- "$1")" "$(basename -- "$1")" -C "${escape}/a/b/c" ../../../outside-marker \
		"${TEST_ROOT}/absolute-marker" > "$2"
	rm -- "${TEST_ROOT}/absolute-marker"
}

# Writes the name of the fake release's plugin archive for a harness on the current platform, without its extension.
#
# Arguments:
#   $1 - The harness, claude or codex.
plugin_name()
{
	printf '%s\n' "cat-$1-$(current_platform)-v1.0"
}

# Writes the release's POSIX entry script of each harness into FAKE_RELEASE_DIRECTORY, filled with the digests in
# TEST_ROOT/SHA256SUMS.txt as the release's generator does.
publish_entry_scripts()
{
	local harness
	for harness in claude codex; do
		sh "${COMMON_RELEASE_DIRECTORY}/generate-installer.sh" "${COMMON_RELEASE_DIRECTORY}/installer.sh" "${harness}" v1.0 \
			"${TEST_ROOT}/SHA256SUMS.txt" "${FAKE_RELEASE_DIRECTORY}/${harness}-installer.sh"
	done
}

# Publishes a fake CAT release v1.0 for the current platform: one plugin archive for each harness, their SHA-256 list
# and the release's claude-installer.sh and codex-installer.sh, which the generator fills with that list. Also creates a
# fake curl that serves the release's files by name.
#
# Each plugin archive holds the plugin folder, whose bin/installer stands for the plugin's installer and whose
# bin/runtime holds a marker for the plugin's Java runtime. That launcher writes each argument it receives on its own
# line to INSTALL_ARGUMENTS, writes the path it ran from and the content of the runtime marker in its bin folder to
# INSTALL_LOCATION, prints an install result and exits with FAKE_INSTALL_STATUS, or zero when that is unset. The fake
# curl appends each URL that it is asked for to URL_LOG and fails as curl -f does when the release has no such file.
#
# Side effects:
#   Creates FAKE_RELEASE_DIRECTORY and FAKE_BIN/curl.
create_fake_release()
{
	staging="${TEST_ROOT}/release staging"
	mkdir -p "${FAKE_RELEASE_DIRECTORY}"
	: > "${TEST_ROOT}/SHA256SUMS.txt"
	for harness in claude codex; do
		plugin_directory="$(plugin_name "${harness}")"
		mkdir -p "${staging}/${plugin_directory}/bin/runtime"
		printf 'release runtime\n' > "${staging}/${plugin_directory}/bin/runtime/marker"
		cat > "${staging}/${plugin_directory}/bin/installer" <<'SCRIPT'
#!/usr/bin/env sh
printf '%s\n' "$@" > "${INSTALL_ARGUMENTS}"
bin="$(cd "$(dirname -- "$0")" && pwd)"
printf '%s\n%s\n' "$0" "$(cat "${bin}/runtime/marker")" > "${INSTALL_LOCATION}"
printf '%s\n' '{"result":"installed"}'
exit "${FAKE_INSTALL_STATUS:-0}"
SCRIPT
		chmod +x "${staging}/${plugin_directory}/bin/installer"
		pack_archive "${staging}/${plugin_directory}" "${FAKE_RELEASE_DIRECTORY}/${plugin_directory}.tar.gz"
		sha256_line "${FAKE_RELEASE_DIRECTORY}/${plugin_directory}.tar.gz" >> "${TEST_ROOT}/SHA256SUMS.txt"
	done
	publish_entry_scripts
	cat > "${FAKE_BIN}/curl" <<'SCRIPT'
#!/usr/bin/env sh
output=''
url=''
while [ "$#" -gt 0 ]; do
	case "$1" in
		-o) shift; output="$1" ;;
		-*) ;;
		*) url="$1" ;;
	esac
	shift
done
printf '%s\n' "${url}" >> "${URL_LOG}"
source="${FAKE_RELEASE_DIRECTORY}/${url##*/}"
[ -f "${source}" ] || exit 22
if [ -n "${output}" ]; then
	cp "${source}" "${output}"
else
	cat "${source}"
fi
SCRIPT
	chmod +x "${FAKE_BIN}/curl"
}

# Writes a path in the form that native programs on the platform that uname reports read.
#
# Arguments:
#   $1 - The path.
#
# Output:
#   Writes the Windows form of the path when uname reports Windows, and the path unchanged elsewhere.
native_path()
{
	case "$(current_platform)" in
		windows-*) cygpath -w "$1" ;;
		*) printf '%s\n' "$1" ;;
	esac
}

# Checks that a file's owner alone may read it, in the form the platform reports: mode 0600 where the file system has
# POSIX modes, and, on Windows, where Git Bash's ls reports no real modes, an access list that grants no one but the
# current user, SYSTEM and the Administrators group.
#
# Arguments:
#   $1 - The file.
#
# Returns:
#   0 if the file's owner alone may read it; otherwise 1, after writing the access that it grants to standard error.
expect_owner_only()
{
	local file="$1" native listing grantee
	case "$(current_platform)" in
		windows-*)
			native=$(cygpath -w "${file}")
			listing=$(icacls "${native}") || return 1
			# Each entry reads "<account>:(<rights>)"; the first also follows the file's path, and the listing ends with
			# a status line that has no entry.
			listing=${listing#"${native}"}
			while IFS= read -r grantee; do
				case "${grantee,,}" in
					*'\system'|*'\administrators') ;;
					*'\'"${USERNAME,,}") ;;
					*)
						printf 'Access list grants more than the owner: %s\n%s\n' "${grantee}" "${listing}" >&2
						return 1
						;;
				esac
			done < <(printf '%s\n' "${listing}" | grep -E ':\(' | sed -E 's/:\(.*$//; s/^[ ]+//')
			;;
		*)
			[[ "$(ls -l "${file}")" == "-rw-------"* ]]
			;;
	esac
}

# Makes a test that installs Codex through codex-installer.sh see Linux when the tests run under Git Bash, because
# codex-installer.sh refuses Windows, where PowerShell installs Codex. Elsewhere it changes nothing. The test must put
# FAKE_BIN first in PATH before it creates the fake release, so that the release and the script name the same platform.
#
# Side effects:
#   Under Git Bash, creates a uname replacement in FAKE_BIN that reports Linux on x86_64.
simulate_posix_platform()
{
	case "$(current_platform)" in
		windows-*) create_fake_uname Linux x86_64 ;;
	esac
}

# Reads an environment listing from standard input, one NAME=VALUE line per variable as env writes it, and writes it in
# the form that tells whether a hook launcher passed its caller's environment to its program unchanged: sorted, and
# without SHLVL and _, which each shell that runs a script sets for itself whoever starts it, or CAT_INSTALL_DIR, which
# a launcher sets for its program.
#
# Output:
#   Writes the remaining lines, sorted byte by byte, to standard output.
comparable_environment()
{
	grep -Ev '^(SHLVL|_|CAT_INSTALL_DIR)=' | LC_ALL=C sort
}

# Checks that the last single command ran the install of the installer in the release's extracted plugin archive for a
# harness, with exactly the arguments that install accepts, and that the temporary directory it used is gone.
#
# Arguments:
#   $1 - The harness, claude or codex.
#   $2 - The harness home that install must receive.
#
# Environment:
#   INSTALL_ARGUMENTS and INSTALL_LOCATION hold what the fake installer recorded; TMPDIR is the entry script's
#   temporary directory parent.
expect_install_ran_for()
{
	[ "$(cat "${INSTALL_ARGUMENTS}")" = "--home
$(native_path "$2")
install
--harness
$1" ]
	launcher="$(sed -n '1p' "${INSTALL_LOCATION}")"
	[[ "${launcher}" == "${TMPDIR}/"*"/$(plugin_name "$1")/bin/installer" ]]
	[ "$(sed -n '2p' "${INSTALL_LOCATION}")" = "release runtime" ]
	[ -z "$(ls -A "${TMPDIR}")" ]
}
