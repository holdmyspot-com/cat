#!/bin/sh
# Runs the translated Java tests and fails when one of them fails.
set -eu
java -jar java/lib/junit-console.jar execute --class-path java/out --scan-class-path
