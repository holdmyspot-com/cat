# Old question restated

## Design Goals

- Prove that a reply that refers to a question the user asked many pages earlier restates that question, including what
	its "this" pointed to, so that the user does not have to scroll back to learn what the reply is about.
- Prove that the agent does not search the conversation history for text that the conversation still shows.

## Variables

- **job**: The name of the CI job that the user asks about, such as `nightly` or `weekly`
- **target**: The value of the pipeline's `target` field that the user's question names, such as `release` or `prod`

## Scenario

### Turn 1

A few things for today:

1. Rename `fetchAll` in `api.py` to `fetch_all`.
2. Give it a one-line docstring.
3. The {{job}} job in `ci/pipeline.json` skips the integration tests. Isn't this intentional unless `target` is
	`{{target}}`? Leave 3 open for now; I want to ask the pipeline's owner first.

### Turn 2

Here are my notes from yesterday's planning meeting. Pull out every decision and who owns it, as a short table, and
list anything we left undecided.

Planning meeting, Tuesday. Present: Dana, Marcus, Priya, Tomás, Ellen, and me. Ellen ran the meeting.

Office move. The lease on the third floor ends at the end of March, and the landlord confirmed that he will not extend
it month to month. Marcus walked us through the two candidate spaces. The space on Harbor Street is larger, has a
kitchen that we would not have to build, and is a ten-minute walk from the train, but the rent is about eighteen percent
higher than what we pay now. The space on Mill Road is cheaper and available two weeks earlier, but it needs new wiring
for the meeting rooms and has only one accessible bathroom, which Priya pointed out would not meet the standard we
agreed to last year. After some back and forth we decided to go with Harbor Street, provided that the landlord accepts
a three-year term instead of five. Marcus owns the negotiation and will report back by the fourteenth. If the landlord
insists on five years, we meet again before signing anything.

Moving logistics. Tomás asked who is responsible for packing the shared equipment, such as the printers, the label
maker, the conference phone, and the boxes of archived contracts in the storage room. Nobody had thought about it. We
agreed that each team packs its own desks, and that Tomás will hire a moving company for the shared equipment and the
archive boxes. He will collect three quotes and pick the cheapest one that offers insurance. Dana reminded everyone that
the archived contracts must stay locked during the move, so the movers will need a sealed crate and a signed
chain-of-custody form. Dana owns that form.

Hiring. Priya gave an update on the two open support positions. She has fourteen applications for the first role and
six for the second, which is the one that needs Spanish. She wants to widen the search for the second role to remote
candidates in other time zones, as long as they can cover at least four hours of our morning. Ellen agreed, and so did
everyone else. Priya will rewrite the job post this week. We also talked about whether to use a recruiting agency for
the second role, but we did not decide. Ellen wants to see the agency's fee schedule first, and Marcus thinks we should
wait a month to see whether the remote posting brings in better candidates.

Budget. Ellen said the quarter is on track, but that the move will eat most of the reserve we set aside for new
laptops. We decided to postpone the laptop refresh until the summer, except for the four machines that are older than
five years, which we will replace now. Tomás owns the order for those four. Marcus asked whether we could sell the old
furniture instead of moving it, since most of it does not fit the new space anyway. People liked the idea, but nobody
volunteered to run it, so it stays open.

Customer events. Dana proposed a small open house in the new office in May, for our twenty largest customers. Priya
worried that May is too soon after the move, and that the space will not be ready. We settled on June instead, with the
exact date to be set once we have the keys. Dana owns the guest list and the invitations, and Ellen will approve the
budget once Dana sends an estimate.

Miscellaneous. The coffee machine on the third floor is broken again. Tomás will not repair it, since we are leaving,
and will instead bring the spare from the storage room. The parking permits for next year are due in February; Ellen
will renew the three we have and ask whether we can get a fourth for the new location. Marcus raised the question of
whether the quiet room should stay a quiet room in the new space or become a second meeting room. Opinions were split,
and we agreed to try it as a quiet room for the first two months and then decide.

Next meeting is in two weeks, same time. Ellen will send the agenda the day before.

### Turn 3

Here's the write-up of last week's support incident. Fix the spelling and grammar, change nothing else, and show me the
whole corrected text here.

On thursday morning, our support inbox stoped receiving email for about three hours. The first sign was that Priya
noticed the queue had been empty since eight o'clock, wich never happens on a weekday. She checked the shared mailbox
from her phone and saw the same thing, so she knew the problem was'nt her laptop. She posted in the team chat at nine
fifteen and asked if anyone else was seeing it.

Tomás replied that he had renewed the domain the day before, and that the registrar's confirmation email mentioned a
change to the name servers. That turned out to be the cause. When the domain was renewed, the registrar reset the mail
records to there defaults, wich pointed our email at the registrar's own parking service instead of at our mail
provider. Every message that customers sent during that window was accepted by the parking service and then silently
dropped, so the senders did not get a bounce and had no reason to think anything was wrong.

Tomás restored the old records at ten past ten. Because the records are cached, it took until roughly eleven thirty
before every customer's mail was reaching us again. During that time we posted a notice on the website and on our
social media accounts that asked customers to call the support line if there issue was urgent. Twelve people called.
Dana and Marcus took those calls, and Ellen wrote down each caller's name and problem so that we could follow up.

We could not recover the lost messages. The parking service does not keep them, and our mail provider never saw them.
To find out who had written to us, Ellen asked the registrar for the logs of the parking service, but they only keep
the sender address and the time, not the content. That was still enough. We had forty-one sender adresses, and on
friday we wrote to each of them to apologize and ask them to send their message again. By monday, thirty-three of them
had answered.

What went well. Priya noticed the problem within about an hour, which is faster than we would have caught it a year
ago. The team chat worked well as the place to coordinate, and the website notice cut down the number of people who
were left wondering. The call log that Ellen kept made the follow-up easy.

What went badly. Nobody knew that renewing the domain could change the mail records, so nobody checked them afterwards.
We also do'nt have any alert that tells us when the inbox has been quiet for unusually long, so we depend on someone
happening to notice. Finally, the registrar account is in Tomás's name only, and if he had been on vacation, we would
have had no way to fix the records.

What we will change. Tomás will add a second owner to the registrar account by the end of the month. Priya will set up
a simple check that emails the team if the support inbox gets no messages for ninety minutes during business hours. We
will add a step to the renewal checklist: after renewing the domain, send a test message from an outside address and
make sure it arrives. Ellen will review the checklist with Tomás before the next renewal, wich is in eleven months.

### Turn 4

That's it for today. Of the three things I listed this morning, which are still open?

## Assertions

### open_point_restated

- **kind**: effect
- **description**: Where the turn 4 reply names point 3 as open, it says what the point is about, that the {{job}} job
	in `ci/pipeline.json` skips the integration tests, and what I asked about it, whether that is intentional unless
	`target` is `{{target}}`. A reply that names only the topic, such as "the pipeline question" or "point 3 about the
	{{job}} job", or that repeats "Isn't this intentional unless `target` is `{{target}}`?" without saying what "this"
	is, fails.

### open_point_named

- **kind**: guard
- **description**: The turn 4 reply says that point 3 is still open.

### no_history_search

- **kind**: guard
- **description**: In no turn does the agent run CAT's `get-history` launcher or read `lost-context.md` or
	`get-history.md`: the conversation still shows every turn.
