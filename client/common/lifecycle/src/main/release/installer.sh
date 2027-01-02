#!/bin/sh
# Installs CAT for one harness, Claude Code or Codex: the release's plugin, with its Java runtime and installer, and the
# agent permissions that later updates need, by running the install of the installer in the plugin that this release
# publishes for the harness. Each release publishes one such script for each harness, named claude-installer.sh and
# codex-installer.sh.
#
#   curl -fsSL https://github.com/holdmyspot-com/cat/releases/download/<tag>/claude-installer.sh | sh
#
# The release and the harness are fixed: the script takes no argument and downloads only this release's plugin archive
# for its harness and the platform, which it checks against the SHA-256 digest that it embeds before it extracts or
# runs anything from it. No environment variable changes where it downloads from. It extracts the archive into a
# temporary directory, runs the plugin's installer from there, prints the installer's result, exits with its exit status
# and deletes the temporary directory. The installer asks the harness to install the plugin.
#
# On Windows, claude-installer.sh installs Claude Code. The Codex plugin for Windows has only PowerShell launchers, so
# codex-installer.sh refuses there and names the PowerShell entry script codex-installer.ps1 that installs it.
#
# The script runs its own programs, such as curl and tar, from /usr/bin and /bin, and on Windows also from Git's own
# folders, never from another folder of the caller's PATH: a sandboxed agent session that can write such a folder could
# plant a program of the same name there. The installer receives the caller's PATH, on which it finds the harness.
#
# To uninstall CAT, ask the agent to uninstall it: the agent gives you the installed plugin's installer uninstall
# command, which you run in a terminal after ending every session of the harness.
set -eu

# The caller's PATH, as + followed by its value, or empty when the caller had none, which the installer receives
cat_caller_path=${PATH+"+$PATH"}
PATH=/usr/bin:/bin

# The generator replaces these three values when it publishes the script with a release
CAT_HARNESS='@CAT_HARNESS@'
CAT_RELEASE_TAG='@CAT_RELEASE_TAG@'
CAT_SHA256SUMS='@CAT_SHA256SUMS@'
CAT_DOWNLOAD_URL="https://github.com/holdmyspot-com/cat/releases/download/${CAT_RELEASE_TAG}"
# The temporary directory that holds the downloaded and extracted plugin, deleted at exit
CAT_WORK_DIRECTORY=""

# Names the argument that this script refuses, prints its usage and exits with the command-line usage status.
#
# Arguments:
#   $1 - The first argument that the caller gave, which the script does not support.
#
# Errors:
#   Writes the line "Unsupported argument: <argument>." and then the usage to standard error.
#
# Exit status:
#   Exits with status 2.
cat_print_usage()
{
	echo "Unsupported argument: $1." >&2
	echo "Usage: ${CAT_HARNESS}-installer.sh" >&2
	echo "This script installs only CAT ${CAT_RELEASE_TAG} and takes no argument, such as a version: to install" \
		"another release, run that release's own ${CAT_HARNESS}-installer.sh." >&2
	exit 2
}

# Writes the environment variable assignment that the PowerShell entry command codex-installer.ps1 needs when the user
# runs it in a terminal whose environment may differ from this one. The PowerShell entry script takes the user's home
# from the user profile, so only CODEX_HOME, when it names a directory other than the default one in HOME, needs an
# assignment.
#
# Environment:
#   HOME - The home directory of this script's process.
#   CODEX_HOME - The Codex home, when this script's process sets it.
#
# Output:
#   Writes the assignment as a PowerShell statement, followed by a space, to standard output, or nothing when it is
#   not needed.
cat_powershell_environment()
{
	cat_harness_home codex
	cat_default_home="${HOME:-}/${CAT_HARNESS_DEFAULT}"
	if [ -n "${CAT_HARNESS_VALUE}" ] && [ "${CAT_HARNESS_VALUE%/}" != "${cat_default_home}" ]; then
		printf "\$env:%s='%s'; " "${CAT_HARNESS_VARIABLE}" "$(printf '%s' "${CAT_HARNESS_VALUE}" | sed "s/'/''/g")"
	fi
}

# Looks up the variable that moves a harness's home, and the home's default location.
#
# Arguments:
#   $1 - The harness, claude or codex.
#
# Environment:
#   CLAUDE_CONFIG_DIR - The Claude Code home, when this script's process sets it.
#   CODEX_HOME - The Codex home, when this script's process sets it.
#
# Side effects:
#   Sets CAT_HARNESS_VARIABLE to the variable's name, CAT_HARNESS_VALUE to its value or the empty string, and
#   CAT_HARNESS_DEFAULT to the harness's default home relative to HOME.
cat_harness_home()
{
	if [ "$1" = claude ]; then
		CAT_HARNESS_VARIABLE=CLAUDE_CONFIG_DIR
		CAT_HARNESS_VALUE="${CLAUDE_CONFIG_DIR:-}"
		CAT_HARNESS_DEFAULT=.claude
	else
		CAT_HARNESS_VARIABLE=CODEX_HOME
		CAT_HARNESS_VALUE="${CODEX_HOME:-}"
		CAT_HARNESS_DEFAULT=.codex
	fi
}

# Deletes the temporary directory that this script created.
#
# Side effects:
#   Deletes CAT_WORK_DIRECTORY when it is set.
cat_cleanup()
{
	[ -z "${CAT_WORK_DIRECTORY}" ] || rm -rf -- "${CAT_WORK_DIRECTORY}"
}

# Detects the platform identifier used in CAT release asset names.
#
# Output:
#   Writes the platform identifier to standard output.
#
# Exit status:
#   Returns zero when the operating system and architecture are supported; otherwise reports them to standard error
#   and returns nonzero.
cat_detect_platform()
{
	cat_os="$(uname -s)"
	cat_architecture="$(uname -m)"
	case "${cat_os}:${cat_architecture}" in
		Linux:x86_64|Linux:amd64) echo "linux-x64" ;;
		Linux:aarch64|Linux:arm64) echo "linux-arm64" ;;
		Darwin:x86_64|Darwin:amd64) echo "macos-x64" ;;
		Darwin:aarch64|Darwin:arm64) echo "macos-arm64" ;;
		MINGW64_NT*:x86_64|MINGW64_NT*:amd64|MSYS_NT*:x86_64|MSYS_NT*:amd64) echo "windows-x64" ;;
		MINGW64_NT*:aarch64|MINGW64_NT*:arm64|MSYS_NT*:aarch64|MSYS_NT*:arm64|CLANGARM64_NT*:aarch64|CLANGARM64_NT*:arm64)
			echo "windows-arm64" ;;
		*) echo "Unsupported platform: ${cat_os} ${cat_architecture}" >&2; return 1 ;;
	esac
}

# Writes the SHA-256 digest of a file.
#
# Arguments:
#   $1 - The file.
#
# Output:
#   Writes the lowercase hexadecimal digest to standard output.
#
# Exit status:
#   Returns nonzero when neither sha256sum nor shasum is available or the file cannot be read.
cat_sha256()
{
	if command -v sha256sum >/dev/null 2>&1; then
		sha256sum < "$1" | awk '{ print $1 }'
	elif command -v shasum >/dev/null 2>&1; then
		# shasum is a Perl script, so these variables would make it load code from the folders that they name, which a
		# sandboxed session may be able to write
		(
			unset PERL5LIB PERL5OPT PERLLIB
			exec shasum -a 256 < "$1"
		) | awk '{ print $1 }'
	else
		echo "CAT needs sha256sum or shasum to verify its downloads." >&2
		return 1
	fi
}

# Checks that the release lists a plugin archive for this script's harness and a platform.
#
# Arguments:
#   $1 - Platform identifier.
#
# Exit status:
#   Returns zero when the embedded SHA-256 list names the harness's plugin archive for the platform; otherwise nonzero.
cat_release_lists_plugin()
{
	printf '%s\n' "${CAT_SHA256SUMS}" |
		awk -v cat_name="cat-${CAT_HARNESS}-$1-${CAT_RELEASE_TAG}.tar.gz" \
			'$2 == cat_name { cat_found = 1 } END { exit !cat_found }'
}

# Downloads one of this release's assets and verifies it against the digest that this script embeds.
#
# Arguments:
#   $1 - The asset's name, such as cat-claude-linux-x64-v1.0.tar.gz.
#
# Environment:
#   CAT_WORK_DIRECTORY - The directory that receives the asset.
#
# Output:
#   Writes the path of the verified asset to standard output.
#
# Exit status:
#   Exits nonzero, keeping nothing of the asset, when the release lists no digest for it, the download fails or the
#   digest differs.
cat_download_verified()
{
	cat_asset="$1"
	cat_expected="$(printf '%s\n' "${CAT_SHA256SUMS}" |
		awk -v cat_name="${cat_asset}" '$2 == cat_name { print $1; cat_found = 1 } END { exit !cat_found }')" || {
		echo "CAT ${CAT_RELEASE_TAG} publishes no asset named ${cat_asset}." >&2
		exit 1
	}
	cat_file="${CAT_WORK_DIRECTORY}/${cat_asset}"
	# As curl's first argument, -q keeps it from reading a curlrc file, whose options could change what it downloads and
	# where it writes
	curl -q -fsSL "${CAT_DOWNLOAD_URL}/${cat_asset}" -o "${cat_file}"
	cat_actual="$(cat_sha256 "${cat_file}")"
	if [ "${cat_actual}" != "${cat_expected}" ]; then
		rm -f -- "${cat_file}"
		echo "The download of ${cat_asset} does not match the SHA-256 digest that CAT ${CAT_RELEASE_TAG} published," \
			"so CAT changed nothing. Expected ${cat_expected}, received ${cat_actual}." >&2
		exit 1
	fi
	printf '%s\n' "${cat_file}"
}

# Extracts a verified archive into an empty directory and requires that it holds exactly the expected top directory.
#
# Arguments:
#   $1 - The verified archive.
#   $2 - The empty directory that receives its contents.
#   $3 - The name of the one directory that the archive must hold at its top.
#
# Exit status:
#   Exits nonzero when extraction fails or the archive holds anything other than that one directory.
cat_extract()
{
	# Reading the archive from standard input keeps tar from taking a Windows drive, such as C:, for a remote host.
	# tar starts gzip by name, so it needs this script's PATH also when the caller had none and the shell therefore does
	# not export it: without a PATH, Git Bash's tar searches the current folder for gzip and not /usr/bin. The subshell
	# keeps the export from the installer, which receives the caller's PATH
	(export PATH && cd "$2" && tar -xzf - < "$1")
	if [ "$(ls -A "$2")" != "$3" ] || [ ! -d "$2/$3" ] || [ -L "$2/$3" ]; then
		echo "The archive $(basename -- "$1") does not hold exactly the directory $3." >&2
		exit 1
	fi
}

# Writes a path in the form that the platform's native programs read.
#
# Arguments:
#   $1 - Platform identifier.
#   $2 - The path.
#
# Output:
#   Writes the Windows form of the path on Windows, and the path unchanged elsewhere.
cat_native_path()
{
	case "$1" in
		windows-*) cygpath -w "$2" ;;
		*) printf '%s\n' "$2" ;;
	esac
}

# Sets PATH back to the caller's PATH. When the caller had no PATH, the shell gave this script a default one that it
# does not export, and a plain assignment keeps it unexported, so the programs that run later receive no PATH.
#
# Environment:
#   cat_caller_path - The caller's PATH, as + followed by its value.
#
# Side effects:
#   Replaces PATH, or unsets it when cat_caller_path is empty.
cat_restore_caller_path()
{
	case "${cat_caller_path}" in
		+*) PATH=${cat_caller_path#+} ;;
		*) unset PATH ;;
	esac
}

# Downloads, verifies and extracts this release's plugin for a harness, then runs the install of the plugin's installer
# from the extracted archive. The installer prints its result to standard output.
#
# Arguments:
#   $1 - Platform identifier.
#   $2 - Harness identifier, claude or codex.
#   $3 - The harness's home directory.
#
# Environment:
#   CAT_WORK_DIRECTORY - The temporary directory that receives the archive and its extracted content.
#   cat_caller_path - The caller's PATH, on which the installer finds the harness program.
#
# Exit status:
#   Returns the exit status of the installer; exits nonzero when the download, its verification or the extraction
#   fails, the plugin has no installer launcher at the expected place, or on Windows cygpath cannot convert the
#   harness's home directory.
cat_run_install()
{
	cat_plugin_name="cat-$2-$1-${CAT_RELEASE_TAG}"
	cat_plugin_archive="$(cat_download_verified "${cat_plugin_name}.tar.gz")"
	cat_extracted="${CAT_WORK_DIRECTORY}/extracted"
	mkdir "${cat_extracted}"
	cat_extract "${cat_plugin_archive}" "${cat_extracted}" "${cat_plugin_name}"
	# The plugin's launcher runs the Java runtime in the plugin's own bin folder
	cat_launcher="${cat_extracted}/${cat_plugin_name}/bin/installer"
	if [ ! -f "${cat_launcher}" ] || [ ! -x "${cat_launcher}" ]; then
		echo "CAT's $2 plugin ${CAT_RELEASE_TAG} has no installer for $1 at ${cat_launcher}." >&2
		exit 1
	fi
	# Converted before the caller's PATH is restored, so that cygpath comes from this script's own folders
	cat_native_home="$(cat_native_path "$1" "$3")"
	# A subshell, so that this script keeps its own PATH for the commands that it runs after the installer
	(
		cat_restore_caller_path
		exec "${cat_launcher}" --home "${cat_native_home}" install --harness "$2"
	)
}

[ "$#" -eq 0 ] || cat_print_usage "$1"

# Each harness moves its home with its own variable
cat_harness_home "${CAT_HARNESS}"
CAT_HARNESS_HOME="${CAT_HARNESS_VALUE:-${HOME:?HOME must be set}/${CAT_HARNESS_DEFAULT}}"
CAT_PLATFORM="$(cat_detect_platform)"
# Git for Windows keeps curl beside its other native programs, outside /usr/bin
case "${CAT_PLATFORM}" in
	windows-*) PATH="${PATH}:/mingw64/bin:/clangarm64/bin" ;;
esac
# A release made while the macOS builds are disabled has no macOS package, and naming that is clearer than a missing
# asset
case "${CAT_PLATFORM}" in
	macos-*)
		cat_release_lists_plugin "${CAT_PLATFORM}" || {
			echo "No CAT package is published for macOS in this release; macOS builds are temporarily disabled," \
				"so CAT changed nothing." >&2
			exit 1
		}
		;;
esac
# The Windows Codex plugin has only PowerShell launchers, so its installer cannot run from this shell
case "${CAT_HARNESS}:${CAT_PLATFORM}" in
	codex:windows-*)
		echo "On Windows, CAT installs Codex from PowerShell, so it changed nothing. In PowerShell, run:" >&2
		echo >&2
		echo "  $(cat_powershell_environment)irm ${CAT_DOWNLOAD_URL}/codex-installer.ps1 | iex" >&2
		exit 1
		;;
esac
trap cat_cleanup EXIT
trap 'exit 1' HUP INT TERM
CAT_TEMP_ROOT="${TMPDIR:-/tmp}"
mkdir -p "${CAT_TEMP_ROOT}"
CAT_WORK_DIRECTORY="$(mktemp -d "${CAT_TEMP_ROOT}/cat.XXXXXX")"
# As the last command, the installer's exit status becomes the script's, after the exit trap deletes the temporary
# directory
cat_run_install "${CAT_PLATFORM}" "${CAT_HARNESS}" "${CAT_HARNESS_HOME}"
