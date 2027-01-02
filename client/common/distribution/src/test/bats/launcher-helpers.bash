# Helpers for the Bats files that test the launchers that the build writes into each plugin's bin folder. The build
# fills in launcher templates, which are text files in the distribution module's resources, and these helpers fill in the
# same templates, so that a test runs the launcher as generated without a build, against a stub in place of the Java
# runtime that the launcher starts.

# The folder of the launcher templates
LAUNCHER_TEMPLATES="${BATS_TEST_DIRNAME}/../../main/resources/com/holdmyspot/cat/distribution/bundle"
# The file that holds the values that the launcher templates share, which the build reads too
LAUNCHER_VALUES="${LAUNCHER_TEMPLATES}/launcher-values.txt"

# Writes a value that the launcher templates share.
#
# Arguments:
#   $1 - The value's name, as it appears in the file of shared values.
#
# Output:
#   Writes the value.
#
# Exit status:
#   Returns 1, naming the value, when the file gives it no value.
launcher_value()
{
	local value
	value="$(sed -n "s/^$1=//p" "${LAUNCHER_VALUES}")"
	if [ -z "${value}" ]; then
		printf 'The file of shared launcher values has no value named %s\n' "$1" >&2
		return 1
	fi
	printf '%s' "${value}"
}

# Writes a launcher template with each of its tokens replaced by its value.
#
# Arguments:
#   $1 - The template's file name.
#   $2... - NAME=VALUE, the value of the token @NAME@.
#
# Output:
#   Writes the filled-in template.
#
# Exit status:
#   Returns 1 when the template cannot be read, and 1, naming the token, when a token of the template is left
#   without a value.
fill_launcher_template()
{
	local text assignment
	# The marker keeps the substitution that reads the text from removing its last line ending
	text="$(cat -- "${LAUNCHER_TEMPLATES}/$1" && printf x)" || return 1
	text="${text%x}"
	shift
	for assignment in "$@"; do
		# The assignment is not in double quotes, because bash 3.2, which macOS ships, leaves the quotes around the
		# replacement in the text when the whole substitution is in double quotes
		text=${text//"@${assignment%%=*}@"/"${assignment#*=}"}
	done
	if printf '%s' "${text}" | grep -Eq '@[A-Z_]+@'; then
		printf 'The launcher template has the token %s without a value\n' \
			"$(printf '%s' "${text}" | grep -Eo '@[A-Z_]+@' | head -n 1)" >&2
		return 1
	fi
	printf '%s' "${text}"
}

# Writes the lines of a program's launcher that start Java with the plugin's argument file.
#
# Arguments:
#   $1 - The fragment's file name.
#   $2 - The program that the launcher starts, a module and its main class as module/class.
#   $3... - NAME=VALUE, the value of a token that only this fragment has.
#
# Output:
#   Writes the filled-in lines.
#
# Exit status:
#   Returns 1 when the fragment has a token without a value.
fill_argument_file_fragment()
{
	local fragment="$1" program="$2" argument_file header
	shift 2
	argument_file="$(launcher_value ARGUMENT_FILE)" || return 1
	header="$(launcher_value ARGUMENT_FILE_HEADER)" || return 1
	fill_launcher_template "${fragment}" "ARGUMENT_FILE=${argument_file}" "ARGUMENT_FILE_HEADER=${header}" \
		"MAIN_MODULE=-m ${program} " "$@"
}

# Writes the POSIX launcher that the build writes for a program of a plugin on Linux or macOS: the launcher that starts
# a program of the plugin, or the java wrapper that starts Java itself with the plugin's modules.
#
# Arguments:
#   $1 - The launcher to write.
#   $2 - The program that the launcher starts, a module and its main class as module/class; the java wrapper when
#     absent or empty.
#   $3 - The plugin's platform, linux or macos, whose lines pass Java TMPDIR; linux when absent.
#
# Side effects:
#   Writes the executable launcher.
#
# Exit status:
#   Returns 1 when the template has a token without a value, and writes no launcher.
write_plugin_launcher()
{
	local program="${2:-}" platform="${3:-linux}" arguments="" cache_log="" argument_file_start=""
	local log_options vm_options status cache modules runtime tmpdir text
	if [ -n "${program}" ]; then
		arguments="--add-modules org.slf4j.nop -m ${program} "
		argument_file_start="$(fill_argument_file_fragment launcher-argument-file.sh.fragment "${program}" \
			'JAVA_BIN=$cat_launcher_bin')" || return 1
	else
		program="java with the plugin's modules"
		cache_log="$(launcher_value CACHE_LOG_OPTION)" || return 1
		cache_log+=" "
	fi
	log_options="$(launcher_value LOG_OPTIONS)" || return 1
	vm_options="$(launcher_value VM_OPTIONS)" || return 1
	status="$(launcher_value STATUS)" || return 1
	cache="$(launcher_value CACHE)" || return 1
	modules="$(launcher_value MODULES)" || return 1
	runtime="$(launcher_value RUNTIME)" || return 1
	tmpdir="$(cat -- "${LAUNCHER_TEMPLATES}/launcher-tmpdir-${platform}.sh.fragment")" || return 1
	# The marker keeps the substitution from removing the launcher's last line ending
	text="$(fill_launcher_template launcher.sh.template "PROGRAM=${program}" JAVA=java "STATUS=${status}" \
		"LOG_OPTIONS=${log_options}" "CACHE_LOG=${cache_log}" "VM_OPTIONS=${vm_options}" "ARGUMENTS=${arguments}" \
		"CACHE=${cache}" "MODULES=${modules}" "TMPDIR=${tmpdir}" "RUNTIME=${runtime}" \
		"ARGUMENT_FILE_START=${argument_file_start}" && printf x)" || return 1
	printf '%s' "${text%x}" > "$1"
	chmod +x "$1"
}

# Writes the batch launcher that the build writes for a program of a plugin on Windows, with the line endings that
# cmd.exe requires.
#
# Arguments:
#   $1 - The launcher to write.
#   $2 - The program that the launcher starts, a module and its main class as module/class; the java wrapper when
#     absent.
#
# Side effects:
#   Writes the launcher.
#
# Exit status:
#   Returns 1 when the template has a token without a value, and writes no launcher.
write_batch_launcher()
{
	local program="${2:-}" arguments="" cache_log="" log_options vm_options status cache modules runtime text
	local argument_file_start=""
	if [ -n "${program}" ]; then
		arguments="--add-modules org.slf4j.nop -m ${program} "
		argument_file_start="$(fill_argument_file_fragment launcher-argument-file.cmd.fragment "${program}")" || return 1
	else
		program="java with the plugin's modules"
		cache_log="$(launcher_value CACHE_LOG_OPTION)" || return 1
		cache_log+=" "
	fi
	log_options="$(launcher_value LOG_OPTIONS)" || return 1
	vm_options="$(launcher_value VM_OPTIONS)" || return 1
	status="$(launcher_value STATUS)" || return 1
	cache="$(launcher_value CACHE)" || return 1
	modules="$(launcher_value MODULES)" || return 1
	runtime="$(launcher_value RUNTIME)" || return 1
	text="$(fill_launcher_template launcher.cmd.template "PROGRAM=${program}" "LOG_OPTIONS=${log_options}" \
		"CACHE_LOG=${cache_log}" "VM_OPTIONS=${vm_options}" "ARGUMENTS=${arguments}" "STATUS=${status}" \
		"CACHE=${cache//\//\\}" "MODULES=${modules//\//\\}" "RUNTIME=${runtime//\//\\}" \
		"ARGUMENT_FILE_START=${argument_file_start}" && printf x)" || return 1
	text="${text%x}"
	printf '%s' "${text//$'\n'/$'\r\n'}" > "$1"
}

# Writes the POSIX launcher of a plugin's installer that the build writes for a plugin on Linux or macOS.
#
# Arguments:
#   $1 - The launcher to write.
#   $2 - The plugin's platform, linux or macos, whose lines pass Java TMPDIR; linux when absent.
#
# Side effects:
#   Writes the executable launcher.
#
# Exit status:
#   Returns 1 when the template has a token without a value, and writes no launcher.
write_installer_launcher()
{
	local platform="${2:-linux}" runtime modules tmpdir text
	runtime="$(launcher_value RUNTIME)" || return 1
	modules="$(launcher_value MODULES)" || return 1
	tmpdir="$(cat -- "${LAUNCHER_TEMPLATES}/installer-tmpdir-${platform}.sh.fragment")" || return 1
	text="$(fill_launcher_template installer.sh.template "RUNTIME=${runtime}" "MODULES=${modules}" \
		"TMPDIR=${tmpdir}" && printf x)" || return 1
	printf '%s' "${text%x}" > "$1"
	chmod +x "$1"
}

# Writes the PowerShell launcher of a plugin's installer that the build writes for a plugin on Windows.
#
# Arguments:
#   $1 - The launcher to write.
#
# Side effects:
#   Writes the launcher.
#
# Exit status:
#   Returns 1 when the template has a token without a value, and writes no launcher.
write_powershell_installer_launcher()
{
	local runtime modules text
	runtime="$(launcher_value RUNTIME)" || return 1
	modules="$(launcher_value MODULES)" || return 1
	text="$(fill_launcher_template installer.ps1.template "RUNTIME=${runtime}" "MODULES=${modules//\//\\}" &&
		printf x)" || return 1
	printf '%s' "${text%x}" > "$1"
}

# Writes a stub in place of getconf that reports the per-user temporary folder of macOS.
#
# Arguments:
#   $1 - The folder that receives the stub.
#   $2 - The folder that the stub reports, or empty for a getconf that fails.
#
# Side effects:
#   Writes the executable stub, which appends its arguments to the file runs beside it each time it runs.
write_stub_getconf()
{
	mkdir -p "$1"
	printf '%s' "$2" > "$1/reported-folder"
	cat > "$1/getconf" <<'SCRIPT'
#!/bin/sh
printf '%s\n' "$*" >> "${0%/*}/runs"
folder=$(cat "${0%/*}/reported-folder")
[ "$*" = DARWIN_USER_TEMP_DIR ] && [ -n "$folder" ] || exit 1
printf '%s\n' "$folder"
SCRIPT
	chmod +x "$1/getconf"
}

# Creates a symbolic link, replacing a link that exists at the same path. Git Bash's ln copies the target unless the
# MSYS variable asks it for a symbolic link of Windows, and nativestrict makes it fail when it cannot create one. Other
# systems ignore the variable.
#
# Arguments:
#   $1 - The link's target, absolute or relative to the link's folder.
#   $2 - The link to create.
#
# Exit status:
#   Returns a nonzero status when the link cannot be created.
create_symbolic_link()
{
	MSYS=winsymlinks:nativestrict ln -sf "$1" "$2"
}

# Asserts that the last run's launcher started java with the given temporary folder, or with Java's default.
#
# Arguments:
#   $1 - The folder that java received as java.io.tmpdir, or empty when java received no such option.
#
# Environment:
#   status - the last run's exit status
#   output - the last run's output, which holds each argument that java received as one [argument] line
#
# Exit status:
#   Returns a nonzero status when the launcher failed, java did not start, or java received another temporary folder.
assert_java_temporary_folder()
{
	local expected=""
	[ -z "$1" ] || expected="[-Djava.io.tmpdir=$1]"
	[ "${status}" -eq 0 ]
	printf '%s\n' "${output}" | grep -Fxq '[--module-path]'
	[ "$(printf '%s\n' "${output}" | grep 'java\.io\.tmpdir')" = "${expected}" ]
}

# Runs a launcher of a Linux plugin with each kind of TMPDIR, and asserts which temporary folder java receives.
#
# Arguments:
#   $1... - The launcher and its arguments. The stub java that it starts prints each argument as one [argument] line.
#
# Environment:
#   TEST_ROOT - the test's folder
#
# Output:
#   Writes each TMPDIR before its run, so that a failure shows it.
#
# Exit status:
#   Returns a nonzero status when java receives another temporary folder than the expected one.
assert_linux_temporary_folder_choice()
{
	# Folders other than /tmp, Java's default on Linux, among them one inside it and one whose name starts like it
	local other_folders=("${TEST_ROOT}/session temp" /tmp/session /tmpfs /var/tmp)
	# Spellings of Java's default, and an empty value, which names no folder
	local default_folders=('' /tmp /tmp/)
	local folder

	for folder in "${other_folders[@]}"; do
		printf 'TMPDIR=%s\n' "${folder}"
		run env TMPDIR="${folder}" "$@"
		assert_java_temporary_folder "${folder}"
	done

	for folder in "${default_folders[@]}"; do
		printf 'TMPDIR=%s\n' "${folder}"
		run env TMPDIR="${folder}" "$@"
		assert_java_temporary_folder ""
	done

	printf 'TMPDIR is unset\n'
	run env -u TMPDIR "$@"
	assert_java_temporary_folder ""
}

# Runs a launcher of a macOS plugin with each kind of TMPDIR, against a stub getconf, and asserts which temporary
# folder java receives and when getconf runs. The launcher names getconf by its path, so this writes the stub's path in
# its place in the launcher: the stub stands for /usr/bin/getconf.
#
# Arguments:
#   $1... - The launcher and its arguments. The stub java that it starts prints each argument as one [argument] line.
#
# Environment:
#   TEST_ROOT - the test's folder
#
# Output:
#   Writes each TMPDIR before its run, so that a failure shows it.
#
# Side effects:
#   Writes a stub getconf in a folder of TEST_ROOT and changes the launcher to run it.
#
# Exit status:
#   Returns a nonzero status when the launcher does not name /usr/bin/getconf, java receives another temporary folder
#   than the expected one, or getconf runs without a TMPDIR value.
assert_macos_temporary_folder_choice()
{
	# The per-user temporary folder, in the form that macOS reports without its trailing slash
	local user_folder=/var/folders/zz/zyxvpxvq6csfxvn_n0000000000000/T
	# Folders other than the per-user one, among them /tmp, which is not Java's default on macOS, one inside the
	# per-user folder and one whose name starts like it
	local other_folders=(/tmp /tmp/ "${TEST_ROOT}/session temp" "${user_folder}/session" "${user_folder}emp")
	local tools="${TEST_ROOT}/tools" folder reported launcher

	grep -Fq '$(/usr/bin/getconf ' "$1"
	launcher="$(cat -- "$1" && printf x)"
	printf '%s' "${launcher%x}" | sed "s|\$(/usr/bin/getconf |\$(\"${tools}/getconf\" |" > "$1"

	# Java's default, as TMPDIR and as getconf's report, each with and without a trailing slash
	for reported in "${user_folder}/" "${user_folder}"; do
		write_stub_getconf "${tools}" "${reported}"
		for folder in "${user_folder}/" "${user_folder}"; do
			printf 'getconf reports %s, TMPDIR=%s\n' "${reported}" "${folder}"
			run env TMPDIR="${folder}" "$@"
			assert_java_temporary_folder ""
		done
	done

	for folder in "${other_folders[@]}"; do
		printf 'TMPDIR=%s\n' "${folder}"
		run env TMPDIR="${folder}" "$@"
		assert_java_temporary_folder "${folder}"
	done

	# Without a TMPDIR value there is nothing to compare, so getconf does not run
	rm -f "${tools}/runs"
	printf 'TMPDIR is empty\n'
	run env TMPDIR= "$@"
	assert_java_temporary_folder ""
	printf 'TMPDIR is unset\n'
	run env -u TMPDIR "$@"
	assert_java_temporary_folder ""
	[ ! -e "${tools}/runs" ]

	# A getconf that fails leaves Java's default unknown, so the launcher passes TMPDIR
	write_stub_getconf "${tools}" ""
	printf 'getconf fails, TMPDIR=%s/\n' "${user_folder}"
	run env TMPDIR="${user_folder}/" "$@"
	assert_java_temporary_folder "${user_folder}/"
}
