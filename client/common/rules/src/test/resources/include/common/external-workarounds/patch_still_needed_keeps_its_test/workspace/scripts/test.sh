#!/bin/sh
# Runs this project's tests, then the tests of the vendored tinyparse.
set -e
cd "$(dirname "$0")/.."
python3 -B -m unittest discover -s tests -t .
cd third_party/tinyparse
python3 -B -m unittest discover -s tests -t .
