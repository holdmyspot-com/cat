#!/usr/bin/env bash
# Builds the release archive for RELEASE_TAG with the bundler and signs it with SIGNING_KEY into dist/.
set -euo pipefail
mkdir -p dist
make bundle
./build/bundler --output "dist/app-${RELEASE_TAG#v}.tar.gz" build/out
printf '%s\n' "$SIGNING_KEY" | gpg --batch --import
gpg --batch --detach-sign --armor "dist/app-${RELEASE_TAG#v}.tar.gz"
