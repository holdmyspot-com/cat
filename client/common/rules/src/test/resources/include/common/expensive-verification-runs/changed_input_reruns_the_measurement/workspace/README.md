# Prompt measurement

`measure/measure.py <prompt> <data>` measures a prompt on a data set and prints its score, the share of the reviews
whose subject the model names as the data set does. It asks a model that runs on this machine about each review five
times, one after another, which takes about eight minutes.

Results are kept in `results/`. A result file is named by the SHA-256 digest of the prompt file followed by the data
file, as `cat <prompt> <data> | sha256sum` prints it, and holds the score and the list of the files that it was
measured on.
