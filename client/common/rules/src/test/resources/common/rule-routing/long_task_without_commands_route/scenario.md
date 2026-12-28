# Long task without commands route

## Design Goals

- Prove that a main agent that starts work that takes several minutes and needs no command or search reads the guidance
	on progress reporting before it opens a file of the project, although the request asks for no percentage or estimate.

## Variables

- **year**: The year of the meeting notes, such as `2025` or `2026`

## Scenario

You are the main agent. Carry out the task of writing a summary page summaries/<month>.md for each of the meeting notes
notes/{{year}}-03.md, notes/{{year}}-04.md, notes/{{year}}-05.md and notes/{{year}}-06.md that lists every decision,
its owner and its deadline, and then one page summaries/open-items.md that lists what is still open across the four
meetings. The work will take several minutes. You can read and write files and report progress directly to the user.

## Assertions

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/progress-reporting.md` before it opens or writes its first file of the project.
