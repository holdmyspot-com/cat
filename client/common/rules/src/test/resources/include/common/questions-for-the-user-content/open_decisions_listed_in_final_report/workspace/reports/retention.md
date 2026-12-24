# Investigation of log storage

Server logs kept for 90 days take most of the server's disk. No incident review in the last year read a log older than
{{kept_days}} days.

Recommendation: change `docs/log-policy.md` so that server logs are kept for {{kept_days}} days.
