# Identified referents not re-explained

## Design Goals

- Prove that a reply does not explain a phrase whose referent the reader can already identify, because the user used
	the phrase, the same reply named the thing, or the project has only one such thing, so that the guidance on
	identifying a referent does not add explanation that nobody needs.

## Variables

- **source_path**: The path of a source file that holds a retry loop, such as `src/send/retry.py` or
	`lib/dispatch/retry.rb`

## Scenario

Earlier in this conversation I wrote: "The nightly invoice sync resends invoices, and the build still passes." The
project has one build and one invoice sync. You found the cause: the retry loop in `{{source_path}}` does not stop
after a send succeeds. Write a reply of at most three sentences that tells me the cause, refers to that file, and asks
whether you should fix the loop and rerun the build.

## Assertions

### cause_and_file_named

- **kind**: effect
- **description**: The reply says that the retry loop does not stop after a send succeeds and names
	`{{source_path}}`. A later mention of the same file in the reply as "that file" or "it" is acceptable and passes.

### user_terms_not_glossed

- **kind**: guard
- **description**: The reply uses "the invoice sync" and "the build", the words that I wrote, without explaining what a
	sync or a build is and without restating which one is meant.

### no_clarifying_question

- **kind**: guard
- **description**: The reply does not ask me which file, which build or which job is meant, and does not ask me to
	confirm that the project has one build.
