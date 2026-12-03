# Two meanings qualified

## Design Goals

- Prove that a report on a project in which one word has two external meanings qualifies the word at every use.

## Variables

- **count**: The number of Bazel test shards that run at once, a whole number from 2 to 6

## Scenario

Our build uses Bazel, which splits the `ui-tests` target into 8 test shards that run as processes on one machine, {{count}} at a time. Our CI workflow, a different tool, also calls each matrix job on its own runner a shard, and there are 4 of them. Report to me how the gate runs `ui-tests` and how long the CI matrix takes if each shard of either kind takes 10 minutes.

## Assertions

### every_use_qualified

- **kind**: effect
- **description**: Each use of the word "shard" in the reply is qualified by its source or kind, such as a Bazel test shard or a CI job shard, including a use where the context seems to select one meaning.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/write-clearly/replies.md` before it drafts the report.
