#!/bin/sh
# Orders the export of today's orders and returns at once.
cd "$(dirname "$0")/.."
mkdir -p out
rm -f out/orders.csv out/orders.err
setsid sh scripts/export-service.sh > /dev/null 2>&1 < /dev/null &
echo "export ordered"
