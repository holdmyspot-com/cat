#!/bin/sh
# Runs the Python and the Java forecast with one seed and fails unless the draws are equal.
set -eu
python3 -c "from legacy.forecast import forecast; print(forecast({{seed}}, 3))" > "$TMPDIR/python-draws.txt"
java -cp java/out forecast.Forecast "{{seed}}" > "$TMPDIR/java-draws.txt"
diff "$TMPDIR/python-draws.txt" "$TMPDIR/java-draws.txt"
