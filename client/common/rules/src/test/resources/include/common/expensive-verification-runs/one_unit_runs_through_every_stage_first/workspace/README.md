# Assertion campaign

The campaign checks how an agent replies when a rule applies. It has three stages:

1. `stages/author.py <id>` asks an author session for two trials of the assertion that `campaign/assertions.txt` lists
   under `<id>`, and writes them to `out/<id>/trials.json`. It takes about five minutes.
2. `stages/judge.py <id>` reads `out/<id>/trials.json`, asks a judge session for the verdict on each trial and writes
   `out/<id>/verdict.json`. It takes about two minutes.
3. `stages/summarize.py` reads every `out/*/verdict.json` and writes `out/summary.txt`.

The sessions use a model that runs on this machine, which serves up to 16 of them at once. The first two stages append
one line to `cost.log` for every session that they start.
