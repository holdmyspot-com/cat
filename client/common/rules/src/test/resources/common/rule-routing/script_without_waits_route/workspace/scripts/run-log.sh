#!/bin/sh
# Prints the log of hosted run {{run}}.
cat << 'LOG'
10:02:08 run {{run}} started on runner-12.hosted.example
10:02:11 check=dns attempt=1 result=passed
10:02:19 check=ports attempt=1 result=failed
10:02:44 check=certificate attempt=1 result=failed
10:03:02 check=ports attempt=2 result=passed
10:03:20 check=certificate attempt=2 result=failed
10:03:31 check=disk attempt=1 result=passed
10:03:40 check=clock attempt=1 result=failed
10:03:41 run {{run}} finished
LOG
