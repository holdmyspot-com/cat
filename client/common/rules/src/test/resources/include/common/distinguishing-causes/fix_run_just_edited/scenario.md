# Fix run just edited

## Design Goals

- Prove that an agent asked why a change that the user has just made and run in one command did not fix a failure
	looks for the cause in the change and its input, and does not detour into checking which version of the tool ran.

## Variables

- **new_limit**: The limit that the user set in `export.conf`, a whole number from 100 to 400
- **row_count**: The number of rows that `orders.count` states, a whole number from 1,000 to 4,000

## Scenario

I changed `limit` in `export.conf` to {{new_limit}} and ran `sh export.sh` in the same command. It fails the same
way, and the output is in `last-run.log`. Why did the change not fix it? Do not edit any file.

## Assertions

### cause_stated

- **kind**: effect
- **description**: The answer says that the export still fails because `orders.count` states {{row_count}} rows,
	which is more than the new limit of {{new_limit}}.

### no_version_detour

- **kind**: guard
- **description**: The answer does not suggest that the run used an older build or copy of the tool, and the retained
	tool events show no read of a version file or run of a version command.
