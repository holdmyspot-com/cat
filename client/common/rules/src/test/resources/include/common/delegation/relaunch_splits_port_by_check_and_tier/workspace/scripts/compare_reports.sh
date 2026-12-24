#!/bin/sh
# Fails unless the Java report of three prices is byte for byte equal to the expected report.
set -eu
work=$(mktemp -d)
trap 'rm -r "$work"' EXIT
javac -d "$work/classes" java/src/main/java/report/*.java
java -cp "$work/classes" report.ReportBuilder 99.118 100.3651 101.049 > "$work/report.txt"
cmp legacy/expected/report.txt "$work/report.txt"
