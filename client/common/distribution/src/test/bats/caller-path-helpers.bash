# Helpers for the Bats files that check that a shipped script runs no program from a folder of its caller's PATH, where
# a sandboxed session could plant one, and that the program that the script starts receives the caller's PATH.

# Writes programs that only record that they ran.
#
# Arguments:
#   $1 - The folder that receives the programs, which stands for a folder of the caller's PATH that a sandboxed session
#     can write.
#   $2... - The names of the programs to plant.
#
# Side effects:
#   Creates $1 with one executable script for each name. Each script appends its name to the file ran in $1.
plant_programs()
{
	local folder="$1" name
	shift
	mkdir -p "${folder}"
	for name in "$@"; do
		printf '#!/bin/sh\nprintf "%%s\\n" %s >> "%s/ran"\n' "${name}" "${folder}" > "${folder}/${name}"
		chmod +x "${folder}/${name}"
	done
}

# Runs a command with the caller's PATH set, empty and unset, and asserts for each that it ran no planted program and
# that the program that it started received that PATH. A stub that the command runs starts with #!/bin/sh, because when
# PATH is unset, Git Bash's env searches the current folder for sh, where the planted sh lies.
#
# Arguments:
#   $1 - The folder of the planted programs, from plant_programs. It is the only folder of the PATH that is set, and the
#     current directory, which an empty PATH searches.
#   $2 - The exit status that the command must have.
#   $3... - The command, named by a path. The program that it starts writes its environment to standard output, one
#     NAME=VALUE line per variable.
#
# Environment:
#   CALLER_INPUT - The line that the command reads from standard input; empty when unset.
#
# Output:
#   Writes each state of PATH before its run, and, of a run, the names of the planted programs that ran or else its exit
#   status and the PATH that the started program received, so that a failure shows them. It writes no other variable of
#   that program's environment, which can hold a credential.
#
# Side effects:
#   Changes the current directory to $1.
#
# Exit status:
#   Returns a nonzero status when a planted program ran, the command had another exit status, or the started program
#   received another PATH.
assert_caller_path_only_passed_on()
{
	local planted="$1" expected_status="$2" state expected_path received_path
	shift 2
	cd "${planted}"
	for state in set empty unset; do
		printf 'The caller has PATH %s\n' "${state}"
		case "${state}" in
			set)
				expected_path="PATH=${planted}"
				run env PATH="${planted}" "$@" <<< "${CALLER_INPUT-}"
				;;
			empty)
				expected_path="PATH="
				run env PATH= "$@" <<< "${CALLER_INPUT-}"
				;;
			unset)
				expected_path=""
				run env -u PATH "$@" <<< "${CALLER_INPUT-}"
				;;
		esac
		if [ -e "${planted}/ran" ]; then
			printf 'Planted programs ran:\n%s\n' "$(< "${planted}/ran")"
			return 1
		fi
		received_path=$(printf '%s\n' "${output}" | grep '^PATH=' || true)
		printf 'Exit status %s, %s\n' "${status}" "${received_path:-no PATH}"
		[ "${status}" -eq "${expected_status}" ]
		[ "${received_path}" = "${expected_path}" ]
	done
}
