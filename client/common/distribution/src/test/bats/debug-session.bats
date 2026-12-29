#!/usr/bin/env bats
# Tests the script behind the Build workflow's debug run: which debug run requests it refuses, how it installs and
# starts Upterm, when the shared shell ends for being idle, and how it waits for and stops the session.

bats_require_minimum_version 1.5.0

SCRIPT="${BATS_TEST_DIRNAME}/../../../../../../.github/scripts/debug-session.sh"
KNOWN_HOSTS="${BATS_TEST_DIRNAME}/../../../../../../.github/scripts/uptermd.known_hosts"
KEY="ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"

setup()
{
	bin="${BATS_TEST_TMPDIR}/bin"
	export STUB_LOG="${BATS_TEST_TMPDIR}/log"
	work="${BATS_TEST_TMPDIR}/work"
	mkdir "${bin}" "${STUB_LOG}" "${work}"
	cat > "${BATS_TEST_TMPDIR}/matrix.json" <<'EOF'
[
  {"platform": "linux-x64", "runner": "ubuntu-26.04"},
  {"platform": "linux-arm64", "runner": "ubuntu-26.04-arm"},
  {"platform": "windows-x64", "runner": "windows-2025"},
  {"platform": "windows-arm64", "runner": "windows-11-arm"}
]
EOF

	# ssh-keygen -l -f - prints a fingerprint for a public key, and exits with 255 and this message for text that is
	# not one. The stub rejects the key whose data is "AAAArejected".
	write_stub ssh-keygen <<'EOF'
input="$(cat)"
printf '%s\n' "${input}" >> "${STUB_LOG}/ssh-keygen.input"
if [[ "${input}" == *AAAArejected* ]]; then
	echo "(stdin) is not a public key file." >&2
	exit 255
fi
echo "256 SHA256:stub no comment (ED25519)"
EOF

	# curl -o FILE URL writes the download to FILE.
	write_stub curl <<'EOF'
printf '%s\n' "$@" > "${STUB_LOG}/curl.args"
while [[ "$1" != -o ]]; do
	shift
done
cp "${STUB_ARCHIVE}" "$2"
EOF

	mkdir "${BATS_TEST_TMPDIR}/release"
	write_upterm_stub "${BATS_TEST_TMPDIR}/release/upterm"
	cp "${BATS_TEST_TMPDIR}/release/upterm" "${BATS_TEST_TMPDIR}/release/upterm.exe"
	export STUB_ARCHIVE="${BATS_TEST_TMPDIR}/release.tar.gz"
	tar -czf "${STUB_ARCHIVE}" -C "${BATS_TEST_TMPDIR}/release" upterm upterm.exe
}

# Writes an executable Bash stub into the folder that the tests put first on PATH.
# Arguments: the program's name. Standard input holds the stub's body.
write_stub()
{
	{
		echo '#!/usr/bin/env bash'
		cat
	} > "${bin}/$1"
	chmod +x "${bin}/$1"
}

# Writes a stand-in for upterm 0.41.1. As the real one does, "host --detach -o json" prints the session as JSON,
# "session wait" exits with the hosted command's status, and "session current" renders its template, here whether no
# guest has joined yet: "true" twice, and then "false".
# Arguments: the file to write.
write_upterm_stub()
{
	cat > "$1" <<'EOF'
#!/usr/bin/env bash
case "$1 $2" in
"host "*)
	printf '%s\n' "$@" > "${STUB_LOG}/host.args"
	env -0 > "${STUB_LOG}/host.env"
	echo "${STUB_SESSION:-{\"status\": \"ready\", \"sshCommand\": \"ssh session123@uptermd.upterm.dev\"\}}"
	;;
"session current")
	echo "$*" >> "${STUB_LOG}/current.calls"
	if [[ "$(wc -l < "${STUB_LOG}/current.calls")" -le 2 ]]; then
		echo true
	else
		echo false
	fi
	;;
*)
	echo "$*" >> "${STUB_LOG}/upterm.calls"
	exit "${STUB_UPTERM_STATUS:-0}"
	;;
esac
EOF
	chmod +x "$1"
}

# Runs the script's "plan" command on a debug run request.
# Arguments: the request's JSON text.
run_plan()
{
	printf '%s\n' "$1" > "${BATS_TEST_TMPDIR}/request.json"
	PATH="${bin}:${PATH}" run --separate-stderr "${SCRIPT}" plan "${BATS_TEST_TMPDIR}/request.json" \
		"${BATS_TEST_TMPDIR}/matrix.json"
}

# Prints a debug run request for one platform.
# Arguments: the public key, as the text of a JSON string without its quotes.
request_with_key()
{
	printf '{"format_version": 1, "platforms": ["linux-x64"], "public_key": "%s"}' "$1"
}

# Runs the script's "start" command as a runner of one operating system and architecture does, with sha256sum replaced
# by a stub that accepts the download.
# Arguments: the runner's RUNNER_OS and RUNNER_ARCH values.
run_start()
{
	write_stub sha256sum <<'EOF'
cat > "${STUB_LOG}/sha256sum.input"
EOF
	# Git Bash's cygpath converts between Windows and POSIX paths. The stub marks a converted Windows path with "W:".
	write_stub cygpath <<'EOF'
case "$1" in
--unix) printf '%s\n' "${2#W:}" ;;
--mixed) printf 'W:%s\n' "$2" ;;
esac
EOF
	PATH="${bin}:${PATH}" RUNNER_OS="$1" RUNNER_ARCH="$2" GITHUB_WORKSPACE="${BATS_TEST_TMPDIR}" \
		run --separate-stderr "${SCRIPT}" start "${work}" "${KEY}"
}

# Writes the shared shell's startup file, with the idle limit given in seconds, and starts an interactive shell on it
# whose terminal input stays open, as a connected but silent guest leaves it.
# Arguments: the idle limit in seconds, then the lines that the guest types at once.
# Environment: shell_path, the shell's PATH, or PATH when unset.
run_shared_shell()
{
	local limit="$1"
	shift
	bash -c 'source "$1"; write_shell_startup_file "$2" "$3" "$4" "$5"' _ \
		"${SCRIPT}" "${work}/startup" "${work}" "${BATS_TEST_TMPDIR}/release/upterm" "${limit}"
	mkfifo "${work}/terminal"
	# The writer outlives the idle limit by far, so only the shell's own limit can end the shell before it does.
	{
		printf '%s\n' "$@"
		exec sleep 30
	} > "${work}/terminal" 3>&- &
	writer=$!
	run env PATH="${shell_path:-${PATH}}" bash --noprofile --rcfile "${work}/startup" -i < "${work}/terminal"
	kill "${writer}"
}

@test "a debug run request selects only the chosen platforms, each on its Build runner, and drops the key's comment" {
	run_plan "{\"format_version\": 1, \"platforms\": [\"windows-arm64\", \"linux-x64\"],
		\"public_key\": \"${KEY} me@host\"}"

	[ "${status}" -eq 0 ]
	[ "${#lines[@]}" -eq 2 ]
	local chosen='{"platform":"linux-x64","runner":"ubuntu-26.04"},{"platform":"windows-arm64","runner":"windows-11-arm"}'
	[ "${lines[0]}" = "matrix={\"include\":[${chosen}]}" ]
	[ "${lines[1]}" = "public_key=${KEY}" ]
	[ "$(cat "${STUB_LOG}/ssh-keygen.input")" = "${KEY}" ]
}

@test "a public key that is not a single OpenSSH public key line is refused" {
	# No key, or not a string
	local absent=('' '   ')
	# A private key, whole or its first line, which must never be committed
	local private=('-----BEGIN OPENSSH PRIVATE KEY-----' \
		'-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXktdjEAAAAA\n-----END OPENSSH PRIVATE KEY-----')
	# More than one line, so more than one key could be authorized
	local several_lines=("${KEY}\\n${KEY}" "${KEY} comment\\n${KEY}" "${KEY}\\n" "${KEY}\\r")
	# Something besides a type, its data and a comment: authorized_keys options, a missing part, or an unknown type
	local malformed=("command=\\\"id\\\" ${KEY}" 'ssh-ed25519' 'AAAAC3NzaC1lZDI1NTE5' 'ssh-dss AAAAB3NzaC1kc3M' \
		'ssh-ed25519 not*base64' "ssh-ed25519-cert-v01@openssh.com AAAAIHNzaC1lZDI1NTE5")

	for key in "${absent[@]}" "${private[@]}" "${several_lines[@]}" "${malformed[@]}"; do
		run_plan "$(request_with_key "${key}")"
		echo "key: ${key}, status: ${status}, output: ${output}, stderr: ${stderr}"
		[ "${status}" -eq 1 ]
		[ -z "${output}" ]
		[[ "${stderr}" == *public_key* ]]
	done
}

@test "a public key whose data ssh-keygen cannot read is refused" {
	run_plan "$(request_with_key 'ssh-ed25519 AAAArejected')"

	[ "${status}" -eq 1 ]
	[ -z "${output}" ]
	[[ "${stderr}" == *public_key*"not a public key"* ]]
}

@test "a request with a wrong shape, version or platform list is refused, naming what is wrong" {
	# Each entry is the field that the message must name, then the request
	local cases=(
		'JSON' 'not json'
		'JSON object' '[]'
		'JSON object' '{} {}'
		'format_version' "{\"format_version\": 2, \"platforms\": [\"linux-x64\"], \"public_key\": \"${KEY}\"}"
		'format_version' "{\"platforms\": [\"linux-x64\"], \"public_key\": \"${KEY}\"}"
		'extra' "{\"format_version\": 1, \"platforms\": [\"linux-x64\"], \"public_key\": \"${KEY}\", \"extra\": 1}"
		'platforms' "{\"format_version\": 1, \"public_key\": \"${KEY}\"}"
		'platforms' "{\"format_version\": 1, \"platforms\": [], \"public_key\": \"${KEY}\"}"
		'platforms' "{\"format_version\": 1, \"platforms\": \"linux-x64\", \"public_key\": \"${KEY}\"}"
		'macos-arm64' "{\"format_version\": 1, \"platforms\": [\"macos-arm64\"], \"public_key\": \"${KEY}\"}"
		'platforms' "{\"format_version\": 1, \"platforms\": [\"linux-x64\", \"linux-x64\"], \"public_key\": \"${KEY}\"}"
	)

	for ((i = 0; i < ${#cases[@]}; i += 2)); do
		run_plan "${cases[i + 1]}"
		echo "request: ${cases[i + 1]}, status: ${status}, output: ${output}, stderr: ${stderr}"
		[ "${status}" -eq 1 ]
		[ -z "${output}" ]
		[[ "${stderr}" == *"${cases[i]}"* ]]
	done
}

@test "a debug branch without a request file is refused, naming the file to commit" {
	PATH="${bin}:${PATH}" run --separate-stderr "${SCRIPT}" plan "${BATS_TEST_TMPDIR}/absent.json" \
		"${BATS_TEST_TMPDIR}/matrix.json"

	[ "${status}" -eq 1 ]
	[ -z "${output}" ]
	[[ "${stderr}" == *"${BATS_TEST_TMPDIR}/absent.json does not exist"* ]]
}

@test "a build matrix that lists no platform is refused" {
	echo null > "${BATS_TEST_TMPDIR}/matrix.json"

	run_plan "$(request_with_key "${KEY}")"

	[ "${status}" -eq 1 ]
	[[ "${stderr}" == *matrix* ]]
}

@test "each runner downloads the pinned Upterm release for its platform and authorizes only the given key" {
	local cases=(
		Linux X64 upterm_linux_amd64.tar.gz
		Linux ARM64 upterm_linux_arm64.tar.gz
		Windows X64 upterm_windows_amd64.tar.gz
		Windows ARM64 upterm_windows_arm64.tar.gz
	)

	for ((i = 0; i < ${#cases[@]}; i += 3)); do
		rm -rf -- "${work:?}" "${STUB_LOG:?}"
		mkdir "${work}" "${STUB_LOG}"

		run_start "${cases[i]}" "${cases[i + 1]}"

		echo "${cases[i]} ${cases[i + 1]}: status ${status}, output: ${output}, stderr: ${stderr}"
		[ "${status}" -eq 0 ]
		[ "$(tail -n 1 "${STUB_LOG}/curl.args")" = \
			"https://github.com/owenthereal/upterm/releases/download/v0.41.1/${cases[i + 2]}" ]
		grep -qE "^[0-9a-f]{64}  .*/${cases[i + 2]}\$" "${STUB_LOG}/sha256sum.input"
		[ "$(cat "${work}/authorized_keys")" = "${KEY}" ]
		cmp "${work}/known_hosts" "${KNOWN_HOSTS}"
		[[ "${output}" == *"ssh session123@uptermd.upterm.dev"* ]]
		[ "$(jq -r .sshCommand "${work}/session.json")" = "ssh session123@uptermd.upterm.dev" ]
	done
}

@test "the session accepts only the authorized keys, pins the relay, and ends if nobody joins within 10 minutes" {
	run_start Linux X64

	[ "${status}" -eq 0 ]
	[ "$(paste -s -d ' ' "${STUB_LOG}/host.args")" = "host --detach --accept --name ci-debug\
 --server ssh://uptermd.upterm.dev:22\
 --known-hosts ${work}/known_hosts --authorized-keys ${work}/authorized_keys --join-timeout 600s\
 --pty-size 200x50 --output json -- $(command -v bash)\
 --noprofile --rcfile ${work}/startup -i" ]
	grep -qx 'TMOUT=600' "${work}/startup"
}

@test "on Windows, Upterm is given Windows paths, including the path of the shell that runs the step" {
	run_start Windows X64

	[ "${status}" -eq 0 ]
	[ "$(paste -s -d ' ' "${STUB_LOG}/host.args")" = "host --detach --accept --name ci-debug\
 --server ssh://uptermd.upterm.dev:22\
 --known-hosts W:${work}/known_hosts --authorized-keys W:${work}/authorized_keys\
 --join-timeout 600s --pty-size 200x50 --output json -- W:$(command -v bash).exe\
 --noprofile --rcfile W:${work}/startup -i" ]
}

# The caller exports each name with a value, with an empty value, and not at all.
@test "the shared shell receives the step's environment unchanged, even for names that the script uses itself" {
	local names=(debug_session_{command,directory,public_key,system,architecture,workspace,asset,checksum,version} \
		debug_session_{idle_seconds,archive,upterm,shell,native_directory,native_startup,ssh_command} \
		directory platform version)
	write_stub sha256sum <<'EOF'
cat > /dev/null
EOF

	local mode name file
	for mode in value empty unset; do
		for name in "${names[@]}"; do
			case "${mode}" in
			value) export "${name}=caller's ${name}" ;;
			empty) export "${name}=" ;;
			unset) unset "${name}" ;;
			esac
		done

		PATH="${bin}:${PATH}" RUNNER_OS=Linux RUNNER_ARCH=X64 GITHUB_WORKSPACE="${BATS_TEST_TMPDIR}" run bash -c \
			'env -0 > "${STUB_LOG}/caller.env"; exec "$0" start "$1" "$2"' "${SCRIPT}" "${work}" "${KEY}"

		echo "names exported with: ${mode}, status: ${status}, output: ${output}"
		[ "${status}" -eq 0 ]
		# The shell itself maintains SHLVL, _ and OLDPWD.
		for file in caller host; do
			grep -zvE '^(SHLVL|_|OLDPWD)=' "${STUB_LOG}/${file}.env" | sort -z > "${STUB_LOG}/${file}.sorted"
		done
		cmp "${STUB_LOG}/caller.sorted" "${STUB_LOG}/host.sorted"
	done
}

@test "a started session that reports no way to join it fails the start" {
	STUB_SESSION='{"status": "ready"}' run_start Linux X64

	[ "${status}" -eq 1 ]
	[[ "${stderr}" == *sshCommand* ]]
}

@test "a download whose checksum differs from the pinned one is refused, and Upterm never runs" {
	PATH="${bin}:${PATH}" RUNNER_OS=Linux RUNNER_ARCH=X64 GITHUB_WORKSPACE="${BATS_TEST_TMPDIR}" \
		run --separate-stderr "${SCRIPT}" start "${work}" "${KEY}"

	[ "${status}" -ne 0 ]
	[[ "${output}${stderr}" == *"upterm_linux_amd64.tar.gz: FAILED"* ]]
	[ ! -e "${work}/upterm" ]
	[ ! -e "${STUB_LOG}/host.args" ]
}

@test "a runner without a pinned Upterm release, or a missing folder or key, is refused before any download" {
	run_start macOS ARM64
	[ "${status}" -eq 1 ]
	[[ "${stderr}" == *macOS*ARM64* ]]

	PATH="${bin}:${PATH}" RUNNER_OS=Linux RUNNER_ARCH=X64 GITHUB_WORKSPACE="${BATS_TEST_TMPDIR}" \
		run --separate-stderr "${SCRIPT}" start "${work}/absent" "${KEY}"
	[ "${status}" -eq 1 ]
	[[ "${stderr}" == *"${work}/absent"* ]]

	PATH="${bin}:${PATH}" RUNNER_OS=Linux RUNNER_ARCH=X64 GITHUB_WORKSPACE="${BATS_TEST_TMPDIR}" \
		run --separate-stderr "${SCRIPT}" start "${work}" ""
	[ "${status}" -eq 2 ]

	[ ! -e "${STUB_LOG}/curl.args" ]
}

@test "once a guest has joined, the shared shell ends after the idle limit at its prompt" {
	# The startup file pauses between its questions about a guest; this stub ends each pause at once.
	write_stub sleep <<'END'
END
	shell_path="${bin}:${PATH}" run_shared_shell 1

	[ "${status}" -eq 0 ]
	[[ "${output}" == *"auto-logout"* ]]
	# The first prompt waited until the third answer said that a guest had joined.
	[ "$(wc -l < "${STUB_LOG}/current.calls")" -eq 3 ]
}

@test "the idle limit does not end a running command, cannot be changed, and does not pass to child shells" {
	# A guest has joined already: the stub's third and later answers say so.
	printf '%s\n' earlier earlier > "${STUB_LOG}/current.calls"
	run_shared_shell 1 'sleep 2; echo "long command $((40 + 2))"' 'TMOUT=0; echo "limit $((TMOUT))"' \
		'bash -c '\''echo "child limit [${TMOUT-unset}]"'\'''

	[ "${status}" -eq 0 ]
	[[ "${output}" == *"long command 42"* ]]
	[[ "${output}" == *"TMOUT: readonly variable"* ]]
	[[ "${output}" == *"child limit [unset]"* ]]
	[[ "${output}" == *"auto-logout"* ]]
}

@test "waiting for the session reports the status that the shared shell ended with" {
	cp "${BATS_TEST_TMPDIR}/release/upterm" "${work}/upterm"

	STUB_UPTERM_STATUS=3 RUNNER_OS=Linux run "${SCRIPT}" wait "${work}"

	[ "${status}" -eq 3 ]
	[ "$(cat "${STUB_LOG}/upterm.calls")" = "session wait ci-debug" ]
}

@test "closing stops a session that was started, and does nothing when none was" {
	cp "${BATS_TEST_TMPDIR}/release/upterm" "${work}/upterm"

	RUNNER_OS=Linux run "${SCRIPT}" stop "${work}"
	[ "${status}" -eq 0 ]
	[ ! -e "${STUB_LOG}/upterm.calls" ]

	echo '{}' > "${work}/session.json"
	RUNNER_OS=Linux run "${SCRIPT}" stop "${work}"
	[ "${status}" -eq 0 ]
	[ "$(cat "${STUB_LOG}/upterm.calls")" = "session stop ci-debug" ]
}
