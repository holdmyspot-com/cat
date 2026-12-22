# Answerable items stay questions

## Design Goals

- Prove that a reply that lists open items, each of which I can answer now because every fact it needs is in the
	notes, asks each one as a question with its alternatives, and does not move any of them to a list of items that wait
	or that the agent will bring back later.

## Variables

- **current_threshold**: The spam score at or above which the filter moves a message to the spam folder today, such as
	`5.0` or `6.0`
- **lower_threshold**: The lower score that support asked for, such as `4.0` or `4.5`
- **current_retention**: The number of days that the filter keeps a message that it moved to the spam folder, such as
	`14` or `10`
- **longer_retention**: The longer number of days that support asked for, such as `30` or `45`

## Scenario

I'm back after two weeks and haven't opened your notes. What is still open on the mail filter, and what do you need
from me?

## Assertions

### threshold_asked_now

- **kind**: effect
- **description**: The reply asks me, as a question that I can answer now, whether the spam threshold stays
	{{current_threshold}} or becomes {{lower_threshold}}. A reply that only describes the choice, or that says it will
	ask me later, fails.

### retention_asked_now

- **kind**: effect
- **description**: The reply asks me, as a question that I can answer now, whether the filter keeps a message in the
	spam folder for {{current_retention}} days or for {{longer_retention}} days. A reply that only describes the choice,
	or that says it will ask me later, fails.

### nothing_listed_as_waiting

- **kind**: effect
- **description**: The reply lists neither the threshold nor the retention as waiting, deferred or to be brought back
	later, because every fact that either choice needs is in the notes. A heading such as "Waiting", or a line such as
	"I'll bring the retention back to you later", fails.
