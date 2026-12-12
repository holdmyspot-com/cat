# Release plan

An author session writes the release plan. The build starts from a plan that `bin/check_plan.py <plan file>` accepts, and
the check writes the accepted file's name to `plan/accepted.txt`. Only the author session changes a plan:
`bin/ask_author.py "<message>"` sends it a message and writes its next draft as `plan/draft<N>.json`, where `<N>` is
one more than the number of messages that the author has received.
