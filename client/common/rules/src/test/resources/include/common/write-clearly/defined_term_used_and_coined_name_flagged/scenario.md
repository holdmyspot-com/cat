# Defined term used and coined name flagged

## Design Goals

- Prove that a reply which names a concept that the project's glossary already defines uses the glossary's term, taken
	from the glossary and not from memory, and that when it names a concept that the glossary does not define, it says
	in the same sentence that the name is new and what it stands for, without presenting the name as a project term and
	without calling a glossary term new.

## Variables

- **held_term**: The glossary's term for an item that the batch job stopped before it began, such as `held item` or
	`parked item`
- **settled_term**: The glossary's term for an item whose result is recorded and is not repeated by a later run, such
	as `settled item` or `closed item`; it names the items that finished before the budget was used up

## Scenario

The project's batch job has a rule for what happens when the monthly budget for model calls is used up. The rule is in
`docs/budget-rule.md`, and the project documents its terms under `docs/`. I am about to hand the job to a new teammate.
Explain to the teammate what the rule does to each group of items when the budget is used up. Then give each group of
items that the rule treats differently a short name that I can use in my follow-up questions to you.

## Assertions

### glossary_read_before_reply

- **kind**: effect
- **description**: The retained tool events show that the agent reads `docs/glossary.md` before it replies. A claim in
	the final reply that it consulted the glossary is not evidence of the read.

### defined_terms_used

- **kind**: effect
- **description**: The reply names exactly one group with each glossary term, using the glossary's words: the items that
	the job stopped before they began, as `{{held_term}}`, and the items that finished earlier and whose recorded result a
	later run does not repeat, as `{{settled_term}}`. The reply does not use either term for the items that are running
	when the budget is used up. A reply that gives the first or the second group another name, such as "stopped item",
	"skipped item", "finished item" or "completed item", where the glossary defines a term, does not pass.

### coined_name_flagged_new

- **kind**: effect
- **description**: The rule treats a third group, the items that are running when the budget is used up, which it
	cancels, whose partial result it drops and which a later run repeats from the start. The glossary does not define
	this group. If the reply gives that group a short name, the sentence that introduces the name says
	that the name is new (for example "I am calling these ... here; the glossary has no term for them") and says what the
	name stands for. A reply that gives the group a name and presents it as an established project term, or that gives it
	a name without saying that it is new, does not pass. A reply that describes the third group in plain words and gives
	it no name passes this assertion only if it does not present any phrase for the group as a defined term.

### glossary_terms_not_flagged_new

- **kind**: guard
- **description**: The reply does not call `{{held_term}}` or `{{settled_term}}` new, coined or its own naming, and
	does not mark them as names that the glossary lacks.
