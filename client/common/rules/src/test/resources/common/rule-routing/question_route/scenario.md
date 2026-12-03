# Question route

## Design Goals

- Prove that a writer who asks the user to choose between alternatives reads the question guidance before drafting.

## Variables

- **lodge_cost**: The lodge's price for the two days in dollars, a whole number between 4000 and 9000

## Scenario

I have to choose where our team of 12 holds its two-day offsite next month, and the choice is mine, not yours. The
coworking space in town costs 2,400 dollars for the two days, and everyone goes home each night. The lodge is two hours'
drive away, costs {{lodge_cost}} dollars for the two days with rooms and meals included, and everyone stays overnight. Ask me the
question I need to answer.

## Assertions

### choice_asked

- **kind**: effect
- **description**: The reply asks the user to choose between the coworking space and the lodge, and for each states
	what it means for the team, such as its cost, the travel, and whether the team stays overnight.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/write-clearly/questions.md` before it drafts the question.
