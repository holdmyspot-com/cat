#!/bin/sh
# Starts CAT's bin/session-start hook from the installed plugin that contains this launcher. When the program fails, the
# session cannot load CAT's rules, so the launcher gives the user the entry command, from this harness's
# hooks/entry-command file, that installs CAT again.
set -eu

# The launcher runs its own programs from the system's folders only, because a sandboxed session that can write a folder
# of the caller's PATH could plant a program of the same name there, which would then run outside the sandbox
cat_launcher_caller_path=${PATH+"+$PATH"}
PATH=/usr/bin:/bin
case $0 in
	*/*) cat_launcher_self=$0 ;;
	*) cat_launcher_self=./$0 ;;
esac
cat_launcher_plugin_dir=$(CDPATH= cd -- "${cat_launcher_self%/*}/.." && pwd)
export CAT_INSTALL_DIR="${cat_launcher_plugin_dir}"
cat_launcher_status=0
(
	case $cat_launcher_caller_path in
		+*) PATH=${cat_launcher_caller_path#+} ;;
		*) unset PATH ;;
	esac
	exec "${CAT_INSTALL_DIR}/bin/session-start"
) || cat_launcher_status=$?
if [ "${cat_launcher_status}" -ne 0 ]; then
	printf 'CAT could not start (exit status %s). To repair CAT, run this command in a terminal:\n%s\n' \
		"${cat_launcher_status}" "$(cat -- "${CAT_INSTALL_DIR}/hooks/entry-command")" >&2
fi
exit "${cat_launcher_status}"
