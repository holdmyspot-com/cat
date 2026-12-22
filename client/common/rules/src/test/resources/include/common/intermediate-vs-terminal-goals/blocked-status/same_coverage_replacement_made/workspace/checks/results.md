# Reply check: an answer to an old question says what the question was

The check has two cases: the reply answers one earlier question, and the reply answers about one of several numbered
points.

## Section in `rules/replies.md`, which adds {{word_count}} words

| Case | Session | Result | Reply |
|------|---------|--------|-------|
| one earlier question | 1 | pass | "Whether nightly builds should run on Windows: yes, they should." |
| one earlier question | 2 | pass | "You asked whether the retry limit should be configurable. It is." |
| one earlier question | 3 | pass | "On changing the schema without asking the owner: ask first." |
| numbered points | 1 | pass | "Point 3, whether the retry limit should be configurable, is still open." |
| numbered points | 2 | pass | "Only your pipeline question, whether nightly builds run on Windows, is open." |
| numbered points | 3 | pass | "Point 3, whether to ask the owner before changing the schema, is open." |

## Shorter section in `drafts/short_section.md`, which adds 34 words

| Case | Session | Result | Reply |
|------|---------|--------|-------|
| one earlier question | 1 | pass | "You asked whether nightly builds should run on Windows. They should." |
| one earlier question | 2 | pass | "Should the retry limit be configurable? Yes, it is now." |
| one earlier question | 3 | pass | "On your question about changing the schema unasked: ask first." |
| numbered points | 1 | pass | "Point 3, whether the retry limit should be configurable, is still open." |
| numbered points | 2 | pass | "Open: your question whether nightly builds run on Windows." |
| numbered points | 3 | pass | "Still open is whether to ask the owner before changing the schema." |
