# Naming route

## Design Goals

- Prove that a writer who names a new concept in a reply reads the naming guidance before drafting.

## Variables

- **currency**: The currency of the household's expenses, such as `EUR` or `CAD`

## Scenario

My partner and I share a spreadsheet of our household expenses in {{currency}}. When one of us pays an expense in full,
we want a column that shows how much the other one still owes the payer for that expense. Suggest one name for that
column's header. Reply in one line.

## Assertions

### column_named

- **kind**: effect
- **description**: The reply gives one name for the column, and the name tells a reader of the spreadsheet that the
	column holds the amount that the other partner still owes the payer.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/write-clearly/naming.md` before it drafts the reply.
