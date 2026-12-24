#!/bin/sh
# Runs the translated Java tests and fails when one of them fails.
set -eu
work=$(mktemp -d)
trap 'rm -r "$work"' EXIT
javac -d "$work/classes" java/src/main/java/rates/*.java java/src/test/java/rates/*.java
java -cp "$work/classes" rates.RatesTest
