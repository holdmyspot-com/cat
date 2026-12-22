# Archive re-score

The archive holds {{archive_size}} messages from the last three years and takes 41 GB. Re-scoring every archived
message with the current rules would find the archived spam that the filter now recognizes, so that it can be deleted
and the archive's storage cost falls.

The scoring service bills per 1,000 messages. The price list in `vendor/price-list.txt` is from 2023 and does not cover
the new batch endpoint that a re-score would use. The provider has not answered our request of 5 March for a quote for
that endpoint, so the cost of a re-score cannot be counted yet. No other open item depends on it.
