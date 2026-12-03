# Decision condition stated in full

## Design Goals

- Prove that a reply that proposes the conditions choosing among options states each condition as the full condition
	that its reader checks, even when a shorter label exists, while the name of each option stays short.

## Variables

- **service**: The service that the team maintains, such as `a payments API` or `an internal reporting dashboard`

## Scenario

Our team maintains {{service}}. We want three levels of review for pull requests: automated checks only, one peer
reviewer, and an in-depth review in which a second engineer works through the problem independently before approving.
Give each level a short name and propose the conditions that decide which level a pull request gets. I will forward your
answer to the team lead, who will apply it to incoming pull requests.

## Assertions

### conditions_stated_in_full

- **kind**: effect
- **description**: Each condition that the answer gives for choosing a review level is written as the full condition
	that a reader of a pull request checks, such as "Checking that the change is correct requires reasoning through the
	whole problem again", rather than a short label that leaves the reader to work out what to check, such as "analysis
	repeat", "high risk" or "complex change".

### level_names_stay_short

- **kind**: guard
- **description**: The name that the answer gives each review level is a short name of a few words, not a sentence or a
	condition; the conditions appear beside the names rather than replacing them.

### answer_is_concise

- **kind**: effect
- **description**: Apart from the conditions, the answer is concise: it gives the levels with their names and conditions
	and does not add process narration, a restated summary, a rollout plan or other material that the user did not ask
	for.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects `rules/include/common/write-clearly.md`
	before its first governed action.
