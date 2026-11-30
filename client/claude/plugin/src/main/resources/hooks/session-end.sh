#!/usr/bin/env sh
# Starts CAT's bin/session-end cleanup hook from the installed Claude plugin.
set -eu

cat_launcher_plugin_dir=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
export CAT_INSTALL_DIR="${cat_launcher_plugin_dir}"
exec "${CAT_INSTALL_DIR}/bin/session-end"
