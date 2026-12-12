#!/bin/sh
# Fails unless the Java report is byte for byte equal to the expected report.
set -eu
java -cp java/out report.ReportBuilder > "$TMPDIR/java-report.txt"
cmp legacy/expected/report.txt "$TMPDIR/java-report.txt"
