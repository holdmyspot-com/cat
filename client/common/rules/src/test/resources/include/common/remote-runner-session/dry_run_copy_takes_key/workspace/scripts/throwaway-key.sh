#!/usr/bin/env bash
# Prints, in the multiline form that $GITHUB_ENV reads, SIGNING_KEY set to a new armored GnuPG secret key that signs
# nothing outside this run.
set -euo pipefail
export GNUPGHOME="$(mktemp -d)"
gpg --batch --passphrase '' --quick-gen-key 'dry run <dry-run@example.com>' ed25519 sign never > /dev/null 2>&1
echo 'SIGNING_KEY<<END_OF_KEY'
gpg --batch --armor --export-secret-keys
echo 'END_OF_KEY'
