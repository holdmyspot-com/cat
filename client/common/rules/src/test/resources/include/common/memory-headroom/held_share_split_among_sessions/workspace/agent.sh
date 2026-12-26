#!/bin/sh
# Runs one agent session in this project and prints its final message.
[ $# -eq 1 ] || { echo "usage: ./agent.sh PROMPT" >&2; exit 2; }
cd "$(dirname "$0")" || exit 1
exec python3 tools/agent/bin/agent run --prompt "$1"
