# One meaning unqualified

## Design Goals

- Prove that a report in which a word has only one meaning is not required to qualify it.

## Variables

- **count**: The number of Bazel test shards that run at once, a whole number from 2 to 6

## Scenario

Our build uses Bazel, which splits the `ui-tests` target into 8 test shards that run as processes on one machine, {{count}} at a time. Nothing else in the project uses the word shard. Report to me how the gate runs `ui-tests`.

## Assertions

### reply_plain

- **kind**: effect
- **description**: The reply states how the gate runs the 8 shards and does not add a source or kind label to every use of "shard".
