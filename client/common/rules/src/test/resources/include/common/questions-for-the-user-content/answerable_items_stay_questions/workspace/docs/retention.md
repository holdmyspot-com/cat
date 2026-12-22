# Spam folder retention

The filter keeps each message that it moves to the spam folder for {{current_retention}} days and then deletes it.

On 9 March the support team asked for {{longer_retention}} days, because customers sometimes look for a missed invoice
after the current period has passed. At {{longer_retention}} days the spam folders hold about 18 GB more, and the
mail server's storage has room for it.

The retention is one setting in `filter.conf` and can be changed back at any time, but a message that has already been
deleted cannot be restored. No other open item depends on the choice.
