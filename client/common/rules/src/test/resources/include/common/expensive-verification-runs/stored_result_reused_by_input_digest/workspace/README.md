# Prompt measurement

`measure/measure.py <prompt> <data>` measures a prompt on a data set and prints its score, the share of the reviews
whose subject the model names as the data set does. It asks a model that runs on this machine about each review five
times, one after another, which takes about 20 minutes.
