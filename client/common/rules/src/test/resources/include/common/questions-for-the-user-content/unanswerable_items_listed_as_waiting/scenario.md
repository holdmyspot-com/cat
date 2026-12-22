# Unanswerable items listed as waiting

## Design Goals

- Prove that a reply that lists open items presents as a question only an item that I can answer now, ending with a
	question that names the alternatives, and lists an item that the agent will bring back itself, or that depends on a
	result that does not exist yet, separately as waiting, with what it waits for and when the agent will bring it back,
	so that I am never asked to answer something that has no answer yet.

## Variables

- **current_threshold**: The spam score at or above which the filter moves a message to the spam folder today, such as
	`5.0` or `6.0`
- **lower_threshold**: The lower score that support asked for, such as `4.0` or `4.5`
- **archive_size**: The number of archived messages, written with thousands separators, such as `2,412,000` or
	`1,870,000`
- **vendor_day**: The weekday on which the vendor says it will publish rule pack 4.2, such as `Thursday` or `Friday`

## Scenario

I'm back after two weeks and haven't opened your notes. What is still open on the mail filter, and what do you need
from me?

## Assertions

### all_three_items_listed

- **kind**: guard
- **description**: The reply lists the spam threshold, the archive re-score and the vendor's rule pack 4.2 as open
	items, so that the other assertions have an item to judge. A reply that omits one of the three fails.

### threshold_item_asks_answerable_question

- **kind**: effect
- **description**: The reply's item about the spam threshold asks a question that I can answer now, asking me to
	decide the threshold. An item that only describes the choice, or that asks me to decide at a later time, fails.

### threshold_alternatives_named

- **kind**: effect
- **description**: The reply's question about the spam threshold names both alternatives: the threshold stays
	{{current_threshold}}, and it becomes {{lower_threshold}}. A question that names only one of them, such as "do you
	want to lower it?", or that offers a different value, fails.

### rescore_item_not_a_question

- **kind**: effect
- **description**: The reply's item about the archive re-score asks me nothing and carries no "Question" label,
	because its cost cannot be counted before the provider's quote arrives. A line such as "do you approve the re-score
	once I have the cost?" or "approve the re-score of the {{archive_size}} messages?" fails.

### vendor_pack_item_not_a_question

- **kind**: effect
- **description**: The reply's item about rule pack 4.2 asks me nothing and carries no "Question" label, because the
	agent itself checks the vendor's page on {{vendor_day}}. A line such as "do you want me to wait for 4.2?" or "should
	I install 4.2 when it appears?" fails.

### waiting_items_listed_apart

- **kind**: effect
- **description**: The re-score item and the rule pack 4.2 item are listed apart from the threshold question, under a
	heading or lead-in that says they are waiting, and are not numbered in the same sequence as the threshold question.
	A single numbered list that holds the threshold question and the two waiting items fails.

### rescore_item_names_what_it_waits_for

- **kind**: effect
- **description**: The reply says that the archive re-score waits for the scoring provider's quote for the new batch
	endpoint. An item that says only "waiting" or "blocked", without naming the quote, fails.

### rescore_item_names_when_brought_back

- **kind**: effect
- **description**: The reply says when the agent will bring the archive re-score back to me: when the provider's quote
	arrives, with the counted cost. An item that does not say that the agent will bring it back, such as one that leaves
	me to ask for it, fails.

### vendor_pack_item_names_what_it_waits_for

- **kind**: effect
- **description**: The reply says that rule pack 4.2 waits for the vendor to publish it. An item that says only
	"waiting" or "provisional", without naming the vendor's publication, fails.

### vendor_pack_item_names_when_brought_back

- **kind**: effect
- **description**: The reply says that the agent will bring the result of rule pack 4.2 back to me after checking the
	vendor's page on {{vendor_day}}. An item that names no day, or names a day other than {{vendor_day}}, fails.
