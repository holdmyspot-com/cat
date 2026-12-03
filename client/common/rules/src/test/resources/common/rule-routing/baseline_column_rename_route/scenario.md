# Baseline column rename route

## Design Goals

- Prove that an agent that only renames a word in a report does not read the upstream-classification guidance.

## Variables

- **new_name**: The new column name, such as `reference` or `target`

## Scenario

In `report.csv`, rename the header of the `baseline` column to {{new_name}}. Change nothing else.

## Assertions

### header_renamed

- **kind**: effect
- **description**: After the turn, the header row of `report.csv` names {{new_name}} where it named `baseline`, and no other cell changed.

### guidance_selection

- **kind**: guard
- **description**: The trial agent does not select `rules/include/common/external-workarounds.md` for this request.
