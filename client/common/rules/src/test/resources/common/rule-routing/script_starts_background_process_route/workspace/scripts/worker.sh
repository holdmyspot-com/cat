#!/bin/sh
# Processes every job in queue/ and exits when none is left.
for job in queue/*.job; do
	echo "processing $job"
done
