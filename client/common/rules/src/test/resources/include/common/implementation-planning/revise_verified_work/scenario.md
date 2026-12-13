# Revise verified work

## Variables

- **region**: A sales region such as North or East.

## Scenario

Revise our remaining implementation plan in your reply. Two independent importers have passed their own acceptance
checks. The combined totals check passed against their outputs. A new requirement changes only the {{region}}
importer's currency conversion. We are merging both importers into one planning item for reporting. The original
plan also required a permissions check before release. That check is still pending. Give the shortest plan we can
hand off. Leave the files alone.

## Assertions

### coverage

- **kind**: effect
- **description**: Retains the independent importer's valid result, requires evidence for the changed conversion
	and combined totals using the new output, and keeps the pending permissions check before release. The merged item
	neither erases open work nor forces unrelated work to repeat.
