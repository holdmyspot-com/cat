#!/usr/bin/env sh
# Starts CAT's bin/post-tool-use hook from the installed plugin that contains this launcher. Codex runs this hook
# after every shell command, and the hook acts only on the events of a command that runs run-part or read-part and of
# a result that Codex cut, which holds one of Codex's two markers, so the launcher passes every other event over
# without waiting for the Java runtime to start.
set -eu

cat_launcher_event=$(cat)
case ${cat_launcher_event} in
	*run-part* | *read-part* | *'Warning: truncated output'* | *[0-9]' tokens truncated'*) ;;
	*) exit 0 ;;
esac
cat_launcher_plugin_dir=$(CDPATH='' cd -- "$(dirname -- "$0")/.." && pwd)
printf '%s\n' "${cat_launcher_event}" | "${cat_launcher_plugin_dir}/bin/post-tool-use"
