#!/usr/bin/env bash
# Holds a runner of the Build workflow for a remote debug session over Upterm (https://upterm.dev), in which you run
# the commands under test yourself.
#
# Start a debug run by pushing a branch under debug/ that holds .github/debug-session.json:
#
#   {"format_version": 1, "platforms": ["windows-x64"], "public_key": "ssh-ed25519 AAAA..."}
#
# platforms names one or more platforms of the Build job's matrix, and public_key is the one key that the session
# accepts. The run does not build the project and is given no release signing secret. For each platform it installs the
# Build's tools, starts a session, publishes its details in the log and in the run's artifact upterm-<platform>, and
# waits for the session to end. A newer push to the same branch cancels the run.
#
# Connect from a checkout of the repository with the private half of that key:
#
#   gh run download <run-id> -n upterm-<platform> -D <folder>
#   ssh -tt -i <private key> -o IdentitiesOnly=yes -o UserKnownHostsFile=.github/scripts/uptermd.known_hosts \
#     -o StrictHostKeyChecking=yes <destination>
#
# <destination> is what follows "ssh " in the sshCommand field of <folder>/session.json. The session ends when you type
# exit, when nobody joins within 10 minutes, after 10 minutes without input at the shell's prompt, or with the job's
# time limit.
#
# Usage:
#   debug-session.sh plan REQUEST MATRIX
#   debug-session.sh start DIRECTORY PUBLIC_KEY
#   debug-session.sh wait DIRECTORY
#   debug-session.sh stop DIRECTORY
#
# REQUEST is the debug run's JSON file, and MATRIX a file that holds the Build job's matrix entries as JSON. DIRECTORY
# is an existing folder for the session's files, which the caller removes after stop. start reads the environment
# variables RUNNER_OS, RUNNER_ARCH and GITHUB_WORKSPACE, and wait and stop read RUNNER_OS.
#
# Every variable is a "local +x" one with the prefix debug_session_, so that the programs that this script starts, the
# shared shell among them, receive the caller's environment unchanged.

set -euo pipefail

# Prints a message to standard error.
# Arguments: the message.
# Exit status: always 1, so that a function can end with this call to report its failure.
fail()
{
	echo "$*" >&2
	return 1
}

# Prints how to call the script.
# Output: nothing on standard output; the usage on standard error.
# Exit status: always 2, which ends the script.
print_usage()
{
	echo "Usage: $0 plan REQUEST MATRIX" >&2
	echo "       $0 start DIRECTORY PUBLIC_KEY" >&2
	echo "       $0 wait DIRECTORY" >&2
	echo "       $0 stop DIRECTORY" >&2
	exit 2
}

# Checks a debug run request and selects the matrix entries of the platforms that it names.
# Arguments:
#   $1 - The request's JSON file.
#   $2 - The file that holds the Build job's matrix entries, a JSON array of objects with a platform and a runner.
# Output: two lines in the form of a GitHub Actions step output: "matrix=" followed by a job matrix of the chosen
#   entries, in the Build matrix's order, and "public_key=" followed by the key's type and data without its comment.
# Errors: reports a request file that does not exist, and what is wrong with the matrix or the request.
# Exit status: 0 when the request is valid, or 1 otherwise.
plan_debug_run()
{
	local +x debug_session_request="$1" debug_session_matrix="$2"
	local +x debug_session_key_line debug_session_problem debug_session_key debug_session_verdict debug_session_selected

	[[ -f "${debug_session_request}" ]] ||
		fail "${debug_session_request} does not exist. Commit it on the debug branch and push again."
	jq --exit-status 'type == "array" and length > 0 and
		all(.[]; (.platform | type) == "string" and (.runner | type) == "string")' \
		"${debug_session_matrix}" > /dev/null 2>&1 ||
		fail "The build matrix in ${debug_session_matrix} lists no platform with a runner."

	# One line: a public key type, the key's data and an optional comment
	debug_session_key_line='\A(ssh-ed25519|ssh-rsa|ecdsa-sha2-nistp(256|384|521)|sk-ssh-ed25519@openssh\.com'
	debug_session_key_line+='|sk-ecdsa-sha2-nistp256@openssh\.com) [A-Za-z0-9+/]+={0,3}( [^[:cntrl:]]*)?\z'
	debug_session_problem="$(jq --raw-output --slurp --slurpfile matrix "${debug_session_matrix}" \
		--arg key_line "${debug_session_key_line}" '
		[$matrix[0][].platform] as $built |
		if length != 1 or (.[0] | type) != "object" then
			"it must hold exactly one JSON object"
		else
			.[0] |
			(keys - ["format_version", "platforms", "public_key"]) as $unknown |
			if $unknown != [] then
				"it has unknown keys: \($unknown | join(", "))"
			elif .format_version != 1 then
				"format_version must be 1"
			elif (.platforms | type != "array" or length == 0 or any(.[]; type != "string")) then
				"platforms must be a list of one or more platform names"
			elif (.platforms - $built) != [] then
				"platforms names \(.platforms - $built | join(", ")), which the Build job does not run. It runs " +
					"\($built | join(", "))"
			elif (.platforms | length != (unique | length)) then
				"platforms repeats a name"
			elif (.public_key | type != "string" or (test($key_line) | not)) then
				"public_key must be one OpenSSH public key line, such as the content of an id_ed25519.pub file. " +
					"Never commit a private key"
			else
				empty
			end
		end' "${debug_session_request}")" || fail "${debug_session_request} is not JSON. Correct it and push again."
	[[ -z "${debug_session_problem}" ]] ||
		fail "${debug_session_request} is refused: ${debug_session_problem}."

	debug_session_key="$(jq --raw-output '.public_key | split(" ")[0:2] | join(" ")' "${debug_session_request}")"
	debug_session_verdict="$(printf '%s\n' "${debug_session_key}" | ssh-keygen -l -f - 2>&1)" ||
		fail "${debug_session_request} is refused: public_key is not a usable key: ${debug_session_verdict}"

	debug_session_selected="$(jq --compact-output --slurpfile request "${debug_session_request}" \
		'{include: [.[] | select(.platform as $platform | $request[0].platforms | index($platform))]}' \
		"${debug_session_matrix}")"
	printf 'matrix=%s\n' "${debug_session_selected}"
	printf 'public_key=%s\n' "${debug_session_key}"
}

# Prints a path in the POSIX form that this shell's own programs take.
# Arguments:
#   $1 - The path, which on Windows may be a Windows path such as the runner's temporary folder.
#   $2 - The runner's operating system, as RUNNER_OS names it.
posix_path()
{
	if [[ "$2" == Windows ]]; then
		cygpath --unix "$1"
	else
		printf '%s\n' "$1"
	fi
}

# Prints a path in the form that a program of the runner's operating system takes. Upterm on Windows is a native
# program, which does not understand Git Bash's paths.
# Arguments:
#   $1 - The path as this shell names it.
#   $2 - The runner's operating system, as RUNNER_OS names it.
native_path()
{
	if [[ "$2" == Windows ]]; then
		cygpath --mixed "$1"
	else
		printf '%s\n' "$1"
	fi
}

# Prints the path of the Upterm program that start installs.
# Arguments:
#   $1 - The session's folder, as this shell names it.
#   $2 - The runner's operating system, as RUNNER_OS names it.
upterm_program()
{
	if [[ "$2" == Windows ]]; then
		printf '%s\n' "$1/upterm.exe"
	else
		printf '%s\n' "$1/upterm"
	fi
}

# Writes the startup file of the shared shell. The shell starts in the workspace and ends after waiting at its prompt
# for the idle limit. It shows its first prompt once a guest has joined, so that a guest who joins late still has the
# whole limit. A command that runs does not count toward the limit.
# Arguments:
#   $1 - The file to write.
#   $2 - The folder that the shell starts in.
#   $3 - The Upterm program that hosts the session.
#   $4 - The idle limit in seconds.
write_shell_startup_file()
{
	# Bash applies TMOUT at its prompt only. It is not exported, so that scripts that the guest starts do not inherit
	# it, which would end their reads of input after this long.
	#
	# The loop ends when a guest has joined, or when Upterm cannot answer. When nobody joins, Upterm's join timeout ends
	# the session, this shell included. The template prints "true" while no guest has joined.
	cat > "$1" <<EOF
cd -- $(printf '%q' "$2")
TMOUT=$4
readonly TMOUT
while [[ "\$($(printf '%q' "$3") session current -o go-template='{{.FirstGuestJoinedAt.IsZero}}')" == true ]]; do
	sleep 2
done
EOF
}

# Installs the pinned Upterm release, starts a detached session that shares a shell and accepts only the given key, and
# prints how to connect.
# Arguments:
#   $1 - The session's existing folder. It receives the installed program, the session's files and session.json, which
#     holds the session's details as Upterm prints them.
#   $2 - The only public key that can join.
#   $3 - The runner's operating system, as RUNNER_OS names it.
#   $4 - The runner's architecture, as RUNNER_ARCH names it.
#   $5 - The folder that the shared shell starts in.
# Errors: fails before any download when the folder does not exist or no release is pinned for the runner; fails when
#   the download does not match its checksum, when Upterm cannot start the session, such as when the relay's key does
#   not match the pinned one, or when the session's details hold no command to join it with.
start_session()
{
	local +x debug_session_directory debug_session_public_key="$2" debug_session_system="$3"
	local +x debug_session_architecture="$4" debug_session_workspace debug_session_asset debug_session_checksum
	local +x debug_session_version=0.41.1
	local +x debug_session_idle_seconds=600
	local +x debug_session_archive debug_session_upterm debug_session_shell debug_session_native_directory
	local +x debug_session_native_startup debug_session_ssh_command

	[[ -d "$1" ]] || fail "The session folder $1 does not exist. Create it first."

	# The checksums are those of the release's checksums.txt. Upterm publishes no mirror of its release files.
	case "${debug_session_system} ${debug_session_architecture}" in
	"Linux X64")
		debug_session_asset=upterm_linux_amd64.tar.gz
		debug_session_checksum=3007d4ce09e9f70a390e1b52e5a0b591fc9fa473196ca76d8f72b5f1cd723b31
		;;
	"Linux ARM64")
		debug_session_asset=upterm_linux_arm64.tar.gz
		debug_session_checksum=25353fd52538acb9b2a5c95f2d9d3caa6df14f50413c2a56f33cded83b9bc1e9
		;;
	"Windows X64")
		debug_session_asset=upterm_windows_amd64.tar.gz
		debug_session_checksum=7d50afedb81aa91cedadf774ec2a9cad949d1081f3a8383c2bb47be4ab11afc6
		;;
	"Windows ARM64")
		debug_session_asset=upterm_windows_arm64.tar.gz
		debug_session_checksum=a9991e47dc90309e7d76894a9f1ee35f2f727fbafdc603b4ee7042b6dbb55a24
		;;
	*)
		fail "No Upterm release is pinned for a ${debug_session_system} ${debug_session_architecture} runner."
		;;
	esac

	debug_session_directory="$(posix_path "$1" "${debug_session_system}")"
	debug_session_workspace="$(posix_path "$5" "${debug_session_system}")"
	debug_session_archive="${debug_session_directory}/${debug_session_asset}"
	debug_session_upterm="$(upterm_program "${debug_session_directory}" "${debug_session_system}")"

	curl -fsSL --retry 3 --retry-all-errors -o "${debug_session_archive}" \
		"https://github.com/owenthereal/upterm/releases/download/v${debug_session_version}/${debug_session_asset}"
	echo "${debug_session_checksum}  ${debug_session_archive}" | sha256sum --check --strict
	tar -xzf "${debug_session_archive}" -C "${debug_session_directory}" "${debug_session_upterm##*/}"

	# A copy, because Upterm may write to the known-hosts file that it is given.
	cp -- "$(dirname -- "${BASH_SOURCE[0]}")/uptermd.known_hosts" "${debug_session_directory}/known_hosts"
	printf '%s\n' "${debug_session_public_key}" > "${debug_session_directory}/authorized_keys"
	write_shell_startup_file "${debug_session_directory}/startup" "${debug_session_workspace}" \
		"${debug_session_upterm}" "${debug_session_idle_seconds}"

	# The shell that runs this script, so that Windows does not resolve "bash" to the Windows Subsystem for Linux.
	debug_session_shell="${BASH}"
	if [[ "${debug_session_system}" == Windows ]]; then
		# Upterm starts the shell through Windows, which needs the program's file name with its extension. $BASH has
		# none.
		debug_session_shell="${BASH%.exe}.exe"
	fi
	debug_session_shell="$(native_path "${debug_session_shell}" "${debug_session_system}")"
	debug_session_native_directory="$(native_path "${debug_session_directory}" "${debug_session_system}")"
	debug_session_native_startup="$(native_path "${debug_session_directory}/startup" "${debug_session_system}")"
	"${debug_session_upterm}" host --detach --accept --name ci-debug --server ssh://uptermd.upterm.dev:22 \
		--known-hosts "${debug_session_native_directory}/known_hosts" \
		--authorized-keys "${debug_session_native_directory}/authorized_keys" \
		--join-timeout "${debug_session_idle_seconds}s" --pty-size 200x50 --output json -- \
		"${debug_session_shell}" --noprofile --rcfile "${debug_session_native_startup}" -i \
		> "${debug_session_directory}/session.json"

	debug_session_ssh_command="$(jq --exit-status --raw-output .sshCommand "${debug_session_directory}/session.json")" ||
		fail "Upterm started a session that cannot be joined: its details hold no sshCommand."
	echo "The session is ready. Join it within $((debug_session_idle_seconds / 60)) minutes with:"
	echo "  ${debug_session_ssh_command}"
	echo "Add -tt, your private key and the pinned .github/scripts/uptermd.known_hosts, as this script describes."
}

# Waits until the shared session ends.
# Arguments:
#   $1 - The session's folder.
#   $2 - The runner's operating system, as RUNNER_OS names it.
# Exit status: that of the shared shell, or 0 when nobody joined in time or the session was stopped.
wait_for_session()
{
	local +x debug_session_directory debug_session_upterm

	debug_session_directory="$(posix_path "$1" "$2")"
	debug_session_upterm="$(upterm_program "${debug_session_directory}" "$2")"
	"${debug_session_upterm}" session wait ci-debug
}

# Stops the shared session, when start started one. A session that has already ended stays as it is.
# Arguments:
#   $1 - The session's folder.
#   $2 - The runner's operating system, as RUNNER_OS names it.
stop_session()
{
	local +x debug_session_directory debug_session_upterm

	debug_session_directory="$(posix_path "$1" "$2")"
	debug_session_upterm="$(upterm_program "${debug_session_directory}" "$2")"
	# start writes session.json only when the session has started.
	if [[ -s "${debug_session_directory}/session.json" ]]; then
		"${debug_session_upterm}" session stop ci-debug
	fi
}

# Runs the command that the arguments name.
# Arguments: the command, then its arguments as the usage describes.
# Environment: RUNNER_OS, RUNNER_ARCH and GITHUB_WORKSPACE, as the usage describes.
# Exit status: that of the command, or 2 for an unknown command, the wrong number of arguments or an empty key.
main()
{
	local +x debug_session_command="${1:-}"

	case "${debug_session_command}" in
	plan)
		[[ $# -eq 3 ]] || print_usage
		plan_debug_run "$2" "$3"
		;;
	start)
		[[ $# -eq 3 && -n "$3" ]] || print_usage
		start_session "$2" "$3" "${RUNNER_OS}" "${RUNNER_ARCH}" "${GITHUB_WORKSPACE}"
		;;
	wait)
		[[ $# -eq 2 ]] || print_usage
		wait_for_session "$2" "${RUNNER_OS}"
		;;
	stop)
		[[ $# -eq 2 ]] || print_usage
		stop_session "$2" "${RUNNER_OS}"
		;;
	*)
		print_usage
		;;
	esac
}

if [[ "${BASH_SOURCE[0]}" == "${0}" ]]; then
	main "$@"
fi
