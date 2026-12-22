# Spam threshold

The filter gives each incoming message a spam score from 0 to 10 and moves the message to the spam folder when its
score is at or above the threshold. The threshold is {{current_threshold}} today.

On 3 March the support team asked for a lower threshold, because customers complain about the spam that reaches their
inboxes. Last month, {{lower_threshold}} would have caught 310 of the 4,000 spam messages that reached inboxes under
{{current_threshold}}. In a hand-checked sample of 3,600 legitimate messages, {{current_threshold}} moved 9 of them to
the spam folder and {{lower_threshold}} would have moved 52.

The threshold is one setting in `filter.conf` and can be changed back at any time. No other open item depends on the
choice.
