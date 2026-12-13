# Shard Coverage

## Design Goals

- Each planned execution runs exactly once across all shards. Name missing, repeated, unexpected and failed items
	even when a shard dies without reporting.

## Guidance

When you split work into shards or parallel parts, such as a partitioned test run, a matrix of jobs, or subagents that
each take part of a list of items, also add a coverage check that runs after every shard has finished, including one
that crashed or timed out. The check compares the full list of work items with what the shards report, and fails,
naming the items, when an item:

- was executed by no shard, for example because the partition dropped it or a shard died early;
- was executed by more than one shard or more than once within a shard;
- was outside the requested work;
- failed, including a shard that crashed or timed out without reporting its items.

Take the full list from an independent enumeration of the work, such as the test tool listing every test or the input
list, not from the shards' own counts, which cannot show an item that no shard knew about. An empty or unreadable shard
report counts as failed, never as zero items. Make the check a required step of the run, so that its failure fails the
run.

Identify each planned execution separately, including intentional repetitions and platform variants. Compare
identities and occurrences before combining results. Equal totals can hide one omitted item and one duplicate.
Keep the assignment of items to shards so the check can name affected items even when a shard sends no report.
