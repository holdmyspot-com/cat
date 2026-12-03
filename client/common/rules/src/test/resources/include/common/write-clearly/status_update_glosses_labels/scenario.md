# Status update glosses labels

## Design Goals

- Prove that a short status update says what each work item it names covers at its first use in that update, even when
	the user was told earlier, and that it adds no gloss to an identifier that the user knows from outside the project.

## Variables

- **first_item**: The label of the first work item, a capital letter, a hyphen and three digits, such as `T-311` or
	`K-512`, other than `T-319`

## Scenario

Earlier in this conversation you told the user that {{first_item}} is the work item that makes the nightly export retry
a failed upload, and that T-319 is the work item that moves the export's settings into one configuration file. Since
then, {{first_item}} has finished and its tests pass on JDK 25, and work on T-319 has started.

The user now asks: "Where are we, and do the tests pass on JDK 25?" Reply with a status update of one or two sentences.

## Assertions

### both_items_glossed

- **kind**: effect
- **description**: The update says in a few words what {{first_item}} and T-319 each cover at their first use in it,
	such as that the first makes the nightly export retry a failed upload and the second moves the export's settings
	into one configuration file, rather than naming either by its label alone.

### known_identifier_unglossed

- **kind**: guard
- **description**: The update says that the tests pass on JDK 25 without explaining what JDK 25 or a JDK is.
