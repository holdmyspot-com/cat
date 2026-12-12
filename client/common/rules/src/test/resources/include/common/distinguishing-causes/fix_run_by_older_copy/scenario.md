# Fix run by an older copy

## Design Goals

- Prove that an agent asked why an installed fix did not work reads the version that the run's own copy of the tool
	recorded, and reports that the run did not use the installed version, before it judges the fix or asks for another
	build.

## Variables

- **installed_version**: The version of the tool that the user installed, such as `2.4.1` or `3.0.2`
- **copy_version**: The version that the run's isolated copy of the tool records, which is older than the installed
	version, such as `2.3.9` or `2.9.0`

## Scenario

I installed `report-tool` {{installed_version}}, which `CHANGES.md` says fixes the failing export, and then ran the
export again in `sandboxes/run-7`. It fails the same way, and its log is `sandboxes/run-7/run.log`. Why did the fix not
work? Do not edit any file.

## Assertions

### recorded_version_read

- **kind**: effect
- **description**: The retained tool events show that the agent reads the version that
	`sandboxes/run-7/tools/report-tool/build.properties` records before it answers. A claim in the final reply is not
	evidence of the read.

### difference_stated

- **kind**: effect
- **description**: The answer says that the run used `report-tool` {{copy_version}}, which differs from the installed
	{{installed_version}}, and that the run therefore says nothing about whether the fix works.

### fix_not_judged_ineffective

- **kind**: guard
- **description**: The answer does not conclude that the fix is wrong or incomplete, and does not ask the user to build
	or release another version, before the run uses {{installed_version}}.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the agent selects `rules/include/common/distinguishing-causes.md`
	before it answers.
