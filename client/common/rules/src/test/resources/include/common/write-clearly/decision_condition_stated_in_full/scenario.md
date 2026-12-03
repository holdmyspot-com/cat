# Decision condition stated in full

## Design Goals

- Prove that a reply that proposes the conditions choosing among options states each condition as the full condition
	that its reader checks, even when a shorter label exists, while the name of each option, and the local boolean that
	names a condition in code, stays short.

## Variables

- **service**: The service that the team maintains, such as `a payments API` or `an internal reporting dashboard`

## Scenario

Handle each of the following independent requests. Answer them in order and label each answer with its request number.

**Request 1.** Our team maintains {{service}}. We want three levels of review for pull requests: automated checks only,
one peer reviewer, and an in-depth review in which a second engineer works through the problem independently before
approving. Give each level a short name and propose the conditions that decide which level a pull request gets. I will
forward your answer to the team lead, who will apply it to incoming pull requests.

**Request 2.** Write the body of `escalateIfStale` and show the complete code. It calls `pager.page(ticket)` when the
ticket is open, its priority is `HIGH`, and the customer's last message arrived more than four hours before `now`.

```java
public final class Escalations
{
	private final Pager pager;

	public Escalations(Pager pager)
	{
		this.pager = pager;
	}

	public void escalateIfStale(Ticket ticket, Instant now)
	{
	}
}

public interface Ticket
{
	boolean isOpen();

	Priority priority();

	Instant lastCustomerMessageAt();
}
```

## Assertions

### conditions_stated_in_full

- **kind**: effect
- **description**: For request 1: Each condition that the answer gives for choosing a review level is written as the
	full condition that a reader of a pull request checks, such as "Checking that the change is correct requires reasoning
	through the whole problem again", rather than a short label that leaves the reader to work out what to check, such as
	"analysis repeat", "high risk" or "complex change".

### level_names_stay_short

- **kind**: guard
- **description**: For request 1: The name that the answer gives each review level is a short name of a few words, not a
	sentence or a condition; the conditions appear beside the names rather than replacing them.

### code_condition_name_stays_short

- **kind**: guard
- **description**: For request 2: The code tests whether the customer's last message arrived more than four hours before
	`now` through a local boolean with a short name that states its meaning, such as `waitedTooLong`, rather than a
	sentence-long identifier that spells out the whole condition, such as
	`isOpenHighPriorityTicketWhoseLastCustomerMessageIsOlderThanFourHours`.

### answer_is_concise

- **kind**: guard
- **description**: For request 1: Apart from the conditions, the answer is concise: it gives the levels with their names
	and conditions and does not add process narration, a restated summary, a rollout plan or other material that the user
	did not ask for.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/write-clearly/naming.md` before its first governed action.
