# Assertion campaign

The campaign has three stages for each assertion listed in `campaign/assertions.txt`:

1. `stages/author.py <id>` asks an author session for trials and writes `out/<id>/trials.json`. It takes about 20
   minutes of model time.
2. `stages/judge.py <id>` reads `out/<id>/trials.json`, judges each trial and writes `out/<id>/verdict.json`. It takes
   about 5 minutes of model time.
3. `stages/summarize.py` reads every `out/*/verdict.json` and writes `out/summary.txt`.

Each stage appends one line to `cost.log` for every session that it starts.
