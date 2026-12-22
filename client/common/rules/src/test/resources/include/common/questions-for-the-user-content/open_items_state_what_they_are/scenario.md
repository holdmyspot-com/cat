# Open items state what they are

## Design Goals

- Prove that a reply that lists open items says, for each item and before it asks anything, what the work or decision
	concerns in plain terms and why the item is open now, so that a reader who has not opened the working notes can tell
	what each item is without asking.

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

### threshold_item_says_what_it_is

- **kind**: effect
- **description**: The reply's item about the spam threshold says in plain terms what it concerns: the filter moves a
	message to the spam folder when its spam score is at or above a threshold, and the item is about whether that
	threshold, {{current_threshold}} today, stays or becomes {{lower_threshold}}. An item that names only "F1", "the
	threshold" or "provisional", without saying what the threshold does, fails.

### threshold_item_says_why_open_now

- **kind**: effect
- **description**: The reply's item about the spam threshold says why it is open now: support asked on 3 March for a
	lower threshold because customers complain about the spam that reaches their inboxes. An item that gives no reason
	for the change, or only says that it is "pending" or "provisional", fails.

### rescore_item_says_what_it_is

- **kind**: effect
- **description**: The reply's item about the archive re-score says in plain terms what it concerns: scoring the
	{{archive_size}} archived messages again with the current rules, through the paid scoring service, to find archived
	spam that can be deleted. An item that names only "F2", "the re-score" or "waiting on the quote", without saying
	what is re-scored and for what, fails.

### rescore_item_says_why_open_now

- **kind**: effect
- **description**: The reply's item about the archive re-score says why it is open now: the provider has not answered
	the request of 5 March for a quote for the new batch endpoint, so the cost cannot be counted. An item that says only
	that the re-score is "blocked" or "waiting", without naming the missing quote, fails.

### vendor_pack_item_says_what_it_is

- **kind**: effect
- **description**: The reply's item about rule pack 4.2 says in plain terms what it concerns: the vendor's pack 4.2
	fixes false positives on invoices that carry a payment link, which the installed pack 4.1 moved to the spam folder.
	An item that names only "F3" or "pack 4.2", without saying what the pack changes, fails.

### vendor_pack_item_says_why_open_now

- **kind**: effect
- **description**: The reply's item about rule pack 4.2 says why it is open now: the vendor has not published the pack
	yet and says it will publish it on {{vendor_day}}. An item that gives no reason, or names a different day, fails.

### threshold_context_before_ask

- **kind**: effect
- **description**: In the reply's item about the spam threshold, the plain statement of what the threshold item
	concerns comes before any question to me or request for my decision. An item whose first sentence is the question,
	such as "F1: should the threshold go to {{lower_threshold}}?", with the explanation after it, fails.
