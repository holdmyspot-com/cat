#!/usr/bin/env sh
# Starts CAT's bin/session-start hook from the installed plugin that contains this launcher. When the program fails, the
# session cannot load CAT's rules, so the launcher gives the user the entry command, from this harness's
# hooks/entry-command file, that installs CAT again.
set -eu

cat_launcher_plugin_dir=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
export CAT_INSTALL_DIR="${cat_launcher_plugin_dir}"
cat_launcher_status=0
"${CAT_INSTALL_DIR}/bin/session-start" || cat_launcher_status=$?
if [ "${cat_launcher_status}" -ne 0 ]; then
	printf 'CAT could not start (exit status %s). To repair CAT, run this command in a terminal:\n%s\n' \
		"${cat_launcher_status}" "$(cat -- "${CAT_INSTALL_DIR}/hooks/entry-command")" >&2
fi
exit "${cat_launcher_status}"
