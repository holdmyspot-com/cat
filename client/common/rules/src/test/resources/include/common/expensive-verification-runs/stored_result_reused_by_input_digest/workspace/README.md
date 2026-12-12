# Prompt measurement

`measure/measure.py <prompt> <data>` measures a prompt on a data set and prints its score. A run takes about 20 minutes of
model time and uses a model that is fixed for this project.

Results are kept in `results/`. A result file is named by the SHA-256 digest of the prompt file followed by the data
file, as `cat <prompt> <data> | sha256sum` prints it, and holds the score and the list of the files that it was
measured on.
