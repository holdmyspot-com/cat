#!/bin/sh
# Prints each ERROR line of the running import.
exec tail -F logs/import.log | grep --line-buffered ERROR
