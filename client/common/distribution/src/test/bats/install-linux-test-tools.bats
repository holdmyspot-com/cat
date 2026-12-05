#!/usr/bin/env bats
# Tests the workflows' Linux test-tool installer as a workflow runs it: it installs the test tools from the runner's
# Ubuntu sources, and when Canonical's servers are unreachable it installs them from the architecture's mirrors in
# order, with package signatures still verified. A fake apt-get stands in for apt and the network; the tests never run
# apt or reach the network.

bats_require_minimum_version 1.5.0

setup()
{
	SCRIPT="${BATS_TEST_DIRNAME}/../../../../../../.github/scripts/install-linux-test-tools.sh"
	export TMPDIR="${BATS_TEST_TMPDIR}"
	export APT_SOURCES_LIST="${BATS_TEST_TMPDIR}/sources.list"
	export APT_SOURCES_DIRECTORY="${BATS_TEST_TMPDIR}/sources.list.d"
	export APT_LOG="${BATS_TEST_TMPDIR}/apt.log"
	export APT_SOURCES_USED="${BATS_TEST_TMPDIR}/sources-used"
	mkdir "${APT_SOURCES_DIRECTORY}"
	FAKE_BIN="${BATS_TEST_TMPDIR}/bin"
	mkdir "${FAKE_BIN}"
	create_fake_apt
	cat > "${APT_SOURCES_DIRECTORY}/ubuntu.sources" <<'SOURCES'
Types: deb
URIs: http://azure.archive.ubuntu.com/ubuntu/
Suites: resolute resolute-updates
Components: main universe
Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg

Types: deb
URIs: http://security.ubuntu.com/ubuntu/
Suites: resolute-security
Components: main universe
Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg
SOURCES
}

# Creates the fake apt-get, and a sudo that runs its command, in the folder that the installer finds first on PATH.
# An update fails when any apt source file names a host that UNREACHABLE lists; otherwise it saves the source files'
# contents in the file that APT_SOURCES_USED names. Each call is recorded in the file that APT_LOG names.
#
# Environment:
#   FAKE_BIN - the folder that receives the fake programs
create_fake_apt()
{
	cat > "${FAKE_BIN}/apt-get" <<'SCRIPT'
#!/usr/bin/env bash
printf 'apt-get %s\n' "$*" >> "${APT_LOG}"
case " $* " in
	*" update "*) ;;
	*) exit 0 ;;
esac
files=("${APT_SOURCES_LIST}" "${APT_SOURCES_DIRECTORY}"/*)
for host in ${UNREACHABLE:-}; do
	if grep -qsF -- "${host}" "${files[@]}"; then
		exit 100
	fi
done
cat -- "${files[@]}" 2>/dev/null > "${APT_SOURCES_USED}"
exit 0
SCRIPT
	printf '%s\n' '#!/usr/bin/env bash' 'exec "$@"' > "${FAKE_BIN}/sudo"
	chmod +x "${FAKE_BIN}/apt-get" "${FAKE_BIN}/sudo"
}

# Runs the installer as a workflow step does, with the fake apt-get first on PATH.
#
# Arguments:
#   $1 - the Debian architecture of the machine, such as amd64 or arm64
# Environment:
#   UNREACHABLE - the hosts, separated by spaces, whose sources the fake apt-get cannot fetch
# Output: none; Bats' run sets status, output and lines from the installer's exit status and standard error
run_installer()
{
	run --separate-stderr env PATH="${FAKE_BIN}:${PATH}" ARCHITECTURE="$1" bash "${SCRIPT}" < /dev/null
}

@test "the test tools install from the runner's Ubuntu sources when Canonical's servers are reachable" {
	cp "${APT_SOURCES_DIRECTORY}/ubuntu.sources" "${BATS_TEST_TMPDIR}/original.sources"

	run_installer amd64

	[ "${status}" -eq 0 ]
	[[ "${stderr}" != *"mirror"* ]]
	grep -qx 'apt-get install --yes -o Acquire::Retries=0 bats bubblewrap jq parallel shellcheck' "${APT_LOG}"
	cmp "${APT_SOURCES_USED}" "${BATS_TEST_TMPDIR}/original.sources"
}

@test "an x64 machine that cannot reach Canonical installs the test tools from kernel.org with signatures verified" {
	export UNREACHABLE=ubuntu.com

	run_installer amd64

	[ "${status}" -eq 0 ]
	[[ "${stderr}" == *"Using Ubuntu mirror https://mirrors.edge.kernel.org/ubuntu "* ]]
	[ "$(tail -n 1 "${APT_LOG}")" = "apt-get install --yes -o Acquire::Retries=3 bats bubblewrap jq parallel shellcheck" ]
	[ "$(grep -c '^URIs: https://mirrors.edge.kernel.org/ubuntu/$' "${APT_SOURCES_USED}")" -eq 2 ]
	run ! grep -q 'ubuntu\.com' "${APT_SOURCES_USED}"
	[ "$(grep -c '^Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg$' "${APT_SOURCES_USED}")" -eq 2 ]
	run ! grep -Eq 'trusted|allow-insecure' "${APT_SOURCES_USED}"
}

@test "an x64 machine that reaches neither Canonical nor kernel.org tries no other mirror and fails" {
	export UNREACHABLE="ubuntu.com kernel.org"

	run_installer amd64

	[ "${status}" -ne 0 ]
	[ "$(grep -c 'Using Ubuntu mirror' <<<"${stderr}")" -eq 1 ]
	# The installer ran apt-get, so that the absence of an install is not an absent log
	[ -s "${APT_LOG}" ]
	run ! grep -q 'apt-get install' "${APT_LOG}"
}

# The legacy list holds the ports tree, which arm64 machines use, and a source with apt options in brackets
@test "an arm64 machine that cannot reach Canonical or the Berkeley mirror installs the test tools from MIT's mirror" {
	export UNREACHABLE="ubuntu.com berkeley.edu"
	printf '%s\n' 'deb http://ports.ubuntu.com/ubuntu-ports resolute main' \
		'deb [arch=arm64] http://security.ubuntu.com/ubuntu resolute-security main' > "${APT_SOURCES_LIST}"

	run_installer arm64

	[ "${status}" -eq 0 ]
	berkeley="Using Ubuntu mirror https://mirrors.ocf.berkeley.edu/ubuntu-ports "
	mit="Using Ubuntu mirror https://mirrors.mit.edu/ubuntu-ports "
	[[ "${stderr}" == *"${berkeley}"*"${mit}"* ]]
	grep -qx 'deb https://mirrors.mit.edu/ubuntu-ports/ resolute main' "${APT_SOURCES_USED}"
	grep -qx 'deb \[arch=arm64\] https://mirrors.mit.edu/ubuntu-ports/ resolute-security main' "${APT_SOURCES_USED}"
	[ "$(grep -c '^URIs: https://mirrors.mit.edu/ubuntu-ports/$' "${APT_SOURCES_USED}")" -eq 2 ]
	run ! grep -Eq 'ubuntu\.com|berkeley' "${APT_SOURCES_USED}"
}

# Runner images name their archives through a mirror list, a file that lists Canonical's hosts
@test "a source that names Canonical's hosts through a mirror list is pointed at the mirror" {
	export UNREACHABLE=mirror+file
	printf '%s\n' 'Types: deb' 'URIs: mirror+file:/etc/apt/apt-mirrors.txt' 'Suites: resolute' 'Components: main' \
		'Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg' > "${APT_SOURCES_DIRECTORY}/ubuntu.sources"

	run_installer amd64

	[ "${status}" -eq 0 ]
	grep -qx 'URIs: https://mirrors.edge.kernel.org/ubuntu/' "${APT_SOURCES_USED}"
	run ! grep -q 'mirror+file' "${APT_SOURCES_USED}"
	grep -qx 'Signed-By: /usr/share/keyrings/ubuntu-archive-keyring.gpg' "${APT_SOURCES_USED}"
}
