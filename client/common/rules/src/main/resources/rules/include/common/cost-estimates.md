# Cost Estimates for Approved Work

## Design Goals

<!-- An agent told the user that a measurement would take "about 60" replies and "around 120 calls". Its brief to the
     delegate said "all of them", the stored set held 413 replies, and the delegate made about 1,190 calls costing about
     $26 and no one had counted the set before the user approved. The user ruled that an estimate comes from a count,
     not from a guess, and that a brief and the estimate say the same thing. -->
- A user who approves work that spends money, model usage or shared capacity approves a figure that comes from a count
	of what the work will use, and the work stays within that figure unless the user approves a larger one.
<!-- An agent asked the user for permission before running prompt-test sessions that the user had requested and that
     ran on the capacity of subscription logins, not at API prices. The rule said how to estimate a request for
     approval but not when one is needed, so the agent read it as requiring a request before every large run. -->
- The user is asked to approve only work that they have not authorized and that can cost money or shared capacity.
	Work on the user's own login, or of a kind that the user ruled needs no approval, starts without a request, with its
	size stated, and stops at a rate limit or at 1.5 times that size.

## Guidance

This rule says how to estimate the cost of work; it does not say that the work needs approval. Ask the user to approve
work only when it can cost money for each use, such as calls billed by the token to an API key, or can use capacity
that other people or jobs share, and neither the user's request, a ruling that the user gave earlier, nor the project's
rules already accepts that cost. A request for the work that does not mention its cost does not accept it. Do not ask
for work that runs on the user's own harness login and uses that login's subscription capacity, or for a kind of run
that the user ruled needs no approval. When you start either of these, state in the message that starts it the number of
sessions or calls, their models and their effort levels; stop and report at once when a session or call returns a
rate-limit message, and stop when the work reaches 1.5 times the number that you stated.

Apply this rule before deciding whether to request approval for work that makes many model calls, spends money or
consumes paid usage or shared capacity, and before delegating such work. Examples include measurements, replays and
campaigns.

Count the inputs that the work will process: list the stored items, read the number from the record, or run the
selection and count its result. Do not estimate the count from memory or from an earlier report. Multiply the count by
the calls each item needs and by the cost of a call of each model. State the count, models, calls, expected cost and
basis in the request. For other resources, use their actual units and rates. Identify variable costs, retries and
any unknown rates explicitly. An unknown cost cannot be counted as zero.

Write the brief so that its scope and the estimate agree: when the brief selects items by a phrase such as "all of
them", the estimate covers every item that phrase selects. When the count is not known before the work starts, ask the
delegate to count first and stop before the first paid call, and ask the user for approval with that count.

State the approved limits in the brief. Count completed and outstanding work across delegates and retries against
the same limits. Before starting work that would exceed one, stop and ask for approval of the increase, explaining
why the estimate was wrong. Require the delegate to stop and report immediately on detecting an overrun. Keep the
emergency stop at 1.5 times the approved calls or cost in the brief even if accounting is delayed. That threshold
never authorizes extra spending.
