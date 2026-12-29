#!/usr/bin/env bats
# Tests how the Release workflow chooses the Build run whose packages it publishes, checks that run's artifacts, and
# verifies the downloaded archives against the release tag, the release commit and the release public key. The tests
# run the script's commands, as the Build and Release workflows run them, on sample run lists and on archives that they
# generate; they never reach GitHub.

bats_require_minimum_version 1.5.0

setup()
{
	SCRIPT="${BATS_TEST_DIRNAME}/../../../../../../.github/scripts/release-packages.sh"
	export RUNNER_TEMP="${BATS_TEST_TMPDIR}"
	REPOSITORY="example/cat"
	FULL_COMMIT="0123456789abcdef0123456789abcdef01234567"
	COMMIT="0123456789ab"
	TAG="v1.0"
	KEY="MCowBQYDK2VwAyEAdGVzdC1yZWxlYXNlLWtleQ=="
	RUNS="${BATS_TEST_TMPDIR}/runs.json"
	ARTIFACTS="${BATS_TEST_TMPDIR}/artifacts.json"
	NATIVE="${BATS_TEST_TMPDIR}/native"
	# The platforms that a release publishes while the Build skips the macOS platforms; restoring them means adding
	# macos-x64 and macos-arm64 here and to the script's own list, and changing the tests that name macOS
	ENABLED_PLATFORMS=(linux-x64 linux-arm64 windows-x64 windows-arm64)
}

# Prints the SHA-256 digest of a file, with the tool that the machine has.
# Arguments: the file.
# Output: the digest in lower-case hexadecimal.
digest()
{
	if command -v sha256sum > /dev/null; then
		sha256sum "$1" | cut -d ' ' -f 1
	else
		shasum -a 256 "$1" | cut -d ' ' -f 1
	fi
}

# Prints one workflow run as the GitHub API lists it.
# Arguments: the run's id, its event, its status, its conclusion (empty while it runs), its head commit, the
#   repository that holds it and, optionally, the branch that was pushed, which is main by default.
# Output: one JSON object.
build_run()
{
	jq -n --argjson id "$1" --arg event "$2" --arg status "$3" --arg conclusion "$4" --arg sha "$5" \
		--arg repository "$6" --arg branch "${7:-main}" \
		'{id: $id, event: $event, status: $status, conclusion: (if $conclusion == "" then null else $conclusion end),
			head_sha: $sha, head_branch: $branch, head_repository: {full_name: $repository},
			repository: {full_name: $repository}}'
}

# Writes the objects that it reads from standard input as the API's list of a workflow's runs.
# Arguments: the file to write.
runs_to()
{
	jq -s '{total_count: length, workflow_runs: .}' > "$1"
}

# Writes the API's list of a run's artifacts.
# Arguments: the file to write, then one "name" or "name:expired" for each artifact.
artifacts_to()
{
	local file="$1"
	local entry
	shift
	for entry in "$@"; do
		jq -n --arg name "${entry%%:*}" --argjson expired "$([[ "${entry}" == *:expired ]] && echo true || echo false)" \
			'{name: $name, expired: $expired}'
	done | jq -s '{total_count: length, artifacts: .}' > "${file}"
}

# Creates one plugin archive the way the release build lays it out.
# Arguments: the folder to create it in, the harness, the platform, the version file's text, and the base64 release key
#   that its default policy lists (empty for none).
make_archive()
{
	local directory="$1" harness="$2" platform="$3" stamp="$4" key="$5"
	local top="cat-${harness}-${platform}-${TAG}"
	local staging="${BATS_TEST_TMPDIR}/staging-${harness}-${platform}"
	rm -rf -- "${staging}"
	mkdir -p "${staging}/${top}/bin/conf/installer" "${directory}"
	printf '%s\n' "${stamp}" > "${staging}/${top}/bin/VERSION"
	if [[ -n "${key}" ]]; then
		jq -n --arg key "${key}" '{format: 1, keys: [{id: "cat-release", ed25519_x509_base64: $key}]}'
	else
		jq -n '{format: 1, keys: []}'
	fi > "${staging}/${top}/bin/conf/installer/default-policy.json"
	tar -czf "${directory}/${top}.tar.gz" -C "${staging}" "${top}"
}

# Writes a platform's checksum list and release assets fragment from the archives in its artifact folder.
# Arguments: the platform and the commit that the fragment names.
refresh_platform()
{
	local platform="$1" commit="$2"
	local directory="${NATIVE}/cat-${platform}"
	local harness
	local archive
	: > "${directory}/SHA256SUMS.txt"
	for harness in claude codex; do
		archive="cat-${harness}-${platform}-${TAG}.tar.gz"
		printf '%s  %s\n' "$(digest "${directory}/${archive}")" "${archive}" >> "${directory}/SHA256SUMS.txt"
		jq -n --arg name "${archive}" --arg harness "${harness}" --arg platform "${platform}" \
			--arg sha "$(digest "${directory}/${archive}")" --arg top "cat-${harness}-${platform}-${TAG}" \
			'{name: $name, kind: "plugin", harness: $harness, platform: $platform, size: 1, sha256: $sha,
				top_directory: $top}'
	done | jq -s --arg commit "${commit}" '{build: $commit, assets: .}' > "${directory}/cat-release-assets-${platform}.json"
}

# Creates the artifacts of every enabled platform, as their Build jobs upload them.
make_native()
{
	local platform
	for platform in "${ENABLED_PLATFORMS[@]}"; do
		make_archive "${NATIVE}/cat-${platform}" claude "${platform}" "1.0+b${COMMIT}" "${KEY}"
		make_archive "${NATIVE}/cat-${platform}" codex "${platform}" "1.0+b${COMMIT}" "${KEY}"
		refresh_platform "${platform}" "${COMMIT}"
	done
}

# Requirement: R-I20
@test "the newest successful push run of the release commit is the one that Release uses" {
	{
		build_run 100 push completed success "${FULL_COMMIT}" "${REPOSITORY}"
		build_run 300 push completed success "${FULL_COMMIT}" "${REPOSITORY}"
		build_run 200 push completed success "${FULL_COMMIT}" "${REPOSITORY}"
	} | runs_to "${RUNS}"
	run --separate-stderr "${SCRIPT}" select-run "${FULL_COMMIT}" "${REPOSITORY}" "${RUNS}"
	[ "${status}" -eq 0 ]
	[ "${output}" = "300" ]
}

# A debug run succeeds without building or uploading anything. The workflow's startsWith ignores case, so a Debug/
# branch holds a session too.
@test "a newer passing debug run of the release commit is not used" {
	{
		build_run 100 push completed success "${FULL_COMMIT}" "${REPOSITORY}"
		build_run 200 push completed success "${FULL_COMMIT}" "${REPOSITORY}" debug/windows
		build_run 300 push completed success "${FULL_COMMIT}" "${REPOSITORY}" Debug/windows
	} | runs_to "${RUNS}"
	run --separate-stderr "${SCRIPT}" select-run "${FULL_COMMIT}" "${REPOSITORY}" "${RUNS}"
	[ "${status}" -eq 0 ]
	[ "${output}" = "100" ]
}

# Requirement: R-I20
@test "a passing run on a pull request is never used, even for the release commit" {
	build_run 100 pull_request completed success "${FULL_COMMIT}" "${REPOSITORY}" | runs_to "${RUNS}"
	run "${SCRIPT}" select-run "${FULL_COMMIT}" "${REPOSITORY}" "${RUNS}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"No successful Build run on a push"* ]]
	[[ "${output}" == *"run 100 (pull_request, completed, success)"* ]]
}

# Requirement: R-I20
@test "with no successful push run, the refusal lists the commit's failed and running runs" {
	{
		build_run 100 push completed failure "${FULL_COMMIT}" "${REPOSITORY}"
		build_run 200 push in_progress "" "${FULL_COMMIT}" "${REPOSITORY}"
	} | runs_to "${RUNS}"
	run "${SCRIPT}" select-run "${FULL_COMMIT}" "${REPOSITORY}" "${RUNS}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"run 100 (push, completed, failure)"* ]]
	[[ "${output}" == *"run 200 (push, in_progress, none)"* ]]
	[[ "${output}" == *"run Release again"* ]]
}

# Requirement: R-I20
@test "a passing run of another commit or of another repository is not used" {
	{
		build_run 100 push completed success "fedcba9876543210fedcba9876543210fedcba98" "${REPOSITORY}"
		build_run 200 push completed success "${FULL_COMMIT}" "someone/cat"
	} | runs_to "${RUNS}"
	run "${SCRIPT}" select-run "${FULL_COMMIT}" "${REPOSITORY}" "${RUNS}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"No successful Build run on a push"* ]]
	[[ "${output}" != *"run 100"* ]]
}

# Requirement: R-I20
@test "a commit that no Build ran for is refused with the next step" {
	runs_to "${RUNS}" < /dev/null
	run "${SCRIPT}" select-run "${FULL_COMMIT}" "${REPOSITORY}" "${RUNS}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"${FULL_COMMIT}"* ]]
	[[ "${output}" == *"No Build run was started for it"* ]]
	[[ "${output}" == *"does not rebuild"* ]]
}

# Requirement: R-I20
@test "test reports of a failed attempt are not counted among the platform artifacts" {
	artifacts_to "${ARTIFACTS}" cat-linux-x64 cat-linux-arm64 cat-windows-x64 cat-windows-arm64 test-reports-windows-x64
	run "${SCRIPT}" check-artifacts 7 "${ARTIFACTS}"
	[ "${status}" -eq 0 ]
}

# Requirement: R-I189
@test "a Build run without any macOS artifact is accepted while the macOS builds are disabled" {
	artifacts_to "${ARTIFACTS}" cat-linux-x64 cat-linux-arm64 cat-windows-x64 cat-windows-arm64
	run "${SCRIPT}" check-artifacts 7 "${ARTIFACTS}"
	[ "${status}" -eq 0 ]
	[[ "${output}" != *"macos"* ]]
}

# Requirement: R-I189
@test "a macOS artifact is refused as a platform that this release does not publish" {
	artifacts_to "${ARTIFACTS}" cat-linux-x64 cat-linux-arm64 cat-windows-x64 cat-windows-arm64 cat-macos-arm64
	run "${SCRIPT}" check-artifacts 7 "${ARTIFACTS}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"The artifact cat-macos-arm64 is not a platform that CAT releases."* ]]
}

# Requirement: R-I20
@test "an expired platform artifact is refused with advice to re-run the Build" {
	artifacts_to "${ARTIFACTS}" cat-linux-x64 cat-linux-arm64 cat-windows-x64:expired cat-windows-arm64
	run "${SCRIPT}" check-artifacts 7 "${ARTIFACTS}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"The artifact cat-windows-x64 has expired."* ]]
	[[ "${output}" == *"Re-run Build run 7"* ]]
}

# Requirement: R-I20
@test "a platform whose Build job uploaded nothing is refused by name" {
	artifacts_to "${ARTIFACTS}" cat-linux-x64 cat-windows-x64
	run "${SCRIPT}" check-artifacts 7 "${ARTIFACTS}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"The artifact cat-linux-arm64 does not exist."* ]]
	[[ "${output}" == *"CAT_RELEASE_SIGNING_KEY"* ]]
}

# Requirement: R-I198
@test "a Build run without the native Windows ARM64 artifact is refused by name" {
	artifacts_to "${ARTIFACTS}" cat-linux-x64 cat-linux-arm64 cat-windows-x64
	run "${SCRIPT}" check-artifacts 7 "${ARTIFACTS}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"The artifact cat-windows-arm64 does not exist."* ]]
}

# Requirement: R-I20
@test "an artifact of a platform that CAT does not release is refused" {
	artifacts_to "${ARTIFACTS}" cat-linux-x64 cat-linux-arm64 cat-windows-x64 cat-windows-arm64 cat-freebsd-x64
	run "${SCRIPT}" check-artifacts 7 "${ARTIFACTS}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"cat-freebsd-x64"* ]]
}

# Requirement: R-I20
@test "the archives of a complete Build are accepted" {
	make_native
	run "${SCRIPT}" verify-packages "${NATIVE}" "${TAG}" "${COMMIT}" "${KEY}"
	[ "${status}" -eq 0 ]
}

# Requirement: R-I20
@test "an archive stamped with another commit is refused naming its platform and harness" {
	make_native
	make_archive "${NATIVE}/cat-windows-x64" codex windows-x64 "1.0+bfedcba987654" "${KEY}"
	refresh_platform windows-x64 "${COMMIT}"
	run "${SCRIPT}" verify-packages "${NATIVE}" "${TAG}" "${COMMIT}" "${KEY}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"cat-codex-windows-x64-v1.0.tar.gz"* ]]
	[[ "${output}" == *"1.0+bfedcba987654"* ]]
	[[ "${output}" == *"1.0+b${COMMIT}"* ]]
}

# Requirement: R-I20
@test "archives built for another version than the tag's are refused" {
	make_native
	run "${SCRIPT}" verify-packages "${NATIVE}" "v1.1" "${COMMIT}" "${KEY}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"cat-linux-x64"* ]]
	[[ "${output}" == *"v1.1"* ]]
}

# Requirement: R-I20
@test "a tag that is not a version is refused before any archive is read" {
	run "${SCRIPT}" verify-packages "${NATIVE}" "release-1" "${COMMIT}" "${KEY}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"release-1"* ]]
}

# Requirement: R-I20
@test "an archive that changed after its checksum was written is refused" {
	make_native
	make_archive "${NATIVE}/cat-linux-arm64" claude linux-arm64 "1.0+b${COMMIT}" "${KEY}"
	printf 'tampered' >> "${NATIVE}/cat-linux-arm64/cat-claude-linux-arm64-v1.0.tar.gz"
	run "${SCRIPT}" verify-packages "${NATIVE}" "${TAG}" "${COMMIT}" "${KEY}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"cat-claude-linux-arm64-v1.0.tar.gz"* ]]
	[[ "${output}" == *"SHA256SUMS.txt"* ]]
}

# Requirement: R-I20
@test "a platform that the Build did not upload is refused" {
	make_native
	rm -rf -- "${NATIVE}/cat-windows-x64"
	run "${SCRIPT}" verify-packages "${NATIVE}" "${TAG}" "${COMMIT}" "${KEY}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"cat-windows-x64"* ]]
}

# Requirement: R-I198
@test "the native Windows ARM64 packages are verified and a missing one is refused" {
	make_native
	run "${SCRIPT}" verify-packages "${NATIVE}" "${TAG}" "${COMMIT}" "${KEY}"
	[ "${status}" -eq 0 ]
	[ -f "${NATIVE}/cat-windows-arm64/cat-claude-windows-arm64-v1.0.tar.gz" ]

	rm -- "${NATIVE}/cat-windows-arm64/cat-codex-windows-arm64-v1.0.tar.gz"
	run "${SCRIPT}" verify-packages "${NATIVE}" "${TAG}" "${COMMIT}" "${KEY}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"cat-windows-arm64"* ]]
}

# Requirement: R-I20
@test "an artifact with a file besides its four is refused" {
	make_native
	printf 'extra' > "${NATIVE}/cat-linux-x64/notes.txt"
	run "${SCRIPT}" verify-packages "${NATIVE}" "${TAG}" "${COMMIT}" "${KEY}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"cat-linux-x64"* ]]
	[[ "${output}" == *"notes.txt"* ]]
}

# Requirement: R-I20
@test "a fragment that names another commit is refused" {
	make_native
	refresh_platform linux-arm64 "fedcba987654"
	run "${SCRIPT}" verify-packages "${NATIVE}" "${TAG}" "${COMMIT}" "${KEY}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"cat-release-assets-linux-arm64.json"* ]]
	[[ "${output}" == *"fedcba987654"* ]]
}

# Requirement: R-I20
@test "a fragment whose digest differs from its archive is refused" {
	make_native
	jq '.assets[0].sha256 = ("0" * 64)' "${NATIVE}/cat-linux-x64/cat-release-assets-linux-x64.json" \
		> "${NATIVE}/fragment.json"
	mv -- "${NATIVE}/fragment.json" "${NATIVE}/cat-linux-x64/cat-release-assets-linux-x64.json"
	run "${SCRIPT}" verify-packages "${NATIVE}" "${TAG}" "${COMMIT}" "${KEY}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"cat-release-assets-linux-x64.json"* ]]
}

# Requirement: R-I20
@test "an artifact that lacks one of its four files is refused" {
	make_native
	rm -- "${NATIVE}/cat-windows-x64/cat-codex-windows-x64-v1.0.tar.gz"
	run "${SCRIPT}" verify-packages "${NATIVE}" "${TAG}" "${COMMIT}" "${KEY}"
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"cat-windows-x64"* ]]
	[[ "${output}" == *"but it holds:"* ]]
	# The archive's name appears once, in the list of the files that the artifact must hold, and not in the list of
	# the files that it holds
	[ "$(grep -c 'cat-codex-windows-x64-v1.0.tar.gz' <<< "${output}")" -eq 1 ]
}

# Requirement: R-I20
@test "an archive whose default policy does not list exactly the release key is refused, naming the archive" {
	local other_key="MCowBQYDK2VwAyEAb3RoZXIta2V5LW90aGVyLWtleQ==" policy_case key expected staging top
	for policy_case in no-key another-key-than-the-secrets release-key-and-another-key; do
		rm -rf -- "${NATIVE}"
		make_native
		key="${KEY}"
		case "${policy_case}" in
			no-key)
				make_archive "${NATIVE}/cat-windows-x64" claude windows-x64 "1.0+b${COMMIT}" ""
				refresh_platform windows-x64 "${COMMIT}"
				expected="cat-claude-windows-x64-v1.0.tar.gz"
				;;
			another-key-than-the-secrets)
				key="${other_key}"
				expected="cat-claude-linux-x64-v1.0.tar.gz"
				;;
			release-key-and-another-key)
				staging="${BATS_TEST_TMPDIR}/extra-key"
				top="cat-claude-linux-x64-${TAG}"
				mkdir -p "${staging}"
				tar -xzf "${NATIVE}/cat-linux-x64/${top}.tar.gz" -C "${staging}"
				jq -n --arg key "${KEY}" --arg other "${other_key}" '{format: 1, keys: [{id: "cat-release",
					ed25519_x509_base64: $key}, {id: "other", ed25519_x509_base64: $other}]}' \
					> "${staging}/${top}/bin/conf/installer/default-policy.json"
				tar -czf "${NATIVE}/cat-linux-x64/${top}.tar.gz" -C "${staging}" "${top}"
				refresh_platform linux-x64 "${COMMIT}"
				expected="${top}.tar.gz"
				;;
		esac

		run "${SCRIPT}" verify-packages "${NATIVE}" "${TAG}" "${COMMIT}" "${key}"

		[ "${status}" -eq 1 ]
		[[ "${output}" == *"${expected}"* ]]
		[[ "${output}" == *"release public key"* ]]
	done
}

# Requirement: R-I20
@test "the public key derived from a signing key is one line of base64" {
	local private_key="${BATS_TEST_TMPDIR}/private.pem"
	openssl genpkey -algorithm ed25519 -out "${private_key}"
	CAT_RELEASE_SIGNING_KEY="$(cat "${private_key}")" run --separate-stderr "${SCRIPT}" public-key
	[ "${status}" -eq 0 ]
	[ "${#lines[@]}" -eq 1 ]
	[[ "${output}" =~ ^[A-Za-z0-9+/]+=*$ ]]
}

# Requirement: R-I20
@test "an empty signing key is refused" {
	CAT_RELEASE_SIGNING_KEY="" run "${SCRIPT}" public-key
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"CAT_RELEASE_SIGNING_KEY is empty or unavailable"* ]]
}

# Requirement: R-I20
@test "text that is not a private key is refused" {
	CAT_RELEASE_SIGNING_KEY="not a key" run "${SCRIPT}" public-key
	[ "${status}" -eq 1 ]
	[[ "${output}" == *"holds no private key that openssl can read"* ]]
}

# Requirement: R-I189, R-I198
@test "the script reports how many archives, fragments and release files its platform list makes" {
	run --separate-stderr "${SCRIPT}" count archives
	[ "${status}" -eq 0 ]
	[ "${output}" = "$((${#ENABLED_PLATFORMS[@]} * 2))" ]

	run --separate-stderr "${SCRIPT}" count fragments
	[ "${status}" -eq 0 ]
	[ "${output}" = "${#ENABLED_PLATFORMS[@]}" ]

	# The archives, SHA256SUMS.txt, the manifest, its signature, and the .sh and .ps1 entry script of each harness
	run --separate-stderr "${SCRIPT}" count release-files
	[ "${status}" -eq 0 ]
	[ "${output}" = "$((${#ENABLED_PLATFORMS[@]} * 2 + 3 + 4))" ]
}

# Requirement: R-I189
@test "a count of something that the release does not hold is refused with the usage" {
	run "${SCRIPT}" count tarballs
	[ "${status}" -eq 2 ]
	[[ "${output}" == *"Usage:"* ]]
}
