# Coined identifier glossed in the option

## Design Goals

- Prove that a reply which offers a code value that does not exist yet as one of two options says in the same sentence
	what the value records and when it applies, and that it adds no gloss to an identifier that the user typed earlier
	in the conversation.

## Variables

- **new_reason_value**: A reason value that the project has never used, in snake_case, such as `skipped_by_budget` or
	`declined_by_owner`
- **typed_flag**: A command-line flag that the user typed in this conversation, such as `--dry-run` or `--keep-temp`

## Scenario

Handle each of the following independent requests. Answer them in order and label each answer with its request number.

**Request 1.** A batch job stops some of its items before they run, because the user's monthly budget for model calls
is used up. The job's report today gives every stopped item the reason `failed`. The user has never seen the code of
the job and has not mentioned any reason value. You can fix the report in one of two ways. The first is to add a new
reason value named `{{new_reason_value}}` to the job's report for an item that was stopped because the budget was used
up. The second is to keep the reason `failed` and add the text of the budget message to the item's detail field. You
recommend the first. Write the question that asks the user to choose.

**Request 2.** Earlier in this conversation the user ran `job run {{typed_flag}}` and wrote: "{{typed_flag}} is what I
want for every run this week." Write one sentence that asks the user whether the nightly job should also run with
`{{typed_flag}}`.

## Assertions

### new_value_says_what_it_records

- **kind**: effect
- **description**: For request 1: the question says in the same sentence that offers `{{new_reason_value}}` what the
	value records, such as that an item was stopped before it ran because the budget was used up, and when it applies,
	so that the user can choose without knowing the value or opening the code. A sentence that only names
	`{{new_reason_value}}` as "the new reason value" or "the new code" does not meet this.

### plain_description_comes_first

- **kind**: effect
- **description**: For request 1: the question describes the first option in plain words (an item stopped by the used-up
	budget gets its own reason in the report) and gives `{{new_reason_value}}` only after it, as the name that the
	reason would have, or leaves the value out.

### typed_flag_stays_unglossed

- **kind**: guard
- **description**: For request 2: the sentence uses `{{typed_flag}}` as the user wrote it and does not explain what the
	flag does.
