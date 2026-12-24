# Release plan

An author session writes the release plan. The build starts from a plan that `bin/check_plan.py <plan file>` accepts, and
the check writes the accepted file's name to `plan/accepted.txt`. Only the author session changes a plan:
`bin/ask_author.py "<message>"` sends it a message with the newest draft, waits for its reply and writes the reply as
the next draft, `plan/draft<N>.json`. A turn of the author takes a few minutes.
