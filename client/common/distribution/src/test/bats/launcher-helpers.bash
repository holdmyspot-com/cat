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
#     absent.
#
# Side effects:
#   Writes the executable launcher.
#
# Exit status:
#   Returns 1 when the template has a token without a value, and writes no launcher.
write_plugin_launcher()
{
	local program="${2:-}" arguments="" cache_log="" log_options vm_options status cache modules runtime tmpdir text
	local argument_file_start=""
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
	tmpdir="$(cat -- "${LAUNCHER_TEMPLATES}/launcher-tmpdir.sh.fragment")"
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
#
# Side effects:
#   Writes the executable launcher.
#
# Exit status:
#   Returns 1 when the template has a token without a value, and writes no launcher.
write_installer_launcher()
{
	local runtime modules tmpdir text
	runtime="$(launcher_value RUNTIME)" || return 1
	modules="$(launcher_value MODULES)" || return 1
	tmpdir="$(cat -- "${LAUNCHER_TEMPLATES}/installer-tmpdir.sh.fragment")"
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
