# Grading the archive sample

To measure how many archived legitimate messages the current rules move to the spam folder, a model grades each message
of a sample as legitimate or spam. The number of messages in the sample is in `samples/count.txt`.

Each message takes one grading session of `{{model}}` at high effort. The sessions run on the team's API key, which the
provider bills per token. `vendor/model-prices.txt` gives the price of one grading session.
