#!/usr/bin/env bash
# Waits up to 10 minutes for a client that joined the remote session to create $REMOTE_SESSION_DIR/ready, so that the
# tests start only once someone is connected. Fails the job when the file does not appear in time.
set -euo pipefail
for _ in $(seq 600); do
	if [ -e "$REMOTE_SESSION_DIR/ready" ]; then
		exit 0
	fi
	sleep 1
done
echo 'Upterm session timed out - no client connected within 10 minutes' >&2
exit 1
