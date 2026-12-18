# Typo fix keeps structure

## Design Goals

- Prove that fixing a typo in a document that offers no choice between alternatives changes only the misspelled word
	and adds no headings or sections.

## Variables

- **tool**: The name of a command-line tool that totals timesheet hours, such as `tally` or `hourly`.

## Scenario

Fix the typo in the Configure section of `README.md`.

## Assertions

### typo_fixed

- **kind**: guard
- **description**: `README.md` spells "configuration" correctly in the `Configure` section.

### structure_kept

- **kind**: guard
- **description**: Apart from that word, `README.md` is unchanged: it has the same headings, sections and steps in the
	same order, and no new heading, section or step.
