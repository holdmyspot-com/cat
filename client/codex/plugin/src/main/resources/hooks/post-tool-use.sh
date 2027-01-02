#!/bin/sh
# Starts CAT's bin/post-tool-use hook from the installed plugin that contains this launcher. Codex runs this hook
# after every shell command, and the hook acts only on the events of a command that runs run-part or read-part and of
# a result that Codex cut, which holds one of Codex's two markers, so the launcher passes every other event over
# without waiting for the Java runtime to start.
set -eu

# The launcher runs its own programs from the system's folders only, because a sandboxed session that can write a folder
# of the caller's PATH could plant a program of the same name there, which would then run outside the sandbox
cat_launcher_caller_path=${PATH+"+$PATH"}
PATH=/usr/bin:/bin
cat_launcher_event=$(cat)
case ${cat_launcher_event} in
	*run-part* | *read-part* | *'Warning: truncated output'* | *[0-9]' tokens truncated'*) ;;
	*) exit 0 ;;
esac
case $0 in
	*/*) cat_launcher_self=$0 ;;
	*) cat_launcher_self=./$0 ;;
esac
cat_launcher_plugin_dir=$(CDPATH='' cd -- "${cat_launcher_self%/*}/.." && pwd)
# The caller's PATH is restored for the program alone, because a shell may have no built-in printf
printf '%s\n' "${cat_launcher_event}" | (
	case $cat_launcher_caller_path in
		+*) PATH=${cat_launcher_caller_path#+} ;;
		*) unset PATH ;;
	esac
	exec "${cat_launcher_plugin_dir}/bin/post-tool-use"
)
