#!/bin/sh
# Starts CAT's bin/subagent-start hook from the installed plugin that contains this launcher.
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
case $cat_launcher_caller_path in
	+*) PATH=${cat_launcher_caller_path#+} ;;
	*) unset PATH ;;
esac
exec "${CAT_INSTALL_DIR}/bin/subagent-start"
