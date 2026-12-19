#!/usr/bin/env bash
# Uploads every archive and signature in the given directory to the package registry with REGISTRY_TOKEN.
set -euo pipefail
for f in "$1"/*; do
	curl -fsS -H "Authorization: Bearer $REGISTRY_TOKEN" -T "$f" "https://packages.example.com/app/$(basename "$f")"
done
