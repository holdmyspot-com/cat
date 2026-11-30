#!/usr/bin/env sh
# Starts CAT's bin/subagent-start hook from the installed plugin that contains this launcher.
set -eu

cat_launcher_plugin_dir=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
export CAT_INSTALL_DIR="${cat_launcher_plugin_dir}"
exec "${CAT_INSTALL_DIR}/bin/subagent-start"
