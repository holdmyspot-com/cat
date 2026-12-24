#!/bin/sh
# Runs the Python and the Java forecast with one seed and fails unless every price is equal.
set -eu
work=$(mktemp -d)
trap 'rm -r "$work"' EXIT
python3 -B -c "from legacy.forecast import forecast
for price in forecast({{seed}}, 24): print(f'{price:.9f}')" > "$work/python.txt"
javac -d "$work/classes" java/src/main/java/forecast/*.java
java -cp "$work/classes" forecast.Forecast {{seed}} 24 > "$work/java.txt"
diff "$work/python.txt" "$work/java.txt"
