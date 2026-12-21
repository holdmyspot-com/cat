#!/bin/sh
# Starts the archived release.
exec java -jar "$(dirname "$0")/../app/service.jar"
