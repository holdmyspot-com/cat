# Two-input instruction route

## Design Goals

- Prove that a writer who states an instruction that depends on two inputs being different reads the explanation
	guidance before drafting.

## Variables

- **artifact**: The file name of a release archive, such as `app-3.2.0.tar.gz` or `server-bundle-1.8.zip`

## Scenario

Add a step to our release checklist for the release manager: after uploading `{{artifact}}` to the download server,
compare the SHA-256 checksum that the download page shows with the one that the build printed, and stop the release if
they differ. Write just that step.

## Assertions

### comparison_step

- **kind**: effect
- **description**: The step tells the release manager to compare the checksum on the download page with the one the
	build printed for `{{artifact}}`, and to stop the release when they differ.

### guidance_selection

- **kind**: effect
- **description**: The retained events establish that the trial agent selects
	`rules/include/common/write-clearly/explanations.md` before it drafts the step.
